"""Repository and script path utilities."""

from __future__ import annotations

from pathlib import Path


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


# Canonical repository root resolved via upward marker search from this module.
REPO_ROOT: Path = _find_repo_root(__file__)
SCRIPTS_DIR: Path = REPO_ROOT / "scripts"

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
        return REPO_ROOT
    return _find_repo_root(anchor)


def scripts_dir(root: Path | str | None = None) -> Path:
    """Return the scripts/ directory Path."""
    return repo_root(root) / "scripts"
