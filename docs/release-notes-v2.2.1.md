# TV Album v2.2.1 — 局域网电视相册

在 Android TV 上翻阅电脑照片文件夹：无云端、不上传、不同步，照片只走家庭局域网。

## 本版本内容

- 修复光标一跳出屏幕就乱跳：高亮只改可见子 View 描边，不触发数据重排；滚动改为按行号绝对定位。
- 网格默认 8 列密排，正方形图块居中裁切；密度可调（密 8 / 中 7 / 疏 5）。
- 右侧上页 / 下页按钮一次翻一整屏。
- 全屏看图支持 100% 像素级放大与方向键平移；自动放映可开关，支持顺序 / 随机。
- 电视桌面大 Banner（`android:banner`，320×180dp），不使用 adaptive-icon，避免 Sony 电视白线图标。

## 安装

1. Windows 电脑安装 Python 3.9+ 与 Pillow：`pip install Pillow`
2. 启动服务：`$env:PHOTO_ROOT="D:\Photos"; python server\server.py`
3. Windows 防火墙放行 TCP 8898。
4. 电视安装本 Release 的 `TV-album-v2.2.1.apk`。
5. 电视 App → MENU → 服务器设置 → 输入 `http://<电脑IP>:8898` → 保存。

详细步骤见仓库 README 的「快速开始」。

## 文件

- `TV-album-v2.2.1.apk`
- SHA256：`71ac39c3323183b3593be4253ab4763edabe01a4f6feb2287a633be4140bbddd`

## 边界

照片**只在局域网内**：服务端不写入照片目录，客户端直连电脑拉图。没有账号、云端、遥测。首次生成缩略图可能较慢，后续走缓存。
