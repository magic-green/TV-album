#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""局域网照片共享服务 (LAN Photo Share Server)

供一台 Android TV 上的相册 App 拉取本机照片：

    GET /api/index.json      -> 全部照片的索引 JSON
    GET /t/<rel-path>        -> 缩略图 JPEG (最长边 400px, quality=72)
    GET /p/<rel-path>        -> 预览图 JPEG (最长边 1600px, quality=85)
    GET /z/<rel-path>        -> 高清图 JPEG (最长边 3200px, quality=88, 供 100% 放大)
    GET /f/<rel-path>        -> 原始文件 (按原扩展名给 Content-Type)

环境变量:
    PHOTO_ROOT   照片根目录, 默认 ~/Pictures (Windows 为 用户目录\\Pictures)
    PHOTO_BASE   索引里 "base" 字段的值, 默认自动探测本机局域网 IP
    PHOTO_PORT   监听端口, 默认 8898
    PHOTO_SCAN_INTERVAL  目录自动刷新间隔秒数, 默认 30 (0 表示不自动刷新)
"""

from __future__ import annotations

import io
import itertools
import json
import logging
import os
import queue
import re
import socket
import subprocess
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

try:
    from PIL import Image, ImageOps
except ImportError:  # pragma: no cover
    sys.stderr.write("缺少 Pillow, 请执行: python -m pip install Pillow\n")
    raise

# --------------------------------------------------------------------------
# 配置
# --------------------------------------------------------------------------

SCRIPT_DIR = Path(__file__).resolve().parent
PHOTO_ROOT = Path(os.environ.get("PHOTO_ROOT", str(Path.home() / "Pictures"))).resolve()
CACHE_DIR = SCRIPT_DIR / ".cache"
CACHE_T = CACHE_DIR / "t"
CACHE_P = CACHE_DIR / "p"
CACHE_Z = CACHE_DIR / "z"   # 100% 放大用的高清派生图（长边 3200）
LOG_FILE = SCRIPT_DIR / "server.log"
PID_FILE = SCRIPT_DIR / "server.pid"
PORT = int(os.environ.get("PHOTO_PORT", "8898"))
BIND_HOST = "0.0.0.0"

# 目录自动刷新: 后台线程每 SCAN_INTERVAL 秒做一次纯 stat 扫描(不打开图片),
# 文件集合/大小/mtime 有任何变化就重建索引。1589 张实测 0.39s, 开销可以忽略。
SCAN_INTERVAL = float(os.environ.get("PHOTO_SCAN_INTERVAL", "30"))
# index.json 请求距上次扫描超过这个秒数时, 顺手在后台补一次(不阻塞本次响应)
SCAN_KICK_MIN = 5.0

THUMB_MAX = 400
THUMB_QUALITY = 72
PREVIEW_MAX = 1600
PREVIEW_QUALITY = 85
ZOOM_MAX = 3200          # 100% 放大模式：长边 3200，电视端 1:1 像素平移查看
ZOOM_QUALITY = 88
DERIVED = {
    "t": (THUMB_MAX, THUMB_QUALITY),
    "p": (PREVIEW_MAX, PREVIEW_QUALITY),
    "z": (ZOOM_MAX, ZOOM_QUALITY),
}

IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif", ".tif", ".tiff"}
# 服务端只在根目录内找这些扩展名; 找不到带扩展名的文件时按优先级补全
EXT_FALLBACKS = [".jpg", ".jpeg", ".png", ".webp"]
# 每处理这么多个"请求触发"的条目, 就强制推进一张全量扫描, 避免扫描被饿死
SCAN_BURST = 5

RESAMPLE = Image.Resampling.LANCZOS

# --------------------------------------------------------------------------
# 日志
# --------------------------------------------------------------------------

logger = logging.getLogger("photosrv")
logger.setLevel(logging.INFO)
logger.propagate = False


def _setup_logging() -> None:
    fmt = logging.Formatter("%(asctime)s %(levelname)-7s %(message)s", "%Y-%m-%d %H:%M:%S")
    fh = logging.FileHandler(LOG_FILE, encoding="utf-8")
    fh.setFormatter(fmt)
    logger.addHandler(fh)
    # pythonw.exe 下 sys.stdout/sys.stderr 都是 None, 必须先判空
    stream = sys.stdout if sys.stdout is not None else sys.stderr
    if stream is not None:
        sh = logging.StreamHandler(stream)
        sh.setFormatter(fmt)
        logger.addHandler(sh)


# --------------------------------------------------------------------------
# 索引
# --------------------------------------------------------------------------

class Item:
    """索引里的一条照片。"""

    __slots__ = ("id", "name", "folder", "w", "h", "size", "rel", "mtime")

    def __init__(self, rel: str, name: str, folder: str, w: int, h: int,
                 size: int, mtime: float = 0.0):
        self.rel = rel                      # 相对根目录, 正斜杠, 含扩展名
        self.id = rel.rsplit(".", 1)[0]      # 相对根目录, 正斜杠, 不含扩展名
        self.name = name                    # 文件名(含扩展名)
        self.folder = folder                # 所在子目录(相对根目录), 顶层文件为 ""
        self.w = w
        self.h = h
        self.size = size
        self.mtime = mtime                  # 文件修改时间(秒), 用于判断同名文件是否被换掉

    @property
    def rev(self) -> str:
        """这一个文件的内容版本。同名覆盖会变, 客户端据此让图片缓存失效。"""
        return "%d-%d" % (int(self.mtime), self.size)

    def to_json(self) -> dict:
        q = urllib.parse.quote(self.rel, safe="")
        return {
            "id": self.id,
            "name": self.name,
            "folder": self.folder,
            "w": self.w,
            "h": self.h,
            "size": self.size,
            "rev": self.rev,
            "thumb": "/t/" + q,
            "preview": "/p/" + q,
            "zoom": "/z/" + q,
            "full": "/f/" + q,
        }


INDEX: list[Item] = []
INDEX_BY_REL: dict[str, Item] = {}
INDEX_READY = threading.Event()

# 索引是一份整体替换的不可变快照: 重建时先算好新列表再一次性换引用,
# 读侧拿锁取快照即可, 不会看到"半个索引"。
INDEX_LOCK = threading.RLock()
INDEX_BUILT_AT = 0.0        # 上次重建完成的时间戳
INDEX_SIG = None            # 上次重建时的目录签名, None 表示还没建过
INDEX_REV = ""              # 索引版本串, 给客户端做变更检测
INDEX_BUILD_SEQ = 0         # 重建次数, 避免同一秒内两次重建拿到相同 rev


def scan_files() -> list[tuple[str, str, str, int, float]]:
    """纯 stat 遍历照片根目录, 返回 [(rel, name, folder, size, mtime)]。

    只取文件元信息, **不打开图片**, 因此比逐张读尺寸快一个数量级
    (1589 张约 0.39s)。它同时用作"目录有没有变"的探针和重建的输入,
    避免每次刷新都 walk 两遍。
    """
    root = PHOTO_ROOT
    out: list[tuple[str, str, str, int, float]] = []
    if not root.is_dir():
        return out
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames.sort()
        rel_dir = os.path.relpath(dirpath, root).replace(os.sep, "/")
        if rel_dir == ".":
            rel_dir = ""
        for fn in filenames:
            ext = os.path.splitext(fn)[1].lower()
            if ext not in IMAGE_EXTS:
                continue
            try:
                st = os.stat(os.path.join(dirpath, fn))
            except OSError:
                continue
            rel = (rel_dir + "/" + fn) if rel_dir else fn
            out.append((rel, fn, rel_dir, st.st_size, st.st_mtime))
    out.sort(key=lambda r: (r[2], r[1]))
    return out


def _signature(files: list[tuple[str, str, str, int, float]]) -> tuple:
    """目录指纹: 文件集合 + 各自大小/mtime。改名、增删、覆盖都会变。"""
    return (len(files), hash(frozenset((f[0], f[3], f[4]) for f in files)))


def refresh_index(force: bool = False) -> bool:
    """扫描目录, 有变化(或 force)才重建索引。返回是否真的重建了。

    重建时对 size/mtime 都没变的文件直接复用旧索引里的宽高, 不再打开图片,
    因此加几张新照片只会打开那几张, 不会让整个索引重建退化成上百秒。
    """
    global INDEX, FOLDERS, INDEX_BY_REL, INDEX_SIG, INDEX_BUILT_AT
    global INDEX_REV, INDEX_BUILD_SEQ

    t0 = time.time()
    files = scan_files()
    sig = _signature(files)

    with INDEX_LOCK:
        if not force and INDEX_SIG is not None and sig == INDEX_SIG:
            return False
        prev = INDEX_BY_REL
        items: list[Item] = []
        bad = 0
        reused = 0
        for rel, name, folder, size, mtime in files:
            old = prev.get(rel)
            if old is not None and old.size == size and old.mtime == mtime and old.w > 0:
                w, h = old.w, old.h
                reused += 1
            else:
                w = h = 0
                try:
                    with Image.open(PHOTO_ROOT / rel) as im:
                        w, h = im.size
                except Exception as exc:   # 单张坏图不能影响整体
                    bad += 1
                    logger.warning("读取尺寸失败 %s: %s", rel, exc)
            items.append(Item(rel, name, folder, w, h, size, mtime))

        # 一次性换引用: 读侧要么看到旧快照, 要么看到新快照
        INDEX = items
        FOLDERS = sorted({it.folder for it in items if it.folder})
        INDEX_BY_REL = {it.rel: it for it in items}
        INDEX_SIG = sig
        INDEX_BUILT_AT = time.time()
        INDEX_BUILD_SEQ += 1
        INDEX_REV = "%d-%d-%.0f" % (len(items), INDEX_BUILD_SEQ, INDEX_BUILT_AT * 1000)

    logger.info(
        "索引重建: %d 张, %d 个目录, 复用 %d 张尺寸, 耗时 %.2fs%s",
        len(items), len(FOLDERS), reused, time.time() - t0,
        (", %d 张尺寸异常" % bad) if bad else "",
    )
    return True


def _scan_loop() -> None:
    """后台定时扫描: 保证 PC 上新加的照片最迟 SCAN_INTERVAL 秒后进入索引。"""
    if SCAN_INTERVAL <= 0:
        logger.info("自动刷新已关闭 (PHOTO_SCAN_INTERVAL<=0)")
        return
    while True:
        time.sleep(SCAN_INTERVAL)
        try:
            refresh_index()
        except Exception as exc:        # 扫描线程绝不能死
            logger.exception("自动刷新索引失败: %s", exc)


_kick_lock = threading.Lock()
_kick_last = 0.0


def kick_scan() -> None:
    """距上次扫描超过 SCAN_KICK_MIN 就后台补一次(带节流, 不阻塞调用方)。

    后台线程已经有 30 秒周期了, 这里只是兜底: 万一那个线程还没来得及跑,
    用户一打开相册也能在几百毫秒内完成刷新。
    """
    global _kick_last
    now = time.time()
    with _kick_lock:
        if now - _kick_last < SCAN_KICK_MIN:
            return
        _kick_last = now
    threading.Thread(target=lambda: _safe_refresh(), name="scan-kick", daemon=True).start()


def _safe_refresh() -> None:
    try:
        refresh_index()
    except Exception as exc:
        logger.exception("触发式刷新索引失败: %s", exc)


def index_snapshot() -> tuple[list[Item], list[str], str]:
    """取当前索引的一致快照 (items, folders, rev)。"""
    with INDEX_LOCK:
        return list(INDEX), list(FOLDERS), INDEX_REV


# --------------------------------------------------------------------------
# 路径解析 (防目录穿越)
# --------------------------------------------------------------------------

_BAD_PATH_RE = re.compile(r'[\x00-\x1f<>:"|?*]')


class BadPath(Exception):
    pass


def safe_rel_path(raw: str) -> str:
    """把 URL 里的相对路径解析成安全的、相对根目录的路径(正斜杠, 含扩展名)。

    拒绝: 绝对路径、盘符、'..'、NUL 与其它非法字符、以及逃出根目录的符号链接。
    """
    if raw is None:
        raise BadPath("empty path")
    # 客户端可能把斜杠编码成 %2F, 也可能不编码; 两种都要支持
    decoded = urllib.parse.unquote(raw)
    if "\x00" in decoded:
        raise BadPath("nul byte")
    decoded = decoded.replace("\\", "/")
    if decoded.startswith("/"):
        raise BadPath("absolute path")
    if re.match(r"^[A-Za-z]:", decoded):
        raise BadPath("drive letter")
    parts = []
    for seg in decoded.split("/"):
        if seg in ("", "."):
            continue
        if seg == "..":
            raise BadPath("parent traversal")
        if _BAD_PATH_RE.search(seg):
            raise BadPath("illegal char")
        parts.append(seg)
    if not parts:
        raise BadPath("empty path")
    rel = "/".join(parts)

    # 补全扩展名(客户端可传可不传)
    if os.path.splitext(rel)[1].lower() not in IMAGE_EXTS:
        for ext in EXT_FALLBACKS:
            if (PHOTO_ROOT / (rel + ext)).is_file():
                rel = rel + ext
                break

    # 最终 realpath 必须仍在根目录内
    try:
        target = (PHOTO_ROOT / rel).resolve()
        root = PHOTO_ROOT.resolve()
    except OSError as exc:
        raise BadPath(str(exc))
    if not (target == root or root in target.parents):
        raise BadPath("outside root")
    if not target.is_file():
        raise BadPath("not found")
    return rel


# --------------------------------------------------------------------------
# 派生图 (缩略图 / 预览图) 生成与缓存
# --------------------------------------------------------------------------

_gen_lock = threading.Lock()          # 保护缓存目录创建
_cache_ready = set()
_warm_q: "queue.Queue[str]" = queue.Queue(maxsize=4096)
_warm_queued: set[str] = set()         # 去重, 避免高频请求把队列塞满
_warm_queued_lock = threading.Lock()
_warm_done: set[str] = set()
_warm_done_lock = threading.Lock()
# 每张图的生成锁: 同一张图并发到达时只渲染一次, 其余线程等结果复用
_item_locks: dict[str, threading.Lock] = {}
_item_locks_lock = threading.Lock()
_tmp_counter = itertools.count()      # 临时文件名唯一后缀的计数器


def _item_lock(key: str) -> threading.Lock:
    """取某个缓存键对应的锁(按需创建)。"""
    with _item_locks_lock:
        lk = _item_locks.get(key)
        if lk is None:
            lk = threading.Lock()
            _item_locks[key] = lk
        return lk


def enqueue_warm(rel: str) -> None:
    """把一个相对路径丢进后台预热队列(去重)。

    只对**缓存缺失**的条目入队, 否则电视端反复请求同一批已缓存的图时
    会把预热队列塞满, 导致全量扫描被饿死(永远推不到下一张)。
    """
    try:
        cp = cache_path("t", rel)
        if cp.is_file() and cp.stat().st_size > 0:
            return
    except OSError:
        pass
    with _warm_queued_lock:
        if rel in _warm_queued:
            return
        _warm_queued.add(rel)
    try:
        _warm_q.put_nowait(rel)
    except queue.Full:
        with _warm_queued_lock:
            _warm_queued.discard(rel)


def cache_path(kind: str, rel: str) -> Path:
    base = {"t": CACHE_T, "p": CACHE_P, "z": CACHE_Z}.get(kind, CACHE_T)
    return base / (rel.rsplit(".", 1)[0] + ".jpg")


def cache_fresh(cp: Path, src: Path) -> bool:
    """缓存文件是否仍然代表当前源文件。

    缓存键是相对路径, 同名文件被覆盖后键不变, 所以必须比时间戳:
    源图比缓存新就说明图换过了, 得重新生成, 否则电视端永远看到旧缩略图。
    """
    try:
        st = cp.stat()
        if st.st_size <= 0:
            return False
        return st.st_mtime >= src.stat().st_mtime
    except OSError:
        return False


def _ensure_dirs() -> None:
    with _gen_lock:
        if False in _cache_ready:
            return
        for d in (CACHE_T, CACHE_P, CACHE_Z):
            d.mkdir(parents=True, exist_ok=True)
        _cache_ready.add(False)


def render_derived(src: Path, kind: str) -> bytes | None:
    """用 Pillow 生成缩略图/预览图/高清图的 JPEG 字节。失败返回 None。"""
    max_edge, quality = DERIVED.get(kind, DERIVED["t"])
    try:
        with Image.open(src) as im:
            # draft() 让 JPEG 直接降采样解码, 大幅加速大图
            try:
                im.draft("RGB", (max_edge, max_edge))
            except Exception:
                pass
            im = ImageOps.exif_transpose(im)
            if im.mode != "RGB":
                im = im.convert("RGB")
            im.thumbnail((max_edge, max_edge), RESAMPLE)
            buf = io.BytesIO()
            im.save(buf, format="JPEG", quality=quality, optimize=True)
            return buf.getvalue()
    except Exception as exc:
        logger.warning("生成 %s 失败 %s: %s", kind, src.name, exc)
        return None


def get_derived(rel: str, kind: str) -> bytes | None:
    """取派生图: 缓存命中直接返回; 否则加锁生成并落盘。

    并发要点:
      1) 同一张图用 per-key 锁串行化, 只渲染一次, 其余线程等结果直接复用;
      2) 落盘用**线程唯一**的临时文件名, 否则多线程会争抢同一个 tmp 文件
         (Windows 上报 Permission denied, 或写出半截损坏的 JPEG);
      3) os.replace 是原子操作, 读者要么看到旧文件要么看到完整新文件。
    """
    _ensure_dirs()
    cp = cache_path(kind, rel)
    src = PHOTO_ROOT / rel
    if cache_fresh(cp, src):
        try:
            return cp.read_bytes()
        except OSError:
            pass

    key = "%s|%s" % (kind, rel)
    with _item_lock(key):
        # 双重检查: 等锁期间可能已被别的线程生成好了
        if cache_fresh(cp, src):
            try:
                return cp.read_bytes()
            except OSError:
                pass

        data = render_derived(src, kind)
        if data is None:
            return None
        try:
            cp.parent.mkdir(parents=True, exist_ok=True)
            # 临时文件名必须线程唯一: 含 pid + 线程 id + 计数器
            tmp = cp.with_name("%s.tmp%d_%d_%d" % (
                cp.name, os.getpid(), threading.get_ident(), next(_tmp_counter)))
            try:
                tmp.write_bytes(data)
                os.replace(tmp, cp)
            finally:
                if tmp.exists():
                    try:
                        tmp.unlink()
                    except OSError:
                        pass
        except OSError as exc:
            logger.warning("写缓存失败 %s: %s", cp, exc)
        return data


def _warm_loop() -> None:
    """后台预热: 优先处理请求触发的条目, 其次按索引顺序逐张预热缩略图。

    调度策略: 队列里每积累 SCAN_BURST 个请求触发的条目, 就强制推进一张
    全量扫描。否则电视端高频请求会把队列一直占满, 全量扫描永远推不到底。
    """
    _ensure_dirs()
    done = 0        # 全量扫描游标
    burst = 0       # 连续处理的队列项计数
    warmed = 0
    while True:
        rel = None
        try:
            rel = _warm_q.get_nowait()
            with _warm_queued_lock:
                _warm_queued.discard(rel)
        except queue.Empty:
            pass

        # INDEX 会被重建整体替换(张数会变), 每轮重新读长度, 避免越界
        total = len(INDEX)

        if rel is None:
            # 队列空: 走全量扫描
            if done >= total:
                if warmed:
                    logger.info("预热进度: %d/%d (100%%), 本轮新缓存 %d 张缩略图",
                                total, total, warmed)
                    warmed = 0
                done = 0          # 重新巡一轮, 兼顾启动后新增的文件
                time.sleep(2.0)
                continue
            rel = INDEX[done].rel
            done += 1
        else:
            # 队列项: 计数攒够就强制推进扫描, 保证全量预热不被饿死
            burst += 1
            if burst >= SCAN_BURST:
                burst = 0
                if done < total:
                    done += 1

        try:
            with _warm_done_lock:
                if rel in _warm_done:
                    continue
                _warm_done.add(rel)

            cp = cache_path("t", rel)
            try:
                if cp.is_file() and cp.stat().st_size > 0:
                    continue
            except OSError:
                pass
            get_derived(rel, "t")
            warmed += 1
            if warmed % 100 == 0:
                logger.info("预热进度: %d/%d (%.0f%%)", done, total, 100.0 * done / max(total, 1))
            time.sleep(0.02)  # 限速, 避免吃满 CPU/磁盘
        finally:
            # 无论走哪条分支都要清标记, 否则该条目下一轮会被永久跳过
            with _warm_done_lock:
                _warm_done.discard(rel)


# --------------------------------------------------------------------------
# HTTP 处理
# --------------------------------------------------------------------------

def detect_base() -> str:
    env = os.environ.get("PHOTO_BASE")
    if env:
        return env.rstrip("/")
    host = None
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.settimeout(0.5)
        s.connect(("8.8.8.8", 80))
        host = s.getsockname()[0]
        s.close()
    except OSError:
        host = None
    if not host or host.startswith("127."):
        try:
            host = socket.gethostbyname(socket.gethostname())
        except OSError:
            host = "127.0.0.1"
    return "http://%s:%d" % (host, PORT)


BASE_URL = detect_base()


class PhotoHandler(BaseHTTPRequestHandler):
    server_version = "PhotoSrv/1.0"
    protocol_version = "HTTP/1.1"

    # ---------------- 基础输出 ----------------

    def _send(self, code: int, body: bytes, ctype: str, extra: dict | None = None) -> None:
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

    def _send_json(self, code: int, obj, extra: dict | None = None) -> None:
        body = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        headers = {"Cache-Control": "no-cache"}
        headers.update(extra or {})
        self._send(code, body, "application/json; charset=utf-8", headers)

    def _send_error_json(self, code: int, msg: str) -> None:
        self._send_json(code, {"error": msg, "code": code})

    def _send_file(self, path: Path, ctype: str) -> None:
        """发送原始文件, 支持单区间 Range 请求(电视端大图渐进加载)。"""
        try:
            size = path.stat().st_size
        except OSError as exc:
            self._send_error_json(404, "stat failed: %s" % exc)
            return
        rng = self.headers.get("Range")
        start, end = 0, size - 1
        partial = False
        if rng and rng.startswith("bytes="):
            spec = rng[6:].split(",")[0].strip()
            try:
                if spec.startswith("-"):
                    n = int(spec[1:])
                    start = max(0, size - n)
                else:
                    a, _, b = spec.partition("-")
                    start = int(a)
                    if b:
                        end = min(int(b), size - 1)
                if start >= size or start > end:
                    self.send_response(416)
                    self.send_header("Content-Range", "bytes */%d" % size)
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                partial = True
            except ValueError:
                start, end, partial = 0, size - 1, False

        length = end - start + 1
        self.send_response(206 if partial else 200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(length))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Access-Control-Allow-Origin", "*")
        if partial:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, end, size))
        self.end_headers()
        if self.command == "HEAD":
            return
        try:
            with open(path, "rb") as f:
                f.seek(start)
                remaining = length
                while remaining > 0:
                    chunk = f.read(min(256 * 1024, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except OSError as exc:
            logger.warning("发送文件失败 %s: %s", path, exc)

    # ---------------- 路由 ----------------

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        try:
            self._route()
        except Exception as exc:  # 单请求异常不能拖垮整个服务
            logger.exception("处理请求失败 %s: %s", self.path, exc)
            try:
                self._send_error_json(500, "internal error: %s" % exc)
            except Exception:
                pass

    def _route(self) -> None:
        path, _, query = self.path.partition("?")
        path = path.split("#", 1)[0]

        if path == "/api/index.json":
            self._handle_index(query)
            return
        if path == "/api/rescan":
            # 强制立即扫描一次(有变化才重建), 用于电视端「刷新相册」
            changed = refresh_index()
            items, folders, rev = index_snapshot()
            self._send_json(200, {"ok": True, "changed": changed, "total": len(items),
                                  "folders": len(folders), "rev": rev,
                                  "built_at": round(INDEX_BUILT_AT, 3)},
                            {"Cache-Control": "no-store"})
            return
        if path in ("/", "/index.html"):
            items, _, rev = index_snapshot()
            self._send_json(200, {"service": "photosrv", "index": "/api/index.json",
                                  "total": len(items), "base": BASE_URL, "rev": rev})
            return
        if path == "/api/health":
            items, _, rev = index_snapshot()
            self._send_json(200, {"ok": True, "total": len(items),
                                  "index_ready": INDEX_READY.is_set(),
                                  "rev": rev,
                                  "built_at": round(INDEX_BUILT_AT, 3),
                                  "scan_interval": SCAN_INTERVAL},
                            {"Cache-Control": "no-store"})
            return

        for prefix, kind in (("/t/", "t"), ("/p/", "p"), ("/z/", "z"), ("/f/", "f")):
            if path.startswith(prefix):
                raw = path[len(prefix):]
                try:
                    rel = safe_rel_path(raw)
                except BadPath as exc:
                    self._send_error_json(404, "invalid path: %s" % exc)
                    return
                if kind == "f":
                    src = PHOTO_ROOT / rel
                    ctype = {
                        ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".png": "image/png",
                        ".webp": "image/webp", ".bmp": "image/bmp", ".gif": "image/gif",
                        ".tif": "image/tiff", ".tiff": "image/tiff",
                    }.get(os.path.splitext(rel)[1].lower(), "application/octet-stream")
                    self._send_file(src, ctype)
                else:
                    data = get_derived(rel, kind)
                    if data is None:
                        self._send_error_json(404, "cannot render: %s" % rel)
                        return
                    try:
                        enqueue_warm(rel)   # 同时丢进后台预热线程
                    except Exception:
                        pass
                    self._send(200, data, "image/jpeg",
                               {"Cache-Control": "public, max-age=31536000, immutable"})
                return

        self._send_error_json(404, "not found: %s" % path)

    def _handle_index(self, query: str = "") -> None:
        if not INDEX_READY.is_set():
            INDEX_READY.wait(timeout=30)

        # ?rescan=1: 同步扫一次再返回(电视端「刷新相册」用), 一次请求就拿到最新列表
        rescan = "rescan=1" in query or "rescan=true" in query
        if rescan:
            refresh_index()
        else:
            kick_scan()   # 兜底: 后台线程没来得及跑时顺手补一次, 不阻塞本次响应

        items, folders, rev = index_snapshot()
        payload = {
            "base": BASE_URL,
            "total": len(items),
            "rev": rev,
            "built_at": round(INDEX_BUILT_AT, 3),
            "folders": folders,
            "items": [it.to_json() for it in items],
        }
        # 索引必须每次真实回源: 客户端(和 Android HTTP 缓存)一旦缓存它就再也看不到新照片
        self._send_json(200, payload, {"Cache-Control": "no-store, no-cache, must-revalidate",
                                       "Pragma": "no-cache"})

    def log_message(self, fmt, *args):  # 接管默认访问日志
        logger.info("%s %s", self.address_string(), fmt % args)


# --------------------------------------------------------------------------
# 启动
# --------------------------------------------------------------------------

FOLDERS: list[str] = []


class PhotoServer(ThreadingHTTPServer):
    """Windows 下默认的 SO_REUSEADDR 允许第二个实例抢绑同一端口,
    导致请求随机落到不同实例(缓存不一致)。这里改用 SO_EXCLUSIVEADDRUSE,
    既禁止重复绑定, 又不像关掉 REUSEADDR 那样受 TIME_WAIT 影响。"""

    daemon_threads = True
    allow_reuse_address = os.name != "nt"

    # socketserver 默认 backlog 只有 5。电视端相册 App 一次并发拉几十张缩略图,
    # 超出 backlog 的连接会被 Windows 直接 RST -> 客户端收到 "连接被拒绝"。
    # 调到 256, 与电视端并发规模匹配。
    request_queue_size = 256

    def server_bind(self) -> None:
        if os.name == "nt":
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        super().server_bind()


def write_pid() -> None:
    try:
        PID_FILE.write_text(str(os.getpid()), encoding="utf-8")
    except OSError as exc:
        logger.warning("写 PID 文件失败: %s", exc)


def existing_pid() -> int | None:
    """读取 PID 文件里的 PID, 若该进程仍存活则返回它。"""
    try:
        pid = int(PID_FILE.read_text(encoding="utf-8").strip())
    except (OSError, ValueError):
        return None
    if pid <= 0:
        return None
    if os.name == "nt":
        try:
            out = subprocess.run(["tasklist", "/FI", "PID eq %d" % pid, "/NH"],
                                 capture_output=True, text=True, timeout=15)
            return pid if str(pid) in out.stdout else None
        except Exception:
            return None
    try:
        os.kill(pid, 0)
        return pid
    except OSError:
        return None


def main() -> None:
    _setup_logging()
    logger.info("=" * 60)

    old = existing_pid()
    if old and old != os.getpid():
        logger.error("已有实例在运行 (PID=%d), 本次退出", old)
        return

    logger.info("photosrv 启动, 根目录=%s, 端口=%d", PHOTO_ROOT, PORT)
    logger.info("缓存目录=%s", CACHE_DIR)

    t0 = time.time()
    refresh_index(force=True)
    INDEX_READY.set()
    _, _, rev = index_snapshot()
    logger.info("索引就绪, rev=%s, 共 %d 张, 耗时 %.2fs", rev, len(INDEX), time.time() - t0)
    logger.info("目录自动刷新间隔 %.0fs", SCAN_INTERVAL)
    logger.info("base = %s", BASE_URL)

    write_pid()

    # 后台预热线程
    warm = threading.Thread(target=_warm_loop, name="warm", daemon=True)
    warm.start()
    logger.info("后台预热线程已启动")

    # 后台定时扫描: PC 上新加/替换的照片会自动进索引, 不需要重启服务
    scan = threading.Thread(target=_scan_loop, name="scan", daemon=True)
    scan.start()
    logger.info("索引自动刷新线程已启动")

    httpd = PhotoServer((BIND_HOST, PORT), PhotoHandler)
    httpd.daemon_threads = True
    logger.info("监听 http://%s:%d/  (本机 http://127.0.0.1:%d/)", BIND_HOST, PORT, PORT)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        logger.info("收到 Ctrl+C, 正在退出")
    finally:
        httpd.server_close()
        try:
            PID_FILE.unlink(missing_ok=True)
        except OSError:
            pass
        logger.info("已退出")


if __name__ == "__main__":
    main()
