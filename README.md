# 大屏相册 TV Album — 局域网电视相册

> **LAN TV Photo Browser · 局域网相册浏览器 · 电脑文件夹映射成电视本地相册**
>
> 无云端、不上传、不同步：Windows 电脑上的照片文件夹，直接在 Android TV 上用遥控器翻阅。为零基础家人设计，五个方向键 + OK + 返回 + 菜单即可浏览全家相册。

<p align="center">
  <img src="docs/banner-640x360.png" width="420" alt="大屏相册 TV Album 横幅">
</p>

<p align="center">
  <img src="docs/screenshots/01-grid.jpg" width="640" alt="电视端局域网相册网格浏览实景">
</p>

*实景截图：电视上的局域网照片网格（密排 8 列）。*

## 快速开始：5 分钟跑通

### 1）在 Windows 电脑上启动照片服务

需要 Python 3.9+。把 `D:\Photos` 换成你自己的照片文件夹：

```powershell
pip install Pillow
$env:PHOTO_ROOT="D:\Photos"
python server\server.py
```

在电视同局域网的另一台设备上访问 `http://<电脑IP>:8898/api/health`，返回 `ok` 即成功；首次使用需在 Windows 防火墙放行 TCP 8898。

> **没有现成照片也能试**：仓库自带 `examples/photos/` 示例照片，执行
> `powershell $env:PHOTO_ROOT="$PWD\examples\photos"; python server\server.py` 即可看到完整效果。

### 2）在电视上安装客户端

从 [Releases](https://github.com/magic-green/TV-album/releases) 下载 `TV-album-v2.3.0.apk`，用 U 盘、电视文件管理器或 adb 安装。

### 3）在电视上填电脑地址

打开 **大屏相册** → `MENU` → **服务器设置** → 输入 `http://<电脑IP>:8898` → 保存。连接成功后顶部显示照片总数；失败时按 `OK` 重试。

默认地址是 `http://192.168.1.100:8898` 占位示例，必须改成你自己电脑的局域网 IP。详细服务端配置（NSSM 开机自启、Linux systemd）见 [server/README.md](server/README.md)。

## 为什么选择它

- **隐私优先**：纯局域网访问，照片不会上传第三方服务器；没有账号、云端、同步或遥测。
- **电脑文件夹直接映射**：服务端只读扫描本地照片目录，电视端直连电脑拉图；无需先把照片导入 App，也无需预先转码。
- **真正为电视遥控器设计**：目录（年份）切换 + 手机相册式密排网格，默认 8 列 × 4 行共 32 张/屏；上下左右 / OK / 返回 / 菜单五个键完成全部操作。
- **老人也能用**：大卡片、大字号、橙色选中描边；右侧「▲ 上页 / ▼ 下页」一按翻整屏，OK 打开的就是选中的那张。
- **看图体验完整**：全屏左右切图，OK 进入 100% 像素级放大并方向键平移；自动放映可开关，支持顺序 / 随机。
- **局域网即时响应**：内存缓存 + 相邻图预加载；服务端仅依赖 Pillow，缩略图 / 预览图 / 高清图三级按需生成，并发缓存安全。
- **电视桌面大横幅**：提供 `android:banner`，在电视首页以大卡片显示，不是普通手机小图标。

## 使用演示

| 网格（8 列密排） | 全屏看图 |
| :---: | :---: |
| ![grid](docs/screenshots/01-grid.jpg) | ![viewer](docs/screenshots/02-viewer.jpg) |

| 100% 放大 | 基本设置 |
| :---: | :---: |
| ![zoom](docs/screenshots/03-zoom.jpg) | ![settings](docs/screenshots/04-settings.jpg) |

电视桌面上的大横幅：

![launcher](docs/screenshots/05-launcher.jpg)

## 系统适配

- **服务端**：Windows（也支持 Linux / macOS 上的 Python 3.9+）
- **客户端**：Android TV / 安卓电视盒子，Android 8.0+（API 26）；仅用系统框架 API，无第三方依赖
- 照片格式取决于 Android 系统解码能力与浏览器示例素材；常见 JPG/PNG 可直接使用

## 遥控器操作

| 按键 | 网格 | 全屏看图 | 100% 放大 |
| :--- | :--- | :--- | :--- |
| ← → | 移动选中格 / 最右列再按 → 进入翻页按钮 | 上一张 / 下一张 | 左右平移 |
| ↑ ↓ | 移动 / 回目录 | 上一张 / 下一张 | 上下平移 |
| OK | 打开选中照片；焦点在翻页按钮时翻一整屏 | 进入 100% 放大 | 返回全屏 |
| 返回 | 回目录栏，再按退出 | 回网格 | 回全屏 |
| MENU | 主菜单（刷新相册 / 基本设置 / 服务器设置 / 关于） | — | — |

## 组成与接口

```
TV-album/
├── app/        Android TV 客户端（Java，仅系统 API，无第三方依赖）
└── server/     PC 照片服务（Python 标准库 + Pillow）
```

| 路径 | 说明 |
| :--- | :--- |
| `/api/index.json` | 照片索引（目录、文件名、尺寸、各派生图 URL、内容版本 `rev`）；带 `?rescan=1` 时先扫目录再返回 |
| `/api/rescan` | 立即扫描照片目录，返回是否有变化（电视端「刷新相册」用它） |
| `/t/<相对路径>` | 缩略图，长边 400 / q72 |
| `/p/<相对路径>` | 预览图，长边 1600 / q85 |
| `/z/<相对路径>` | 高清图，长边 3200 / q88，供 100% 放大 |
| `/f/<相对路径>` | 原始文件 |
| `/api/health` | 健康检查（含索引版本与上次构建时间） |

索引是热的：服务端每 30 秒做一次纯 `stat` 遍历（1589 张实测 0.39s，不打开图片），
文件增删改名或同名覆盖都会触发重建；重建只对变化的文件重新读尺寸，其余复用上一次结果。
想改间隔就设环境变量 `PHOTO_SCAN_INTERVAL`（秒，0 = 关闭自动刷新）。

## 从源码构建

JDK 17 + Android SDK 34：

```bash
./gradlew assembleDebug      # 调试包
./gradlew assembleRelease    # 发布包（使用 debug 签名，便于侧载）
```

图标由脚本生成，保留 SVG 源便于改版：

```bash
pip install Pillow
python tools/generate_icons.py
```

> 电视桌面那张大图标是 `android:banner`（320×180dp），不是 mipmap 图标；本工程不使用 adaptive-icon，避免部分 Sony 电视把它渲染成白色线条。

## 常见问题

- **电视搜不到 / 连不上**：确认两端在同一家庭局域网（非访客网络），Windows 防火墙放行 8898，浏览器先访问 health 接口。
- **新加的照片电视上看不到**：服务端最多 30 秒自动收录；电视端回到相册界面会自动同步，
  想立刻看到就按 `MENU` → **刷新相册**（会让服务端先扫一遍目录）。
  2.3.0 之前的老版本必须重启 App，「刷新相册」也不存在 —— 请升级。
- **默认是占位 IP**：`192.168.1.100` 只是示例，必须填电脑实际局域网 IP。
- **照片太多首次索引慢**：服务端按需生成派生图，首次浏览会稍慢，之后走缓存。
- **服务端权限**：服务对照片目录只读，从不写入；不要以管理员权限运行不必要的目录。

## 仓库配置与发版

维护者用的仓库名 / About / Topics / Release / 置顶 FAQ 文案见 [docs/GITHUB.md](docs/GITHUB.md)。

## 隐私与协议

照片**不出局域网**：PC 端只读扫描本地目录，电视端直连 PC 拉图，没有账号、没有云端、没有遥测。

[MIT](LICENSE) © 2026 jsaiworld

示例照片来自 [Lorem Picsum](https://picsum.photos)（素材源自 Unsplash），遵循 [Unsplash License](https://unsplash.com/license)。
