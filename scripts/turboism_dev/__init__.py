"""Shared development tooling package for Turboism scripts."""

from __future__ import annotations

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
from .paths import REPO_ROOT, SCRIPTS_DIR, repo_root, scripts_dir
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

__all__ = [
    "DEFAULT_CHUNK_SIZE",
    "REPO_ROOT",
    "SCRIPTS_DIR",
    "atomic_write_json",
    "compact_to_dotted",
    "compare_cubism_versions",
    "cubism_version_key",
    "dotted_to_compact",
    "dump_json",
    "framework_version",
    "mask_java_source",
    "missing_higher",
    "parse_cubism_version",
    "read_json",
    "repo_root",
    "scripts_dir",
    "sha256_bytes",
    "sha256_file",
    "sha256_file_and_size",
    "sha256_json",
    "sha256_text",
    "strip_inline_comment",
    "strip_java_comments",
    "strip_java_comments_and_strings",
    "strip_java_noise",
    "strip_kotlin_comments",
    "version_tag",
    "write_json",
]
