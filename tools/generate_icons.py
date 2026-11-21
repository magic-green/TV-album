#!/usr/bin/env python3
"""TV-album 品牌图标生成器（零第三方依赖，仅 Pillow）。

设计：深蓝渐变底 + 电视外框 + 框内山景照片 + 橙色太阳。
  橙色太阳与 UI 的焦点强调色 #FF8A3D 呼应。

产物：
  app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png
  app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png   (自适应图标前景 108dp)
  app/src/main/res/drawable-{xhdpi,xxhdpi}/banner.png          (Android TV 桌面大横幅)
  docs/banner-640x360.png                                     (README 展示用)
  docs/ic_launcher-512.png                                    (Play 商店 / README 展示用)
  docs/ic_launcher.svg                                        (矢量源文件)

说明：电视桌面（Leanback launcher）用 application 的 android:banner 画那张
320x180dp 的大卡片，没有 banner 就退化成一个小方图标 —— 这是"电视 App 图标要很大"
的正解，不是把 mipmap 图标画大。

用法：python tools/generate_icons.py
"""
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app" / "src" / "main" / "res"
DOCS = ROOT / "docs"

TOP = (10, 28, 46)       # #0A1C2E
BOTTOM = (30, 76, 116)   # #1E4C74
FRAME = (247, 250, 253)
SCREEN = (16, 58, 92)
FAR = (63, 127, 184)
NEAR = (102, 184, 238)
SUN = (255, 138, 61)     # #FF8A3D

SS = 4  # 超采样倍数，抗锯齿


def _mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def _rr(cx, cy, r, color):
    return (cx - r, cy - r, cx + r, cy + r, color)


def draw_art(img, size, k=1.0, cx=0.5, cy=0.5):
    """在画布上绘制电视 + 照片（归一化坐标，k 为缩放，cx/cy 为中心）。"""
    d = ImageDraw.Draw(img)

    def P(x, y):
        return ((cx + (x - 0.5) * k) * size, (cy + (y - 0.5) * k) * size)

    def box(x0, y0, x1, y1, r, color):
        x0, y0 = P(x0, y0)
        x1, y1 = P(x1, y1)
        d.rounded_rectangle((x0, y0, x1, y1), radius=r * k * size, fill=color)

    sx0, sy0 = P(0.203, 0.359)
    sx1, sy1 = P(0.797, 0.641)
    sw, sh = max(1, int(round(sx1 - sx0))), max(1, int(round(sy1 - sy0)))
    radius = 0.032 * k * size

    # 电视外框 + 屏幕底色（先垫底，避免裁剪边缘露白）
    box(0.172, 0.328, 0.828, 0.688, 0.055, FRAME)
    box(0.203, 0.359, 0.797, 0.641, 0.032, SCREEN)

    # 屏幕内容画在独立图层上，再按屏幕圆角裁剪 —— 太阳/山溢出也不会压到外框
    layer = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)

    def L(x, y):
        px, py = P(x, y)
        return (px - sx0, py - sy0)

    def ellipse(cxN, cyN, rN, color):
        x, y = L(cxN, cyN)
        r = rN * k * size
        ld.ellipse((x - r, y - r, x + r, y + r), fill=color)

    ellipse(0.332, 0.452, 0.060, SUN + (46,))    # 光晕（留在画面内，不贴边）
    ellipse(0.332, 0.452, 0.040, SUN + (255,))   # 太阳

    ld.polygon([L(0.203, 0.600), L(0.380, 0.440), L(0.560, 0.600)], fill=FAR + (255,))
    ld.polygon([L(0.203, 0.620), L(0.430, 0.470), L(0.640, 0.641),
                L(0.797, 0.545), L(0.797, 0.641), L(0.203, 0.641)], fill=NEAR + (255,))

    mask = Image.new("L", (sw, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, sw - 1, sh - 1), radius=radius, fill=255)
    layer.putalpha(ImageChops.multiply(layer.getchannel("A"), mask))
    img.paste(layer, (int(round(sx0)), int(round(sy0))), layer)

    # 底座
    box(0.461, 0.688, 0.539, 0.734, 0.008, FRAME)
    box(0.383, 0.730, 0.617, 0.758, 0.010, FRAME)


def make_legacy(px):
    """带渐变圆角背景的完整 launcher 图标。"""
    s = px * SS
    grad = Image.new("RGB", (1, s))
    gp = grad.load()
    for y in range(s):
        gp[0, y] = _mix(TOP, BOTTOM, y / max(1, s - 1))
    grad = grad.resize((s, s))

    mask = Image.new("L", (s, s), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, s - 1, s - 1),
                                           radius=int(0.22 * s), fill=255)
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    img.paste(grad, (0, 0), mask)

    # 电视主体放大到画布的 77%，在电视桌面上更醒目
    draw_art(img, s, k=1.18, cx=0.5, cy=0.52)
    return img.resize((px, px), Image.LANCZOS)


def make_foreground(px):
    """自适应图标前景：透明底，内容缩到中心安全区内（电视图形本身约占 0.66 宽）。"""
    s = px * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    draw_art(img, s, k=0.92, cx=0.5, cy=0.5)
    return img.resize((px, px), Image.LANCZOS)


DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
# 自适应图标前景 108dp × 密度倍数
FOREGROUND = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
# Android TV banner 320x180dp × 密度倍数（用不着 mdpi/xxxhdpi，电视至少 hdpi）
BANNERS = {"xhdpi": (640, 360), "xxhdpi": (960, 540)}

FONT_CANDIDATES = [
    "C:/Windows/Fonts/msyhbd.ttc",   # 微软雅黑 Bold
    "C:/Windows/Fonts/msyh.ttc",
    "C:/Windows/Fonts/simhei.ttf",
]


def _font(px):
    for p in FONT_CANDIDATES:
        try:
            return ImageFont.truetype(p, px)
        except Exception:
            continue
    return ImageFont.load_default()


def make_banner(w, h):
    """电视桌面大横幅：深蓝渐变 + 电视图形 + 中文名。"""
    s = SS
    W, H = w * s, h * s
    img = Image.new("RGB", (W, H), TOP)

    # 左深右稍亮的横向渐变，比纯色更有质感
    grad = Image.new("RGB", (1, H))
    gp = grad.load()
    for y in range(H):
        gp[0, y] = _mix(TOP, BOTTOM, y / max(1, H - 1))
    grad = grad.resize((W, H))
    img.paste(grad)

    # 右侧加一点暖色光晕，呼应橙色强调色
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gr = int(H * 0.95)
    gd.ellipse((W - gr * 0.75, H // 2 - gr // 2, W + gr * 0.65, H // 2 + gr // 2),
               fill=(255, 138, 61, 26))
    img = Image.alpha_composite(img.convert("RGBA"), glow).convert("RGB")

    # 左侧电视图形（画在正方形上再贴，避免非等比画布把电视拉变形）
    icon = int(H * 0.74)
    tv = Image.new("RGBA", (icon, icon), (0, 0, 0, 0))
    draw_art(tv, icon, k=1.12, cx=0.5, cy=0.5)
    img.paste(tv, (int(W * 0.028), (H - icon) // 2), tv)

    d = ImageDraw.Draw(img)
    tx = int(W * 0.028) + icon + int(W * 0.022)

    # 中文名（大）+ 英文名（小）；字号按剩余宽度收敛，避免"大屏相册"被裁
    room = W - tx - int(W * 0.04)
    f_cn = _font(min(int(H * 0.29), int(room / 4.25)))
    f_en = _font(int(H * 0.125))
    d.text((tx, int(H * 0.395)), "大屏相册", font=f_cn, fill=(240, 246, 252),
           anchor="lm")
    d.text((tx + int(H * 0.012), int(H * 0.715)), "TV Album", font=f_en,
           fill=(255, 138, 61), anchor="lm")
    return img.resize((w, h), Image.LANCZOS)


def main():
    for name, px in DENSITIES.items():
        out = RES / f"mipmap-{name}"
        out.mkdir(parents=True, exist_ok=True)
        make_legacy(px).save(out / "ic_launcher.png")
        fg = FOREGROUND[name]
        make_foreground(fg).save(out / "ic_launcher_foreground.png")
        print(f"  {out.name:16} ic_launcher {px}x{px}, foreground {fg}x{fg}")

    for name, (w, h) in BANNERS.items():
        out = RES / f"drawable-{name}"
        out.mkdir(parents=True, exist_ok=True)
        make_banner(w, h).save(out / "banner.png", optimize=True)
        print(f"  {out.name:16} banner {w}x{h}")

    DOCS.mkdir(parents=True, exist_ok=True)
    make_legacy(512).save(DOCS / "ic_launcher-512.png")
    make_banner(640, 360).save(DOCS / "banner-640x360.png", optimize=True)
    (DOCS / "ic_launcher.svg").write_text(SVG, encoding="utf-8")
    print(f"  docs/ic_launcher-512.png, docs/banner-640x360.png, docs/ic_launcher.svg")


SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#0A1C2E"/><stop offset="1" stop-color="#1E4C74"/>
    </linearGradient>
    <clipPath id="screen"><rect x="104" y="184" width="304" height="144" rx="16"/></clipPath>
  </defs>
  <rect width="512" height="512" rx="112" fill="url(#bg)"/>
  <g>
    <rect x="88" y="168" width="336" height="184" rx="28" fill="#F7FAFD"/>
    <rect x="104" y="184" width="304" height="144" rx="16" fill="#103A5C"/>
    <g clip-path="url(#screen)">
      <circle cx="155" cy="225" r="38" fill="#FF8A3D" opacity="0.18"/>
      <circle cx="155" cy="225" r="24" fill="#FF8A3D"/>
      <polygon points="104,307 195,225 287,307" fill="#3F7FB8"/>
      <polygon points="104,318 220,240 328,328 408,279 408,328 104,328" fill="#66B8EE"/>
    </g>
    <rect x="236" y="352" width="40" height="24" rx="4" fill="#F7FAFD"/>
    <rect x="196" y="374" width="120" height="14" rx="5" fill="#F7FAFD"/>
  </g>
</svg>
"""

if __name__ == "__main__":
    main()
