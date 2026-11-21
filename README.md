<p align="center">
  <img src="docs/banner-640x360.png" width="420" alt="大屏相册 TV Album">
</p>

# 大屏相册 · TV Album

在 Android TV 上翻阅局域网照片的小而全方案：PC 端一个零框架 Python 服务，电视端一个纯原生 App。
只为遥控器设计——**上下左右 / OK / 返回 / 菜单**五个键走完全部功能。

## 特性

- **电视桌面大横幅**：提供 `android:banner`，在电视首页与其他视频 App 一样是整块大卡片
- 目录（年份）切换 + **手机相册式密排网格**：正方形图块居中裁切铺满，默认 8 列 × 4 行共 32 张/屏
- 网格密度可调：密（8 列）/ 中（7 列）/ 疏（5 列）
- 右侧「▲ 上页 / ▼ 下页」窄按钮，一键翻一整屏
- 选中项橙色描边；OK 打开的就是选中那张，所见即所得
- 全屏看图：左右切图；OK 进入 **100% 像素级放大**，方向键平移看局部
- 自动放映（4 秒）可开关，支持顺序 / 随机两种播放顺序，放大模式自动暂停
- 内存缓存 + 相邻图预加载，局域网翻页即时响应
- 服务端仅依赖 Pillow，缩略图 / 预览图 / 高清图三级派生，并发缓存安全

## 截图

| 网格（8 列密排） | 全屏看图 |
| :---: | :---: |
| ![grid](docs/screenshots/01-grid.jpg) | ![viewer](docs/screenshots/02-viewer.jpg) |

| 100% 放大 | 基本设置 |
| :---: | :---: |
| ![zoom](docs/screenshots/03-zoom.jpg) | ![settings](docs/screenshots/04-settings.jpg) |

电视桌面上的大横幅：

![launcher](docs/screenshots/05-launcher.jpg)

## 组成

```
TV-album/
├── app/        Android TV 客户端（Java，仅用系统框架 API，无第三方依赖）
└── server/     PC 照片服务（Python 标准库 + Pillow）
```

服务端接口：

| 路径 | 说明 |
| :--- | :--- |
| `/api/index.json` | 照片索引（目录、文件名、尺寸、各派生图 URL） |
| `/t/<相对路径>` | 缩略图，长边 400 / q72 |
| `/p/<相对路径>` | 预览图，长边 1600 / q85 |
| `/z/<相对路径>` | 高清图，长边 3200 / q88，供 100% 放大 |
| `/f/<相对路径>` | 原始文件 |
| `/api/health` | 健康检查 |

## 快速开始

### 1. 启动照片服务

需要 Python 3.9+：

```bash
pip install Pillow
PHOTO_ROOT=/path/to/your/photos python server/server.py
```

Windows：

```powershell
pip install Pillow
$env:PHOTO_ROOT="D:\Photos"
python server\server.py
```

默认监听 `0.0.0.0:8898`，需在防火墙放行 8898。验证：

```bash
curl http://<PC 的 IP>:8898/api/health
```

生产环境建议用 NSSM / systemd 注册为开机自启服务，详见 [server/README.md](server/README.md)。

> **手上还没有照片？** 仓库自带一组示例照片（`examples/photos/`，来自 Lorem Picsum / Unsplash，
> 可自由使用），直接把 `PHOTO_ROOT` 指向它就能看到完整效果：
>
> ```bash
> PHOTO_ROOT="$PWD/examples/photos" python server/server.py
> ```
>
> 详见 [examples/README.md](examples/README.md)。

### 2. 安装电视端

从 Releases 下载 APK，用 `adb install TV-album.apk` 或 U 盘安装到电视。

### 3. 设置服务器地址

在电视上打开 App → `MENU` → `服务器设置` → 输入 `http://<PC 的 IP>:8898` → 保存。

> 首次启动的默认地址是 `http://192.168.1.100:8898` 这个占位示例，请改成你自己的服务器地址。

连接成功后顶部会显示照片总数，失败时按 `OK` 可重试。

## 遥控器操作

| 按键 | 网格 | 全屏看图 | 100% 放大 |
| :--- | :--- | :--- | :--- |
| ← → | 移动选中格 / 最右列再按 → 进入翻页按钮 | 上一张 / 下一张 | 左右平移 |
| ↑ ↓ | 移动 / 回目录 | 上一张 / 下一张 | 上下平移 |
| OK | 打开选中照片；焦点在翻页按钮时翻一整屏 | 进入 100% 放大 | 返回全屏 |
| 返回 | 回目录栏，再按退出 | 回网格 | 回全屏 |
| MENU | 主菜单（基本设置 / 服务器设置 / 关于） | — | — |

网格右侧另有「▲ 上页 / ▼ 下页」两个窄高的翻页按钮（46dp 宽，尽量不占网格空间），
一次翻一整屏（按可见行数对齐），首页 / 末页时对应按钮变暗；
焦点移入按钮列后按 OK 可连续翻页，按左键回网格。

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

> 脚本同时生成 `drawable-{xhdpi,xxhdpi}/banner.png`（Android TV 桌面大卡片，
> 由 manifest 的 `android:banner` 引用）。**电视上那张大图标是 banner，不是 mipmap 图标**——
> 只把 mipmap 画大没用，电视桌面按的是 320×180dp 的横幅。

> 注意：本工程**不使用 adaptive-icon**（没有 `mipmap-anydpi-v26`），直接用各密度 PNG。
> 部分电视 launcher（如 Sony BRAVIA）会把 adaptive 前景当单色遮罩渲染，导致图标褪成白色线条。
> 脚本仍会生成 `ic_launcher_foreground.png` 备用。

## 目录结构

```
TV-album/
├── app/                  Android TV 客户端
├── server/               PC 照片服务
├── examples/photos/      示例照片（演示用，非真实相册）
├── docs/                 图标源、横幅、截图
└── tools/                图标生成、示例照片下载
```

```
app/src/main/java/com/jsaiworld/tvalbum/
├── MainActivity.java    网格主页、遥控器导航、翻页按钮、设置菜单
├── ViewerActivity.java  全屏看图、100% 放大平移、自动放映
├── Photos.java          索引解析、图片下载解码、内存缓存与预加载
├── Settings.java        设置持久化
├── TvDialog.java        电视端自绘对话框（深色 + 橙色焦点，不用系统 AlertDialog）
└── UI.java              品牌色与圆角/描边绘制工具
```

## 隐私

照片**不出局域网**：PC 端只读扫描本地目录，电视端直连 PC 拉图，
没有账号、没有云端、没有遥测。服务进程对照片目录只读，从不写入。

## 协议

[MIT](LICENSE) © 2026 jsaiworld

示例照片来自 [Lorem Picsum](https://picsum.photos)（素材源自 Unsplash），
遵循 [Unsplash License](https://unsplash.com/license)。
