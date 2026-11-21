# photosrv — 局域网照片共享服务

TV-album 的 PC 端组件。只读扫描照片目录，向电视端提供索引 JSON 与三级派生图。
纯标准库 HTTP 服务，只依赖 Pillow 处理图片。

## 依赖

```bash
pip install Pillow
```

Python 3.9+。

## 配置（环境变量）

| 变量 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `PHOTO_ROOT` | `~/Pictures` | 照片根目录，**只读**，服务从不写入 |
| `PHOTO_PORT` | `8898` | 监听端口 |
| `PHOTO_BASE` | 自动探测本机局域网 IP | 索引中 `base` 字段的值 |

## 启动

```bash
PHOTO_ROOT=/path/to/photos python server.py
```

Windows PowerShell：

```powershell
$env:PHOTO_ROOT="D:\Photos"
python server.py
```

启动后访问 `http://<PC 的 IP>:8898/api/health` 应返回 `ok`。
需在系统防火墙放行对应 TCP 端口。

## 注册为开机自启

Windows（NSSM）：

```powershell
nssm install TVAlbumPhotos "C:\Python312\python.exe" "C:\TV-album\server\server.py"
nssm set TVAlbumPhotos AppEnvironmentExtra PHOTO_ROOT=D:\Photos PHOTO_PORT=8898
nssm start TVAlbumPhotos
```

Linux（systemd，`/etc/systemd/system/tv-album-photos.service`）：

```ini
[Unit]
Description=TV-album photo server

[Service]
Environment=PHOTO_ROOT=/home/user/Photos PHOTO_PORT=8898
ExecStart=/usr/bin/python3 /opt/tv-album/server/server.py
Restart=always

[Install]
WantedBy=multi-user.target
```

## 接口

| 路径 | 说明 |
| :--- | :--- |
| `GET /api/index.json` | 照片索引：`folders` 目录列表 + `items` 每张图的路径、尺寸、派生图 URL |
| `GET /api/health` | 健康检查 |
| `GET /t/<相对路径>` | 缩略图，长边 400 / quality 72 |
| `GET /p/<相对路径>` | 预览图，长边 1600 / quality 85 |
| `GET /z/<相对路径>` | 高清图，长边 3200 / quality 88（供 100% 放大） |
| `GET /f/<相对路径>` | 原始文件 |

派生图在首次请求时生成，缓存在 `.cache/{t,p,z}/`，可随删随建。

## 说明

- 目录穿越已防护：请求路径解析后必须落在 `PHOTO_ROOT` 内，否则 404。
- 并发缓存的写入用「每 key 一把锁 + 线程唯一临时文件 + 原子替换」，多线程同时请求同一张图不会写坏文件。
- `request_queue_size` 调大到 256，避免电视端一屏几十张缩略图并发时连接被拒。
- **无认证**：仅用于可信局域网，不要把端口直接暴露到公网；如需外网访问请走 VPN 或带认证的反向代理。
