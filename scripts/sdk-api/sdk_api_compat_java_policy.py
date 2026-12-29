"""Compatibility policy and retirement manifest parsing, validation, and caller lookup."""

from __future__ import annotations

import json
import re
import sys
from collections.abc import Iterable
from pathlib import Path
from typing import Any, TypeGuard

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from sdk_api_compat_java_models import (
    _SKIPPED_PLUGIN_DIRS,
    COMPAT_POLICY_SCHEMA_VERSION,
    CUBISM_NARROWING_KINDS,
    RETIREMENT_KINDS,
    RETIREMENT_MANIFEST_SCHEMA_VERSION,
    REVIEWED_RELEASES_FORMAT,
    ClosedSealedTypeEntry,
    CompatibilityViolation,
    CompatPolicy,
    CompatPolicyError,
    CubismNarrowingExceptionEntry,
    ExtensibleSealedTypeEntry,
    JavaApiSurface,
    JavaClassRecord,
    JavaNarrowingExceptionEntry,
    PythonConstantExceptionEntry,
    PythonNarrowingExceptionEntry,
    PythonParamNarrowingExceptionEntry,
    PythonPropertyPromotionExceptionEntry,
    PythonStubExceptionEntry,
    RetirementEntry,
    RetirementManifest,
    RetirementManifestError,
    _parse_semver,
)
from turboism_dev.java_source import strip_java_comments_and_strings as strip_java_noise
from turboism_dev.versions import GENERIC_VERSION, cubism_version_key


def _is_well_formed_cubism_version(version: str) -> bool:
    return isinstance(version, str) and GENERIC_VERSION.fullmatch(version.strip()) is not None


def _parse_sealed_policy_entries(
    raw_items: Any,
    *,
    field_name: str,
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
        if "#" in symbol:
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

    raw_sealed_pairs, seen_extensible = _parse_sealed_policy_entries(
        data.get("extensible_sealed_types"),
        field_name="extensible_sealed_types",
    )
    sealed_entries = [
        ExtensibleSealedTypeEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_sealed_pairs
    ]

    raw_closed_pairs, seen_closed = _parse_sealed_policy_entries(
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

    raw_narrowing = data.get("cubism_narrowing_exceptions")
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

    raw_py_stub_exceptions = data.get("python_stub_exceptions", [])
    if not isinstance(raw_py_stub_exceptions, list):
        raise CompatPolicyError("compat policy 'python_stub_exceptions' must be a JSON array")

    py_stub_entries: list[PythonStubExceptionEntry] = []
    seen_py_stub: set[str] = set()
    allowed_py_stub_keys = {"symbol", "rationale"}
    for idx, item in enumerate(raw_py_stub_exceptions):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"compat policy python_stub_exceptions[{idx}] must be a JSON object"
            )
        unknown_keys = sorted(set(item.keys()) - allowed_py_stub_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy python_stub_exceptions[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy python_stub_exceptions[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        if symbol in seen_py_stub:
            raise CompatPolicyError(
                f"duplicate symbol {symbol!r} in compat policy python_stub_exceptions"
            )
        seen_py_stub.add(symbol)

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy python_stub_exceptions[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )
        py_stub_entries.append(PythonStubExceptionEntry(symbol=symbol, rationale=rationale.strip()))

    raw_py_const_exceptions = data.get("python_constant_exceptions", [])
    if not isinstance(raw_py_const_exceptions, list):
        raise CompatPolicyError("compat policy 'python_constant_exceptions' must be a JSON array")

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

    raw_py_prop_exceptions = data.get("python_property_promotion_exceptions", [])
    if not isinstance(raw_py_prop_exceptions, list):
        raise CompatPolicyError(
            "compat policy 'python_property_promotion_exceptions' must be a JSON array"
        )

    py_prop_entries: list[PythonPropertyPromotionExceptionEntry] = []
    seen_py_prop: set[str] = set()
    allowed_py_prop_keys = {"symbol", "rationale"}
    for idx, item in enumerate(raw_py_prop_exceptions):
        if not isinstance(item, dict):
            raise CompatPolicyError(
                f"compat policy python_property_promotion_exceptions[{idx}] must be a JSON object"
            )
        unknown_keys = sorted(set(item.keys()) - allowed_py_prop_keys)
        if unknown_keys:
            raise CompatPolicyError(
                f"compat policy python_property_promotion_exceptions[{idx}] contains unknown key(s): {unknown_keys}"
            )
        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise CompatPolicyError(
                f"compat policy python_property_promotion_exceptions[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        if symbol in seen_py_prop:
            raise CompatPolicyError(
                f"duplicate symbol {symbol!r} in compat policy python_property_promotion_exceptions"
            )
        seen_py_prop.add(symbol)

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise CompatPolicyError(
                f"compat policy python_property_promotion_exceptions[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )
        py_prop_entries.append(
            PythonPropertyPromotionExceptionEntry(symbol=symbol, rationale=rationale.strip())
        )

    raw_py_narrowing_pairs, _ = _parse_sealed_policy_entries(
        data.get("python_narrowing_exceptions", []),
        field_name="python_narrowing_exceptions",
    )
    py_narrowing_entries = [
        PythonNarrowingExceptionEntry(symbol=symbol, rationale=rationale)
        for symbol, rationale in raw_py_narrowing_pairs
    ]

    raw_java_narrowing = data.get("java_narrowing_exceptions", [])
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

    raw_py_param_narrowing_pairs, _ = _parse_sealed_policy_entries(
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


def _is_sealed_lifecycle_event_type(cls: JavaClassRecord) -> bool:
    if "sealed" not in cls.flags:
        return False
    simple_name = cls.display_name.rsplit(".", 1)[-1].rsplit("$", 1)[-1]
    return simple_name.endswith("LifecycleEvent")


def validate_compat_policy(
    policy: CompatPolicy,
    current: JavaApiSurface,
    *,
    baselines: Iterable[JavaApiSurface] | None = None,
    policy_path_label: str = "sdk/api-contracts/compat-policy.json",
) -> list[CompatibilityViolation]:
    """Validate compat policy entries against the current (and optional baseline) Java SDK surfaces."""
    violations: list[CompatibilityViolation] = []
    baseline_list = list(baselines) if baselines is not None else []
    classes_by_display = {cls.display_name: cls for cls in current.classes.values()}

    extensible_symbols: set[str] = set()
    closed_symbols: set[str] = set()

    for field_name, entries, seen_set in (
        ("extensible_sealed_types", policy.extensible_sealed_types, extensible_symbols),
        ("closed_sealed_types", policy.closed_sealed_types, closed_symbols),
    ):
        for entry in entries:
            if entry.symbol in seen_set:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_COMPAT_POLICY_INVALID",
                        symbol=entry.symbol,
                        message=f"duplicate symbol '{entry.symbol}' in {field_name}",
                        remediation=f"Remove the duplicate '{entry.symbol}' entry from {field_name} in {policy_path_label}.",
                    )
                )
                continue
            seen_set.add(entry.symbol)
            cls = classes_by_display.get(entry.symbol)
            if cls is None:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_COMPAT_POLICY_INVALID",
                        symbol=entry.symbol,
                        message=(
                            f"{field_name} entry references a symbol that does not exist in "
                            "the current Java SDK surface"
                        ),
                        remediation=(
                            f"Remove the stale '{entry.symbol}' entry or fix its symbol name in "
                            f"{policy_path_label}."
                        ),
                    )
                )
                continue
            if "sealed" not in cls.flags:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_COMPAT_POLICY_INVALID",
                        symbol=entry.symbol,
                        message=(
                            f"{field_name} entry references a type that is not 'sealed' in "
                            "the current Java SDK surface"
                        ),
                        remediation=(
                            f"Remove '{entry.symbol}' from {field_name} in {policy_path_label}."
                        ),
                    )
                )

    for symbol in sorted(extensible_symbols & closed_symbols):
        violations.append(
            CompatibilityViolation(
                surface="java",
                code="JAVA_COMPAT_POLICY_INVALID",
                symbol=symbol,
                message=(
                    "sealed type is listed in both extensible_sealed_types and closed_sealed_types"
                ),
                remediation=(
                    f"Keep '{symbol}' in exactly one of extensible_sealed_types or "
                    f"closed_sealed_types in {policy_path_label}."
                ),
            )
        )

    classified_sealed = extensible_symbols | closed_symbols
    for cls in sorted(current.classes.values(), key=lambda c: c.display_name):
        if _is_sealed_lifecycle_event_type(cls) and cls.display_name not in classified_sealed:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=cls.display_name,
                    message=(
                        "public sealed *LifecycleEvent type is not classified in "
                        "extensible_sealed_types or closed_sealed_types"
                    ),
                    remediation=(
                        f"Explicitly classify '{cls.display_name}' with a rationale under either "
                        f"'extensible_sealed_types' (if new variants may be added) or "
                        f"'closed_sealed_types' (if exhaustive switch is guaranteed) in {policy_path_label}."
                    ),
                )
            )

    for narrowing_entry in policy.cubism_narrowing_exceptions:
        exists_in_current = _surface_contains_symbol(
            current, narrowing_entry.symbol, narrowing_entry.kind
        )
        if not exists_in_current:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=narrowing_entry.symbol,
                    message=(
                        f"cubism_narrowing_exceptions entry ({narrowing_entry.kind}) references a symbol that "
                        "does not exist in the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{narrowing_entry.symbol}' entry or fix its symbol name in "
                        f"{policy_path_label}."
                    ),
                )
            )
            continue
        if baseline_list and not any(
            _surface_contains_symbol(surface, narrowing_entry.symbol, narrowing_entry.kind)
            for surface in baseline_list
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=narrowing_entry.symbol,
                    message=(
                        f"cubism_narrowing_exceptions entry ({narrowing_entry.kind}) does not exist in any "
                        "resolved baseline surface"
                    ),
                    remediation=(
                        f"Remove the obsolete '{narrowing_entry.symbol}' entry from {policy_path_label}."
                    ),
                )
            )

    current_methods_by_display = {m.display_name for m in current.methods.values()}
    current_rc_by_display = {rc.display_name for rc in current.record_components.values()}
    for java_narrowing_entry in policy.java_narrowing_exceptions:
        owner_display = (
            java_narrowing_entry.symbol.split("#", 1)[0]
            if java_narrowing_entry.kind in ("method", "constructor")
            else java_narrowing_entry.symbol.rsplit(".", 1)[0]
        )
        if owner_display not in classes_by_display:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=java_narrowing_entry.symbol,
                    message=(
                        "java_narrowing_exceptions entry does not refer to a known class in "
                        "the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{java_narrowing_entry.symbol}' in "
                        f"java_narrowing_exceptions in {policy_path_label}."
                    ),
                )
            )
            continue
        still_present = (
            java_narrowing_entry.symbol in current_rc_by_display
            if java_narrowing_entry.kind == "record_component"
            else java_narrowing_entry.symbol in current_methods_by_display
        )
        if still_present:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=java_narrowing_entry.symbol,
                    message=(
                        "java_narrowing_exceptions entry still exists on the target class in "
                        "the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{java_narrowing_entry.symbol}' entry from "
                        f"java_narrowing_exceptions in {policy_path_label}."
                    ),
                )
            )

    return violations


def _is_strict_int(value: Any) -> TypeGuard[int]:
    return isinstance(value, int) and not isinstance(value, bool)


def _validate_retirement_symbol(symbol: str, kind: str) -> None:
    if kind == "constructor":
        if "#<init>" not in symbol:
            raise RetirementManifestError(
                f"retirement entry for constructor must contain '#<init>': {symbol!r}"
            )
    elif kind == "method":
        if "#" not in symbol or "#<init>" in symbol:
            raise RetirementManifestError(
                f"retirement entry for method must use 'Owner#name(desc)ret' format: {symbol!r}"
            )
    elif kind in ("field", "record_component"):
        if "#" in symbol or "." not in symbol:
            raise RetirementManifestError(
                f"retirement entry for {kind} must use 'Owner.name' format: {symbol!r}"
            )
    elif kind == "type":
        if "#" in symbol:
            raise RetirementManifestError(
                f"retirement entry for type must not contain '#': {symbol!r}"
            )


def parse_retirement_manifest(data: Any) -> RetirementManifest:
    """Validate and parse a decoded JSON retirement manifest object."""
    if not isinstance(data, dict):
        raise RetirementManifestError("retirement manifest root must be a JSON object")

    schema_version = data.get("schema_version")
    if not _is_strict_int(schema_version) or schema_version != RETIREMENT_MANIFEST_SCHEMA_VERSION:
        raise RetirementManifestError(
            f"unsupported retirement manifest schema_version {schema_version!r} "
            f"(expected {RETIREMENT_MANIFEST_SCHEMA_VERSION})"
        )

    manifest_check_callers = data.get("check_plugin_callers", True)
    if not isinstance(manifest_check_callers, bool):
        raise RetirementManifestError(
            "retirement manifest 'check_plugin_callers' must be a boolean"
        )

    raw_entries = data.get("entries")
    if not isinstance(raw_entries, list):
        raise RetirementManifestError("retirement manifest 'entries' must be a JSON array")

    entries: list[RetirementEntry] = []
    seen_symbols: set[str] = set()
    for idx, item in enumerate(raw_entries):
        if not isinstance(item, dict):
            raise RetirementManifestError(f"retirement manifest entry[{idx}] must be a JSON object")

        symbol = item.get("symbol")
        if not isinstance(symbol, str) or not symbol.strip() or symbol != symbol.strip():
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] 'symbol' must be a non-empty trimmed string"
            )
        if symbol in seen_symbols:
            raise RetirementManifestError(
                f"duplicate symbol {symbol!r} in retirement manifest entries"
            )
        seen_symbols.add(symbol)

        kind = item.get("kind")
        if not isinstance(kind, str) or kind not in RETIREMENT_KINDS:
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] ({symbol!r}) has invalid kind {kind!r}; "
                f"expected one of {sorted(RETIREMENT_KINDS)}"
            )
        _validate_retirement_symbol(symbol, kind)

        remove_in_major = item.get("remove_in_major")
        if not _is_strict_int(remove_in_major) or remove_in_major <= 0:
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] ({symbol!r}) 'remove_in_major' must be an "
                f"integer > 0, got {remove_in_major!r}"
            )

        replacement = item.get("replacement")
        if not isinstance(replacement, str) or not replacement.strip():
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] ({symbol!r}) 'replacement' must be a non-empty string"
            )

        rationale = item.get("rationale")
        if not isinstance(rationale, str) or not rationale.strip():
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] ({symbol!r}) 'rationale' must be a non-empty string"
            )

        entry_check_callers = item.get("check_plugin_callers", manifest_check_callers)
        if not isinstance(entry_check_callers, bool):
            raise RetirementManifestError(
                f"retirement manifest entry[{idx}] ({symbol!r}) 'check_plugin_callers' must be a boolean"
            )

        entries.append(
            RetirementEntry(
                symbol=symbol,
                kind=kind,
                remove_in_major=remove_in_major,
                replacement=replacement.strip(),
                rationale=rationale.strip(),
                check_plugin_callers=entry_check_callers,
            )
        )

    return RetirementManifest(
        schema_version=schema_version,
        entries=tuple(entries),
        check_plugin_callers=manifest_check_callers,
    )


def load_retirement_manifest(path: Path) -> RetirementManifest:
    """Read, parse, and validate a retirement manifest JSON file from disk."""
    try:
        raw_text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise RetirementManifestError(f"failed to read retirement manifest {path}: {exc}") from exc
    try:
        data = json.loads(raw_text)
    except json.JSONDecodeError as exc:
        raise RetirementManifestError(
            f"failed to parse JSON in retirement manifest {path}: {exc}"
        ) from exc
    return parse_retirement_manifest(data)


def _surface_contains_symbol(surface: JavaApiSurface, symbol: str, kind: str) -> bool:
    if kind == "type":
        return any(cls.display_name == symbol for cls in surface.classes.values())
    if kind == "field":
        return any(fld.display_name == symbol for fld in surface.fields.values())
    if kind == "record_component":
        return any(comp.display_name == symbol for comp in surface.record_components.values())
    if kind == "constructor":
        return any(
            meth.is_constructor and meth.display_name == symbol for meth in surface.methods.values()
        )
    if kind == "method":
        return any(
            not meth.is_constructor and meth.display_name == symbol
            for meth in surface.methods.values()
        )
    return False


def validate_retirement_manifest(
    manifest: RetirementManifest,
    baselines: Iterable[tuple[JavaApiSurface, str | None]],
    *,
    current_version: str | None = None,
) -> list[CompatibilityViolation]:
    """Validate manifest entries against all resolved Java baselines and the current version.

    Reports:
      - ``JAVA_RETIREMENT_INVALID_TARGET_MAJOR`` when an entry targets the current (or older)
        major version without any resolved baseline from a strictly lower major version.
      - ``JAVA_RETIREMENT_ENTRY_STALE`` when an entry's symbol no longer exists in any resolved
        baseline surface, prompting timely cleanup of ``sdk/api-contracts/retirements.json``.
    """
    baseline_list = list(baselines)
    if not manifest.entries or not baseline_list:
        return []

    cur_ver = _parse_semver(current_version) if current_version else None
    parsed_baseline_vers = [
        ver
        for _surface, raw_ver in baseline_list
        if raw_ver is not None and (ver := _parse_semver(raw_ver)) is not None
    ]

    violations: list[CompatibilityViolation] = []
    for entry in manifest.entries:
        if cur_ver is not None and entry.remove_in_major <= cur_ver[0]:
            has_older_major_baseline = any(b_ver[0] < cur_ver[0] for b_ver in parsed_baseline_vers)
            if not has_older_major_baseline:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_RETIREMENT_INVALID_TARGET_MAJOR",
                        symbol=entry.symbol,
                        message=(
                            f"retirement entry targets major {entry.remove_in_major}, which points to "
                            f"current or past major of version {current_version} without crossing a major boundary"
                        ),
                        remediation=(
                            f"Set remove_in_major to a future major version (> {cur_ver[0]}) or remove "
                            "this entry from sdk/api-contracts/retirements.json."
                        ),
                    )
                )

        if not any(
            _surface_contains_symbol(surface, entry.symbol, entry.kind)
            for surface, _raw_ver in baseline_list
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RETIREMENT_ENTRY_STALE",
                    symbol=entry.symbol,
                    message=(
                        "retirement manifest entry no longer exists in any resolved baseline surface"
                    ),
                    remediation=(
                        f"Remove the obsolete '{entry.symbol}' entry from sdk/api-contracts/retirements.json."
                    ),
                )
            )

    return violations


def _iter_plugin_java_files(plugins_dir: Path) -> list[Path]:
    if not plugins_dir.is_dir():
        return []
    files: list[Path] = []
    for path in sorted(plugins_dir.rglob("*.java")):
        if any(part in _SKIPPED_PLUGIN_DIRS for part in path.relative_to(plugins_dir).parts):
            continue
        files.append(path)
    return files


def _source_references_entry(stripped: str, entry: RetirementEntry) -> bool:
    if entry.kind == "type":
        pkg_name = entry.symbol.rsplit(".", 1)[0] if "." in entry.symbol else ""
        simple_name = entry.symbol.rsplit(".", 1)[-1].rsplit("$", 1)[-1]
        if pkg_name and pkg_name not in stripped:
            return False
        return re.search(rf"\b{re.escape(simple_name)}\b", stripped) is not None

    if entry.kind == "method":
        owner_part, member_part = entry.symbol.split("#", 1)
        method_name = member_part.split("(", 1)[0]
        owner_simple = owner_part.rsplit(".", 1)[-1].rsplit("$", 1)[-1]
        if re.search(rf"(?:\.|::)\s*{re.escape(method_name)}\b", stripped) is not None:
            return True
        return (
            re.search(rf"\b{re.escape(owner_simple)}\b", stripped) is not None
            and re.search(rf"\b{re.escape(method_name)}\s*\(", stripped) is not None
        )

    if entry.kind == "constructor":
        owner_part = entry.symbol.split("#", 1)[0]
        pkg_name = owner_part.rsplit(".", 1)[0] if "." in owner_part else ""
        owner_simple = owner_part.rsplit(".", 1)[-1].rsplit("$", 1)[-1]
        if pkg_name and pkg_name not in stripped:
            return False
        if (
            re.search(
                rf"\bnew\s+(?:[A-Za-z0-9_$.]+\.)?{re.escape(owner_simple)}\s*(?:<[^>]*>)?\s*\(",
                stripped,
            )
            is not None
        ):
            return True
        if re.search(rf"\b{re.escape(owner_simple)}\s*::\s*new\b", stripped) is not None:
            return True
        return (
            re.search(
                rf"\bextends\s+(?:[A-Za-z0-9_$.]+\.)?{re.escape(owner_simple)}\b",
                stripped,
            )
            is not None
        )

    if entry.kind in ("field", "record_component"):
        _owner_part, member_name = entry.symbol.rsplit(".", 1)
        return re.search(rf"(?:\.|::)\s*{re.escape(member_name)}\b", stripped) is not None

    return False


def find_plugin_callers(
    plugins_dir: Path,
    entry: RetirementEntry,
    *,
    _cache: dict[Path, str] | None = None,
) -> list[str]:
    """Return sorted relative paths of Java files under ``plugins_dir`` referencing ``entry``."""
    if not plugins_dir.is_dir():
        return []
    matches: list[str] = []
    for java_file in _iter_plugin_java_files(plugins_dir):
        if _cache is not None and java_file in _cache:
            stripped = _cache[java_file]
        else:
            stripped = strip_java_noise(java_file.read_text(encoding="utf-8"))
            if _cache is not None:
                _cache[java_file] = stripped
        if _source_references_entry(stripped, entry):
            matches.append(java_file.relative_to(plugins_dir).as_posix())
    return matches
