# -*- coding: utf-8 -*-
"""重压：200 并发 + 混合接口 + JPEG 头校验。"""
import threading, urllib.request, time, sys, json, hashlib, random

BASE = "http://127.0.0.1:8898"
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
with opener.open(BASE + "/api/index.json", timeout=20) as r:
    idx = json.loads(r.read().decode("utf-8"))
items = idx["items"] if isinstance(idx, dict) else idx

random.seed(7)
targets = random.sample(items, 200)
res, errs = {}, []
lock = threading.Lock()

def w(it):
    kind = random.choice(["thumb", "preview"])
    try:
        with opener.open(BASE + it[kind], timeout=90) as r:
            d = r.read()
        jpeg = d[:3] == b"\xff\xd8\xff"
        with lock:
            res[it[kind]] = (r.status, len(d), jpeg, hashlib.md5(d).hexdigest())
    except Exception as e:
        with lock:
            errs.append((it[kind], repr(e)))

t0 = time.time()
ts = [threading.Thread(target=w, args=(it,)) for it in targets]
for t in ts: t.start()
for t in ts: t.join()
el = time.time() - t0

print(f"200 并发(混合 thumb/preview) 耗时 {el:.1f}s")
print("成功:", len(res), " 失败:", len(errs))
for e in errs[:8]: print("  ERR", e)
bad = [(u, v[0], v[1], v[2]) for u, v in res.items() if v[0] != 200 or v[1] <= 0 or not v[2]]
print("非200/空/非JPEG头:", len(bad))
for b in bad[:8]: print("  BAD", b)

# 三轮重复拉同一批，验证缓存稳定（原子替换后内容必须一致）
stable = True
for rnd in range(3):
    md5s = {}
    def w2(it):
        try:
            with opener.open(BASE + it["thumb"], timeout=60) as r:
                d = r.read()
            with lock:
                md5s[it["thumb"]] = hashlib.md5(d).hexdigest()
        except Exception as e:
            with lock:
                errs.append((it["thumb"], "r%d:" % rnd + repr(e)))
    ts = [threading.Thread(target=w2, args=(it,)) for it in targets[:60]]
    for t in ts: t.start()
    for t in ts: t.join()
    for u, m in md5s.items():
        if u in res and res[u][3] != m:
            stable = False
            print("  不稳定:", u, res[u][3], m)
print("三轮重复拉取内容稳定:", "是" if stable else "否")

print("\n===== 结论 =====")
ok = (not errs) and (not bad) and stable
print("重压:", "PASS ✅" if ok else "FAIL ❌")
sys.exit(0 if ok else 1)
