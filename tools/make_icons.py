#!/usr/bin/env python3
"""ساخت آیکون‌های لانچر برای همهٔ چگالی‌ها."""
import os
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..",
                    "app", "src", "main", "res")

BG = (18, 59, 94, 255)
FG = (255, 255, 255, 255)

SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def draw_icon(size: int) -> Image.Image:
    scale = 8
    s = size * scale
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    radius = int(s * 0.22)
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=radius, fill=BG)

    def px(v):
        return int(v * s)

    # میلهٔ فلش
    d.rectangle([px(0.452), px(0.215), px(0.548), px(0.470)], fill=FG)
    # سر فلش
    d.polygon(
        [(px(0.325), px(0.435)), (px(0.675), px(0.435)), (px(0.500), px(0.610))],
        fill=FG,
    )
    # سینی
    width = max(1, int(s * 0.085))
    d.line(
        [(px(0.300), px(0.650)), (px(0.300), px(0.730)),
         (px(0.700), px(0.730)), (px(0.700), px(0.650))],
        fill=FG,
        width=width,
        joint="curve",
    )

    return img.resize((size, size), Image.LANCZOS)


def main():
    for folder, size in SIZES.items():
        target_dir = os.path.join(ROOT, folder)
        os.makedirs(target_dir, exist_ok=True)
        icon = draw_icon(size)
        icon.save(os.path.join(target_dir, "ic_launcher.png"), "PNG")
        print("wrote", os.path.join(folder, "ic_launcher.png"), size)


if __name__ == "__main__":
    main()
