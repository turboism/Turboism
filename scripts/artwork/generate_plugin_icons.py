#!/usr/bin/env python3
"""Regenerate badged first-party plugin icons from checked-in, unbadged artwork (Pillow)."""

import runpy
from pathlib import Path

from PIL import Image
from plugin_icon_badge import export_badge_assets, with_plugin_badge

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
ASSETS = {
    "boundingbox-warp-mirror": ("META-INF/turboism/icons", ("mirror.png", "mirror_hover.png")),
    "warp-deformer-alt-symmetry": (
        "META-INF/turboism/icons",
        ("Vertical.png", "Horizon.png", "Off.png"),
    ),
    "history-panel": ("icons", ("history.png",)),
    "modeling-guide": ("icons", ("direction-constraint-off.png", "direction-constraint-on.png")),
}


def main():
    """Regenerate standalone badge assets and badged first-party plugin icons."""
    export_badge_assets()
    runpy.run_path(
        str(ROOT / "plugins/selection-brush/artwork/generate_icons.py"), run_name="__main__"
    )
    for plugin, (resource_dir, names) in ASSETS.items():
        plugin_dir = ROOT / "plugins" / plugin
        for name in names:
            with Image.open(plugin_dir / "artwork" / name) as source:
                image = with_plugin_badge(source)
            target = plugin_dir / "src/main/resources" / resource_dir / name
            image.save(target, optimize=True)
            print(target.relative_to(ROOT))


if __name__ == "__main__":
    main()
