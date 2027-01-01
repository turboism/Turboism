"""Compatibility policy and retirement manifest parsing, validation, and caller lookup."""

from __future__ import annotations

import json
import re
import sys
from collections.abc import Iterable, Mapping
from pathlib import Path
from typing import Any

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
    _SKIPPED_PLUGIN_DIRS,
    RETIREMENT_KINDS,
    RETIREMENT_MANIFEST_SCHEMA_VERSION,
    CompatibilityViolation,
    CompatPolicy,
    JavaApiSurface,
    JavaClassRecord,
    RetirementEntry,
    RetirementManifest,
    RetirementManifestError,
    _parse_semver,
)
from sdk_api_compat_java_parse import parse_deprecated_annotation
from sdk_api_compat_java_policy_parse import (
    _is_strict_int,
    _is_well_formed_cubism_version,
    _parse_sealed_policy_entries,
    _validate_cubism_narrowing_symbol,
    load_compat_policy,
    load_reviewed_cubism_versions,
    parse_compat_policy,
)
from turboism_dev.java_source import strip_java_comments_and_strings as strip_java_noise

__all__ = [
    "COMPAT_POLICY_EXCEPTION_CEILINGS",
    "_is_strict_int",
    "_is_well_formed_cubism_version",
    "_parse_sealed_policy_entries",
    "_validate_cubism_narrowing_symbol",
    "find_plugin_callers",
    "find_unhit_compat_policy_exceptions",
    "load_compat_policy",
    "load_retirement_manifest",
    "load_reviewed_cubism_versions",
    "parse_compat_policy",
    "parse_retirement_manifest",
    "validate_compat_policy",
    "validate_compat_policy_ratchet",
    "validate_retirement_manifest",
]

# Per-category ratchet ceilings for sdk/api-contracts/compat-policy.json.
# Exception counts must only move downward over time as historical baselines roll off.
COMPAT_POLICY_EXCEPTION_CEILINGS: dict[str, int] = {
    "python_property_promotion_exceptions": 176,
    "java_narrowing_exceptions": 19,
    "cubism_narrowing_exceptions": 18,
    "python_narrowing_exceptions": 15,
    "python_param_narrowing_exceptions": 2,
    "python_constant_exceptions": 0,
}

_ALL_POLICY_EXCEPTION_CATEGORIES: tuple[str, ...] = (
    "cubism_narrowing_exceptions",
    "java_narrowing_exceptions",
    "python_constant_exceptions",
    "python_narrowing_exceptions",
    "python_param_narrowing_exceptions",
    "python_property_promotion_exceptions",
    "python_stub_exceptions",
)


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


def validate_compat_policy_ratchet(
    policy: CompatPolicy,
    *,
    ceilings: Mapping[str, int] = COMPAT_POLICY_EXCEPTION_CEILINGS,
    policy_path_label: str = "sdk/api-contracts/compat-policy.json",
) -> list[CompatibilityViolation]:
    """Enforce per-category exception count ceilings on ``compat-policy.json``."""
    violations: list[CompatibilityViolation] = []
    for category, max_count in ceilings.items():
        entries = getattr(policy, category, ())
        actual = len(entries)
        if actual > max_count:
            surface = "java" if category.startswith(("java_", "cubism_")) else "python"
            violations.append(
                CompatibilityViolation(
                    surface=surface,
                    code="COMPAT_POLICY_RATCHET_EXCEEDED",
                    symbol=category,
                    message=(
                        f"{category} contains {actual} entries, exceeding the ratcheted ceiling "
                        f"of {max_count}"
                    ),
                    remediation=(
                        f"Preserve backward compatibility instead of adding new {category} entries "
                        f"in {policy_path_label}, or explicitly review and update "
                        "COMPAT_POLICY_EXCEPTION_CEILINGS if an audited exception is unavoidable."
                    ),
                )
            )
    return violations


def find_unhit_compat_policy_exceptions(
    policy: CompatPolicy,
    hit_exceptions: set[tuple[str, str]],
    *,
    categories: Iterable[str] | None = None,
) -> list[tuple[str, str]]:
    """Return sorted ``(category, symbol)`` policy exceptions never exercised across resolved baselines."""
    target_categories = (
        tuple(categories) if categories is not None else _ALL_POLICY_EXCEPTION_CATEGORIES
    )
    unhit: list[tuple[str, str]] = []
    for category in target_categories:
        for entry in getattr(policy, category, ()):
            if (category, entry.symbol) not in hit_exceptions:
                unhit.append((category, entry.symbol))
    unhit.sort()
    return unhit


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


def _iter_for_removal_symbols(surface: JavaApiSurface) -> list[tuple[str, str, str]]:
    """Return sorted ``(symbol, kind, since)`` tuples for all ``forRemoval = true`` declarations."""
    items: list[tuple[str, str, str]] = []
    for name in sorted(surface.classes):
        cls = surface.classes[name]
        dep = parse_deprecated_annotation(cls.annotations)
        if dep is not None and dep.for_removal:
            items.append((cls.display_name, "type", dep.since))
    for key in sorted(surface.fields):
        fld = surface.fields[key]
        dep = parse_deprecated_annotation(fld.annotations)
        if dep is not None and dep.for_removal:
            items.append((fld.display_name, "field", dep.since))
    for key in sorted(surface.record_components):
        comp = surface.record_components[key]
        dep = parse_deprecated_annotation(comp.annotations)
        if dep is not None and dep.for_removal:
            items.append((comp.display_name, "record_component", dep.since))
    for method_key in sorted(surface.methods):
        meth = surface.methods[method_key]
        dep = parse_deprecated_annotation(meth.annotations)
        if dep is not None and dep.for_removal:
            kind = "constructor" if meth.is_constructor else "method"
            items.append((meth.display_name, kind, dep.since))
    return items


def validate_retirement_manifest(
    manifest: RetirementManifest,
    baselines: Iterable[tuple[JavaApiSurface, str | None]],
    *,
    current: JavaApiSurface | None = None,
    current_version: str | None = None,
    plugins_dir: Path | None = None,
) -> list[CompatibilityViolation]:
    """Validate manifest entries against resolved Java baselines, current ``forRemoval`` APIs, and plugin callers.

    Reports:
      - ``JAVA_RETIREMENT_INVALID_TARGET_MAJOR`` when an entry targets the current (or older)
        major version without any resolved baseline from a strictly lower major version.
      - ``JAVA_RETIREMENT_ENTRY_STALE`` when an entry's symbol no longer exists in any resolved
        baseline surface, prompting timely cleanup of ``sdk/api-contracts/retirements.json``.
      - ``JAVA_FOR_REMOVAL_UNREGISTERED`` when a public Java SDK declaration in ``current`` is
        marked ``@Deprecated(..., forRemoval = true)`` without a matching manifest entry.
      - ``JAVA_RETIREMENT_PLUGIN_CALLERS_REMAIN`` when a manifest entry with
        ``check_plugin_callers = true`` still has first-party callers under ``plugins_dir``.
    """
    baseline_list = list(baselines)
    cur_ver = _parse_semver(current_version) if current_version else None
    parsed_baseline_vers = [
        ver
        for _surface, raw_ver in baseline_list
        if raw_ver is not None and (ver := _parse_semver(raw_ver)) is not None
    ]

    violations: list[CompatibilityViolation] = []
    if baseline_list:
        for entry in manifest.entries:
            if cur_ver is not None and entry.remove_in_major <= cur_ver[0]:
                has_older_major_baseline = any(
                    b_ver[0] < cur_ver[0] for b_ver in parsed_baseline_vers
                )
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

    if current is not None:
        next_major = (cur_ver[0] + 1) if cur_ver is not None else 1
        for symbol, kind, since in _iter_for_removal_symbols(current):
            if manifest.find(symbol, kind) is None:
                since_desc = f' (since = "{since}")' if since else ""
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_FOR_REMOVAL_UNREGISTERED",
                        symbol=symbol,
                        message=(
                            f"public {kind} is marked @Deprecated(forRemoval = true){since_desc} "
                            "but is not registered in sdk/api-contracts/retirements.json"
                        ),
                        remediation=(
                            f"Register '{symbol}' (kind: '{kind}', remove_in_major: {next_major}, "
                            "replacement, rationale, check_plugin_callers: true) in "
                            "sdk/api-contracts/retirements.json."
                        ),
                    )
                )

    if plugins_dir is not None and plugins_dir.is_dir() and manifest.entries:
        plugin_source_cache: dict[Path, str] = {}
        for entry in manifest.entries:
            if not entry.check_plugin_callers:
                continue
            callers = find_plugin_callers(plugins_dir, entry, _cache=plugin_source_cache)
            if callers:
                preview = ", ".join(callers[:5])
                if len(callers) > 5:
                    preview += f" (+{len(callers) - 5} more)"
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_RETIREMENT_PLUGIN_CALLERS_REMAIN",
                        symbol=entry.symbol,
                        message=(
                            f"scheduled retirement entry still has first-party callers in plugins/: {preview}"
                        ),
                        remediation=(
                            f"Migrate all in-repo plugin callers to {entry.replacement} before "
                            f"retiring {entry.symbol}."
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
