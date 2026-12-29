"""Java SDK binary and source backward-compatibility checker.

Compares a baseline canonical SDK API dump (as produced by ``sdk_api_baseline_cli.py dump`` and
committed in ``sdk/api-contracts/current.txt``) against a current canonical dump, reporting
structured breaking-change violations with actionable remediation hints while permitting safe
additive changes and ``@Deprecated`` backward-compatible shims.
"""

from __future__ import annotations

import json
import re
from collections.abc import Iterable
from dataclasses import dataclass
from pathlib import Path
from typing import Any

try:
    from turboism_dev.java_source import strip_java_noise
except ImportError:  # pragma: no cover - fallback when invoked without scripts/ on sys.path
    _JAVA_NOISE_FALLBACK = re.compile(
        r"//[^\n]*|/\*.*?\*/|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\])*'",
        re.DOTALL,
    )

    def strip_java_noise(text: str) -> str:
        def _repl(match: re.Match[str]) -> str:
            return "".join("\n" if ch == "\n" else " " for ch in match.group(0))

        return _JAVA_NOISE_FALLBACK.sub(_repl, text)


try:
    from turboism_dev.versions import GENERIC_VERSION, cubism_version_key
except ImportError:  # pragma: no cover - fallback when invoked without scripts/ on sys.path
    GENERIC_VERSION = re.compile(r"^\d+(?:\.\d+)+$")

    def cubism_version_key(version: str) -> tuple[int, ...]:
        return tuple(int(component) for component in version.strip().split("."))


VISIBILITY_RANK = {
    "private": 0,
    "package": 1,
    "protected": 2,
    "public": 3,
}

TYPE_KIND_FLAGS = frozenset({"interface", "enum", "annotation", "record"})
DEPRECATED_DESCRIPTOR = "Ljava/lang/Deprecated;"
CUBISM_EDITOR_DESCRIPTOR = "Ldev/turboism/sdk/CubismEditor;"
TARGET_DESCRIPTOR = "Ljava/lang/annotation/Target;"
RETENTION_DESCRIPTOR = "Ljava/lang/annotation/Retention;"
RETENTION_POLICY_RANK = {
    "SOURCE": 0,
    "CLASS": 1,
    "RUNTIME": 2,
}
SEMVER_RE = re.compile(r"^(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)$")
MIN_DEPRECATION_MINOR_WINDOW = 1
RETIREMENT_MANIFEST_SCHEMA_VERSION = 1
RETIREMENT_KINDS = frozenset({"type", "field", "method", "constructor", "record_component"})
COMPAT_POLICY_SCHEMA_VERSION = 1
CUBISM_NARROWING_KINDS = frozenset({"type", "field", "method", "constructor", "record_component"})
REVIEWED_RELEASES_FORMAT = "turboism.reviewed-releases/v1"
_SKIPPED_PLUGIN_DIRS = frozenset({"build", ".gradle", ".git"})


class RetirementManifestError(ValueError):
    """Raised when a versioned SDK API retirement manifest is malformed or invalid."""


class CompatPolicyError(ValueError):
    """Raised when a versioned SDK API compatibility policy or reviewed releases file is invalid."""


@dataclass(frozen=True)
class ExtensibleSealedTypeEntry:
    """One public ``sealed`` SDK type explicitly allowed to add ``permitted`` subclasses."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class ClosedSealedTypeEntry:
    """One public ``sealed`` SDK type explicitly classified as closed (exhaustive switch safe)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class CubismNarrowingExceptionEntry:
    """One audited ``@CubismEditor`` support narrowing exception."""

    symbol: str
    kind: str  # one of CUBISM_NARROWING_KINDS
    removed_versions: frozenset[str]
    rationale: str
    allow_bound_narrowing: bool = False


@dataclass(frozen=True)
class PythonStubExceptionEntry:
    """One audited Python ``.py``/``.pyi`` stub divergence exception."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class PythonConstantExceptionEntry:
    """One audited Python module constant value transition exception."""

    symbol: str
    from_value: Any
    rationale: str
    to_value: Any = None
    to_non_literal: bool = False


@dataclass(frozen=True)
class PythonPropertyPromotionExceptionEntry:
    """One audited Python zero-arg ``method -> @property`` promotion exception."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class JavaNarrowingExceptionEntry:
    """One audited Java SDK surface narrowing exception (e.g. replacing mismatched native options)."""

    symbol: str
    kind: str  # one of {"method", "constructor", "record_component"}
    rationale: str


@dataclass(frozen=True)
class PythonNarrowingExceptionEntry:
    """One audited Python SDK surface narrowing exception (e.g. moving misplaced base methods)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class PythonParamNarrowingExceptionEntry:
    """One audited Python parameter narrowing exception (narrowing an untyped ``Any`` fallback)."""

    symbol: str
    rationale: str


@dataclass(frozen=True)
class CompatPolicy:
    """Parsed versioned SDK compatibility governance policy (``sdk/api-contracts/compat-policy.json``)."""

    schema_version: int = COMPAT_POLICY_SCHEMA_VERSION
    extensible_sealed_types: tuple[ExtensibleSealedTypeEntry, ...] = ()
    closed_sealed_types: tuple[ClosedSealedTypeEntry, ...] = ()
    cubism_narrowing_exceptions: tuple[CubismNarrowingExceptionEntry, ...] = ()
    python_stub_exceptions: tuple[PythonStubExceptionEntry, ...] = ()
    python_constant_exceptions: tuple[PythonConstantExceptionEntry, ...] = ()
    python_property_promotion_exceptions: tuple[PythonPropertyPromotionExceptionEntry, ...] = ()
    python_narrowing_exceptions: tuple[PythonNarrowingExceptionEntry, ...] = ()
    java_narrowing_exceptions: tuple[JavaNarrowingExceptionEntry, ...] = ()
    python_param_narrowing_exceptions: tuple[PythonParamNarrowingExceptionEntry, ...] = ()

    def is_extensible_sealed_type(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.extensible_sealed_types)

    def is_closed_sealed_type(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.closed_sealed_types)

    def find_cubism_narrowing_exception(
        self, symbol: str, kind: str
    ) -> CubismNarrowingExceptionEntry | None:
        for entry in self.cubism_narrowing_exceptions:
            if entry.symbol == symbol and entry.kind == kind:
                return entry
        return None

    def is_python_stub_exception(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.python_stub_exceptions)

    def find_python_constant_exception(self, symbol: str) -> PythonConstantExceptionEntry | None:
        for entry in self.python_constant_exceptions:
            if entry.symbol == symbol:
                return entry
        return None

    def is_python_property_promotion_exception(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.python_property_promotion_exceptions)

    def is_python_narrowing_exception(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.python_narrowing_exceptions)

    def is_java_narrowing_exception(self, symbol: str, kind: str) -> bool:
        return any(
            entry.symbol == symbol and entry.kind == kind
            for entry in self.java_narrowing_exceptions
        )

    def is_python_param_narrowing_exception(self, symbol: str) -> bool:
        return any(entry.symbol == symbol for entry in self.python_param_narrowing_exceptions)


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

    for entry in policy.cubism_narrowing_exceptions:
        exists_in_current = _surface_contains_symbol(current, entry.symbol, entry.kind)
        if not exists_in_current:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        f"cubism_narrowing_exceptions entry ({entry.kind}) references a symbol that "
                        "does not exist in the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry or fix its symbol name in "
                        f"{policy_path_label}."
                    ),
                )
            )
            continue
        if baseline_list and not any(
            _surface_contains_symbol(surface, entry.symbol, entry.kind) for surface in baseline_list
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        f"cubism_narrowing_exceptions entry ({entry.kind}) does not exist in any "
                        "resolved baseline surface"
                    ),
                    remediation=(
                        f"Remove the obsolete '{entry.symbol}' entry from {policy_path_label}."
                    ),
                )
            )

    current_methods_by_display = {m.display_name for m in current.methods.values()}
    current_rc_by_display = {rc.display_name for rc in current.record_components.values()}
    for entry in policy.java_narrowing_exceptions:
        owner_display = (
            entry.symbol.split("#", 1)[0]
            if entry.kind in ("method", "constructor")
            else entry.symbol.rsplit(".", 1)[0]
        )
        if owner_display not in classes_by_display:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "java_narrowing_exceptions entry does not refer to a known class in "
                        "the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{entry.symbol}' in java_narrowing_exceptions in "
                        f"{policy_path_label}."
                    ),
                )
            )
            continue
        still_present = (
            entry.symbol in current_rc_by_display
            if entry.kind == "record_component"
            else entry.symbol in current_methods_by_display
        )
        if still_present:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "java_narrowing_exceptions entry still exists on the target class in "
                        "the current Java SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry from "
                        f"java_narrowing_exceptions in {policy_path_label}."
                    ),
                )
            )

    return violations


@dataclass(frozen=True)
class RetirementEntry:
    """One explicitly approved major-version Java SDK symbol retirement."""

    symbol: str
    kind: str
    remove_in_major: int
    replacement: str
    rationale: str
    check_plugin_callers: bool = True


@dataclass(frozen=True)
class RetirementManifest:
    """Parsed versioned Java SDK retirement manifest (``sdk/api-contracts/retirements.json``)."""

    schema_version: int = RETIREMENT_MANIFEST_SCHEMA_VERSION
    entries: tuple[RetirementEntry, ...] = ()
    check_plugin_callers: bool = True

    def find(self, symbol: str, kind: str) -> RetirementEntry | None:
        for entry in self.entries:
            if entry.symbol == symbol and entry.kind == kind:
                return entry
        return None


def _is_strict_int(value: Any) -> bool:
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


@dataclass(frozen=True)
class DeprecatedInfo:
    """Decoded ``@java.lang.Deprecated`` metadata from a canonical SDK surface line."""

    since: str = ""
    for_removal: bool = False


@dataclass(frozen=True)
class CubismEditorInfo:
    """Decoded ``@dev.turboism.sdk.CubismEditor`` metadata from a canonical SDK surface line."""

    value: tuple[str, ...] = ()
    from_version: str = ""
    to_version: str = ""
    exclude: tuple[str, ...] = ()

    @property
    def is_restrictive(self) -> bool:
        return bool(self.value or self.from_version or self.to_version or self.exclude)


@dataclass(frozen=True)
class EffectiveCubismAvailability:
    """Resolved effective ``@CubismEditor`` availability for a public SDK type or method."""

    supported_reviewed: frozenset[str]
    is_exact: bool
    exact_versions: frozenset[str]
    lower_bound: str | None  # None means unbounded below (-inf) when not is_exact
    upper_bound: str | None  # None means unbounded above (+inf) when not is_exact
    excluded: frozenset[str]
    is_empty: bool = False

    def permits_version(self, version: str) -> bool:
        if self.is_empty or version in self.excluded:
            return False
        if self.is_exact:
            return version in self.exact_versions
        key = cubism_version_key(version)
        if self.lower_bound is not None and key < cubism_version_key(self.lower_bound):
            return False
        if self.upper_bound is not None and key > cubism_version_key(self.upper_bound):
            return False
        return True


@dataclass(frozen=True)
class CompatibilityViolation:
    """One detected breaking change in the public Java or Python SDK API surface."""

    surface: str  # "java" or "python"
    code: str
    symbol: str
    message: str
    remediation: str

    def format_line(self) -> str:
        return f"[{self.surface}:{self.code}] {self.symbol}: {self.message}\n    Fix: {self.remediation}"


@dataclass(frozen=True)
class JavaClassRecord:
    name: str
    flags: frozenset[str]
    super_name: str
    interfaces: tuple[str, ...]
    signature: str
    permitted: tuple[str, ...]
    annotations: str

    @property
    def display_name(self) -> str:
        return self.name.replace("/", ".")

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaFieldRecord:
    owner: str
    name: str
    descriptor: str
    flags: frozenset[str]
    signature: str
    constant: str
    enum_ordinal: str
    annotations: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}.{self.name}"

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)


@dataclass(frozen=True)
class JavaMethodRecord:
    owner: str
    name: str
    descriptor: str
    flags: frozenset[str]
    signature: str
    throws: tuple[str, ...]
    parameters: str
    annotations: str
    parameter_annotations: str
    annotation_default: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}#{self.name}{self.descriptor}"

    @property
    def visibility(self) -> str:
        return _visibility_of(self.flags)

    @property
    def is_constructor(self) -> bool:
        return self.name == "<init>"


@dataclass(frozen=True)
class JavaRecordComponentRecord:
    owner: str
    name: str
    descriptor: str
    signature: str
    index: int
    annotations: str

    @property
    def display_name(self) -> str:
        return f"{self.owner.replace('/', '.')}.{self.name}"


@dataclass(frozen=True)
class JavaApiSurface:
    classes: dict[str, JavaClassRecord]
    fields: dict[tuple[str, str], JavaFieldRecord]
    methods: dict[tuple[str, str, str], JavaMethodRecord]
    record_components: dict[tuple[str, str], JavaRecordComponentRecord]

    def methods_of(self, owner: str) -> list[JavaMethodRecord]:
        return [m for (m_owner, _n, _d), m in self.methods.items() if m_owner == owner]

    def methods_by_owner_name(self, owner: str, name: str) -> list[JavaMethodRecord]:
        return [
            m
            for (m_owner, m_name, _d), m in self.methods.items()
            if m_owner == owner and m_name == name
        ]

    def supertypes_of(self, class_name: str) -> set[str]:
        """Return all transitive superclasses and superinterfaces reachable from ``class_name``."""
        visited: set[str] = set()
        stack: list[str] = [class_name]
        while stack:
            current = stack.pop()
            cls = self.classes.get(current)
            if cls is None:
                continue
            parents: list[str] = []
            if cls.super_name and cls.super_name != "-":
                parents.append(cls.super_name)
            parents.extend(cls.interfaces)
            for parent in parents:
                if parent not in visited:
                    visited.add(parent)
                    stack.append(parent)
        return visited

    def superclasses_of(self, class_name: str) -> set[str]:
        """Return all transitive superclasses reachable from ``class_name``."""
        visited: set[str] = set()
        current = class_name
        while current in self.classes:
            parent = self.classes[current].super_name
            if not parent or parent == "-" or parent in visited:
                break
            visited.add(parent)
            current = parent
        return visited


def _visibility_of(flags: frozenset[str]) -> str:
    for level in ("public", "protected", "private"):
        if level in flags:
            return level
    return "package"


def decode_encoded_list(raw: str) -> tuple[str, ...]:
    """Decode ``list:<count>:[<len>:<item>,...]`` produced by ``sdk_api_baseline_common.encode_list``."""
    if not raw.startswith("list:"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    rest = raw[len("list:") :]
    count_str, sep, body = rest.partition(":")
    if not sep or not body.startswith("[") or not body.endswith("]"):
        raise ValueError(f"Malformed encoded list: {raw!r}")
    expected_count = int(count_str)
    inner = body[1:-1]
    if expected_count == 0:
        if inner:
            raise ValueError(f"Non-empty body for zero-length encoded list: {raw!r}")
        return ()
    items: list[str] = []
    pos = 0
    total = len(inner)
    while pos < total:
        colon = inner.index(":", pos)
        length = int(inner[pos:colon])
        start = colon + 1
        end = start + length
        items.append(inner[start:end])
        pos = end
        if pos < total:
            if inner[pos] != ",":
                raise ValueError(f"Expected ',' at offset {pos} in encoded list: {raw!r}")
            pos += 1
    if len(items) != expected_count:
        raise ValueError(
            f"Encoded list count mismatch: expected {expected_count}, got {len(items)}"
        )
    return tuple(items)


def _parse_kv(parts: list[str]) -> tuple[dict[str, str], list[str]]:
    kv: dict[str, str] = {}
    extras: list[str] = []
    for part in parts:
        if "=" in part:
            key, val = part.split("=", 1)
            kv[key] = val
        else:
            extras.append(part)
    return kv, extras


def _parse_flags(raw: str) -> frozenset[str]:
    if not raw or raw == "package":
        return frozenset()
    return frozenset(flag for flag in raw.split(",") if flag)


def parse_java_surface(text: str) -> JavaApiSurface:
    """Parse canonical Java SDK surface text into a structured ``JavaApiSurface``."""
    classes: dict[str, JavaClassRecord] = {}
    fields: dict[tuple[str, str], JavaFieldRecord] = {}
    methods: dict[tuple[str, str, str], JavaMethodRecord] = {}
    record_components: dict[tuple[str, str], JavaRecordComponentRecord] = {}

    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        parts = line.split("\t")
        kind = parts[0]
        if kind in ("sdk-api-schema", "sdk-api-generator", "package"):
            continue
        kv, extras = _parse_kv(parts[1:])
        if kind == "class":
            cls = JavaClassRecord(
                name=kv["name"],
                flags=_parse_flags(kv.get("flags", "")),
                super_name=kv.get("super", "-"),
                interfaces=decode_encoded_list(kv["interfaces"]) if "interfaces" in kv else (),
                signature=kv.get("signature", "-"),
                permitted=decode_encoded_list(kv["permitted"]) if "permitted" in kv else (),
                annotations=kv.get("annotations", ""),
            )
            classes[cls.name] = cls
        elif kind == "field":
            fld = JavaFieldRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                constant=kv.get("constant", "none"),
                enum_ordinal=kv.get("enum-ordinal", "-"),
                annotations=kv.get("annotations", ""),
            )
            fields[(fld.owner, fld.name)] = fld
        elif kind == "method":
            ann_default = next(
                (item for item in extras if item.startswith("annotation-default:")),
                "annotation-default:none",
            )
            meth = JavaMethodRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                flags=_parse_flags(kv.get("flags", "")),
                signature=kv.get("signature", "-"),
                throws=decode_encoded_list(kv["throws"]) if "throws" in kv else (),
                parameters=kv.get("parameters", ""),
                annotations=kv.get("annotations", ""),
                parameter_annotations=kv.get("parameter-annotations", ""),
                annotation_default=ann_default,
            )
            methods[(meth.owner, meth.name, meth.descriptor)] = meth
        elif kind == "record-component":
            comp = JavaRecordComponentRecord(
                owner=kv["owner"],
                name=kv["name"],
                descriptor=kv["descriptor"],
                signature=kv.get("signature", "-"),
                index=int(kv.get("index", "0")),
                annotations=kv.get("annotations", ""),
            )
            record_components[(comp.owner, comp.name)] = comp

    return JavaApiSurface(
        classes=classes,
        fields=fields,
        methods=methods,
        record_components=record_components,
    )


def decode_encoded_string(raw: str) -> str:
    """Decode ``string:<units>:<XXXX>-...`` produced by ``sdk_api_baseline_common.encode_string``."""
    if not raw.startswith("string:"):
        raise ValueError(f"Malformed encoded string: {raw!r}")
    rest = raw[len("string:") :]
    count_str, sep, body = rest.partition(":")
    if not sep:
        raise ValueError(f"Malformed encoded string: {raw!r}")
    expected_count = int(count_str)
    if expected_count == 0:
        if body:
            raise ValueError(f"Non-empty body for zero-length encoded string: {raw!r}")
        return ""
    units = [int(part, 16) for part in body.split("-")]
    if len(units) != expected_count:
        raise ValueError(
            f"Encoded string length mismatch: expected {expected_count}, got {len(units)}"
        )
    raw_bytes = b"".join(unit.to_bytes(2, "big") for unit in units)
    return raw_bytes.decode("utf-16-be", "surrogatepass")


def parse_deprecated_annotation(raw_annotations: str) -> DeprecatedInfo | None:
    """Extract ``@Deprecated`` metadata from a canonical ``annotations=`` field, or ``None``."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != DEPRECATED_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        since = ""
        for_removal = False
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "since" and enc_val.startswith("string:"):
                since = decode_encoded_string(enc_val)
            elif attr_name == "forRemoval":
                for_removal = enc_val == "boolean:true"
        return DeprecatedInfo(since=since, for_removal=for_removal)
    return None


def _decode_encoded_enum_constant(raw: str) -> str | None:
    if not raw.startswith("enum:"):
        return None
    rest = raw[len("enum:") :]
    desc_len_str, sep, after_len = rest.partition(":")
    if not sep:
        return None
    desc_len = int(desc_len_str)
    value_raw = after_len[desc_len + 1 :]
    if not value_raw.startswith("string:"):
        return None
    return decode_encoded_string(value_raw)


def parse_target_annotation(raw_annotations: str) -> frozenset[str] | None:
    """Extract ``@Target`` ElementType names from canonical ``annotations=``, or ``None`` if absent."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != TARGET_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        targets: set[str] = set()
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "value" and enc_val.startswith("array:"):
                for item in decode_encoded_list(enc_val[len("array:") :]):
                    const_name = _decode_encoded_enum_constant(item)
                    if const_name is not None:
                        targets.add(const_name)
        return frozenset(targets)
    return None


def parse_retention_policy_annotation(raw_annotations: str) -> str:
    """Extract ``@Retention`` policy name from canonical ``annotations=`` (defaults to ``'CLASS'``)."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return "CLASS"
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != RETENTION_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "value":
                const_name = _decode_encoded_enum_constant(enc_val)
                if const_name in RETENTION_POLICY_RANK:
                    return const_name
        return "CLASS"
    return "CLASS"


def _format_annotation_default(raw: str) -> str:
    value = (
        raw[len("annotation-default:value:") :]
        if raw.startswith("annotation-default:value:")
        else raw
    )
    if value.startswith("string:"):
        try:
            return repr(decode_encoded_string(value))
        except ValueError:
            return value
    if value.startswith("enum:"):
        const_name = _decode_encoded_enum_constant(value)
        if const_name is not None:
            rest = value[len("enum:") :]
            desc_len_str, sep, after_len = rest.partition(":")
            if sep:
                desc = after_len[: int(desc_len_str)]
                simple_type = desc.strip("L;").rsplit("/", 1)[-1]
                return f"{simple_type}.{const_name}"
            return const_name
    return value


def _decode_encoded_string_array(raw: str) -> tuple[str, ...]:
    if not raw.startswith("array:"):
        return ()
    items = decode_encoded_list(raw[len("array:") :])
    return tuple(decode_encoded_string(item) for item in items if item.startswith("string:"))


def parse_cubism_editor_annotation(raw_annotations: str) -> CubismEditorInfo | None:
    """Extract ``@CubismEditor`` metadata from a canonical ``annotations=`` field, or ``None``."""
    if not raw_annotations or not raw_annotations.startswith("list:"):
        return None
    for entry in decode_encoded_list(raw_annotations):
        _vis, sep, rest = entry.partition(":annotation:")
        if not sep:
            continue
        desc_len_str, sep2, after_len = rest.partition(":")
        if not sep2:
            continue
        desc_len = int(desc_len_str)
        descriptor = after_len[:desc_len]
        if descriptor != CUBISM_EDITOR_DESCRIPTOR:
            continue
        pairs_raw = after_len[desc_len + 1 :]
        value: tuple[str, ...] = ()
        from_version = ""
        to_version = ""
        exclude: tuple[str, ...] = ()
        for pair in decode_encoded_list(pairs_raw):
            enc_name, eq, enc_val = pair.partition("=")
            if not eq:
                continue
            attr_name = decode_encoded_string(enc_name)
            if attr_name == "from" and enc_val.startswith("string:"):
                from_version = decode_encoded_string(enc_val)
            elif attr_name == "to" and enc_val.startswith("string:"):
                to_version = decode_encoded_string(enc_val)
            elif attr_name == "value" and enc_val.startswith("array:"):
                value = _decode_encoded_string_array(enc_val)
            elif attr_name == "exclude" and enc_val.startswith("array:"):
                exclude = _decode_encoded_string_array(enc_val)
        return CubismEditorInfo(
            value=value,
            from_version=from_version,
            to_version=to_version,
            exclude=exclude,
        )
    return None


def _lexical_enclosing_types(class_name: str) -> tuple[str, ...]:
    if "$" not in class_name:
        return ()
    parts = class_name.split("$")
    return tuple("$".join(parts[:i]) for i in range(1, len(parts)))


def _collect_cubism_hierarchy_types(surface: JavaApiSurface, class_name: str) -> list[str]:
    """Collect ``class_name``, its lexically enclosing types, superclasses, and transitive superinterfaces."""
    visited: set[str] = set()
    ordered: list[str] = []

    def _visit(name: str) -> None:
        if name in visited:
            return
        visited.add(name)
        for enclosing in _lexical_enclosing_types(name):
            _visit(enclosing)
        cls = surface.classes.get(name)
        if cls is not None:
            if cls.super_name and cls.super_name != "-":
                _visit(cls.super_name)
            for iface in cls.interfaces:
                _visit(iface)
            ordered.append(name)

    _visit(class_name)
    return ordered


def _collect_class_cubism_declarations(
    surface: JavaApiSurface, class_name: str
) -> list[CubismEditorInfo]:
    declarations: list[CubismEditorInfo] = []
    for type_name in _collect_cubism_hierarchy_types(surface, class_name):
        cls = surface.classes.get(type_name)
        if cls is None:
            continue
        info = parse_cubism_editor_annotation(cls.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    return declarations


def _collect_method_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    method: JavaMethodRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    if method.is_constructor:
        info = parse_cubism_editor_annotation(method.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
        return declarations
    seen_method_owners: set[str] = set()
    for type_name in _collect_cubism_hierarchy_types(surface, owner_name):
        if type_name in seen_method_owners:
            continue
        seen_method_owners.add(type_name)
        candidate = surface.methods.get((type_name, method.name, method.descriptor))
        if candidate is None:
            continue
        info = parse_cubism_editor_annotation(candidate.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    if method.owner not in seen_method_owners:
        info = parse_cubism_editor_annotation(method.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    return declarations


def _collect_field_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    field: JavaFieldRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    info = parse_cubism_editor_annotation(field.annotations)
    if info is not None and info.is_restrictive:
        declarations.append(info)
    return declarations


def _collect_record_component_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    component: JavaRecordComponentRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    info = parse_cubism_editor_annotation(component.annotations)
    if info is not None and info.is_restrictive:
        declarations.append(info)
    return declarations


def resolve_effective_cubism_availability(
    declarations: Iterable[CubismEditorInfo],
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Intersect restrictive ``@CubismEditor`` declarations into effective availability."""
    reviewed = tuple(sorted(set(reviewed_versions), key=cubism_version_key))
    restrictive = [d for d in declarations if d.is_restrictive]
    if not restrictive:
        return EffectiveCubismAvailability(
            supported_reviewed=frozenset(reviewed),
            is_exact=False,
            exact_versions=frozenset(),
            lower_bound=None,
            upper_bound=None,
            excluded=frozenset(),
            is_empty=False,
        )

    is_exact = False
    exact_set: set[str] | None = None
    lower_bound: str | None = None
    upper_bound: str | None = None
    excluded: set[str] = set()

    for decl in restrictive:
        excluded.update(decl.exclude)
        if decl.value:
            is_exact = True
            decl_values = set(decl.value)
            exact_set = decl_values if exact_set is None else (exact_set & decl_values)
        if decl.from_version:
            if lower_bound is None or cubism_version_key(decl.from_version) > cubism_version_key(
                lower_bound
            ):
                lower_bound = decl.from_version
        if decl.to_version:
            if upper_bound is None or cubism_version_key(decl.to_version) < cubism_version_key(
                upper_bound
            ):
                upper_bound = decl.to_version

    if is_exact:
        assert exact_set is not None
        filtered_exact = {
            v
            for v in exact_set
            if v not in excluded
            and (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
            and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
        }
        supported_reviewed = frozenset(v for v in reviewed if v in filtered_exact)
        return EffectiveCubismAvailability(
            supported_reviewed=supported_reviewed,
            is_exact=True,
            exact_versions=frozenset(filtered_exact),
            lower_bound=None,
            upper_bound=None,
            excluded=frozenset(),
            is_empty=not filtered_exact,
        )

    if (
        lower_bound is not None
        and upper_bound is not None
        and cubism_version_key(lower_bound) > cubism_version_key(upper_bound)
    ):
        return EffectiveCubismAvailability(
            supported_reviewed=frozenset(),
            is_exact=False,
            exact_versions=frozenset(),
            lower_bound=lower_bound,
            upper_bound=upper_bound,
            excluded=frozenset(),
            is_empty=True,
        )

    active_excludes = frozenset(
        v
        for v in excluded
        if (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
        and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
    )
    supported_reviewed = frozenset(
        v
        for v in reviewed
        if v not in active_excludes
        and (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
        and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
    )
    return EffectiveCubismAvailability(
        supported_reviewed=supported_reviewed,
        is_exact=False,
        exact_versions=frozenset(),
        lower_bound=lower_bound,
        upper_bound=upper_bound,
        excluded=active_excludes,
        is_empty=False,
    )


def resolve_effective_class_cubism_availability(
    surface: JavaApiSurface,
    class_name: str,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    return resolve_effective_cubism_availability(
        _collect_class_cubism_declarations(surface, class_name),
        reviewed_versions,
    )


def resolve_effective_method_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    method: JavaMethodRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    return resolve_effective_cubism_availability(
        _collect_method_cubism_declarations(surface, owner_name, method),
        reviewed_versions,
    )


def resolve_effective_field_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    field: JavaFieldRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    return resolve_effective_cubism_availability(
        _collect_field_cubism_declarations(surface, owner_name, field),
        reviewed_versions,
    )


def resolve_effective_record_component_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    component: JavaRecordComponentRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    return resolve_effective_cubism_availability(
        _collect_record_component_cubism_declarations(surface, owner_name, component),
        reviewed_versions,
    )


def _compare_cubism_availability(
    old: EffectiveCubismAvailability,
    new: EffectiveCubismAvailability,
) -> tuple[list[str], list[str], list[str]]:
    """Return ``(lost_reviewed, lost_unreviewed_versions, bound_narrowings)``."""
    if old.is_empty:
        return [], [], []

    lost_reviewed = sorted(old.supported_reviewed - new.supported_reviewed, key=cubism_version_key)
    lost_exact_unreviewed: set[str] = set()
    bound_narrowings: list[str] = []

    if old.is_exact:
        for version in old.exact_versions:
            if not new.permits_version(version) and version not in old.supported_reviewed:
                lost_exact_unreviewed.add(version)
        return (
            lost_reviewed,
            sorted(lost_exact_unreviewed, key=cubism_version_key),
            bound_narrowings,
        )

    # old is a range (possibly unbounded on one or both ends).
    if new.is_empty:
        bound_narrowings.append("effective supported range became empty")
        return lost_reviewed, [], bound_narrowings

    if new.is_exact:
        bound_narrowings.append(
            "range/unrestricted declaration was narrowed to an exact value list"
        )
        return lost_reviewed, [], bound_narrowings

    # Both old and new are non-empty ranges.
    if old.lower_bound is None and new.lower_bound is not None:
        bound_narrowings.append(f"lower bound narrowed from unbounded to from='{new.lower_bound}'")
    elif (
        old.lower_bound is not None
        and new.lower_bound is not None
        and cubism_version_key(new.lower_bound) > cubism_version_key(old.lower_bound)
    ):
        bound_narrowings.append(
            f"lower bound raised from from='{old.lower_bound}' to from='{new.lower_bound}'"
        )

    if old.upper_bound is None and new.upper_bound is not None:
        bound_narrowings.append(f"upper bound narrowed from unbounded to to='{new.upper_bound}'")
    elif (
        old.upper_bound is not None
        and new.upper_bound is not None
        and cubism_version_key(new.upper_bound) < cubism_version_key(old.upper_bound)
    ):
        bound_narrowings.append(
            f"upper bound lowered from to='{old.upper_bound}' to to='{new.upper_bound}'"
        )

    added_unreviewed_excludes = sorted(
        (v for v in new.excluded if old.permits_version(v) and v not in old.supported_reviewed),
        key=cubism_version_key,
    )
    return lost_reviewed, added_unreviewed_excludes, bound_narrowings


def _is_cubism_narrowing_exempted(
    compat_policy: CompatPolicy | None,
    *,
    symbol: str,
    kind: str,
    lost_reviewed: list[str],
    lost_unreviewed: list[str],
    bound_narrowings: list[str],
    fallback_type_symbols: Iterable[str] = (),
) -> bool:
    if compat_policy is None:
        return False
    all_lost = set(lost_reviewed) | set(lost_unreviewed)
    has_bound_narrowing = bool(bound_narrowings)

    def _entry_covers(entry: CubismNarrowingExceptionEntry | None) -> bool:
        if entry is None:
            return False
        if not all_lost.issubset(entry.removed_versions):
            return False
        if has_bound_narrowing and not entry.allow_bound_narrowing and not all_lost:
            return False
        return True

    if _entry_covers(compat_policy.find_cubism_narrowing_exception(symbol, kind)):
        return True
    for type_symbol in fallback_type_symbols:
        if _entry_covers(compat_policy.find_cubism_narrowing_exception(type_symbol, "type")):
            return True
    return False


def _record_cubism_narrowing_if_any(
    *,
    symbol: str,
    kind: str,
    old_avail: EffectiveCubismAvailability,
    new_avail: EffectiveCubismAvailability,
    compat_policy: CompatPolicy | None,
    violations: list[CompatibilityViolation],
    fallback_type_symbols: Iterable[str] = (),
) -> None:
    lost_reviewed, lost_unreviewed, bound_narrowings = _compare_cubism_availability(
        old_avail, new_avail
    )
    if not lost_reviewed and not lost_unreviewed and not bound_narrowings:
        return
    if _is_cubism_narrowing_exempted(
        compat_policy,
        symbol=symbol,
        kind=kind,
        lost_reviewed=lost_reviewed,
        lost_unreviewed=lost_unreviewed,
        bound_narrowings=bound_narrowings,
        fallback_type_symbols=fallback_type_symbols,
    ):
        return

    details: list[str] = []
    if lost_reviewed:
        details.append(f"removed reviewed Cubism Editor version(s): {', '.join(lost_reviewed)}")
    if lost_unreviewed:
        details.append(f"newly excluded version(s): {', '.join(lost_unreviewed)}")
    if bound_narrowings:
        details.append("; ".join(bound_narrowings))
    violations.append(
        CompatibilityViolation(
            surface="java",
            code="JAVA_CUBISM_VERSION_SUPPORT_NARROWED",
            symbol=symbol,
            message=f"@CubismEditor effective support narrowed ({'; '.join(details)})",
            remediation=(
                "Preserve compatibility with previously supported Cubism Editor versions "
                "(e.g. provide a fallback/degraded path for older hosts), or register an audited "
                "exception with rationale in sdk/api-contracts/compat-policy.json for a major-version "
                "or baseline-correction change."
            ),
        )
    )


def _parse_semver(version: str) -> tuple[int, int, int] | None:
    if not SEMVER_RE.fullmatch(version):
        return None
    major, minor, patch = version.split(".")
    return int(major), int(minor), int(patch)


def _deprecation_window_elapsed(
    since_ver: tuple[int, int, int],
    current_ver: tuple[int, int, int],
    min_minor_window: int = MIN_DEPRECATION_MINOR_WINDOW,
) -> bool:
    if current_ver[0] > since_ver[0]:
        return True
    if current_ver[0] < since_ver[0]:
        return False
    return (current_ver[1] - since_ver[1]) >= min_minor_window


@dataclass
class _RetirementContext:
    manifest: RetirementManifest | None
    current_version: str | None
    baseline_version: str | None
    plugins_dir: Path | None
    plugin_source_cache: dict[Path, str]

    def evaluate(
        self,
        *,
        symbol: str,
        kind: str,
        baseline_annotations: str,
        fallback_owner_annotations: str | None = None,
    ) -> tuple[bool, str | None, str | None]:
        """Return ``(allowed, block_reason, block_remediation)`` for a removed symbol."""
        if self.manifest is None:
            return False, None, None
        entry = self.manifest.find(symbol, kind)
        if entry is None:
            return False, None, None

        cur_ver = _parse_semver(self.current_version) if self.current_version else None
        base_ver = _parse_semver(self.baseline_version) if self.baseline_version else None
        if cur_ver is None or base_ver is None:
            return (
                False,
                (
                    f"retirement entry targets major {entry.remove_in_major}, but current version "
                    f"({self.current_version!r}) or baseline version ({self.baseline_version!r}) "
                    "is not a valid SemVer version"
                ),
                (
                    "Provide valid SemVer current and baseline versions and only remove retired "
                    f"symbols when crossing into major >= {entry.remove_in_major}."
                ),
            )

        if cur_ver[0] < entry.remove_in_major or cur_ver[0] <= base_ver[0]:
            return (
                False,
                (
                    f"retirement entry targets major {entry.remove_in_major}, but current version "
                    f"{self.current_version} has not crossed a major version boundary from "
                    f"baseline {self.baseline_version}"
                ),
                (
                    "Keep the @Deprecated symbol intact in the current major line; removal is "
                    f"only permitted when current major >= {entry.remove_in_major} and > baseline major "
                    f"({base_ver[0]})."
                ),
            )

        dep = parse_deprecated_annotation(baseline_annotations)
        if (dep is None or not dep.for_removal) and fallback_owner_annotations is not None:
            owner_dep = parse_deprecated_annotation(fallback_owner_annotations)
            if owner_dep is not None and owner_dep.for_removal:
                dep = owner_dep

        if dep is None or not dep.for_removal:
            return (
                False,
                (
                    "retirement entry blocked because the baseline symbol is not marked "
                    "@Deprecated(since = ..., forRemoval = true)"
                ),
                (
                    "First ship a baseline with @Deprecated(since = ..., forRemoval = true) "
                    f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) before retiring."
                ),
            )

        since_ver = _parse_semver(dep.since) if dep.since else None
        if since_ver is None or not _deprecation_window_elapsed(
            since_ver, cur_ver, MIN_DEPRECATION_MINOR_WINDOW
        ):
            return (
                False,
                (
                    f"retirement entry blocked because the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release "
                    f"deprecation window since {dep.since!r} has not elapsed for {self.current_version}"
                ),
                (
                    f"Wait until at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after "
                    f"a valid @Deprecated(since = ...) version before retiring."
                ),
            )

        if (
            entry.check_plugin_callers
            and self.plugins_dir is not None
            and self.plugins_dir.is_dir()
        ):
            callers = find_plugin_callers(
                self.plugins_dir,
                entry,
                _cache=self.plugin_source_cache,
            )
            if callers:
                preview = ", ".join(callers[:5])
                if len(callers) > 5:
                    preview += f" (+{len(callers) - 5} more)"
                return (
                    False,
                    f"retirement entry blocked because residual callers remain in plugins/: {preview}",
                    (
                        f"Migrate all in-repo plugin callers to {entry.replacement} before removing "
                        f"{symbol}."
                    ),
                )

        return True, None, None


def check_java_compatibility(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    *,
    current_version: str | None = None,
    baseline_version: str | None = None,
    retirements: RetirementManifest | None = None,
    plugins_dir: Path | None = None,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: Iterable[str] | None = None,
) -> list[CompatibilityViolation]:
    """Compare ``baseline`` against ``current`` and return all breaking-change violations."""
    violations: list[CompatibilityViolation] = []
    reviewed_versions = (
        tuple(sorted(set(reviewed_cubism_versions), key=cubism_version_key))
        if reviewed_cubism_versions is not None
        else ()
    )
    retirement_ctx = _RetirementContext(
        manifest=retirements,
        current_version=current_version,
        baseline_version=baseline_version,
        plugins_dir=plugins_dir,
        plugin_source_cache={},
    )
    _check_classes(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_fields(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_record_components(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_methods(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_added_abstract_methods(baseline, current, violations)
    _check_deprecation_lifecycle(baseline, current, violations, current_version=current_version)
    return violations


def _check_deprecation_lifecycle(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    *,
    current_version: str | None = None,
) -> None:
    cur_ver = _parse_semver(current_version) if current_version else None
    suggested_since = current_version if cur_ver is not None else "0.71.0"

    entries: list[tuple[str, str, str | None]] = []
    for name in sorted(current.classes):
        cls = current.classes[name]
        old_cls = baseline.classes.get(name)
        entries.append(
            (
                cls.display_name,
                cls.annotations,
                old_cls.annotations if old_cls is not None else None,
            )
        )
    for key in sorted(current.fields):
        fld = current.fields[key]
        old_fld = baseline.fields.get(key)
        entries.append(
            (
                fld.display_name,
                fld.annotations,
                old_fld.annotations if old_fld is not None else None,
            )
        )
    for key in sorted(current.record_components):
        comp = current.record_components[key]
        old_comp = baseline.record_components.get(key)
        entries.append(
            (
                comp.display_name,
                comp.annotations,
                old_comp.annotations if old_comp is not None else None,
            )
        )
    for key in sorted(current.methods):
        meth = current.methods[key]
        old_meth = baseline.methods.get(key)
        entries.append(
            (
                meth.display_name,
                meth.annotations,
                old_meth.annotations if old_meth is not None else None,
            )
        )

    for symbol, new_annotations, old_annotations in entries:
        new_dep = parse_deprecated_annotation(new_annotations)
        if new_dep is None:
            continue
        since_ver = _parse_semver(new_dep.since) if new_dep.since else None
        if not new_dep.since:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_MISSING_SINCE",
                    symbol=symbol,
                    message="@Deprecated annotation is missing a required 'since' SemVer attribute",
                    remediation=(
                        f'Declare @Deprecated(since = "{suggested_since}") and document the replacement '
                        "in the @deprecated Javadoc tag."
                    ),
                )
            )
        elif since_ver is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_INVALID_SINCE",
                    symbol=symbol,
                    message=f"@Deprecated(since = {new_dep.since!r}) is not a valid MAJOR.MINOR.PATCH SemVer version",
                    remediation=f'Use a canonical SemVer version such as @Deprecated(since = "{suggested_since}").',
                )
            )

        if not new_dep.for_removal:
            continue
        old_dep = (
            parse_deprecated_annotation(old_annotations) if old_annotations is not None else None
        )
        if old_dep is not None and old_dep.for_removal:
            continue
        if old_dep is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        "marked @Deprecated(forRemoval = true) without first shipping a non-removal "
                        "@Deprecated(since = ...) release"
                    ),
                    remediation=(
                        f'First deprecate with @Deprecated(since = "{suggested_since}") (forRemoval = false) '
                        f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) before promoting to forRemoval = true."
                    ),
                )
            )
        elif (
            cur_ver is not None
            and since_ver is not None
            and not _deprecation_window_elapsed(since_ver, cur_ver)
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        f"promoted to @Deprecated(forRemoval = true) in {current_version} before completing "
                        f"the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release deprecation window since {new_dep.since}"
                    ),
                    remediation=(
                        f'Keep @Deprecated(since = "{new_dep.since}") without forRemoval = true until at least '
                        f"{MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after {new_dep.since}."
                    ),
                )
            )


def _enclosing_retired_type_annotations(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    class_name: str,
    retirement_ctx: _RetirementContext,
) -> str | None:
    if "$" not in class_name or retirement_ctx.manifest is None:
        return None
    enclosing_name = class_name.rsplit("$", 1)[0]
    if enclosing_name in current.classes:
        return None
    enclosing = baseline.classes.get(enclosing_name)
    if enclosing is None:
        return None
    if retirement_ctx.manifest.find(enclosing.display_name, "type") is None:
        return None
    return enclosing.annotations


def _check_classes(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for name in sorted(baseline.classes):
        old = baseline.classes[name]
        new = current.classes.get(name)
        if new is None:
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="type",
                baseline_annotations=old.annotations,
                fallback_owner_annotations=_enclosing_retired_type_annotations(
                    baseline, current, name, retirement_ctx
                ),
            )
            if allowed:
                continue
            message = "public/protected SDK type was removed or renamed"
            remediation = (
                "Restore the type or keep it as a @Deprecated backward-compatible shim/delegate "
                "so third-party plugins continue to link and compile."
            )
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"type visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (deprecate if retiring).",
                )
            )

        old_kind = old.flags & TYPE_KIND_FLAGS
        if not old_kind and old.super_name == "java/lang/Record":
            old_kind = frozenset({"record"})
        new_kind = new.flags & TYPE_KIND_FLAGS
        if not new_kind and new.super_name == "java/lang/Record":
            new_kind = frozenset({"record"})
        if old_kind != new_kind:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_KIND_CHANGED",
                    symbol=old.display_name,
                    message=f"type kind changed from {sorted(old_kind) or ['class']} to {sorted(new_kind) or ['class']}",
                    remediation="Preserve the original type kind; introduce a new type instead of changing class/interface/enum/record/annotation kind.",
                )
            )

        if "final" not in old.flags and "final" in new.flags and "sealed" not in old.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_FINAL",
                    symbol=old.display_name,
                    message="non-final SDK class was made 'final', breaking external subclasses",
                    remediation="Remove 'final' or introduce a new final replacement type.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete SDK class was made 'abstract', breaking direct instantiation",
                    remediation="Keep the class concrete or provide a compatible replacement type.",
                )
            )

        if "sealed" not in old.flags and "sealed" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_SEALED",
                    symbol=old.display_name,
                    message="non-sealed SDK type was made 'sealed', breaking external implementations/subclasses",
                    remediation="Keep the type unsealed so existing third-party implementors remain valid.",
                )
            )

        if "$" in name and ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_NESTED_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="nested type changed between static and non-static",
                    remediation="Preserve the static modifier on public/protected nested types.",
                )
            )

        if old.super_name != new.super_name:
            # Inserting an intermediate superclass that still extends old.super_name is compatible.
            if old.super_name not in current.superclasses_of(name):
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_SUPERTYPE_CHANGED",
                        symbol=old.display_name,
                        message=f"superclass changed from '{old.super_name.replace('/', '.')}' to '{new.super_name.replace('/', '.')}'",
                        remediation="Preserve the previous superclass in the inheritance chain.",
                    )
                )

        new_supertypes = current.supertypes_of(name)
        removed_ifaces = [iface for iface in old.interfaces if iface not in new_supertypes]
        if removed_ifaces:
            formatted = ", ".join(i.replace("/", ".") for i in removed_ifaces)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_INTERFACE_REMOVED",
                    symbol=old.display_name,
                    message=f"no longer implements/extends required interface(s): {formatted}",
                    remediation="Keep implementing/extending all previously exposed interfaces.",
                )
            )

        if "sealed" in old.flags and "sealed" in new.flags:
            removed_permitted = sorted(set(old.permitted) - set(new.permitted))
            if removed_permitted:
                formatted = ", ".join(p.replace("/", ".") for p in removed_permitted)
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_PERMITTED_SUBCLASS_REMOVED",
                        symbol=old.display_name,
                        message=f"sealed type removed permitted subclass(es): {formatted}",
                        remediation="Keep previously permitted subclasses in the permits clause.",
                    )
                )
            added_permitted = sorted(set(new.permitted) - set(old.permitted))
            if added_permitted and not (
                compat_policy is not None
                and compat_policy.is_extensible_sealed_type(old.display_name)
            ):
                formatted = ", ".join(p.replace("/", ".") for p in added_permitted)
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_PERMITTED_SUBCLASS_ADDED",
                        symbol=old.display_name,
                        message=(
                            f"sealed type added new permitted subclass(es): {formatted} "
                            "(breaks exhaustive Java 21+ pattern-matching switch without default)"
                        ),
                        remediation=(
                            "Avoid adding new permitted subclasses to closed sealed types, or "
                            "explicitly register this type with an audit rationale under "
                            "'extensible_sealed_types' in sdk/api-contracts/compat-policy.json "
                            "(callers must include a default branch in switch)."
                        ),
                    )
                )

        if "annotation" in old.flags and "annotation" in new.flags:
            old_targets = parse_target_annotation(old.annotations)
            new_targets = parse_target_annotation(new.annotations)
            if old_targets is None and new_targets is not None:
                formatted_new = ", ".join(sorted(new_targets)) or "<none>"
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ANNOTATION_TARGET_NARROWED",
                        symbol=old.display_name,
                        message=(
                            f"@Target narrowed from unrestricted (no @Target) to [{formatted_new}]"
                        ),
                        remediation=(
                            "Keep all previously allowed @Target element types; "
                            "introduce a new annotation type if stricter placement is required."
                        ),
                    )
                )
            elif old_targets is not None and new_targets is not None:
                removed_targets = sorted(old_targets - new_targets)
                if removed_targets:
                    violations.append(
                        CompatibilityViolation(
                            surface="java",
                            code="JAVA_ANNOTATION_TARGET_NARROWED",
                            symbol=old.display_name,
                            message=(
                                "@Target narrowed by removing allowed element type(s): "
                                f"{', '.join(removed_targets)}"
                            ),
                            remediation=(
                                "Preserve all previously allowed @Target element types so existing "
                                "plugin usages remain source-compatible."
                            ),
                        )
                    )

            old_retention = parse_retention_policy_annotation(old.annotations)
            new_retention = parse_retention_policy_annotation(new.annotations)
            if RETENTION_POLICY_RANK[new_retention] < RETENTION_POLICY_RANK[old_retention]:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ANNOTATION_RETENTION_DOWNGRADED",
                        symbol=old.display_name,
                        message=(
                            f"@Retention downgraded from '{old_retention}' to '{new_retention}'"
                        ),
                        remediation=(
                            f"Keep @Retention at least '{old_retention}' so bytecode/runtime "
                            "consumers continue to observe the annotation."
                        ),
                    )
                )

        old_cubism = resolve_effective_class_cubism_availability(
            baseline, name, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_class_cubism_availability(
            current, name, reviewed_cubism_versions
        )
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="type",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
        )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic type signature changed incompatibly",
                    remediation="Preserve the existing generic type parameters and bounds on the public type.",
                )
            )


def _find_inherited_field(surface: JavaApiSurface, owner: str, name: str) -> JavaFieldRecord | None:
    for parent in surface.supertypes_of(owner):
        candidate = surface.fields.get((parent, name))
        if candidate is not None:
            return candidate
    return None


def _check_fields(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.fields):
        old = baseline.fields[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED (or retired with its owning type).
            continue
        new = current.fields.get(key)
        if new is None:
            new = _find_inherited_field(current, old.owner, old.name)
        if new is None:
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="field",
                baseline_annotations=old.annotations,
            )
            if allowed:
                continue
            message = f"public/protected field (descriptor {old.descriptor}) was removed or renamed"
            remediation = "Restore the field or keep it as a @Deprecated backward-compatible alias."
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue

        if old.descriptor != new.descriptor:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"field type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve the original field type; add a new field/accessor if a different type is needed.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="field generic signature changed incompatibly",
                    remediation="Preserve the existing generic field type signature.",
                )
            )

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"field visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep field visibility at least '{old.visibility}'.",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="field changed between static and instance",
                    remediation="Preserve the static modifier on public/protected fields.",
                )
            )

        if "final" not in old.flags and "final" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_MADE_FINAL",
                    symbol=old.display_name,
                    message="mutable public/protected field was made 'final'",
                    remediation="Keep the field non-final so existing callers writing to it do not fail.",
                )
            )

        if old.constant != "none" and new.constant != old.constant:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_CONSTANT_VALUE_CHANGED",
                    symbol=old.display_name,
                    message=f"compile-time constant value changed from {old.constant} to {new.constant}",
                    remediation="Never change the value of a public compile-time constant (callers inline it); introduce a new constant.",
                )
            )

        if old.enum_ordinal != "-" and new.enum_ordinal != old.enum_ordinal:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ENUM_ORDINAL_CHANGED",
                    symbol=old.display_name,
                    message=f"enum constant ordinal shifted from {old.enum_ordinal} to {new.enum_ordinal}",
                    remediation="Append new enum constants at the end of the enum declaration to preserve existing ordinals.",
                )
            )

        old_cubism = resolve_effective_field_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_field_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="field",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _check_record_components(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.record_components):
        old = baseline.record_components[key]
        if old.owner not in current.classes:
            continue
        new = current.record_components.get(key)
        if new is None:
            if compat_policy is not None and compat_policy.is_java_narrowing_exception(
                old.display_name, "record_component"
            ):
                continue
            accessor = baseline.methods.get((old.owner, old.name, f"(){old.descriptor}"))
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="record_component",
                baseline_annotations=old.annotations,
                fallback_owner_annotations=accessor.annotations if accessor is not None else None,
            )
            if allowed:
                continue
            message = f"record component '{old.name}' ({old.descriptor}) was removed or renamed"
            remediation = "Preserve existing record components in order; append new components at the end with a delegating constructor for the old signature."
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue
        if old.descriptor != new.descriptor or old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"record component type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve existing record component types.",
                )
            )
        if old.index != new.index:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REORDERED",
                    symbol=old.display_name,
                    message=f"record component moved from position {old.index} to {new.index}",
                    remediation="Keep existing record components in their original positional order and append new ones at the end.",
                )
            )

        old_cubism = resolve_effective_record_component_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_record_component_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="record_component",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _find_inherited_method(
    surface: JavaApiSurface,
    owner: str,
    name: str,
    descriptor: str,
) -> JavaMethodRecord | None:
    if name == "<init>":
        return None
    for parent in surface.supertypes_of(owner):
        candidate = surface.methods.get((parent, name, descriptor))
        if candidate is not None and "static" not in candidate.flags:
            return candidate
    return None


def _check_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.methods):
        old = baseline.methods[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED (or retired with its owning type).
            continue
        new = current.methods.get(key)
        if new is None and "static" not in old.flags:
            new = _find_inherited_method(current, old.owner, old.name, old.descriptor)
        if new is None:
            kind = "constructor" if old.is_constructor else "method"
            if compat_policy is not None and compat_policy.is_java_narrowing_exception(
                old.display_name, kind
            ):
                continue
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind=kind,
                baseline_annotations=old.annotations,
            )
            if allowed:
                continue
            same_name = current.methods_by_owner_name(old.owner, old.name)
            if old.is_constructor:
                code = "JAVA_CONSTRUCTOR_REMOVED"
                detail = (
                    "constructor signature changed or was removed (existing overloads: "
                    + ", ".join(m.descriptor for m in same_name[:3])
                    + ")"
                    if same_name
                    else "public/protected constructor was removed"
                )
                remediation = (
                    "Keep a @Deprecated delegating constructor with the previous parameter types "
                    "forwarding to the new constructor."
                )
            elif same_name:
                code = "JAVA_METHOD_SIGNATURE_CHANGED"
                detail = (
                    f"method signature {old.descriptor} no longer exists "
                    f"(found overloads: {', '.join(m.descriptor for m in same_name[:3])})"
                )
                remediation = (
                    "Keep the previous method signature as a @Deprecated delegating overload "
                    "forwarding to the new signature."
                )
            else:
                code = "JAVA_METHOD_REMOVED"
                detail = "public/protected method was removed or renamed"
                remediation = (
                    "Restore the method or keep it as a @Deprecated delegating method "
                    "forwarding to the replacement."
                )
            if block_reason is not None:
                detail = f"{detail} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code=code,
                    symbol=old.display_name,
                    message=detail,
                    remediation=remediation,
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (mark @Deprecated if retiring).",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="member changed between static and instance",
                    remediation="Preserve the static modifier; add a new method if both forms are needed.",
                )
            )

        old_owner = baseline.classes[old.owner]
        if (
            "final" not in old.flags
            and "final" in new.flags
            and "final" not in old_owner.flags
            and "static" not in old.flags
            and not old.is_constructor
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_FINAL",
                    symbol=old.display_name,
                    message="overridable method on a non-final class was made 'final'",
                    remediation="Keep the method non-final so subclasses overriding it do not break.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete or default method was made 'abstract'",
                    remediation="Provide a concrete or default implementation.",
                )
            )

        if "varargs" in old.flags and "varargs" not in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VARARGS_REMOVED",
                    symbol=old.display_name,
                    message="varargs modifier ('...') was removed from method parameter",
                    remediation="Restore varargs ('...') on the final array parameter.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic method signature changed incompatibly",
                    remediation="Preserve the existing generic parameter/return signature or add a new method.",
                )
            )

        added_throws = sorted(set(new.throws) - set(old.throws))
        if added_throws:
            formatted = ", ".join(t.replace("/", ".") for t in added_throws)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_THROWS_ADDED",
                    symbol=old.display_name,
                    message=f"added new declared exception(s) in throws clause: {formatted}",
                    remediation="Do not add checked exceptions to an existing method's throws clause; add a new overload instead.",
                )
            )

        if (
            old.annotation_default.startswith("annotation-default:value:")
            and new.annotation_default == "annotation-default:none"
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_DEFAULT_REMOVED",
                    symbol=old.display_name,
                    message="annotation member default value was removed",
                    remediation="Keep a default value on existing annotation members.",
                )
            )
        elif (
            old.annotation_default.startswith("annotation-default:value:")
            and new.annotation_default.startswith("annotation-default:value:")
            and old.annotation_default != new.annotation_default
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_DEFAULT_CHANGED",
                    symbol=old.display_name,
                    message=(
                        "annotation member default value changed from "
                        f"'{_format_annotation_default(old.annotation_default)}' to "
                        f"'{_format_annotation_default(new.annotation_default)}'"
                    ),
                    remediation=(
                        "Preserve the existing default value on public annotation members; "
                        "add a new annotation element or new annotation type if different default semantics are needed."
                    ),
                )
            )

        old_cubism = resolve_effective_method_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_method_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="constructor" if old.is_constructor else "method",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _has_accessible_constructor(surface: JavaApiSurface, class_name: str) -> bool:
    return any(
        m.is_constructor and m.visibility in ("public", "protected")
        for m in surface.methods_of(class_name)
    )


def _is_abstract_instance_method(method: JavaMethodRecord) -> bool:
    return (
        not method.is_constructor
        and "static" not in method.flags
        and "abstract" in method.flags
        and "default" not in method.flags
    )


def _unimplemented_abstract_methods(
    surface: JavaApiSurface, class_name: str
) -> dict[tuple[str, str], str]:
    """Return ``{(name, descriptor): declaring_owner}`` for abstract methods external implementors must implement."""
    if class_name not in surface.classes:
        return {}

    superclass_chain: list[str] = []
    seen_superclasses: set[str] = set()
    cursor = class_name
    while cursor in surface.classes and cursor not in seen_superclasses:
        seen_superclasses.add(cursor)
        superclass_chain.append(cursor)
        parent = surface.classes[cursor].super_name
        if not parent or parent == "-":
            break
        cursor = parent

    reachable_types: set[str] = set()
    stack: list[str] = [class_name]
    while stack:
        current_name = stack.pop()
        if current_name in reachable_types:
            continue
        cls = surface.classes.get(current_name)
        if cls is None:
            continue
        reachable_types.add(current_name)
        if cls.super_name and cls.super_name != "-" and cls.super_name not in reachable_types:
            stack.append(cls.super_name)
        for iface in cls.interfaces:
            if iface not in reachable_types:
                stack.append(iface)

    signatures: set[tuple[str, str]] = set()
    methods_by_type_sig: dict[tuple[str, str, str], JavaMethodRecord] = {}
    for type_name in reachable_types:
        for method in surface.methods_of(type_name):
            if method.is_constructor or "static" in method.flags:
                continue
            sig = (method.name, method.descriptor)
            signatures.add(sig)
            methods_by_type_sig[(type_name, method.name, method.descriptor)] = method

    unimplemented: dict[tuple[str, str], str] = {}
    reachable_interfaces = [t for t in reachable_types if "interface" in surface.classes[t].flags]
    iface_supertypes: dict[str, set[str]] = {
        t: surface.supertypes_of(t) for t in reachable_interfaces
    }

    for name, descriptor in sorted(signatures):
        resolved_in_class_chain = False
        for owner in superclass_chain:
            method = methods_by_type_sig.get((owner, name, descriptor))
            if method is None:
                continue
            resolved_in_class_chain = True
            if _is_abstract_instance_method(method):
                unimplemented[(name, descriptor)] = owner
            break
        if resolved_in_class_chain:
            continue

        declaring_ifaces = [
            t for t in reachable_interfaces if (t, name, descriptor) in methods_by_type_sig
        ]
        if not declaring_ifaces:
            continue

        maximal_ifaces = [
            iface
            for iface in declaring_ifaces
            if not any(
                other != iface and iface in iface_supertypes[other] for other in declaring_ifaces
            )
        ]
        abstract_owners = sorted(
            iface
            for iface in maximal_ifaces
            if _is_abstract_instance_method(methods_by_type_sig[(iface, name, descriptor)])
        )
        if abstract_owners:
            unimplemented[(name, descriptor)] = abstract_owners[0]

    return unimplemented


def _check_added_abstract_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(set(current.methods) - set(baseline.methods)):
        method = current.methods[key]
        old_owner = baseline.classes.get(method.owner)
        if old_owner is None or "annotation" not in old_owner.flags:
            continue
        if method.annotation_default == "annotation-default:none" and "abstract" in method.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_MEMBER_WITHOUT_DEFAULT",
                    symbol=method.display_name,
                    message="added new annotation element without a default value",
                    remediation="Provide a 'default' value on newly added annotation elements.",
                )
            )

    for class_name in sorted(baseline.classes):
        old_owner = baseline.classes[class_name]
        if class_name not in current.classes:
            continue
        if "annotation" in old_owner.flags or "sealed" in old_owner.flags:
            continue

        is_interface = "interface" in old_owner.flags
        is_extensible_class = (
            not is_interface
            and "final" not in old_owner.flags
            and "enum" not in old_owner.flags
            and "record" not in old_owner.flags
            and _has_accessible_constructor(baseline, old_owner.name)
        )
        if not is_interface and not is_extensible_class:
            continue

        old_abstract = _unimplemented_abstract_methods(baseline, class_name)
        new_abstract = _unimplemented_abstract_methods(current, class_name)
        for name, descriptor in sorted(set(new_abstract) - set(old_abstract)):
            declaring_owner = new_abstract[(name, descriptor)]
            if declaring_owner == class_name and (class_name, name, descriptor) in baseline.methods:
                # Direct concrete/default -> abstract transition is already reported as JAVA_METHOD_MADE_ABSTRACT.
                continue
            symbol = f"{old_owner.display_name}#{name}{descriptor}"
            via_suffix = (
                f" (inherited via supertype '{declaring_owner.replace('/', '.')}')"
                if declaring_owner != class_name
                else ""
            )
            if is_interface:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ABSTRACT_METHOD_ADDED",
                        symbol=symbol,
                        message=(
                            "added abstract method without 'default' implementation to existing "
                            f"non-sealed public interface{via_suffix}"
                        ),
                        remediation=(
                            "Provide a 'default' implementation on the interface method (or on "
                            "the introducing superinterface) so existing implementors remain "
                            "source- and binary-compatible."
                        ),
                    )
                )
            else:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ABSTRACT_METHOD_ADDED",
                        symbol=symbol,
                        message=(
                            "added abstract method to existing extensible public/protected "
                            f"class{via_suffix}"
                        ),
                        remediation=(
                            "Provide a concrete or default implementation instead of an "
                            "unimplemented abstract method so existing subclasses do not break."
                        ),
                    )
                )


def format_violations(violations: Iterable[CompatibilityViolation]) -> str:
    return "\n".join(v.format_line() for v in violations)
