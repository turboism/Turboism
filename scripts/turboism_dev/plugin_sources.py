"""Shared recursive discovery for production Java sources under ``plugins/``.

Official plugins live directly under ``plugins/<plugin>/src/main[/java]`` while
shared plugin libraries live under ``plugins/shared/<lib>/src/main[/java]`` (and
future nested categories may add further levels). Every production quality and
contract gate should discover plugin source roots through this module so new
nested plugin subprojects are covered automatically without per-script globs.
"""

from __future__ import annotations

import os
from collections.abc import Iterator
from pathlib import Path

PLUGIN_ROOT = "plugins"
PLUGIN_SOURCE_BUCKET = "plugins/**/src/main/java"

# Directory names under plugins/ that never hold production plugin source roots.
EXCLUDED_DIR_NAMES = frozenset(
    {
        "build",
        ".gradle",
        ".git",
        "__pycache__",
        "node_modules",
        "prototypes",
        "fixtures",
        "selfcheck",
        "regression-src",
        "isolationFixtures",
    }
)


def plugin_main_roots(repo_root: Path) -> list[Path]:
    """Return sorted ``plugins/**/src/main`` production roots under ``repo_root``.

    Prunes build outputs, hidden directories, prototype/fixture trees, and never
    descends into ``src/`` (so ``src/test/`` and nested resource fixtures are
    always excluded).
    """
    plugins_dir = repo_root / PLUGIN_ROOT
    if not plugins_dir.is_dir():
        return []

    roots: list[Path] = []
    for current, dirnames, _ in os.walk(plugins_dir):
        current_path = Path(current)
        if current_path.name == "src":
            main_dir = current_path / "main"
            if main_dir.is_dir():
                roots.append(main_dir)
            # Never descend inside src/ (skips src/test and nested resource fixtures).
            dirnames[:] = []
            continue

        dirnames[:] = sorted(
            name for name in dirnames if not name.startswith(".") and name not in EXCLUDED_DIR_NAMES
        )

    roots.sort(key=lambda path: path.relative_to(repo_root).as_posix())
    return roots


def plugin_main_java_roots(repo_root: Path) -> list[Path]:
    """Return sorted ``plugins/**/src/main/java`` production roots under ``repo_root``."""
    return [
        java_dir
        for main_dir in plugin_main_roots(repo_root)
        if (java_dir := main_dir / "java").is_dir()
    ]


def iter_plugin_main_java_files(repo_root: Path) -> Iterator[Path]:
    """Yield sorted production ``*.java`` files across all ``plugins/**/src/main/java`` roots."""
    for java_root in plugin_main_java_roots(repo_root):
        yield from sorted(java_root.rglob("*.java"))
