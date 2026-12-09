# SPDX-License-Identifier: Apache-2.0
"""生成 Read abook 品牌图标（矢量源文件见 assets/icon.svg）。

运行：python scripts/generate_icon.py
产物：assets/icon-*.png、assets/app.ico、Android mipmap 图标。
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "assets"
RES = ROOT / "android" / "src" / "main" / "res"
S = 1024
K = 3  # 超采样倍率
SIZE = S * K

FONT_SERIF = Path("C:/Windows/Fonts/georgiab.ttf")
FONT_SANS = Path("C:/Windows/Fonts/segoeuib.ttf")


def f(path, size):
    return ImageFont.truetype(str(path), int(size * K))


def quad(a, b, c, steps=18):
    """二次贝塞尔采样，用于书页的自然弧度。"""
    out = []
    for i in range(steps + 1):
        t = i / steps
        u = 1 - t
        out.append((u * u * a[0] + 2 * u * t * b[0] + t * t * c[0],
                    u * u * a[1] + 2 * u * t * b[1] + t * t * c[1]))
    return out


def rounded_mask(size, radius):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    return m


def build():
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # 背景：深墨绿竖向渐变 + 顶部柔光
    grad = Image.new("RGBA", (SIZE, SIZE))
    gd = ImageDraw.Draw(grad)
    top, bottom = (31, 78, 71), (14, 43, 39)
    for y in range(SIZE):
        t = y / SIZE
        c = tuple(int(top[i] * (1 - t) + bottom[i] * t) for i in range(3)) + (255,)
        gd.line((0, y, SIZE, y), fill=c)
    glow = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse((-SIZE * 0.2, -SIZE * 0.35, SIZE * 1.2, SIZE * 0.55), fill=(120, 190, 165, 55))
    glow = glow.filter(ImageFilter.GaussianBlur(SIZE * 0.08))
    grad = Image.alpha_composite(grad, glow)
    mask = rounded_mask(SIZE, int(SIZE * 0.23))
    img.paste(grad, (0, 0), mask)

    # 外描边
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((6 * K, 6 * K, SIZE - 7 * K, SIZE - 7 * K),
                        radius=int(SIZE * 0.23), outline=(201, 168, 106, 210), width=3 * K)

    cx, cy = SIZE // 2, int(SIZE * 0.47)
    # 书本阴影
    shadow = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    sd.ellipse((int(SIZE * 0.19), int(SIZE * 0.63), int(SIZE * 0.82), int(SIZE * 0.79)), fill=(0, 0, 0, 110))
    shadow = shadow.filter(ImageFilter.GaussianBlur(28 * K))
    img = Image.alpha_composite(img, shadow)
    d = ImageDraw.Draw(img)

    # 左页 / 右页：用贝塞尔构造轻微弯曲的书页
    left = ([(cx, int(SIZE * 0.385))]
            + quad((cx, int(SIZE * 0.385)), (int(SIZE * 0.32), int(SIZE * 0.30)), (int(SIZE * 0.175), int(SIZE * 0.355)))
            + [(int(SIZE * 0.175), int(SIZE * 0.625))]
            + quad((int(SIZE * 0.175), int(SIZE * 0.625)), (int(SIZE * 0.33), int(SIZE * 0.70)), (cx, int(SIZE * 0.655))))
    right = [(SIZE - x, y) for x, y in left]

    d.polygon(left, fill=(247, 242, 228, 255))
    d.polygon(right, fill=(235, 227, 208, 255))
    # 页边的层叠感
    for off in (5, 10):
        d.line([(x + off * K, y + off * K) for x, y in left[1:]], fill=(196, 180, 150, 160), width=2 * K)
        d.line([(x - off * K, y + off * K) for x, y in right[1:]], fill=(176, 160, 132, 150), width=2 * K)

    # 书脊与金色中缝
    d.line((cx, int(SIZE * 0.375), cx, int(SIZE * 0.665)), fill=(189, 154, 91, 255), width=7 * K)
    d.line((cx - 4 * K, int(SIZE * 0.385), cx - 4 * K, int(SIZE * 0.65)), fill=(255, 255, 255, 90), width=2 * K)

    # 页面文字纹路
    for i in range(5):
        y = int(SIZE * (0.44 + i * 0.042))
        xl = int(SIZE * (0.22 + (i % 2) * 0.015))
        xr = int(SIZE * (0.78 - (i % 2) * 0.015))
        d.line((xl, y, cx - int(SIZE * 0.045), y + 2 * K), fill=(140, 126, 100, 85), width=2 * K)
        d.line((cx + int(SIZE * 0.045), y + 2 * K, xr, y), fill=(125, 112, 90, 85), width=2 * K)

    # 字母融入书页：R / a 作为视觉字标
    g = f(FONT_SERIF, 175)
    d.text((int(SIZE * 0.345), int(SIZE * 0.465)), "R", font=g, anchor="mm", fill=(38, 78, 70, 255))
    d.text((int(SIZE * 0.655), int(SIZE * 0.465)), "a", font=g, anchor="mm", fill=(168, 86, 63, 255))

    # 底部绶带：完整写出品牌名，保证每个字母都出现在图标里
    band = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    bd = ImageDraw.Draw(band)
    bd.rounded_rectangle((int(SIZE * 0.115), int(SIZE * 0.715), int(SIZE * 0.885), int(SIZE * 0.855)),
                         radius=int(SIZE * 0.055), fill=(13, 38, 35, 238),
                         outline=(201, 168, 106, 235), width=2 * K)
    img = Image.alpha_composite(img, band)
    d = ImageDraw.Draw(img)
    word = "Read abook"
    wf = f(FONT_SERIF, 78)
    d.text((cx, int(SIZE * 0.789)), word, font=wf, anchor="mm", fill=(247, 240, 222, 255))
    # 字标两端的小菱形
    for x in (int(SIZE * 0.165), int(SIZE * 0.835)):
        y = int(SIZE * 0.787)
        d.polygon([(x, y - 5 * K), (x + 5 * K, y), (x, y + 5 * K), (x - 5 * K, y)], fill=(201, 168, 106, 255))

    # 顶部星点
    for (x, y, r) in ((0.25, 0.20, 7), (0.75, 0.17, 5), (0.84, 0.30, 3), (0.16, 0.29, 3)):
        X, Y, R = int(SIZE * x), int(SIZE * y), int(SIZE * 0.01 * r / 7)
        d.ellipse((X - R, Y - R, X + R, Y + R), fill=(226, 199, 143, 200))

    return img.convert("RGB")


def main():
    ASSETS.mkdir(exist_ok=True)
    src = build()
    src.resize((S, S), Image.Resampling.LANCZOS).save(ASSETS / "icon-1024.png")
    for n in (512, 256, 128, 64, 32, 16):
        src.resize((n, n), Image.Resampling.LANCZOS).save(ASSETS / f"icon-{n}.png")
    src.resize((256, 256), Image.Resampling.LANCZOS).save(
        ASSETS / "app.ico", sizes=[(16, 16), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)]
    )
    # Android 自适应图标前景/背景
    for name, size in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        src.resize((size, size), Image.Resampling.LANCZOS).save(folder / "ic_launcher.png")
        src.resize((size, size), Image.Resampling.LANCZOS).save(folder / "ic_launcher_round.png")
    print("icon generated:", ASSETS / "icon-1024.png")


if __name__ == "__main__":
    main()
