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
SYMBOLS_KEY = "symbols"
CATALOG_FORMAT = "turboism.host-class-catalog/v1"
CATALOG_SCHEMA_VERSION = 1
CATALOG_REL = Path("runtime/src/main/resources/dev/turboism/mapping/host-class-catalog.json")
SYMBOL_REF_PREFIX = "@"
BINARY_SYMBOL_REF_PREFIX = "@binary:"
EMBEDDED_SYMBOL_REF_RE = re.compile(r"@\{([^}]+)\}")
RANGE_SEPARATOR = ".."
COMPACT_KEYS = frozenset(
    {
        FORMAT_KEY,
        SCHEMA_VERSION_KEY,
        SUPPORTED_SINCE_KEY,
        DEFAULT_KEY,
        OVERRIDES_KEY,
        VALUES_KEY,
    }
)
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


def _resolve_value_symbol_ref(
    raw: str,
    version: str,
    catalog: Mapping[str, Mapping[str, str | None]],
) -> str | None:
    if raw.startswith(BINARY_SYMBOL_REF_PREFIX):
        sym_id = raw[len(BINARY_SYMBOL_REF_PREFIX) :]
        if not sym_id.strip():
            raise ClassPinError("blank host class catalog symbol reference")
        if sym_id not in catalog:
            raise ClassPinError(f"unknown host class catalog symbol '{raw}'")
        target = catalog[sym_id].get(version)
        return None if target is None else target.replace("/", ".")
    if raw.startswith(SYMBOL_REF_PREFIX) and not raw.startswith("@{"):
        sym_id = raw[1:]
        if not sym_id.strip():
            raise ClassPinError("blank host class catalog symbol reference")
        if sym_id not in catalog:
            raise ClassPinError(f"unknown host class catalog symbol '{raw}'")
        return catalog[sym_id].get(version)
    if "@{" not in raw:
        return raw
    missing = False

    def _replace(match: re.Match[str]) -> str:
        nonlocal missing
        sym_id = match.group(1)
        if not sym_id.strip():
            raise ClassPinError("blank host class catalog symbol reference")
        if sym_id not in catalog:
            raise ClassPinError(f"unknown host class catalog symbol '{match.group(0)}'")
        target = catalog[sym_id].get(version)
        if target is None:
            missing = True
            return ""
        return target

    result = EMBEDDED_SYMBOL_REF_RE.sub(_replace, raw)
    return None if missing else result


def expand_values(
    document: Any,
    versions: Sequence[str] | None = None,
    *,
    catalog: Mapping[str, Mapping[str, str | None]] | None = None,
) -> dict[str, dict[str, str]]:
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
        k: v
        for k, v in _value_map(block[DEFAULT_KEY], f"'{VALUES_KEY}.{DEFAULT_KEY}'").items()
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
    loaded_catalog = catalog
    final_resolved: dict[str, dict[str, str]] = {}
    for version in admitted:
        raw_map = resolved.get(version, defaults)
        if any(SYMBOL_REF_PREFIX in val for val in raw_map.values()):
            if loaded_catalog is None:
                loaded_catalog = load_catalog(admitted)
            expanded_map: dict[str, str] = {}
            for key, val in raw_map.items():
                if SYMBOL_REF_PREFIX in val:
                    resolved_val = _resolve_value_symbol_ref(val, version, loaded_catalog)
                    if resolved_val is not None:
                        expanded_map[key] = resolved_val
                else:
                    expanded_map[key] = val
            final_resolved[version] = expanded_map
        else:
            final_resolved[version] = raw_map
    return final_resolved


def load_catalog(
    versions: Sequence[str], catalog_path: Path | str | None = None
) -> dict[str, dict[str, str | None]]:
    """Load and expand ``host-class-catalog.json`` into symbolId -> (version -> className | None)."""
    path = (
        Path(catalog_path)
        if catalog_path is not None
        else Path(__file__).resolve().parents[2] / CATALOG_REL
    )
    if not path.is_file():
        raise ClassPinError(f"host class catalog not found: {path}")
    document = read_json(path)
    if not isinstance(document, dict):
        raise ClassPinError(f"{path}: top-level object expected")
    if document.get(FORMAT_KEY) != CATALOG_FORMAT:
        raise ClassPinError(
            f"{path}: unsupported or missing '{FORMAT_KEY}': expected '{CATALOG_FORMAT}'"
        )
    if (
        type(document.get(SCHEMA_VERSION_KEY)) is not int
        or document.get(SCHEMA_VERSION_KEY) != CATALOG_SCHEMA_VERSION
    ):
        raise ClassPinError(
            f"{path}: missing or unsupported '{SCHEMA_VERSION_KEY}': expected {CATALOG_SCHEMA_VERSION}"
        )
    symbols = document.get(SYMBOLS_KEY)
    if not isinstance(symbols, dict):
        raise ClassPinError(f"{path}: '{SYMBOLS_KEY}' must be an object")
    admitted = [str(v) for v in versions]
    expanded: dict[str, dict[str, str | None]] = {}
    for sym_id, entry in symbols.items():
        if not isinstance(sym_id, str) or not sym_id.strip():
            raise ClassPinError(f"{path}: blank symbol id")
        if not isinstance(entry, dict):
            raise ClassPinError(f"{path}: symbol '{sym_id}' must be an object")
        default_cls = entry.get(DEFAULT_KEY)
        if not isinstance(default_cls, str) or not default_cls.strip():
            raise ClassPinError(f"{path}: symbol '{sym_id}' requires non-blank '{DEFAULT_KEY}'")
        overrides = entry.get(OVERRIDES_KEY, {})
        if not isinstance(overrides, dict):
            raise ClassPinError(f"{path}: symbol '{sym_id}.{OVERRIDES_KEY}' must be an object")
        per_ver: dict[str, str | None] = {}
        overridden: set[str] = set()
        for selector, target in overrides.items():
            if target is not None and (not isinstance(target, str) or not target.strip()):
                raise ClassPinError(
                    f"{path}: symbol '{sym_id}' override '{selector}' must be non-blank or null"
                )
            if target == default_cls:
                raise ClassPinError(
                    f"{path}: symbol '{sym_id}' override '{selector}' repeats 'default'"
                )
            for ver in _expand_selector(selector, admitted, f"symbol '{sym_id}' override"):
                if ver in overridden:
                    raise ClassPinError(
                        f"{path}: symbol '{sym_id}' override overlaps on version '{ver}'"
                    )
                overridden.add(ver)
                per_ver[ver] = target
        expanded[sym_id] = {
            ver: per_ver[ver] if ver in overridden else default_cls for ver in admitted
        }
    return expanded


def _resolve_symbol_refs(
    raw_list: list[str],
    version: str,
    catalog: Mapping[str, Mapping[str, str | None]],
) -> list[str]:
    resolved: list[str] = []
    seen: set[str] = set()
    for entry in raw_list:
        if entry.startswith(SYMBOL_REF_PREFIX):
            sym_id = entry[1:]
            if not sym_id.strip():
                raise ClassPinError("blank host class catalog symbol reference")
            if sym_id not in catalog:
                raise ClassPinError(f"unknown host class catalog symbol '{entry}'")
            target = catalog[sym_id].get(version)
            if target is None:
                continue
        else:
            target = entry
        if target in seen:
            raise ClassPinError(
                f"duplicate resolved target class '{target}' for version '{version}'"
            )
        seen.add(target)
        resolved.append(target)
    return resolved


def expand(
    document: Any,
    versions: Sequence[str] | None = None,
    *,
    require_v2: bool = False,
    catalog: Mapping[str, Mapping[str, str | None]] | None = None,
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
            raise ClassPinError(f"'{SUPPORTED_SINCE_KEY}' names unadmitted version {since!r}")
    defaults = _class_list(document[DEFAULT_KEY], f"'{DEFAULT_KEY}'")
    overrides = document.get(OVERRIDES_KEY, {})
    if not isinstance(overrides, dict):
        raise ClassPinError(f"'{OVERRIDES_KEY}' must be an object")
    resolved: dict[str, list[str]] = {}
    for selector, block in overrides.items():
        classes = _class_list(block, f"override '{selector}'")
        if classes == defaults:
            raise ClassPinError(f"override '{selector}' repeats 'default' and must be removed")
        for version in _expand_selector(selector, admitted, "override"):
            if version in resolved:
                raise ClassPinError(f"override overlaps on version '{version}'")
            resolved[version] = classes
    expand_values(document, versions)
    result: dict[str, list[str]] = {}
    loaded_catalog = catalog
    for version in admitted:
        raw_list = resolved.get(version, defaults)
        if any(item.startswith(SYMBOL_REF_PREFIX) for item in raw_list):
            if loaded_catalog is None:
                loaded_catalog = load_catalog(admitted)
            result[version] = _resolve_symbol_refs(raw_list, version, loaded_catalog)
        else:
            result[version] = raw_list
    return result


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
    overrides = {version: flat[version] for version in flat if tuple(flat[version]) != default_key}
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


def load_values(
    path: Path | str, versions: Sequence[str] | None = None
) -> dict[str, dict[str, str]]:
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
