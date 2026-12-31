"""Shared constants and helpers for the reviewed-releases governance gates."""

from __future__ import annotations

import re
import sys
from pathlib import Path
from typing import Any

from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev.paths import repo_root
from turboism_dev.versions import compact_to_dotted as _compact_to_dotted
from turboism_dev.versions import parse_cubism_version

ROOT = repo_root()
RELEASES = Path(SOURCE_RELATIVE)
VERIFICATION_DIR = Path("build/generated/verification")
TARGET_CLASSES_DIR = Path("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes")
HOST_TASKS = Path("scripts/preview/host-validation-tasks.json")
COMPACT_TOKEN = re.compile(r"^5\d{3}$")
COMPACT_LITERAL = re.compile(r'"(5\d{3})"')


def facade_attr(name: str, default: Any) -> Any:
    """Resolve an attribute via the check_reviewed_releases facade when patched."""
    for mod_name in ("scripts.check_reviewed_releases", "check_reviewed_releases", "__main__"):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, name):
            val = getattr(mod, name)
            if val is not default:
                return val
    return default


class ReleaseCheckError(Exception):
    """A checked source cannot be read or parsed."""


def read_source(root: Path, relative: Path | None = None) -> str:
    """Read a UTF-8 source file relative to ``root`` or raise ``ReleaseCheckError``."""
    path = root / relative if relative is not None else root
    try:
        return path.read_text(encoding="utf-8")
    except OSError as exc:
        raise ReleaseCheckError(
            f"unable to read {relative if relative is not None else path}: {exc}"
        ) from exc


def admitted_versions(root: Path) -> set[str]:
    """Return the set of admitted Cubism Editor versions from the reviewed releases table."""
    try:
        return {release["version"] for release in load_releases(root / RELEASES)}
    except ValueError as exc:
        raise ReleaseCheckError(str(exc)) from exc


def parse_dotted(token: str) -> tuple[int, int]:
    """Parse a dotted Cubism Editor version string or raise ``ReleaseCheckError``."""
    try:
        return parse_cubism_version(token)
    except ValueError as exc:
        raise ReleaseCheckError(str(exc)) from exc


def compact_to_dotted(token: str) -> str:
    """Convert a compact 4-digit Cubism version token to dotted notation."""
    try:
        return _compact_to_dotted(token)
    except ValueError as exc:
        raise ReleaseCheckError(str(exc)) from exc
