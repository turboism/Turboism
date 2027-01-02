"""Repository and script path utilities."""

from __future__ import annotations

from pathlib import Path
from typing import TYPE_CHECKING

if TYPE_CHECKING:
    REPO_ROOT: Path
    SCRIPTS_DIR: Path


def _find_repo_root(anchor: Path | str) -> Path:
    """Search upward from ``anchor`` for Turboism repository root markers."""
    path = Path(anchor).resolve()
    candidate = path if path.is_dir() else path.parent
    for current in [candidate, *candidate.parents]:
        if (current / "gradle/common-java.gradle.kts").is_file():
            return current
        if (current / "settings.gradle.kts").is_file() and (current / "scripts").is_dir():
            return current
    raise ValueError(f"no Turboism repository root above {path}")


_CACHED_REPO_ROOT: Path | None = None


def _default_repo_root() -> Path:
    """Lazily resolve and cache the canonical repository root from this module."""
    global _CACHED_REPO_ROOT
    if _CACHED_REPO_ROOT is None:
        _CACHED_REPO_ROOT = _find_repo_root(__file__)
    return _CACHED_REPO_ROOT


def __getattr__(name: str) -> Path:
    """Lazily resolve module-level REPO_ROOT and SCRIPTS_DIR on first access."""
    if name == "REPO_ROOT":
        value = _default_repo_root()
        globals()["REPO_ROOT"] = value
        return value
    if name == "SCRIPTS_DIR":
        value = _default_repo_root() / "scripts"
        globals()["SCRIPTS_DIR"] = value
        return value
    raise AttributeError(f"module {__name__!r} has no attribute {name!r}")


# Deterministic build products live below this untracked root. Paths are kept
# repository-relative so every consumer can resolve them against its own tree.
GENERATED_ROOT: Path = Path("build/generated")
# Machine-readable compatibility matrix: generated from reviewed facts by
# scripts/generate_compatibility_matrix.py, never committed. Docs pages, plugin
# sidecars and release tooling derive from the same reviewed sources, so the
# matrix itself stays a build product; consumers that need its projection read
# this path after generation instead of regenerating the whole matrix.
COMPATIBILITY_MATRIX: Path = GENERATED_ROOT / "compatibility/cubism/compatibility-matrix.json"


def repo_root(anchor: Path | str | None = None) -> Path:
    """Return the Turboism repository root as a resolved Path.

    If anchor is provided, resolves relative to the given file or directory
    by searching upward for the repository root markers, and raises
    ValueError when none is found: silently substituting this checkout would
    make checkers scan the wrong tree. Otherwise returns the canonical
    REPO_ROOT derived from this package location. Checkers that take an
    explicit ``--root`` must use that path as-is instead of this function.
    """
    if anchor is None:
        return _default_repo_root()
    return _find_repo_root(anchor)


def scripts_dir(root: Path | str | None = None) -> Path:
    """Return the scripts/ directory Path."""
    return repo_root(root) / "scripts"
