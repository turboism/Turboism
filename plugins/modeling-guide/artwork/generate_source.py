#!/usr/bin/env python3
"""Render unbadged source artwork for the modeling-guide toolbar icons (requires Pillow).

The shared scripts/artwork/generate_plugin_icons.py adds the first-party badge and writes the
packaged PNG resources. Each output is drawn at 8x and downsampled to its exact DPI size.
"""
from pathlib import Path
from PIL import Image, ImageDraw

BASE = 32
SIZES = ((32, ""), (40, ".scale-125"), (48, ".scale-150"), (56, ".scale-175"), (64, ".scale-200"))
STATES = (
    ("direction-constraint-off", "#6B7785"),
    ("direction-constraint-on", "#2F7DD1"),
    ("direction-constraint-off-dark", "#A8B4C0"),
    ("direction-constraint-on-dark", "#7EA7D8"),
)
OUT = Path(__file__).resolve().parent


def draw_glyph(size, color, enabled):
    scale = 8
    canvas = size * scale
    unit = canvas / BASE
    image = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    def p(x, y):
        return (x * unit, y * unit)

    width = max(1, round(2.4 * unit))
    # Diagonal guide line, kept clear of the bottom-right badge area.
    draw.line([p(5, 21), p(21, 5)], fill=color, width=width)
    for x, y in ((5, 21), (21, 5)):
        draw.ellipse([p(x - 1.4, y - 1.4), p(x + 1.4, y + 1.4)], fill=color)

    if enabled:
        # Parallel double-headed arrow shows the permitted movement direction.
        draw.line([p(10, 26), p(25, 11)], fill=color, width=width)
        draw.polygon([p(7.5, 28.5), p(12.2, 26.2), p(9.8, 23.8)], fill=color)
        draw.polygon([p(27.5, 8.5), p(22.8, 10.8), p(25.2, 13.2)], fill=color)
    else:
        # A perpendicular stop bar carries the off state without relying on color alone.
        draw.line([p(10.5, 11.5), p(14.5, 15.5)], fill=color, width=width)
        draw.line([p(14.5, 11.5), p(10.5, 15.5)], fill=color, width=width)
    return image.resize((size, size), Image.Resampling.LANCZOS)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for stem, color in STATES:
        enabled = "off" not in stem
        for size, suffix in SIZES:
            image = draw_glyph(size, color, enabled)
            path = OUT / f"{stem}{suffix}.png"
            image.save(path, optimize=True)
            print(path.relative_to(OUT))


if __name__ == "__main__":
    main()
