#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生成小红书推广组图（3:4，1242x1660，共 4 张）。

用的是仓库里 docs/screenshots 的示例照片截图（示例照片来自
Lorem Picsum / Unsplash License，桌面截图已打码），不含任何私人信息。

用法：python tools/make_xhs.py
输出：docs/xhs/01-cover.jpg ... 04-end.jpg
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SHOT = ROOT / "docs" / "screenshots"
OUT = ROOT / "docs" / "xhs"

W, H = 1242, 1660
M = 96                      # 左右页边距

BG_TOP = (12, 18, 26)
BG_BOT = (4, 6, 10)
PANEL = (16, 22, 31)
CARD_BG = (15, 21, 30)
STROKE = (38, 52, 68)
ACCENT = (255, 138, 61)
TEXT = (230, 237, 246)
DIM = (147, 160, 178)
FAINT = (110, 122, 138)
CYAN = (90, 200, 232)

FONT_BOLD = ["C:/Windows/Fonts/msyhbd.ttc", "C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simhei.ttf"]
FONT_REG = ["C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simhei.ttf"]
FONT_NUM = ["C:/Windows/Fonts/bahnschrift.ttf", "C:/Windows/Fonts/arialbd.ttf",
            "C:/Windows/Fonts/msyhbd.ttc"]
FONT_MONO = ["C:/Windows/Fonts/consolab.ttf", "C:/Windows/Fonts/consola.ttf",
             "C:/Windows/Fonts/lucon.ttf"]


def _font(cands, size):
    for c in cands:
        if Path(c).exists():
            try:
                return ImageFont.truetype(c, size)
            except Exception:
                pass
    return ImageFont.load_default()


def bold(sz):
    return _font(FONT_BOLD, sz)


def reg(sz):
    return _font(FONT_REG, sz)


def num(sz):
    return _font(FONT_NUM, sz)


def mono(sz):
    return _font(FONT_MONO, sz)


# ----------------------------------------------------------------- 背景
def background():
    """深色渐变 + 右上橙色光晕 + 细网格，给画面一点质感。"""
    img = Image.new("RGB", (W, H), BG_BOT)
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / H
        c = tuple(int(BG_TOP[i] + (BG_BOT[i] - BG_TOP[i]) * (t ** 0.8)) for i in range(3))
        d.line([(0, y), (W, y)], fill=c)

    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([W - 520, -460, W + 360, 420], fill=(255, 138, 61, 62))
    glow = glow.filter(ImageFilter.GaussianBlur(150))
    img = Image.alpha_composite(img.convert("RGBA"), glow).convert("RGB")

    grid = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gg = ImageDraw.Draw(grid)
    for x in range(0, W, 48):
        gg.line([(x, 0), (x, H)], fill=(255, 255, 255, 6))
    for y in range(0, H, 48):
        gg.line([(0, y), (W, y)], fill=(255, 255, 255, 6))
    return Image.alpha_composite(img.convert("RGBA"), grid)


def round_rect(img, box, radius, fill=None, outline=None, width=0):
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=radius, fill=fill,
                                            outline=outline, width=width)
    return Image.alpha_composite(img, layer)


def shadow(img, box, radius, blur=26, alpha=150, dy=14):
    sh = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle(
        [box[0], box[1] + dy, box[2], box[3] + dy], radius=radius, fill=(0, 0, 0, alpha))
    sh = sh.filter(ImageFilter.GaussianBlur(blur))
    return Image.alpha_composite(img, sh)


# ----------------------------------------------------------------- 组件
def eyebrow(img, text, y=120, color=ACCENT):
    d = ImageDraw.Draw(img)
    f = bold(30)
    x = M
    for ch in text:
        d.text((x, y), ch, font=f, fill=color)
        x += d.textlength(ch, font=f) + 8
    return img


def headline(img, lines, y, size=112, color=TEXT, gap=10):
    d = ImageDraw.Draw(img)
    f = bold(size)
    for i, line in enumerate(lines):
        d.text((M, y + i * (size + gap)), line, font=f, fill=color)
    return img


def subline(img, text, y, size=38, color=DIM):
    d = ImageDraw.Draw(img)
    d.text((M, y), text, font=reg(size), fill=color)
    return img


def accent_bar(img, y, w=112, h=8):
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([M, y, M + w, y + h], radius=h // 2, fill=ACCENT)
    return img


def chips(img, items, y, size=32):
    d = ImageDraw.Draw(img)
    f = reg(size)
    x = M
    for it in items:
        tw = d.textlength(it, font=f)
        pad = 26
        h = size + 30
        img = round_rect(img, [x, y, x + tw + pad * 2, y + h], h // 2,
                         fill=(255, 138, 61, 28), outline=(255, 138, 61, 120), width=2)
        d = ImageDraw.Draw(img)
        d.text((x + pad, y + 13), it, font=f, fill=(255, 190, 150))
        x += tw + pad * 2 + 16
    return img


def shot_card(img, path, y, radius=22, border=STROKE, scale=1.0):
    """把 16:9 截图装进圆角卡片，带投影。返回 (img, 卡片底边 y)。"""
    w = int((W - M * 2) * scale)
    src = Image.open(path).convert("RGB")
    h = int(w * src.height / src.width)
    pic = src.resize((w, h), Image.LANCZOS)

    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=radius, fill=255)
    pic = pic.convert("RGBA")
    pic.putalpha(mask)

    x = (W - pic.width) // 2
    box = [x, y, x + pic.width, y + pic.height]

    img = shadow(img, box, radius)
    img = round_rect(img, box, radius, fill=PANEL)
    img.paste(pic, (x, y), pic)

    img = round_rect(img, box, radius, outline=border, width=2)
    return img, y + pic.height


def bullets(img, items, y, size=40, gap=26, color=TEXT, mark=ACCENT):
    d = ImageDraw.Draw(img)
    f = reg(size)
    fb = bold(size)
    for it in items:
        d.rounded_rectangle([M, y + size // 2 - 7, M + 14, y + size // 2 + 7], radius=7, fill=mark)
        if "｜" in it:
            head, tail = it.split("｜", 1)
            d.text((M + 40, y), head, font=fb, fill=color)
            off = d.textlength(head, font=fb)
            d.text((M + 40 + off + 16, y + 6), tail, font=f, fill=DIM)
        else:
            d.text((M + 40, y), it, font=f, fill=color)
        y += size + gap
    return img


def step_card(img, n, title, lines, y):
    """操作步骤卡：橙色序号徽章 + 标题 + 若干行说明（code 行用等宽字体）。"""
    x0, x1 = M, W - M
    lh = 44
    h = 96 + len(lines) * lh + 30
    img = round_rect(img, [x0, y, x1, y + h], 22, fill=CARD_BG, outline=STROKE, width=2)
    d = ImageDraw.Draw(img)

    bx = x0 + 40
    d.rounded_rectangle([bx, y + 32, bx + 56, y + 88], radius=16, fill=ACCENT)
    bw = d.textlength(str(n), font=num(34))
    d.text((bx + 28 - bw / 2, y + 42), str(n), font=num(34), fill=(20, 10, 2))

    d.text((bx + 80, y + 42), title, font=bold(34), fill=TEXT)

    ly = y + 100
    for kind, text in lines:
        if kind == "code":
            f, color = mono(26), CYAN
        else:
            f, color = reg(28), DIM
        d.text((x0 + 44, ly), text, font=f, fill=color)
        ly += lh
    return img, y + h + 26


def footer(img, page, total, mark="大屏相册 · TV Album"):
    d = ImageDraw.Draw(img)
    y = H - 104
    d.line([(M, y - 34), (W - M, y - 34)], fill=STROKE, width=2)
    f = reg(28)
    d.text((M, y), mark, font=f, fill=FAINT)
    fn = num(30)
    d.text((W - M - d.textlength("%02d/%02d" % (page, total), font=fn), y - 2),
           "%02d/%02d" % (page, total), font=fn, fill=ACCENT)
    return img


def brand_mark(img, x, y, size=96):
    icon = Image.open(ROOT / "docs" / "ic_launcher-512.png").convert("RGBA")
    icon = icon.resize((size, size), Image.LANCZOS)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1], radius=size // 5, fill=255)
    icon.putalpha(mask)
    img.paste(icon, (x, y), icon)
    return img


def save(img, name):
    OUT.mkdir(parents=True, exist_ok=True)
    p = OUT / name
    img.convert("RGB").save(p, quality=92, optimize=True, progressive=True)
    print("  ->", p.relative_to(ROOT), img.size)


TOTAL = 4


# ----------------------------------------------------------------- 各页
def page_cover():
    img = background()
    img = eyebrow(img, "ANDROID TV  ·  开源  ·  局域网", 120)
    img = accent_bar(img, 190)
    img = headline(img, ["把电脑里的照片", "全搬到电视上"], 250, size=128)
    img = subline(img, "大屏相册 — 客厅大屏就是相册墙，遥控器翻完 3000 张", 578, size=40)

    img, y = shot_card(img, SHOT / "01-grid.jpg", 690)
    img = chips(img, ["无需注册", "不走云端", "免费开源"], y + 62, size=32)
    return footer(img, 1, TOTAL)


def page_setup():
    img = background()
    img = eyebrow(img, "操作说明  ·  三步装好")
    img = accent_bar(img, 190)
    img = headline(img, ["电脑跑个小服务", "电视装一个 APK"], 250, size=96)
    img = subline(img, "Android TV 8.0+ · 全程约 10 分钟", 480, size=36)

    y = 556
    img, y = step_card(img, 1, "电脑端 · 跑照片服务（Python 3.9+）", [
        ("code", "pip install Pillow"),
        ("code", "PHOTO_ROOT=D:\\Photos python server/server.py"),
        ("text", "监听 8898 端口，第一次运行允许防火墙通过"),
    ], y)

    img, y = step_card(img, 2, "电视端 · 安装 APK（不用开发者模式）", [
        ("text", "Release 下载 APK → U 盘拷贝 → 电视上用文件管理器安装"),
        ("text", "安装时允许「未知来源应用」即可，不用开开发者选项"),
        ("text", "（只有用 adb 命令安装才需要打开开发者模式）"),
    ], y)

    img, y = step_card(img, 3, "连起来 · 填一次电脑的 IP", [
        ("text", "打开 App → 遥控器 MENU → 服务器设置"),
        ("code", "http://192.168.x.x:8898"),
        ("text", "电脑和电视连同一个路由器 / WiFi 就行"),
    ], y)

    img = subline(img, "服务开机自启的方法见仓库 server/README（NSSM / systemd）",
                  min(y + 16, H - 220), size=28, color=FAINT)
    return footer(img, 2, TOTAL)


def page_privacy():
    img = background()
    img = eyebrow(img, "照片不出家门")
    img = accent_bar(img, 190)
    img = headline(img, ["不上传，也不靠云盘", "只在你家局域网里跑"], 250, size=108)
    img = subline(img, "电脑跑一个小服务，电视只连它的 IP", 528, size=38)

    y = 640
    box_h = 300
    img = round_rect(img, [M, y, W - M, y + box_h], 24, fill=CARD_BG,
                     outline=STROKE, width=2)
    d = ImageDraw.Draw(img)
    nodes = [("电脑", "照片仓库"), ("路由器", "局域网"), ("电视", "大屏相册")]
    cw = (W - M * 2) // 3
    for i, (t1, t2) in enumerate(nodes):
        cx = M + cw * i + cw // 2
        d.rounded_rectangle([cx - 62, y + 74, cx + 62, y + 198], radius=18,
                            fill=(30, 42, 56, 255), outline=(255, 138, 61, 90), width=2)
        d.text((cx - d.textlength(t1, font=bold(34)) / 2, y + 108), t1, font=bold(34), fill=TEXT)
        d.text((cx - d.textlength(t2, font=reg(24)) / 2, y + 158), t2, font=reg(24), fill=DIM)
        if i < 2:
            ax = cx + 74
            d.line([(ax, y + 136), (ax + 40, y + 136)], fill=ACCENT, width=4)
            d.polygon([(ax + 40, y + 128), (ax + 56, y + 136), (ax + 40, y + 144)],
                      fill=ACCENT)

    img = bullets(img, [
        "服务只监听本机端口｜不开公网，没有账号体系",
        "原图留在硬盘｜电视只取缩略图 / 预览图",
        "换台电视只改一个地址｜IP 填一次就好",
    ], y + box_h + 60, size=36, gap=26)
    return footer(img, 3, TOTAL)


def page_end():
    img = background()
    img = brand_mark(img, M, 150, 108)
    d = ImageDraw.Draw(img)
    d.text((M + 130, 160), "大屏相册", font=bold(58), fill=TEXT)
    d.text((M + 132, 228), "TV Album", font=num(30), fill=ACCENT)

    img = accent_bar(img, 330)
    img = headline(img, ["一个人写的小工具", "代码全开源"], 390, size=104)
    img = subline(img, "Android TV 客户端 + 电脑端照片服务，MIT 协议", 664, size=36)

    y = 756
    items = [("Gitee", "gitee.com/jasonchenauto/tv-album"),
             ("GitHub", "github.com/magic-green/TV-album")]
    for i, (k, v) in enumerate(items):
        ty = y + i * 168
        img = round_rect(img, [M, ty, W - M, ty + 138], 22, fill=CARD_BG,
                         outline=STROKE, width=2)
        d = ImageDraw.Draw(img)
        d.text((M + 40, ty + 26), k, font=bold(32), fill=ACCENT)
        d.text((M + 40, ty + 76), v, font=num(32), fill=TEXT)

    img = subline(img, "APK 在 Release 里，装上就能用", 1116, size=34, color=DIM)
    img = chips(img, ["v2.2.1", "Android TV 8.0+", "MIT"], 1196, size=30)
    return footer(img, 4, TOTAL)


def main():
    print("生成小红书组图（1242x1660）")
    save(page_cover(), "01-cover.jpg")
    save(page_setup(), "02-setup.jpg")
    save(page_privacy(), "03-privacy.jpg")
    save(page_end(), "04-end.jpg")
    print("完成")


if __name__ == "__main__":
    main()
