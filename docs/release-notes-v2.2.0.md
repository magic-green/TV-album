# v2.2.0 — 首个开源版本

**在电视上看自己家的照片，不经过任何云。**

局域网 PC 跑一个零框架 Python 服务，电视端一个纯原生 App，遥控器五个键走完全部功能。

## 下载

`TV-album-v2.2.0.apk`（176 KB，Android TV / 最低 Android 5.0）

```bash
adb install TV-album-v2.2.0.apk
```

或用 U 盘拷到电视上安装。

## 这个版本有什么

**电视桌面大横幅**
加了 `android:banner`，在电视首页是和其他视频 App 一样的整块大卡片，不再是一个看不清的小方图标。

**手机相册式密排**
正方形图块居中裁切铺满，默认 8 列 × 4 行共 32 张/屏，一屏看个够。
密度可调：密（8 列）/ 中（7 列）/ 疏（5 列）。

**翻页按钮**
网格右侧「▲ 上页 / ▼ 下页」窄条按钮，一次翻一整屏，首页/末页自动变暗。

**100% 像素级放大**
全屏下按 OK，看 3200px 高清图的真实像素，方向键平移看局部——用来检查照片有没有拍糊。

**自动放映**
4 秒一张，支持顺序 / 随机两种模式，进入放大模式自动暂停。

**深色自绘 UI**
对话框全部手绘，深色面板 + 橙色焦点，遥控器焦点一眼可见，没有系统弹窗那种白底白字看不清的问题。

## 快速开始

```bash
# PC 端（需要 Python 3.9+ 和 Pillow）
pip install Pillow
PHOTO_ROOT=/path/to/your/photos python server/server.py
```

没照片也能先看效果，仓库自带示例照片：

```bash
PHOTO_ROOT="$PWD/examples/photos" python server/server.py
```

电视端打开 App → `MENU` → `服务器设置` → 填 `http://<PC 的 IP>:8898` → 保存。

## 已知限制

- 只支持 Android TV（Phone/Tablet 未适配）
- 照片按目录分组，目录名直接作为顶部标签，建议按年份建目录
- 不做照片上传、删除、编辑——它只是个看图工具

## 致谢

图标与横幅由 `tools/generate_icons.py`（Pillow）生成；
示例照片来自 [Lorem Picsum](https://picsum.photos)（Unsplash License）。
