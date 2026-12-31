"""Python SDK deprecation, policy validation, and baseline compatibility checks."""

from __future__ import annotations

from typing import Any

from sdk_api_compat_java import (
    MIN_DEPRECATION_MINOR_WINDOW,
    CompatibilityViolation,
    CompatPolicy,
    _deprecation_window_elapsed,
    _parse_semver,
)
from sdk_api_compat_python_extract import (
    _DATACLASS_OPTION_DEFAULTS,
    _is_classvar_annotation,
    _is_enum_class,
    _is_initvar_annotation,
    _literal_values_equal,
)
from sdk_api_compat_python_types import (
    _check_callable_overloads,
    _matching_baseline_sig_deprecation,
    _return_type_compatible,
)


def _check_python_deprecations(
    baseline: dict[str, Any],
    current: dict[str, Any],
    violations: list[CompatibilityViolation],
    *,
    current_version: str | None = None,
) -> None:
    """Enforce SemVer ``since`` and minimum deprecation window rules on Python SDK deprecations."""
    cur_ver = _parse_semver(current_version) if current_version else None
    suggested_since = current_version if cur_ver is not None else "0.X.Y"
    baseline_tracks_dep = int(baseline.get("schemaVersion", 1)) >= 2
    old_modules: dict[str, dict[str, Any]] = baseline.get("modules", {})
    new_modules: dict[str, dict[str, Any]] = current.get("modules", {})

    entries: list[tuple[str, dict[str, Any] | None, dict[str, Any] | None]] = []
    for mod_name in sorted(new_modules):
        new_mod = new_modules[mod_name]
        old_mod = old_modules.get(mod_name, {})

        for cname, cinfo in sorted(new_mod.get("constants", {}).items()):
            old_c = old_mod.get("constants", {}).get(cname, {})
            entries.append(
                (f"{mod_name}.{cname}", cinfo.get("deprecation"), old_c.get("deprecation"))
            )

        old_type_vars = old_mod.get("type_vars") or {}
        new_type_vars = new_mod.get("type_vars") or {}

        for fname, fsigs in sorted(new_mod.get("functions", {}).items()):
            old_fsigs = old_mod.get("functions", {}).get(fname)
            sym = f"{mod_name}.{fname}"
            for idx, sig in enumerate(fsigs):
                label = f"{sym}[overload#{idx}]" if len(fsigs) > 1 else sym
                entries.append(
                    (
                        label,
                        sig.get("deprecation"),
                        _matching_baseline_sig_deprecation(
                            sig,
                            old_fsigs,
                            old_type_vars=old_type_vars,
                            new_type_vars=new_type_vars,
                        ),
                    )
                )

        for cls_name, new_cls in sorted(new_mod.get("classes", {}).items()):
            old_cls = old_mod.get("classes", {}).get(cls_name, {})
            cls_sym = f"{mod_name}.{cls_name}"
            entries.append((cls_sym, new_cls.get("deprecation"), old_cls.get("deprecation")))

            for fld_name, new_fld in sorted(new_cls.get("fields", {}).items()):
                old_fld = old_cls.get("fields", {}).get(fld_name, {})
                entries.append(
                    (
                        f"{cls_sym}.{fld_name}",
                        new_fld.get("deprecation"),
                        old_fld.get("deprecation"),
                    )
                )

            for mname, msigs in sorted(new_cls.get("methods", {}).items()):
                old_msigs = old_cls.get("methods", {}).get(mname)
                sym = f"{cls_sym}.{mname}"
                for idx, sig in enumerate(msigs):
                    label = f"{sym}[overload#{idx}]" if len(msigs) > 1 else sym
                    entries.append(
                        (
                            label,
                            sig.get("deprecation"),
                            _matching_baseline_sig_deprecation(
                                sig,
                                old_msigs,
                                old_type_vars=old_type_vars,
                                new_type_vars=new_type_vars,
                            ),
                        )
                    )

    for symbol, new_dep, old_dep in entries:
        if not new_dep or not new_dep.get("deprecated"):
            continue
        since = str(new_dep.get("since") or "").strip()
        since_ver = _parse_semver(since) if since else None
        if not since:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_DEPRECATED_MISSING_SINCE",
                    symbol=symbol,
                    message="deprecated Python SDK symbol is missing a required 'since' SemVer version",
                    remediation=(
                        f'Include "since {suggested_since}" in @deprecated(...) / _warn_deprecated '
                        "and document the replacement."
                    ),
                )
            )
        elif since_ver is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_DEPRECATED_INVALID_SINCE",
                    symbol=symbol,
                    message=f"deprecated 'since' value {since!r} is not a valid MAJOR.MINOR.PATCH SemVer version",
                    remediation=f'Use a canonical SemVer version such as "since {suggested_since}".',
                )
            )

        if not new_dep.get("for_removal"):
            continue
        if not baseline_tracks_dep:
            continue
        if old_dep is not None and old_dep.get("for_removal"):
            continue
        if old_dep is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        "marked deprecated with for_removal=True without first shipping a "
                        "non-removal deprecated release"
                    ),
                    remediation=(
                        f'First deprecate with since "{suggested_since}" (for_removal=False) '
                        f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) "
                        "before promoting to for_removal=True."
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
                    surface="python",
                    code="PY_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        f"promoted to for_removal=True in {current_version} before completing "
                        f"the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release deprecation "
                        f"window since {since}"
                    ),
                    remediation=(
                        f'Keep deprecated since "{since}" without for_removal=True until at least '
                        f"{MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after {since}."
                    ),
                )
            )


def find_record_interface_method_collisions(
    surface: dict[str, Any],
) -> list[tuple[str, str, str]]:
    """Audit a Python SDK API surface for ``@dataclass`` record fields shadowing base instance methods.

    Returns a sorted list of ``(record_fqn, ancestor_fqn, member_name)`` tuples where an
    ``SdkRecord`` dataclass defines a data field whose name matches a non-static, non-property
    instance method (``kind == "method"``) on any direct or transitive ancestor class in ``surface``.
    """
    modules: dict[str, dict[str, Any]] = surface.get("modules", {})
    classes_by_simple: dict[str, list[tuple[str, str]]] = {}
    for mod_name, mod_info in modules.items():
        for cls_name in mod_info.get("classes", {}):
            classes_by_simple.setdefault(cls_name, []).append((mod_name, cls_name))

    def _resolve_base(mod_name: str, cls_name: str, raw_base: str) -> tuple[str, str] | None:
        base = raw_base.split("[", 1)[0].strip()
        if not base or base in (
            "SdkRecord",
            "SdkObject",
            "ClosableSdkObject",
            "SdkEnum",
            "SdkException",
            "Generic",
        ):
            return None
        mod_classes = modules.get(mod_name, {}).get("classes", {})
        if "." in cls_name:
            enclosing = cls_name.rsplit(".", 1)[0]
            sibling = f"{enclosing}.{base}"
            if sibling in mod_classes:
                return (mod_name, sibling)
        if base in mod_classes:
            return (mod_name, base)
        if base.startswith("_base_"):
            # Cross-module disambiguation alias: _base_<mod_underscores>_<SimpleName>
            tail = base[len("_base_") :]
            for candidate_mod, mod_info in modules.items():
                if not candidate_mod:
                    continue
                prefix = candidate_mod.replace(".", "_") + "_"
                if tail.startswith(prefix):
                    simple = tail[len(prefix) :]
                    if simple in mod_info.get("classes", {}):
                        return (candidate_mod, simple)
        matches = classes_by_simple.get(base, [])
        if len(matches) == 1:
            return matches[0]
        return None

    collisions: set[tuple[str, str, str]] = set()
    for mod_name, mod_info in modules.items():
        for cls_name, cls_info in mod_info.get("classes", {}).items():
            if not cls_info.get("is_dataclass"):
                continue
            raw_bases = cls_info.get("bases", [])
            if "SdkRecord" not in raw_bases:
                continue
            record_fields = {
                fld_name
                for fld_name, fld in cls_info.get("fields", {}).items()
                if not _is_classvar_annotation(fld.get("annotation"))
            }
            if not record_fields:
                continue
            visited: set[tuple[str, str]] = set()
            queue: list[tuple[str, str]] = []
            for raw_base in raw_bases:
                resolved = _resolve_base(mod_name, cls_name, raw_base)
                if resolved is not None and resolved not in visited:
                    queue.append(resolved)
            while queue:
                anc_mod, anc_cls_name = queue.pop(0)
                if (anc_mod, anc_cls_name) in visited:
                    continue
                visited.add((anc_mod, anc_cls_name))
                anc_cls = modules.get(anc_mod, {}).get("classes", {}).get(anc_cls_name, {})
                anc_methods = anc_cls.get("methods", {})
                for fld_name in record_fields:
                    sigs = anc_methods.get(fld_name)
                    if sigs and any(sig.get("kind") == "method" for sig in sigs):
                        collisions.add(
                            (f"{mod_name}.{cls_name}", f"{anc_mod}.{anc_cls_name}", fld_name)
                        )
                for parent_base in anc_cls.get("bases", []):
                    resolved = _resolve_base(anc_mod, anc_cls_name, parent_base)
                    if resolved is not None and resolved not in visited:
                        queue.append(resolved)
    return sorted(collisions)


def _resolve_transitive_bases(
    mod_name: str,
    cls_name: str,
    modules: dict[str, dict[str, Any]],
) -> set[str]:
    """Collect direct and transitive base class names for ``mod_name.cls_name``."""
    resolved: set[str] = set()
    visited_keys: set[tuple[str, str]] = {(mod_name, cls_name)}
    queue: list[tuple[str, str]] = [(mod_name, cls_name)]
    runtime_classes = modules.get("turboism._runtime", {}).get("classes", {})
    while queue:
        cur_mod, cur_cls = queue.pop()
        cls_record = modules.get(cur_mod, {}).get("classes", {}).get(cur_cls)
        if not isinstance(cls_record, dict):
            continue
        for base in cls_record.get("bases", []):
            resolved.add(base)
            # Strip generic arguments if any (e.g. Generic[T] -> Generic)
            base_head = base.split("[", 1)[0].strip()
            candidates: list[tuple[str, str]] = [(cur_mod, base_head)]
            if base_head in runtime_classes:
                candidates.append(("turboism._runtime", base_head))
            for cand_mod, cand_cls in candidates:
                key = (cand_mod, cand_cls)
                if key not in visited_keys and cand_cls in modules.get(cand_mod, {}).get(
                    "classes", {}
                ):
                    visited_keys.add(key)
                    queue.append(key)
    return resolved


def validate_python_compat_policy(
    policy: CompatPolicy,
    current: dict[str, Any],
    *,
    policy_path_label: str = "sdk/api-contracts/compat-policy.json",
) -> list[CompatibilityViolation]:
    """Validate Python exception entries in ``compat-policy.json`` against the current surface."""
    violations: list[CompatibilityViolation] = []
    active_divergence_symbols = {
        div["symbol"] for div in current.get("stub_divergences", []) if "symbol" in div
    }
    for entry in policy.python_stub_exceptions:
        if entry.symbol not in active_divergence_symbols:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "python_stub_exceptions entry does not match any active .py/.pyi stub "
                        "divergence in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry from python_stub_exceptions in "
                        f"{policy_path_label}."
                    ),
                )
            )

    current_modules: dict[str, dict[str, Any]] = current.get("modules", {})
    for const_entry in policy.python_constant_exceptions:
        mod_name, sep, const_name = const_entry.symbol.rpartition(".")
        mod = current_modules.get(mod_name) if sep else None
        const_rec = mod.get("constants", {}).get(const_name) if mod is not None else None
        if const_rec is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=const_entry.symbol,
                    message=(
                        "python_constant_exceptions entry does not match any public constant "
                        "in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{const_entry.symbol}' entry from "
                        f"python_constant_exceptions in {policy_path_label}."
                    ),
                )
            )
        elif const_entry.to_non_literal:
            if "value" in const_rec:
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_COMPAT_POLICY_INVALID",
                        symbol=const_entry.symbol,
                        message=(
                            "python_constant_exceptions entry expects a non-literal constant "
                            f"in the current Python SDK surface, but current value is {const_rec['value']!r}"
                        ),
                        remediation=(
                            f"Update or remove the '{const_entry.symbol}' entry in "
                            f"python_constant_exceptions in {policy_path_label}."
                        ),
                    )
                )
        elif "value" not in const_rec or not _literal_values_equal(
            const_rec["value"], const_entry.to_value
        ):
            actual_repr = repr(const_rec["value"]) if "value" in const_rec else "<non-literal>"
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=const_entry.symbol,
                    message=(
                        f"python_constant_exceptions entry pins target value {const_entry.to_value!r}, "
                        f"but current Python SDK surface value is {actual_repr}"
                    ),
                    remediation=(
                        f"Audit the new value transition and update '{const_entry.symbol}' in "
                        f"python_constant_exceptions in {policy_path_label}."
                    ),
                )
            )

    active_property_symbols: set[str] = set()
    for mod_name, mod_info in current_modules.items():
        for cls_name, cls_info in mod_info.get("classes", {}).items():
            for mname, sigs in cls_info.get("methods", {}).items():
                if any(sig.get("kind") == "property" for sig in sigs):
                    active_property_symbols.add(f"{mod_name}.{cls_name}.{mname}")
    for prop_entry in policy.python_property_promotion_exceptions:
        if prop_entry.symbol not in active_property_symbols:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=prop_entry.symbol,
                    message=(
                        "python_property_promotion_exceptions entry does not match any active "
                        "@property member in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{prop_entry.symbol}' entry from "
                        f"python_property_promotion_exceptions in {policy_path_label}."
                    ),
                )
            )
    for narrowing_entry in policy.python_narrowing_exceptions:
        matched_class: dict[str, Any] | None = None
        member_name: str | None = None
        for mod_name, mod_data in current_modules.items():
            prefix = f"{mod_name}."
            if not narrowing_entry.symbol.startswith(prefix):
                continue
            rest = narrowing_entry.symbol[len(prefix) :]
            if "." not in rest:
                continue
            cls_part, meth_part = rest.rsplit(".", 1)
            cls_rec = mod_data.get("classes", {}).get(cls_part)
            if isinstance(cls_rec, dict):
                matched_class = cls_rec
                member_name = meth_part
                break
        if matched_class is None or member_name is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=narrowing_entry.symbol,
                    message=(
                        "python_narrowing_exceptions entry does not refer to a known class in "
                        "the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{narrowing_entry.symbol}' in python_narrowing_exceptions in "
                        f"{policy_path_label}."
                    ),
                )
            )
        elif member_name in matched_class.get("methods", {}) or member_name in matched_class.get(
            "fields", {}
        ):
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=narrowing_entry.symbol,
                    message=(
                        "python_narrowing_exceptions entry still exists on the target class in "
                        "the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{narrowing_entry.symbol}' entry from "
                        f"python_narrowing_exceptions in {policy_path_label}."
                    ),
                )
            )
    active_callable_symbols: set[str] = set()
    for mod_name, mod_info in current_modules.items():
        for fname in mod_info.get("functions", {}):
            active_callable_symbols.add(f"{mod_name}.{fname}")
        for cls_name, cls_info in mod_info.get("classes", {}).items():
            for mname in cls_info.get("methods", {}):
                active_callable_symbols.add(f"{mod_name}.{cls_name}.{mname}")
    for param_narrowing_entry in policy.python_param_narrowing_exceptions:
        if param_narrowing_entry.symbol not in active_callable_symbols:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=param_narrowing_entry.symbol,
                    message=(
                        "python_param_narrowing_exceptions entry does not match any active "
                        "callable in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{param_narrowing_entry.symbol}' in "
                        f"python_param_narrowing_exceptions in {policy_path_label}."
                    ),
                )
            )
    return violations


def _check_python_module_constants(
    mod_name: str,
    old_consts: dict[str, Any],
    new_consts: dict[str, Any],
    new_exports: set[str],
    baseline_tracks_v3: bool,
    compat_policy: CompatPolicy | None,
    violations: list[CompatibilityViolation],
) -> None:
    for cname in sorted(old_consts):
        if cname not in new_consts and cname not in new_exports:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_CONSTANT_REMOVED",
                    symbol=f"{mod_name}.{cname}",
                    message="public Python module constant was removed or renamed",
                    remediation="Restore the constant or keep a deprecated alias.",
                )
            )
        elif cname in new_consts:
            old_ann = old_consts[cname].get("annotation")
            new_ann = new_consts[cname].get("annotation")
            if not _return_type_compatible(old_ann, new_ann):
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_CONSTANT_TYPE_CHANGED",
                        symbol=f"{mod_name}.{cname}",
                        message=f"module constant type changed incompatibly from '{old_ann}' to '{new_ann}'",
                        remediation="Preserve the constant's public type.",
                    )
                )
            if baseline_tracks_v3 and "value" in old_consts[cname]:
                old_val = old_consts[cname]["value"]
                has_new_val = "value" in new_consts[cname]
                new_val = new_consts[cname]["value"] if has_new_val else None
                if not has_new_val or not _literal_values_equal(old_val, new_val):
                    const_exc = (
                        compat_policy.find_python_constant_exception(f"{mod_name}.{cname}")
                        if compat_policy is not None
                        else None
                    )
                    exc_matches = (
                        const_exc is not None
                        and _literal_values_equal(const_exc.from_value, old_val)
                        and (
                            (const_exc.to_non_literal and not has_new_val)
                            or (
                                not const_exc.to_non_literal
                                and has_new_val
                                and _literal_values_equal(const_exc.to_value, new_val)
                            )
                        )
                    )
                    if not exc_matches:
                        new_val_repr = repr(new_val) if has_new_val else "<non-literal>"
                        violations.append(
                            CompatibilityViolation(
                                surface="python",
                                code="PY_CONSTANT_VALUE_CHANGED",
                                symbol=f"{mod_name}.{cname}",
                                message=(
                                    f"module constant literal value changed from {old_val!r} "
                                    f"to {new_val_repr}"
                                ),
                                remediation=(
                                    "Preserve the constant's literal value or introduce a new "
                                    "constant name for the new value."
                                ),
                            )
                        )


def _check_python_class_fields(
    cls_symbol: str,
    old_cls: dict[str, Any],
    new_cls: dict[str, Any],
    baseline_tracks_v3: bool,
    compat_policy: CompatPolicy | None,
    violations: list[CompatibilityViolation],
) -> None:
    old_fields = old_cls.get("fields", {})
    new_fields = new_cls.get("fields", {})
    is_enum = _is_enum_class(old_cls)
    is_dataclass = bool(old_cls.get("is_dataclass") and new_cls.get("is_dataclass"))
    old_dc_pos: dict[str, int] = {}
    new_dc_pos: dict[str, int] = {}
    if is_dataclass:
        old_dc_ordered = [
            name
            for name, fld in sorted(
                old_fields.items(), key=lambda item: (item[1].get("order", 0), item[0])
            )
            if not _is_classvar_annotation(fld.get("annotation"))
        ]
        new_dc_ordered = [
            name
            for name, fld in sorted(
                new_fields.items(), key=lambda item: (item[1].get("order", 0), item[0])
            )
            if not _is_classvar_annotation(fld.get("annotation"))
        ]
        old_dc_pos = {name: idx for idx, name in enumerate(old_dc_ordered)}
        new_dc_pos = {name: idx for idx, name in enumerate(new_dc_ordered)}

    for fld_name in sorted(old_fields):
        old_fld = old_fields[fld_name]
        new_fld = new_fields.get(fld_name)
        if new_fld is None:
            field_symbol = f"{cls_symbol}.{fld_name}"
            if compat_policy is not None and compat_policy.is_python_narrowing_exception(
                field_symbol
            ):
                continue
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_FIELD_REMOVED",
                    symbol=field_symbol,
                    message="public class attribute, dataclass field, or enum constant was removed",
                    remediation="Restore the attribute/field/constant or keep a deprecated property/alias.",
                )
            )
            continue
        if not _return_type_compatible(old_fld.get("annotation"), new_fld.get("annotation")):
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_FIELD_TYPE_CHANGED",
                    symbol=f"{cls_symbol}.{fld_name}",
                    message=(
                        f"field type changed incompatibly from '{old_fld.get('annotation')}' "
                        f"to '{new_fld.get('annotation')}'"
                    ),
                    remediation="Preserve the field's public type annotation.",
                )
            )
        if baseline_tracks_v3 and is_enum and "value" in old_fld:
            old_val = old_fld["value"]
            if "value" not in new_fld or not _literal_values_equal(old_val, new_fld["value"]):
                new_val_repr = repr(new_fld["value"]) if "value" in new_fld else "<non-literal>"
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_ENUM_VALUE_CHANGED",
                        symbol=f"{cls_symbol}.{fld_name}",
                        message=(
                            f"enum member literal value changed from {old_val!r} to {new_val_repr}"
                        ),
                        remediation=(
                            "Preserve the enum member's value so serialized and equality "
                            "checks remain backward-compatible."
                        ),
                    )
                )
        if is_dataclass and fld_name in old_dc_pos and fld_name in new_dc_pos:
            if old_dc_pos[fld_name] != new_dc_pos[fld_name]:
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_DATACLASS_FIELD_REORDERED",
                        symbol=f"{cls_symbol}.{fld_name}",
                        message=(
                            f"dataclass field positional order changed from index "
                            f"{old_dc_pos[fld_name]} to {new_dc_pos[fld_name]}"
                        ),
                        remediation=(
                            "Keep existing dataclass fields in their original positional order "
                            "and append new optional fields at the end."
                        ),
                    )
                )
            if old_fld.get("has_default") is True and new_fld.get("has_default") is False:
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_DATACLASS_FIELD_DEFAULT_REMOVED",
                        symbol=f"{cls_symbol}.{fld_name}",
                        message="dataclass field lost its default value and became required",
                        remediation=(
                            "Restore a default value on the dataclass field so existing "
                            "callers remain compatible."
                        ),
                    )
                )

    if is_dataclass:
        for fld_name in sorted(new_fields):
            if fld_name in old_fields:
                continue
            new_fld = new_fields[fld_name]
            if _is_classvar_annotation(new_fld.get("annotation")):
                continue
            if not new_fld.get("has_default", False):
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_DATACLASS_REQUIRED_FIELD_ADDED",
                        symbol=f"{cls_symbol}.{fld_name}",
                        message="added new required dataclass field without a default value",
                        remediation=(
                            "Provide a default value for the new dataclass field and append "
                            "it after existing fields."
                        ),
                    )
                )


def _check_python_class_methods(
    cls_symbol: str,
    old_cls: dict[str, Any],
    new_cls: dict[str, Any],
    old_type_vars: dict[str, Any],
    new_type_vars: dict[str, Any],
    compat_policy: CompatPolicy | None,
    violations: list[CompatibilityViolation],
) -> None:
    new_fields = new_cls.get("fields", {})
    old_methods = old_cls.get("methods", {})
    new_methods = new_cls.get("methods", {})
    for mname in sorted(old_methods):
        target_new_sigs = new_methods.get(mname)
        new_dc_opts = new_cls.get("dataclass_options") or {}
        if (
            mname == "__init__"
            and target_new_sigs is None
            and not old_cls.get("is_dataclass")
            and new_cls.get("is_dataclass")
            and new_dc_opts.get("init", True)
            and not any(
                _is_initvar_annotation(fld.get("annotation")) for fld in new_fields.values()
            )
        ):
            cls_kw_only = bool(new_dc_opts.get("kw_only", False))
            dc_params = [
                {
                    "name": fld_name,
                    "annotation": fld.get("annotation"),
                    "has_default": bool(fld.get("has_default", False)),
                    "kind": (
                        "kwonly" if (cls_kw_only or fld.get("kw_only", False)) else "pos_or_kw"
                    ),
                }
                for fld_name, fld in sorted(
                    new_fields.items(), key=lambda item: (item[1].get("order", 0), item[0])
                )
                if not _is_classvar_annotation(fld.get("annotation")) and fld.get("init", True)
            ]
            target_new_sigs = [
                {
                    "is_async": False,
                    "kind": "method",
                    "params": dc_params,
                    "return_annotation": "None",
                }
            ]
        member_symbol = f"{cls_symbol}.{mname}"
        if (
            target_new_sigs is None
            and compat_policy is not None
            and compat_policy.is_python_narrowing_exception(member_symbol)
        ):
            continue
        _check_callable_overloads(
            symbol=member_symbol,
            code_removed="PY_METHOD_REMOVED",
            code_sig="PY_METHOD_SIGNATURE_CHANGED",
            old_sigs=old_methods[mname],
            new_sigs=target_new_sigs,
            violations=violations,
            old_type_vars=old_type_vars,
            new_type_vars=new_type_vars,
            allow_zero_arg_property_promotion=(
                compat_policy is not None
                and compat_policy.is_python_property_promotion_exception(member_symbol)
            ),
            allow_any_param_narrowing=(
                compat_policy is not None
                and compat_policy.is_python_param_narrowing_exception(member_symbol)
            ),
        )


def _is_plugin_cli_internal_narrowing(
    mod_name: str,
    old_mod: dict[str, Any],
    new_mod: dict[str, Any],
) -> bool:
    """Allow one-time narrowing of ``turboism.plugin_cli`` from legacy leaked internals to ``main``.

    Pre-narrowing ``main`` snapshots leaked internal ``_plugin_cli_*.py`` helpers/constants
    (including ``ValidationIssue`` and ``MANIFEST_FILE``) because ``plugin_cli.py`` lacked
    ``__all__``. Published release ``v0.70.19-beta.1`` did not include ``turboism.plugin_cli``.
    When ``new_mod`` explicitly narrows its public surface strictly to ``main``, waive removal
    violations for the leaked internal symbols while continuing to check ``main`` itself.
    """
    if mod_name != "turboism.plugin_cli":
        return False
    new_exports = set(new_mod.get("exports", []))
    new_funcs = new_mod.get("functions", {})
    if (
        new_exports != {"main"}
        or list(new_funcs.keys()) != ["main"]
        or bool(new_mod.get("classes"))
        or bool(new_mod.get("constants"))
    ):
        return False
    old_classes = old_mod.get("classes", {})
    old_consts = old_mod.get("constants", {})
    return "ValidationIssue" in old_classes and "MANIFEST_FILE" in old_consts


def check_python_compatibility(
    baseline: dict[str, Any],
    current: dict[str, Any],
    *,
    current_version: str | None = None,
    compat_policy: CompatPolicy | None = None,
) -> list[CompatibilityViolation]:
    """Compare a baseline Python SDK surface against ``current`` and return breaking violations."""
    violations: list[CompatibilityViolation] = []
    baseline_tracks_v3 = int(baseline.get("schemaVersion", 1)) >= 3
    old_modules: dict[str, dict[str, Any]] = baseline.get("modules", {})
    new_modules: dict[str, dict[str, Any]] = current.get("modules", {})

    for mod_name in sorted(old_modules):
        old_mod = old_modules[mod_name]
        new_mod = new_modules.get(mod_name)
        if new_mod is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_MODULE_REMOVED",
                    symbol=mod_name,
                    message="public Python SDK module was removed or renamed",
                    remediation="Restore the module or provide a deprecated re-export shim module.",
                )
            )
            continue

        is_plugin_cli_narrowing = _is_plugin_cli_internal_narrowing(mod_name, old_mod, new_mod)

        # 1. Module exports
        new_exports = set(new_mod.get("exports", []))
        for export_name in sorted(old_mod.get("exports", [])):
            if export_name not in new_exports:
                if is_plugin_cli_narrowing and export_name != "main":
                    continue
                if (
                    export_name in old_mod.get("classes", {})
                    or export_name in old_mod.get("functions", {})
                    or export_name in old_mod.get("constants", {})
                ):
                    continue
                if mod_name != "turboism._runtime" and (
                    export_name == "SdkEnumValue"
                    or (mod_name.startswith("turboism.") and export_name == "SdkFuture")
                ):
                    continue
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_EXPORT_REMOVED",
                        symbol=f"{mod_name}.{export_name}",
                        message="public Python SDK export/alias was removed",
                        remediation="Keep re-exporting the symbol (or provide a deprecated alias).",
                    )
                )

        # 2. Module constants
        if not is_plugin_cli_narrowing:
            _check_python_module_constants(
                mod_name,
                old_mod.get("constants", {}),
                new_mod.get("constants", {}),
                new_exports,
                baseline_tracks_v3,
                compat_policy,
                violations,
            )

        # 3. Module functions
        old_type_vars = old_mod.get("type_vars") or {}
        new_type_vars = new_mod.get("type_vars") or {}
        old_funcs = old_mod.get("functions", {})
        new_funcs = new_mod.get("functions", {})
        for fname in sorted(old_funcs):
            if is_plugin_cli_narrowing and fname != "main":
                continue
            func_symbol = f"{mod_name}.{fname}"
            _check_callable_overloads(
                symbol=func_symbol,
                code_removed="PY_FUNCTION_REMOVED",
                code_sig="PY_FUNCTION_SIGNATURE_CHANGED",
                old_sigs=old_funcs[fname],
                new_sigs=new_funcs.get(fname),
                violations=violations,
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
                allow_any_param_narrowing=(
                    compat_policy is not None
                    and compat_policy.is_python_param_narrowing_exception(func_symbol)
                ),
            )

        # 4. Classes
        if is_plugin_cli_narrowing:
            continue
        old_classes = old_mod.get("classes", {})
        new_classes = new_mod.get("classes", {})
        for cls_name in sorted(old_classes):
            old_cls = old_classes[cls_name]
            new_cls = new_classes.get(cls_name)
            cls_symbol = f"{mod_name}.{cls_name}"
            if new_cls is None:
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_CLASS_REMOVED",
                        symbol=cls_symbol,
                        message="public Python SDK class was removed or renamed",
                        remediation="Restore the class or keep a deprecated alias/subclass forwarding to the replacement.",
                    )
                )
                continue

            if old_cls.get("is_dataclass") and not new_cls.get("is_dataclass"):
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_CLASS_KIND_CHANGED",
                        symbol=cls_symbol,
                        message="dataclass was converted to a non-dataclass",
                        remediation="Keep the class as a @dataclass.",
                    )
                )

            if baseline_tracks_v3 and old_cls.get("is_dataclass") and new_cls.get("is_dataclass"):
                old_dc_opts = {
                    **_DATACLASS_OPTION_DEFAULTS,
                    **(old_cls.get("dataclass_options") or {}),
                }
                new_dc_opts = {
                    **_DATACLASS_OPTION_DEFAULTS,
                    **(new_cls.get("dataclass_options") or {}),
                }
                for opt in ("frozen", "kw_only", "slots"):
                    if not old_dc_opts[opt] and new_dc_opts[opt]:
                        violations.append(
                            CompatibilityViolation(
                                surface="python",
                                code="PY_DATACLASS_MODIFIER_CHANGED",
                                symbol=cls_symbol,
                                message=f"@dataclass modifier '{opt}' tightened from False to True",
                                remediation=(
                                    f"Keep {opt}=False on existing @dataclass types to preserve "
                                    "backward-compatible construction and attribute semantics."
                                ),
                            )
                        )
                for opt in ("init", "eq", "order"):
                    if old_dc_opts[opt] and not new_dc_opts[opt]:
                        violations.append(
                            CompatibilityViolation(
                                surface="python",
                                code="PY_DATACLASS_MODIFIER_CHANGED",
                                symbol=cls_symbol,
                                message=f"@dataclass modifier '{opt}' disabled from True to False",
                                remediation=(
                                    f"Keep {opt}=True on existing @dataclass types so callers "
                                    "continue to rely on generated dataclass methods."
                                ),
                            )
                        )

            new_bases = _resolve_transitive_bases(mod_name, cls_name, new_modules)
            for base in old_cls.get("bases", []):
                if base not in new_bases:
                    violations.append(
                        CompatibilityViolation(
                            surface="python",
                            code="PY_CLASS_BASE_REMOVED",
                            symbol=cls_symbol,
                            message=f"base class '{base}' was removed from class hierarchy",
                            remediation="Preserve existing base classes in the class definition.",
                        )
                    )

            _check_python_class_fields(
                cls_symbol, old_cls, new_cls, baseline_tracks_v3, compat_policy, violations
            )
            _check_python_class_methods(
                cls_symbol,
                old_cls,
                new_cls,
                old_type_vars,
                new_type_vars,
                compat_policy,
                violations,
            )

    for div in current.get("stub_divergences", []):
        sym = div["symbol"]
        if compat_policy is not None and compat_policy.is_python_stub_exception(sym):
            continue
        violations.append(
            CompatibilityViolation(
                surface="python",
                code="PY_STUB_RUNTIME_DIVERGENCE",
                symbol=sym,
                message=f".pyi stub diverges from runtime .py: {div['detail']}",
                remediation=(
                    "Align the runtime .py implementation with its .pyi stub (or register an "
                    "audited legacy exception in sdk/api-contracts/compat-policy.json under "
                    "python_stub_exceptions)."
                ),
            )
        )

    _check_python_deprecations(baseline, current, violations, current_version=current_version)
    return violations
