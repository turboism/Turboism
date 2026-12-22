"""Shared reader and writer for TargetClassTable JSON documents.

A target-class table names, per reviewed Cubism Editor version, the host classes a
hook rewrites or reads. Two on-disk shapes carry the same facts:

- compact: ``{"default": [...], "overrides": {"5.3.04": [...]}}``
- legacy flat: ``{"5.0.00": [...], ...}``

The compact shape states the shared class list once, so a newly reviewed version
inherits ``default`` with no edit and no second copy of the same names. The
legacy shape stays readable because synthetic fixtures and older branches still use it.

A compact table may also carry a ``values`` block: named per-version strings such
as an obfuscated owner or a rewritten member name. It uses the same
``default``/``overrides`` compaction, so a hook family reads its obfuscated names
from the table instead of restating version ranges in Java.

Every reader in ``scripts/`` and ``testing/`` loads tables through this module so
one validation rule set decides what a table may declare.
"""
from __future__ import annotations

import re
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

from .json_io import read_json, write_json

FORMAT_KEY = "format"
EXPECTED_FORMAT = "turboism.host-table/v2"
SCHEMA_VERSION_KEY = "schemaVersion"
EXPECTED_SCHEMA_VERSION = 2
SUPPORTED_SINCE_KEY = "supportedSince"
DEFAULT_KEY = "default"
OVERRIDES_KEY = "overrides"
VALUES_KEY = "values"
RANGE_SEPARATOR = ".."
COMPACT_KEYS = frozenset({
    FORMAT_KEY,
    SCHEMA_VERSION_KEY,
    SUPPORTED_SINCE_KEY,
    DEFAULT_KEY,
    OVERRIDES_KEY,
    VALUES_KEY,
})
VERSION_KEY = re.compile(r"^\d+\.\d+\.\d+$")

INDENT = 2


class ClassPinError(ValueError):
    """A target-class document cannot be read, expanded, or folded."""


def is_compact(document: Mapping[str, Any]) -> bool:
    """Return whether ``document`` uses the compact/v2 default/overrides shape."""
    return any(
        key in document
        for key in (FORMAT_KEY, SCHEMA_VERSION_KEY, SUPPORTED_SINCE_KEY, DEFAULT_KEY, OVERRIDES_KEY)
    )


def _validate_v2_header(document: Mapping[str, Any], *, require_v2: bool = False) -> None:
    """Validate optional (or required) schema v2 header fields."""
    has_header = FORMAT_KEY in document or SCHEMA_VERSION_KEY in document
    if require_v2 and not has_header:
        raise ClassPinError(f"v2 table requires '{FORMAT_KEY}' and '{SCHEMA_VERSION_KEY}'")
    if not has_header:
        return
    if document.get(FORMAT_KEY) != EXPECTED_FORMAT:
        raise ClassPinError(
            f"unsupported or missing '{FORMAT_KEY}': expected '{EXPECTED_FORMAT}', "
            f"got {document.get(FORMAT_KEY)!r}"
        )
    schema_version = document.get(SCHEMA_VERSION_KEY)
    if type(schema_version) is not int or schema_version != EXPECTED_SCHEMA_VERSION:
        raise ClassPinError(
            f"missing or unsupported '{SCHEMA_VERSION_KEY}': expected {EXPECTED_SCHEMA_VERSION}, "
            f"got {schema_version!r}"
        )


def _expand_selector(selector: str, admitted: list[str], label: str) -> list[str]:
    """Expand an exact version or inclusive range selector (``start..end``) over ``admitted``."""
    if RANGE_SEPARATOR in selector:
        parts = selector.split(RANGE_SEPARATOR)
        if len(parts) != 2:
            raise ClassPinError(f"{label} has malformed range '{selector}'")
        start, end = parts
        if start not in admitted or end not in admitted:
            raise ClassPinError(f"{label} range '{selector}' names an unadmitted version")
        start_idx = admitted.index(start)
        end_idx = admitted.index(end)
        if start_idx > end_idx:
            raise ClassPinError(f"{label} range '{selector}' is inverted")
        return admitted[start_idx : end_idx + 1]
    if selector not in admitted:
        raise ClassPinError(f"{label} for unadmitted version '{selector}'")
    return [selector]


def _class_list(value: Any, label: str) -> list[str]:
    """Return a validated copy of one class list."""
    if not isinstance(value, list):
        raise ClassPinError(f"{label} must be a list of target classes")
    if not value:
        raise ClassPinError(f"{label} must list at least one target class")
    seen: set[str] = set()
    result: list[str] = []
    for name in value:
        if not isinstance(name, str) or not name.strip():
            raise ClassPinError(f"{label} names a blank target class")
        if name in seen:
            raise ClassPinError(f"{label} repeats target class {name}")
        seen.add(name)
        result.append(name)
    return result


def _value_map(value: Any, label: str, *, allow_null: bool = False) -> dict[str, str | None]:
    """Return a validated copy of one named-value block."""
    if not isinstance(value, dict) or not value:
        raise ClassPinError(f"{label} must be a non-empty object of named values")
    result: dict[str, str | None] = {}
    for name, entry in value.items():
        if not isinstance(name, str) or not name.strip():
            raise ClassPinError(f"{label} names a blank value id")
        if entry is None and allow_null:
            result[name] = None
            continue
        if not isinstance(entry, str) or not entry.strip():
            raise ClassPinError(f"{label} value '{name}' must be a non-blank string")
        result[name] = entry
    return result


def expand_values(document: Any, versions: Sequence[str] | None = None) -> dict[str, dict[str, str]]:
    """Return version -> named values for a compact/v2 table that carries a ``values`` block.

    Overrides are sparse patches merged onto ``values.default``; a ``null`` value
    removes an inherited key. Override keys may be exact versions or inclusive
    ranges (``start..end``). A table without a ``values`` block yields ``{}``.
    """
    if not isinstance(document, dict):
        raise ClassPinError("top-level object expected")
    if not is_compact(document) or VALUES_KEY not in document:
        return {}
    if versions is None:
        raise ClassPinError("a compact values block needs the admitted version list")
    block = document[VALUES_KEY]
    if not isinstance(block, dict):
        raise ClassPinError(f"'{VALUES_KEY}' must be an object")
    unknown = sorted(set(block) - {DEFAULT_KEY, OVERRIDES_KEY})
    if unknown:
        raise ClassPinError(f"unknown field(s) {unknown} in '{VALUES_KEY}'")
    if DEFAULT_KEY not in block:
        raise ClassPinError(f"'{VALUES_KEY}' requires a 'default' block")
    defaults = {
        k: v for k, v in _value_map(block[DEFAULT_KEY], f"'{VALUES_KEY}.{DEFAULT_KEY}'").items()
        if v is not None
    }
    overrides = block.get(OVERRIDES_KEY, {})
    if not isinstance(overrides, dict):
        raise ClassPinError(f"'{VALUES_KEY}.{OVERRIDES_KEY}' must be an object")
    admitted = [str(version) for version in versions]
    resolved: dict[str, dict[str, str]] = {}
    for selector, entry in overrides.items():
        patch = _value_map(entry, f"{VALUES_KEY} override '{selector}'", allow_null=True)
        merged = dict(defaults)
        for key, value in patch.items():
            if value is None:
                merged.pop(key, None)
            else:
                merged[key] = value
        if merged == defaults:
            raise ClassPinError(
                f"{VALUES_KEY} override '{selector}' repeats 'default' and must be removed"
            )
        for version in _expand_selector(selector, admitted, f"{VALUES_KEY} override"):
            if version in resolved:
                raise ClassPinError(f"{VALUES_KEY} override overlaps on version '{version}'")
            resolved[version] = merged
    return {version: resolved.get(version, defaults) for version in admitted}


def expand(
    document: Any, versions: Sequence[str] | None = None, *, require_v2: bool = False
) -> dict[str, list[str]]:
    """Return version -> target classes for a compact/v2 or legacy flat document.

    ``versions`` is the admitted version universe. A compact/v2 document needs it to
    resolve which versions inherit ``default``; a legacy flat document is
    self-describing and ignores it. A ``values`` block is validated here so one
    reader decides what a table may declare; use :func:`expand_values` to read it.
    """
    if not isinstance(document, dict):
        raise ClassPinError("top-level object expected")
    _validate_v2_header(document, require_v2=require_v2)
    if not is_compact(document):
        return {
            str(version): _class_list(block, f"version '{version}'")
            for version, block in document.items()
        }
    unknown = sorted(set(document) - COMPACT_KEYS)
    if unknown:
        raise ClassPinError(f"unknown top-level field(s) {unknown} in a compact table")
    if DEFAULT_KEY not in document:
        raise ClassPinError("a compact table requires a 'default' block")
    if versions is None:
        raise ClassPinError("a compact table needs the admitted version list")
    admitted = [str(version) for version in versions]
    if SUPPORTED_SINCE_KEY in document:
        since = document[SUPPORTED_SINCE_KEY]
        if not isinstance(since, str) or since not in admitted:
            raise ClassPinError(
                f"'{SUPPORTED_SINCE_KEY}' names unadmitted version {since!r}"
            )
    defaults = _class_list(document[DEFAULT_KEY], f"'{DEFAULT_KEY}'")
    overrides = document.get(OVERRIDES_KEY, {})
    if not isinstance(overrides, dict):
        raise ClassPinError(f"'{OVERRIDES_KEY}' must be an object")
    resolved: dict[str, list[str]] = {}
    for selector, block in overrides.items():
        classes = _class_list(block, f"override '{selector}'")
        if classes == defaults:
            raise ClassPinError(
                f"override '{selector}' repeats 'default' and must be removed"
            )
        for version in _expand_selector(selector, admitted, "override"):
            if version in resolved:
                raise ClassPinError(f"override overlaps on version '{version}'")
            resolved[version] = classes
    expand_values(document, versions)
    return {version: resolved.get(version, defaults) for version in admitted}


def fold(document: Any, versions: Sequence[str] | None = None) -> dict[str, Any]:
    """Return the compact form of ``document`` with the smallest override set.

    The most frequent class list becomes ``default``; a tie prefers the newest
    version so a fresh generation carries the shared block. Versions that differ
    stay in ``overrides``, and an all-identical table loses the block entirely.
    Schema v2 header fields, ``supportedSince``, and ``values`` are preserved
    unchanged when present in ``document``.
    """
    flat = expand(document, versions)
    if not flat:
        raise ClassPinError("a target-class table must declare at least one version")
    counts: dict[tuple[str, ...], int] = {}
    newest: dict[tuple[str, ...], int] = {}
    for index, block in enumerate(flat.values()):
        key = tuple(block)
        counts[key] = counts.get(key, 0) + 1
        newest[key] = index
    # Most frequent block wins; a tie prefers the newest version so a freshly
    # generated table keeps the shared list as its default.
    default_key = max(counts, key=lambda key: (counts[key], newest[key]))
    overrides = {
        version: flat[version]
        for version in flat
        if tuple(flat[version]) != default_key
    }
    folded: dict[str, Any] = {}
    if isinstance(document, dict):
        if FORMAT_KEY in document:
            folded[FORMAT_KEY] = document[FORMAT_KEY]
        if SCHEMA_VERSION_KEY in document:
            folded[SCHEMA_VERSION_KEY] = document[SCHEMA_VERSION_KEY]
        if SUPPORTED_SINCE_KEY in document:
            folded[SUPPORTED_SINCE_KEY] = document[SUPPORTED_SINCE_KEY]
    folded[DEFAULT_KEY] = list(default_key)
    if overrides:
        folded[OVERRIDES_KEY] = overrides
    if isinstance(document, dict) and VALUES_KEY in document:
        folded[VALUES_KEY] = document[VALUES_KEY]
    return folded


def load_values(path: Path | str, versions: Sequence[str] | None = None) -> dict[str, dict[str, str]]:
    """Read a target-class file and return its expanded version -> named values map."""
    try:
        document = read_json(path)
    except (OSError, ValueError) as failure:
        raise ClassPinError(f"{path}: unreadable JSON: {failure}") from failure
    try:
        return expand_values(document, versions)
    except ClassPinError as failure:
        raise ClassPinError(f"{path}: {failure}") from failure


def load(
    path: Path | str, versions: Sequence[str] | None = None, *, require_v2: bool = False
) -> dict[str, list[str]]:
    """Read a target-class file and return its expanded version -> classes map."""
    try:
        document = read_json(path)
    except (OSError, ValueError) as failure:
        raise ClassPinError(f"{path}: unreadable JSON: {failure}") from failure
    try:
        return expand(document, versions, require_v2=require_v2)
    except ClassPinError as failure:
        raise ClassPinError(f"{path}: {failure}") from failure


def write(path: Path | str, document: Mapping[str, Any]) -> None:
    """Write a target-class document with canonical key order and indentation."""
    write_json(path, canonical(document), indent=INDENT)


def canonical(document: Mapping[str, Any]) -> dict[str, Any]:
    """Return ``document`` with v2 header first, ``default``, and sorted overrides."""
    if not is_compact(document):
        return dict(document)
    ordered: dict[str, Any] = {}
    if FORMAT_KEY in document:
        ordered[FORMAT_KEY] = document[FORMAT_KEY]
    if SCHEMA_VERSION_KEY in document:
        ordered[SCHEMA_VERSION_KEY] = document[SCHEMA_VERSION_KEY]
    if SUPPORTED_SINCE_KEY in document:
        ordered[SUPPORTED_SINCE_KEY] = document[SUPPORTED_SINCE_KEY]
    ordered[DEFAULT_KEY] = list(document[DEFAULT_KEY])
    overrides = document.get(OVERRIDES_KEY) or {}
    if overrides:
        ordered[OVERRIDES_KEY] = {
            version: list(overrides[version]) for version in sorted(overrides)
        }
    values = document.get(VALUES_KEY)
    if isinstance(values, Mapping):
        block: dict[str, Any] = {DEFAULT_KEY: dict(values[DEFAULT_KEY])}
        value_overrides = values.get(OVERRIDES_KEY) or {}
        if value_overrides:
            block[OVERRIDES_KEY] = {
                version: dict(value_overrides[version]) for version in sorted(value_overrides)
            }
        ordered[VALUES_KEY] = block
    return ordered


def declared_versions(document: Mapping[str, Any]) -> list[str]:
    """Return the version keys a legacy flat document declares, in file order."""
    return [str(key) for key in document if VERSION_KEY.fullmatch(str(key))]
