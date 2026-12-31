#!/usr/bin/env python3
"""Render unbadged source artwork for the modeling-guide strip buttons (requires Pillow).

The shared scripts/artwork/generate_plugin_icons.py adds the first-party badge and writes the
packaged PNG resources. Both assets use the 120x72 strip-button aspect ratio so Cubism does not
squash the glyph or the badge.
"""

from pathlib import Path

from PIL import Image, ImageDraw

WIDTH = 120
HEIGHT = 72
SCALE = 8
STATES = (
    ("direction-constraint-off", (128, 128, 128, 255)),
    ("direction-constraint-on", (33, 157, 210, 255)),
)
OUT = Path(__file__).resolve().parent


def draw_glyph(color, enabled):
    """Render one unbadged direction-constraint strip button glyph at target size."""
    canvas = Image.new("RGBA", (WIDTH * SCALE, HEIGHT * SCALE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)

    def p(x, y):
        """Scale a logical coordinate pair into the oversampled working canvas."""
        return (x * SCALE, y * SCALE)

    width = 6 * SCALE
    # The glyph is centered in the button; the lower arrow clears the badge area on the right.
    draw.line([p(16, 23), p(104, 23)], fill=color, width=width)
    for x in (16, 104):
        r = 4
        draw.ellipse([p(x - r, 23 - r), p(x + r, 23 + r)], fill=color)

    if enabled:
        # Parallel double-headed arrow below the guide shows the constrained movement direction.
        draw.line([p(48, 45), p(72, 45)], fill=color, width=width)
        draw.polygon([p(40, 45), p(50, 40), p(50, 50)], fill=color)
        draw.polygon([p(80, 45), p(70, 40), p(70, 50)], fill=color)
    else:
        # A stop cross carries the off state without relying on color alone.
        draw.line([p(52, 37), p(68, 53)], fill=color, width=width)
        draw.line([p(68, 37), p(52, 53)], fill=color, width=width)
    return canvas.resize((WIDTH, HEIGHT), Image.Resampling.LANCZOS)


def main():
    """Write the unbadged on/off modeling-guide source PNGs to the artwork directory."""
    OUT.mkdir(parents=True, exist_ok=True)
    for stem, color in STATES:
        image = draw_glyph(color, "off" not in stem)
        path = OUT / f"{stem}.png"
        image.save(path, optimize=True)
        print(path.relative_to(OUT))


if __name__ == "__main__":
    main()
