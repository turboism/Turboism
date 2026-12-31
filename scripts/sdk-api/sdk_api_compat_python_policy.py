"""Python SDK compatibility policy validation against the current extracted surface."""

from __future__ import annotations

from typing import Any

from sdk_api_compat_java import CompatibilityViolation, CompatPolicy
from sdk_api_compat_python_extract import _literal_values_equal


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
