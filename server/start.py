#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""后台启动 photosrv。

Windows 下用 subprocess + DETACHED_PROCESS 拉起, 进程脱离当前终端;
PID 写入 photosrv/server.pid。

用法:
    python photosrv/start.py            # 启动(已在运行则跳过)
    python photosrv/start.py --stop     # 停止
    python photosrv/start.py --status   # 查看状态
"""

from __future__ import annotations

import os
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
PID_FILE = HERE / "server.pid"
LOG_FILE = HERE / "server.log"
PY = Path(sys.executable)


def read_pid() -> int | None:
    try:
        pid = int(PID_FILE.read_text(encoding="utf-8").strip())
    except (OSError, ValueError):
        return None
    return pid


def alive(pid: int) -> bool:
    if os.name == "nt":
        try:
            out = subprocess.run(
                ["tasklist", "/FI", "PID eq %d" % pid, "/NH"],
                capture_output=True, text=True, timeout=15,
            )
            return str(pid) in out.stdout
        except Exception:
            return False
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def start() -> int:
    pid = read_pid()
    if pid and alive(pid):
        print("服务已在运行, PID=%d" % pid)
        return 0

    env = dict(os.environ)
    env.setdefault("PHOTO_ROOT", str(Path.home() / "Pictures"))
    env.setdefault("PHOTO_PORT", "8898")
    # pythonw.exe 没有控制台, 日志仍写 server.log
    pythonw = PY.with_name("pythonw.exe")
    exe = str(pythonw if pythonw.exists() else PY)
    script = str(HERE / "server.py")

    if os.name == "nt":
        # 用 `cmd /c start` 让新进程脱离当前终端会话。
        # 注意: 不能加 /B, 否则子进程会继承 stdout 管道, 导致调用方看起来"挂住"。
        cmdline = 'start "" "%s" "%s"' % (exe, script)
        res = subprocess.run(["cmd", "/c", cmdline], cwd=str(HERE), env=env,
                             capture_output=True, text=True)
        if res.returncode != 0:
            print("启动失败: %s" % (res.stderr or res.stdout))
            return 1
    else:
        subprocess.Popen([exe, script], cwd=str(HERE), env=env,
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                         stdin=subprocess.DEVNULL, start_new_session=True)

    # 服务自己会在启动时写 server.pid(权威来源), 这里等它写完再读回
    for _ in range(60):
        time.sleep(0.25)
        pid = read_pid()
        if pid and alive(pid):
            print("已后台启动, PID=%d, 日志=%s" % (pid, LOG_FILE))
            return 0
    print("未在 15s 内确认服务就绪, 请查看 %s" % LOG_FILE)
    return 1


def stop() -> int:
    pid = read_pid()
    if not pid:
        print("没有 PID 文件, 服务可能未运行")
        return 0
    if not alive(pid):
        print("进程 %d 不存在, 清理 PID 文件" % pid)
        PID_FILE.unlink(missing_ok=True)
        return 0
    if os.name == "nt":
        subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"],
                       capture_output=True, text=True)
    else:
        os.kill(pid, 15)
    time.sleep(0.8)
    PID_FILE.unlink(missing_ok=True)
    print("已停止 PID=%d" % pid)
    return 0


def status() -> int:
    pid = read_pid()
    if pid and alive(pid):
        print("运行中, PID=%d" % pid)
    else:
        print("未运行")
    return 0


if __name__ == "__main__":
    arg = sys.argv[1] if len(sys.argv) > 1 else ""
    if arg == "--stop":
        sys.exit(stop())
    if arg == "--status":
        sys.exit(status())
    sys.exit(start())
