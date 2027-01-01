"""Deterministic Turboism release planning and orchestration."""

import sys
from pathlib import Path

# Release scripts loaded by path (importlib) import the shared turboism_dev package,
# which lives in scripts/ and is not on sys.path when an entry point runs from scripts/release.
_ROOT_CANDIDATE = next(
    (
        parent
        for parent in Path(__file__).resolve().parents
        if (parent / "gradle/common-java.gradle.kts").is_file()
        or ((parent / "settings.gradle.kts").is_file() and (parent / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
_REPO_ROOT: Path = _ROOT_CANDIDATE
_SCRIPTS_DIR = str(_REPO_ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from .contracts import ReleaseError, canonical_bytes, plan_id, read_document, write_document

__all__ = [
    "ReleaseError",
    "canonical_bytes",
    "plan_id",
    "read_document",
    "write_document",
]
