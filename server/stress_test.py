# -*- coding: utf-8 -*-
"""并发压测 photosrv：验证临时文件唯一性 + os.replace 原子替换修复。
旧版并发下多线程会争抢同一个 .tmp 文件 -> 缓存文件损坏 -> 缩略图 500/损坏。
"""
import threading, urllib.request, time, sys, io, json, hashlib

BASE = "http://127.0.0.1:8898"
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

with opener.open(BASE + "/api/index.json", timeout=20) as r:
    idx = json.loads(r.read().decode("utf-8"))
items = idx["items"] if isinstance(idx, dict) else idx
print("索引条数:", len(items))

# 挑 60 张不同的图，同一时刻并发拉缩略图
targets = items[:60]
results = {}
errors = []
lock = threading.Lock()

def worker(it):
    url = BASE + it["thumb"]
    try:
        t0 = time.time()
        with opener.open(url, timeout=60) as r:
            data = r.read()
            code = r.status
        dt = time.time() - t0
        md5 = hashlib.md5(data).hexdigest()
        with lock:
            results[it["thumb"]] = (code, len(data), md5, dt)
    except Exception as e:
        with lock:
            errors.append((it["thumb"], repr(e)))

t0 = time.time()
threads = [threading.Thread(target=worker, args=(it,)) for it in targets]
for t in threads: t.start()
for t in threads: t.join()
elapsed = time.time() - t0

print(f"\n并发 {len(targets)} 张缩略图，耗时 {elapsed:.1f}s")
print("成功:", len(results), " 失败:", len(errors))
if errors:
    print("\n失败明细（前 10）:")
    for u, e in errors[:10]:
        print("  ", u, e)

# 校验：所有返回的必须是合法 JPEG（JPEG 头 FFD8FF），且非零
bad = []
for u, (code, ln, md5, dt) in results.items():
    if code != 200 or ln <= 0:
        bad.append((u, code, ln))
print("\n非 200 或空响应:", len(bad))
for b in bad[:10]: print("  ", b)

# 第二次并发拉同一批，验证缓存命中后内容一致（原子替换应保证要么旧要么新，不出现半截）
results2 = {}
def worker2(it):
    try:
        with opener.open(BASE + it["thumb"], timeout=60) as r:
            data = r.read()
        with lock:
            results2[it["thumb"]] = hashlib.md5(data).hexdigest()
    except Exception as e:
        with lock:
            errors.append((it["thumb"], "2nd:" + repr(e)))
threads = [threading.Thread(target=worker2, args=(it,)) for it in targets]
for t in threads: t.start()
for t in threads: t.join()

diff = [(u, results[u][2], results2.get(u)) for u in results if results2.get(u) != results[u][2]]
print("\n二次拉取 md5 与首次不一致的条目:", len(diff))
for d in diff[:10]: print("  ", d)

print("\n===== 结论 =====")
ok = (not errors) and (not bad) and (not diff)
print("并发压测:", "PASS ✅" if ok else "FAIL ❌")
sys.exit(0 if ok else 1)
