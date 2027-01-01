"""Parsing and loading helpers for SDK compatibility policies and reviewed Cubism releases."""

from __future__ import annotations

import json
import sys
from pathlib import Path
from typing import Any, TypeGuard

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from sdk_api_compat_java_models import (
    COMPAT_POLICY_SCHEMA_VERSION,
    CUBISM_NARROWING_KINDS,
    REVIEWED_RELEASES_FORMAT,
    ClosedSealedTypeEntry,
    CompatPolicy,
    CompatPolicyError,
    CubismNarrowingExceptionEntry,
    ExtensibleSealedTypeEntry,
    JavaNarrowingExceptionEntry,
    PythonConstantExceptionEntry,
    PythonNarrowingExceptionEntry,
    PythonParamNarrowingExceptionEntry,
    PythonPropertyPromotionExceptionEntry,
    PythonStubExceptionEntry,
)
from turboism_dev.versions import GENERIC_VERSION, cubism_version_key


def _is_strict_int(value: Any) -> TypeGuard[int]:
    return isinstance(value, int) and not isinstance(value, bool)


def _is_well_formed_cubism_version(version: str) -> bool:
    return isinstance(version, str) and GENERIC_VERSION.fullmatch(version.strip()) is not None


def _parse_symbol_rationale_entries(
    raw_items: Any,
    *,
    field_name: str,
    forbid_hash: bool = True,
) -> tuple[list[tuple[str, str]], set[str]]:
    if not isinstance(raw_items, list):
        raise CompatPolicyError(f"compat policy '{field_name}' must be a JSON array")

    parsed: list[tuple[str, str]] = []
    seen: set[str] = set()
    allowed_keys = {"symbol", "rationale"}
    for idx, item in enumerate(raw_items):
        if not isinstance(item, dict):
            raise CompatPolicyError(f"compat policy {field_name}[{idx}] must be a JSON object")
        unknown_keys = sorted(set(item.keys()) - allowed_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy {field_name}[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy {field_name}[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        if forbid_hash and "#" in symbol:
            raise CompatPolicyError(
                f"compat policy {field_name}[{idx}] 'symbol' must be a type name without '#': {symbol!r}"
            )
        if symbol in seen:
            raise CompatPolicyError(f"duplicate symbol {symbol!r} in compat policy {field_name}")
        seen.add(symbol)

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy {field_name}[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )
        parsed.append((symbol, rationale.strip()))
    return parsed, seen


_parse_sealed_policy_entries = _parse_symbol_rationale_entries


def _validate_cubism_narrowing_symbol(symbol: str, kind: str, idx: int) -> None:
    if kind == "type" and "#" in symbol:
        raise CompatPolicyError(
            f"compat policy cubism_narrowing_exceptions[{idx}] type symbol must not contain '#': {symbol!r}"
        )
    if kind == "method" and ("#" not in symbol or "#<init>" in symbol):
        raise CompatPolicyError(
            f"compat policy cubism_narrowing_exceptions[{idx}] method symbol must use 'Owner#name(desc)ret' format: {symbol!r}"
        )
    if kind == "constructor" and "#<init>" not in symbol:
        raise CompatPolicyError(
            f"compat policy cubism_narrowing_exceptions[{idx}] constructor symbol must contain '#<init>': {symbol!r}"
        )
    if kind in ("field", "record_component") and ("#" in symbol or "." not in symbol):
        raise CompatPolicyError(
            f"compat policy cubism_narrowing_exceptions[{idx}] {kind} symbol must use 'Owner.name' format: {symbol!r}"
        )


def _parse_cubism_narrowing_exceptions(raw_narrowing: Any) -> list[CubismNarrowingExceptionEntry]:
    if not isinstance(raw_narrowing, list):
        raise CompatPolicyError("compat policy 'cubism_narrowing_exceptions' must be a JSON array")

    narrowing_entries: list[CubismNarrowingExceptionEntry] = []
    seen_narrowing: set[tuple[str, str]] = set()
    allowed_narrowing_keys = {
        "symbol",
        "kind",
        "removed_versions",
        "rationale",
        "allow_bound_narrowing",
    }
    for idx, item in enumerate(raw_narrowing):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] must be a JSON object"
            )
        unknown_keys = sorted(set(item.keys()) - allowed_narrowing_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        kind = item.get("kind")
        if not isinstance(kind, str) or kind not in CUBISM_NARROWING_KINDS:
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) has invalid kind {kind!r}; "
                f"expected one of {sorted(CUBISM_NARROWING_KINDS)}"
            )
        _validate_cubism_narrowing_symbol(symbol, kind, idx)
        key = (symbol, kind)
        if key in seen_narrowing:
            raise CompatPolicyError(
                f"duplicate ({kind}, {symbol!r}) entry in compat policy cubism_narrowing_exceptions"
            )
        seen_narrowing.add(key)

        raw_versions = item.get("removed_versions")
        if not isinstance(raw_versions, list):
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) 'removed_versions' must be a JSON array"
            )
        versions_set: set[str] = set()
        for v_idx, raw_ver in enumerate(raw_versions):
            if (
                not isinstance(raw_ver, str)
                or raw_ver != raw_ver.strip()
                or not _is_well_formed_cubism_version(raw_ver)
            ):
                raise CompatPolicyError(
                    f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) "
                    f"removed_versions[{v_idx}] is not a valid Cubism version: {raw_ver!r}"
                )
            if raw_ver in versions_set:
                raise CompatPolicyError(
                    f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) "
                    f"contains duplicate version {raw_ver!r} in removed_versions"
                )
            versions_set.add(raw_ver)

        allow_bound_narrowing = item.get("allow_bound_narrowing", False)
        if not isinstance(allow_bound_narrowing, bool):
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) "
                "'allow_bound_narrowing' must be a boolean"
            )
        if not versions_set and not allow_bound_narrowing:
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) must declare at least "
                "one version in 'removed_versions' or set 'allow_bound_narrowing' to true"
            )

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy cubism_narrowing_exceptions[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )

        narrowing_entries.append(
            CubismNarrowingExceptionEntry(
                symbol=symbol,
                kind=kind,
                removed_versions=frozenset(versions_set),
                rationale=rationale.strip(),
                allow_bound_narrowing=allow_bound_narrowing,
            )
        )
    return narrowing_entries


def _is_valid_const_literal(val: Any) -> bool:
    if val is None or isinstance(val, (bool, int, float, str)):
        return True
    if isinstance(val, list):
        return all(_is_valid_const_literal(elem) for elem in val)
    return False


def _const_literals_equal(a: Any, b: Any) -> bool:
    if type(a) is not type(b):
        return False
    if isinstance(a, list):
        return len(a) == len(b) and all(
            _const_literals_equal(x, y) for x, y in zip(a, b, strict=False)
        )
    return bool(a == b)


def _parse_python_constant_exceptions(
    raw_py_const_exceptions: Any,
) -> list[PythonConstantExceptionEntry]:
    if not isinstance(raw_py_const_exceptions, list):
        raise CompatPolicyError("compat policy 'python_constant_exceptions' must be a JSON array")

    allowed_py_const_keys = {"symbol", "from", "to", "to_non_literal", "rationale"}
    py_const_entries: list[PythonConstantExceptionEntry] = []
    seen_py_const: set[str] = set()
    for idx, item in enumerate(raw_py_const_exceptions):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] must be a JSON object"
            )
        unknown_keys = sorted(set(item.keys()) - allowed_py_const_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        if symbol in seen_py_const:
            raise CompatPolicyError(
                f"duplicate symbol {symbol!r} in compat policy python_constant_exceptions"
            )
        seen_py_const.add(symbol)

        if "from" not in item:
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) requires 'from' baseline value"
            )
        from_val = item["from"]
        if not _is_valid_const_literal(from_val):
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) 'from' must be a JSON literal"
            )

        has_to = "to" in item
        to_non_literal = item.get("to_non_literal", False)
        if not isinstance(to_non_literal, bool):
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) 'to_non_literal' must be a boolean"
            )
        if has_to and to_non_literal:
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) cannot specify both 'to' and 'to_non_literal': true"
            )
        if not has_to and not to_non_literal:
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) must specify either 'to' or 'to_non_literal': true"
            )

        to_val: Any = None
        if has_to:
            to_val = item["to"]
            if not _is_valid_const_literal(to_val):
                raise CompatPolicyError(
                    f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) 'to' must be a JSON literal"
                )
            if _const_literals_equal(from_val, to_val):
                raise CompatPolicyError(
                    f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) 'from' and 'to' values must differ"
                )

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy python_constant_exceptions[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )
        py_const_entries.append(
            PythonConstantExceptionEntry(
                symbol=symbol,
                from_value=from_val,
                to_value=to_val,
                to_non_literal=to_non_literal,
                rationale=rationale.strip(),
            )
        )
    return py_const_entries


def _parse_java_narrowing_exceptions(raw_java_narrowing: Any) -> list[JavaNarrowingExceptionEntry]:
    if not isinstance(raw_java_narrowing, list):
        raise CompatPolicyError("compat policy 'java_narrowing_exceptions' must be a JSON array")
    java_narrowing_entries: list[JavaNarrowingExceptionEntry] = []
    seen_java_narrowing: set[tuple[str, str]] = set()
    java_narrowing_allowed_keys = {"symbol", "kind", "rationale"}
    java_narrowing_kinds = {"method", "constructor", "record_component"}
    for idx, item in enumerate(raw_java_narrowing):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"compat policy java_narrowing_exceptions[{idx}] must be a JSON object"
            )
        unknown_keys = sorted(set(item.keys()) - java_narrowing_allowed_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy java_narrowing_exceptions[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy java_narrowing_exceptions[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        kind = item.get("kind")
        if not isinstance(kind, str) or kind not in java_narrowing_kinds:
            raise CompatPolicyError(
                f"compat policy java_narrowing_exceptions[{idx}] ({symbol!r}) 'kind' must be one of {sorted(java_narrowing_kinds)}"
            )
        _validate_cubism_narrowing_symbol(symbol, kind, idx)
        dedup_key = (symbol, kind)
        if dedup_key in seen_java_narrowing:
            raise CompatPolicyError(
                f"duplicate entry ({symbol!r}, {kind!r}) in compat policy java_narrowing_exceptions"
            )
        seen_java_narrowing.add(dedup_key)
        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy java_narrowing_exceptions[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )
        java_narrowing_entries.append(
            JavaNarrowingExceptionEntry(symbol=symbol, kind=kind, rationale=rationale.strip())
        )
    return java_narrowing_entries


def parse_compat_policy(data: Any) -> CompatPolicy:
    """Validate and parse a decoded JSON compatibility governance policy object."""
    if not isinstance(data, dict):
        raise CompatPolicyError("compat policy root must be a JSON object")

    allowed_root_keys = {
        "schema_version",
        "extensible_sealed_types",
        "closed_sealed_types",
        "cubism_narrowing_exceptions",
        "python_stub_exceptions",
        "python_constant_exceptions",
        "python_property_promotion_exceptions",
        "python_narrowing_exceptions",
        "java_narrowing_exceptions",
        "python_param_narrowing_exceptions",
    }
    unknown_root = sorted(set(data.keys()) - allowed_root_keys)
    if unknown_root:
        raise CompatPolicyError(f"compat policy contains unknown top-level key(s): {unknown_root}")

    schema_version = data.get("schema_version")
    if not _is_strict_int(schema_version) or schema_version != COMPAT_POLICY_SCHEMA_VERSION:
        raise CompatPolicyError(
            f"unsupported compat policy schema_version {schema_version!r} "
            f"(expected {COMPAT_POLICY_SCHEMA_VERSION})"
        )

    raw_sealed_pairs, seen_extensible = _parse_symbol_rationale_entries(
        data.get("extensible_sealed_types"),
        field_name="extensible_sealed_types",
    )
    sealed_entries = [
        ExtensibleSealedTypeEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_sealed_pairs
    ]

    raw_closed_pairs, seen_closed = _parse_symbol_rationale_entries(
        data.get("closed_sealed_types", []),
        field_name="closed_sealed_types",
    )
    closed_entries = [
        ClosedSealedTypeEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_closed_pairs
    ]

    overlap = sorted(seen_extensible & seen_closed)
    if overlap:
        raise CompatPolicyError(
            "compat policy symbol(s) cannot appear in both extensible_sealed_types and "
            f"closed_sealed_types: {overlap}"
        )

    narrowing_entries = _parse_cubism_narrowing_exceptions(data.get("cubism_narrowing_exceptions"))

    raw_py_stub_pairs, _ = _parse_symbol_rationale_entries(
        data.get("python_stub_exceptions", []),
        field_name="python_stub_exceptions",
        forbid_hash=False,
    )
    py_stub_entries = [
        PythonStubExceptionEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_py_stub_pairs
    ]

    py_const_entries = _parse_python_constant_exceptions(data.get("python_constant_exceptions", []))

    raw_py_prop_pairs, _ = _parse_symbol_rationale_entries(
        data.get("python_property_promotion_exceptions", []),
        field_name="python_property_promotion_exceptions",
        forbid_hash=False,
    )
    py_prop_entries = [
        PythonPropertyPromotionExceptionEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_py_prop_pairs
    ]

    raw_py_narrowing_pairs, _ = _parse_symbol_rationale_entries(
        data.get("python_narrowing_exceptions", []),
        field_name="python_narrowing_exceptions",
    )
    py_narrowing_entries = [
        PythonNarrowingExceptionEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_py_narrowing_pairs
    ]

    java_narrowing_entries = _parse_java_narrowing_exceptions(
        data.get("java_narrowing_exceptions", [])
    )

    raw_py_param_narrowing_pairs, _ = _parse_symbol_rationale_entries(
        data.get("python_param_narrowing_exceptions", []),
        field_name="python_param_narrowing_exceptions",
    )
    py_param_narrowing_entries = [
        PythonParamNarrowingExceptionEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_py_param_narrowing_pairs
    ]

    return CompatPolicy(
        schema_version=schema_version,
        extensible_sealed_types=tuple(sealed_entries),
        closed_sealed_types=tuple(closed_entries),
        cubism_narrowing_exceptions=tuple(narrowing_entries),
        python_stub_exceptions=tuple(py_stub_entries),
        python_constant_exceptions=tuple(py_const_entries),
        python_property_promotion_exceptions=tuple(py_prop_entries),
        python_narrowing_exceptions=tuple(py_narrowing_entries),
        java_narrowing_exceptions=tuple(java_narrowing_entries),
        python_param_narrowing_exceptions=tuple(py_param_narrowing_entries),
    )


def load_compat_policy(path: Path) -> CompatPolicy:
    """Read, parse, and validate a compatibility governance policy JSON file from disk."""
    try:
        raw_text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise CompatPolicyError(f"failed to read compat policy {path}: {exc}") from exc
    try:
        data = json.loads(raw_text)
    except json.JSONDecodeError as exc:
        raise CompatPolicyError(f"failed to parse JSON in compat policy {path}: {exc}") from exc
    return parse_compat_policy(data)


def load_reviewed_cubism_versions(path: Path) -> tuple[str, ...]:
    """Read reviewed Cubism Editor versions from ``compatibility/cubism/reviewed-releases.json``."""
    try:
        raw_text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise CompatPolicyError(f"failed to read reviewed releases {path}: {exc}") from exc
    try:
        data = json.loads(raw_text)
    except json.JSONDecodeError as exc:
        raise CompatPolicyError(f"failed to parse JSON in reviewed releases {path}: {exc}") from exc
    if not isinstance(data, dict):
        raise CompatPolicyError(f"reviewed releases {path} root must be a JSON object")
    fmt = data.get("format")
    if fmt != REVIEWED_RELEASES_FORMAT:
        raise CompatPolicyError(
            f"unsupported reviewed releases format {fmt!r} in {path} (expected {REVIEWED_RELEASES_FORMAT!r})"
        )
    raw_releases = data.get("releases")
    if not isinstance(raw_releases, list) or not raw_releases:
        raise CompatPolicyError(
            f"reviewed releases {path} 'releases' must be a non-empty JSON array"
        )
    versions: list[str] = []
    seen: set[str] = set()
    for idx, item in enumerate(raw_releases):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"reviewed releases {path} releases[{idx}] must be a JSON object"
            )
        version = item.get("version")
        if (
            not isinstance(version, str)
            or version != version.strip()
            or not _is_well_formed_cubism_version(version)
        ):
            raise CompatPolicyError(
                f"reviewed releases {path} releases[{idx}] has invalid version {version!r}"
            )
        if version in seen:
            raise CompatPolicyError(f"duplicate version {version!r} in reviewed releases {path}")
        seen.add(version)
        versions.append(version)
    return tuple(sorted(versions, key=cubism_version_key))
