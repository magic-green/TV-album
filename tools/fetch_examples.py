#!/usr/bin/env python3
"""下载一组示例照片，供开源 demo 与截图使用。

图片来自 Lorem Picsum（https://picsum.photos），素材源自 Unsplash，
遵循 Unsplash License：可免费使用、可商用、无需署名。
不使用任何真实家庭照片。

用法：python tools/fetch_examples.py
"""
import io
import os
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "examples" / "photos"

# 每年 (横张数, 竖张数)
PLAN = {
    "2024": (6, 4),
    "2025": (8, 6),
    "2026": (8, 4),
}

LAND = (1200, 800)
PORT = (800, 1200)
MAX_SIDE = 1600
QUALITY = 82

opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def fetch(url, tries=3):
    last = None
    for i in range(tries):
        try:
            with opener.open(url, timeout=25) as r:
                return r.read()
        except Exception as e:            # noqa: BLE001
            last = e
            print("    retry %d: %s" % (i + 1, e))
    raise last


def save(raw, dest, w, h):
    im = Image.open(io.BytesIO(raw)).convert("RGB")
    im.thumbnail((MAX_SIDE, MAX_SIDE), Image.LANCZOS)
    im.save(dest, "JPEG", quality=QUALITY, optimize=True)
    return im.size


def main():
    total = 0
    for year, (n_land, n_port) in PLAN.items():
        d = OUT / year
        d.mkdir(parents=True, exist_ok=True)
        n = 0
        jobs = ([LAND] * n_land) + ([PORT] * n_port)
        with ThreadPoolExecutor(max_workers=5) as ex:
            futs = [
                ex.submit(fetch, "https://picsum.photos/%d/%d" % (sz[0], sz[1]))
                for sz in jobs
            ]
            for f in futs:
                name = "%s-%02d.jpg" % (year, n + 1)
                try:
                    size = save(f.result(), d / name, *jobs[n])
                except Exception as e:      # noqa: BLE001
                    print("  %s/%s  FAILED: %s" % (year, name, e))
                    continue
                print("  %s/%s  %dx%d" % (year, name, size[0], size[1]))
                n += 1
                total += 1
    print("共 %d 张 -> %s" % (total, OUT))


if __name__ == "__main__":
    main()
