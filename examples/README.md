# 示例照片

这里的照片**仅用于演示与文档截图**，不是任何人的真实相册。

- 来源：[Lorem Picsum](https://picsum.photos)，素材取自 [Unsplash](https://unsplash.com)
- 许可：[Unsplash License](https://unsplash.com/license) —— 可免费使用、可商用、无需署名
- 结构按年份分目录（`2024/` `2025/` `2026/`），正好对应该 App 顶部的年份标签

## 用这组照片试用

```bash
# Windows (PowerShell)
$env:PHOTO_ROOT="$PWD\examples\photos"
python server\server.py

# macOS / Linux
PHOTO_ROOT="$PWD/examples/photos" python server/server.py
```

电视端打开 App → `MENU` → `服务器设置` → 填 `http://<PC 的 IP>:8898` → 保存。

## 重新获取

```bash
pip install Pillow
python tools/fetch_examples.py
```

> 每次运行会重新随机取图，所以拿到的照片与仓库里提交的那组不完全一样 —— 这是正常的。
