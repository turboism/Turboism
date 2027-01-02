"""Shared development tooling package for Turboism scripts."""

from __future__ import annotations

from pathlib import Path
from typing import TYPE_CHECKING

from .family_records import (
    OPEN_RANGE_SUFFIX,
    RANGE_SEPARATOR,
    REVIEWED_RELEASES_RELATIVE,
    SPAN_SEPARATOR,
    expand_ranges,
    load_reviewed_versions,
    ranges,
    resolve_family_packs,
    resolve_family_records,
    span_bounds,
)
from .hashing import (
    DEFAULT_CHUNK_SIZE,
    sha256_bytes,
    sha256_file,
    sha256_file_and_size,
    sha256_json,
    sha256_text,
)
from .java_source import (
    mask_java_source,
    strip_inline_comment,
    strip_java_comments,
    strip_java_comments_and_strings,
    strip_java_noise,
    strip_kotlin_comments,
)
from .json_io import atomic_write_json, dump_json, read_json, write_json
from .paths import repo_root, scripts_dir
from .versions import (
    compact_to_dotted,
    compare_cubism_versions,
    cubism_version_key,
    dotted_to_compact,
    framework_version,
    missing_higher,
    parse_cubism_version,
    version_tag,
)

if TYPE_CHECKING:
    from .paths import REPO_ROOT as REPO_ROOT
    from .paths import SCRIPTS_DIR as SCRIPTS_DIR


def __getattr__(name: str) -> Path:
    """Lazily forward REPO_ROOT and SCRIPTS_DIR to turboism_dev.paths."""
    if name in ("REPO_ROOT", "SCRIPTS_DIR"):
        from . import paths as _paths

        value: Path = getattr(_paths, name)
        globals()[name] = value
        return value
    raise AttributeError(f"module {__name__!r} has no attribute {name!r}")


__all__ = [
    "DEFAULT_CHUNK_SIZE",
    "OPEN_RANGE_SUFFIX",
    "RANGE_SEPARATOR",
    "REPO_ROOT",
    "REVIEWED_RELEASES_RELATIVE",
    "SCRIPTS_DIR",
    "SPAN_SEPARATOR",
    "atomic_write_json",
    "compact_to_dotted",
    "compare_cubism_versions",
    "cubism_version_key",
    "dotted_to_compact",
    "dump_json",
    "expand_ranges",
    "framework_version",
    "load_reviewed_versions",
    "mask_java_source",
    "missing_higher",
    "parse_cubism_version",
    "ranges",
    "read_json",
    "repo_root",
    "resolve_family_packs",
    "resolve_family_records",
    "scripts_dir",
    "sha256_bytes",
    "sha256_file",
    "sha256_file_and_size",
    "sha256_json",
    "sha256_text",
    "span_bounds",
    "strip_inline_comment",
    "strip_java_comments",
    "strip_java_comments_and_strings",
    "strip_java_noise",
    "strip_kotlin_comments",
    "version_tag",
    "write_json",
]
