#!/usr/bin/env python3
"""Draws the mod's sprites. Needs Pillow.

- Energy Link Bridge (2x2 block, 64x64) in mod/assets/sprites/blocks/power/. Layers follow Mindustry's Battery
  drawer: base, "-power" (tinted by charge), "-top".
- The Archipelago logo (sprites/ui/logo.png, region "archipelago-logo"), used for other worlds' items in the
  research tree, and the same logo at 128x128 as the mod's icon (mod/assets/icon.png)."""
from pathlib import Path

from PIL import Image, ImageDraw

SPRITES = Path(__file__).resolve().parent.parent / "mod/assets/sprites"
OUT = SPRITES / "blocks/power"
SIZE = 64
# Archipelago logo colors
COLORS = [(201, 118, 130), (117, 194, 117), (202, 148, 194), (217, 160, 125), (118, 126, 189), (238, 227, 145)]


def base() -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, SIZE - 1, SIZE - 1], fill=(64, 64, 72, 255))
    d.rectangle([2, 2, SIZE - 3, SIZE - 3], fill=(102, 102, 115, 255))
    d.rectangle([4, 4, SIZE - 5, SIZE - 5], fill=(84, 84, 96, 255))
    for x, y in ((6, 6), (SIZE - 9, 6), (6, SIZE - 9), (SIZE - 9, SIZE - 9)):
        d.rectangle([x, y, x + 2, y + 2], fill=(140, 140, 156, 255))
    return img


def power() -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    ImageDraw.Draw(img).ellipse([14, 14, SIZE - 15, SIZE - 15], fill=(255, 255, 255, 255))
    return img


def top() -> Image.Image:
    img = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([12, 12, SIZE - 13, SIZE - 13], outline=(52, 52, 60, 255), width=2)
    centers = [(32, 22), (41, 27), (41, 37), (32, 42), (23, 37), (23, 27)]
    for (x, y), color in zip(centers, COLORS):
        d.ellipse([x - 4, y - 4, x + 4, y + 4], fill=color + (255,), outline=(40, 40, 48, 255))
    return img


def logo(size: int = 64) -> Image.Image:
    """Six circles in a ring, like the Archipelago logo, drawn at 4x and scaled down for smooth edges."""
    scale = 4 * size // 64
    big = Image.new("RGBA", (size * scale, size * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    import math
    center, ring, radius = size * scale / 2, 19 * scale * size // 64, 11 * scale * size // 64
    for i, color in enumerate(COLORS):
        angle = math.radians(-90 + 60 * i)
        x, y = center + ring * math.cos(angle), center + ring * math.sin(angle)
        d.ellipse([x - radius, y - radius, x + radius, y + radius], fill=color + (255,), outline=(30, 30, 36, 255), width=2 * scale * size // 64)
    return big.resize((size, size), Image.LANCZOS)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name in ("energy-link-bridge", "energy-link-bridge-erekir"):  # same art for both planets' bridges
        base().save(OUT / f"{name}.png")
        power().save(OUT / f"{name}-power.png")
        top().save(OUT / f"{name}-top.png")
    (SPRITES / "ui").mkdir(parents=True, exist_ok=True)
    logo().save(SPRITES / "ui/logo.png")
    logo(128).save(SPRITES.parent / "icon.png")  # the mod's icon in the game's mod list
    print("wrote", SPRITES)
