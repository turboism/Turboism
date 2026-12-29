"""Type subtyping, generic normalization, and callable signature compatibility checks."""

from __future__ import annotations

import ast
from typing import Any

from sdk_api_compat_java import CompatibilityViolation
from sdk_api_compat_python_extract import (
    _SYNTHETIC_PARAM_NAME_RE,
    _literal_values_equal,
    _normalize_base_name,
)

def _split_union_types(annotation: str) -> set[str]:
    """Split top-level ``A | B`` or ``Union[A, B]`` into member type strings."""
    cleaned = annotation.strip()
    if cleaned.startswith("Union[") and cleaned.endswith("]"):
        cleaned = cleaned[len("Union[") : -1]
        return {part.strip() for part in _split_top_level(cleaned, ",")}
    if cleaned.startswith("Optional[") and cleaned.endswith("]"):
        inner = cleaned[len("Optional[") : -1].strip()
        return {inner, "None"}
    parts = _split_top_level(cleaned, "|")
    if len(parts) > 1:
        return {part.strip() for part in parts}
    return {cleaned}


def _split_top_level(text: str, sep: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    start = 0
    for idx, ch in enumerate(text):
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth = max(0, depth - 1)
        elif ch == sep and depth == 0:
            parts.append(text[start:idx])
            start = idx + 1
    parts.append(text[start:])
    return parts


_TOP_TYPES: frozenset[str] = frozenset({"Any", "object"})
_STRIPPED_QUALIFIERS: tuple[str, ...] = ("typing.", "collections.abc.")
_FIRST_ARG_COVARIANT_SUPERTYPES: dict[str, frozenset[str]] = {
    "Generator": frozenset({"Iterator", "Iterable"}),
    "Iterator": frozenset({"Iterable"}),
    "Sequence": frozenset({"Collection", "Iterable"}),
    "Collection": frozenset({"Iterable"}),
    "list": frozenset({"Sequence", "Collection", "Iterable"}),
    "List": frozenset({"Sequence", "Collection", "Iterable"}),
    "frozenset": frozenset({"AbstractSet", "Collection", "Iterable"}),
    "set": frozenset({"AbstractSet", "Collection", "Iterable"}),
}
_COVARIANT_SAME_BASE: frozenset[str] = frozenset(
    {
        "Iterator",
        "Iterable",
        "Sequence",
        "Collection",
        "AbstractSet",
        "frozenset",
        "Mapping",
        "Generator",
    }
)


def _parse_generic(annotation: str) -> tuple[str, list[str]] | None:
    """Split a top-level ``Base[arg1, arg2]`` annotation into base name and argument strings."""
    cleaned = annotation.strip()
    open_idx = cleaned.find("[")
    if open_idx <= 0 or not cleaned.endswith("]"):
        return None
    depth = 0
    for idx in range(open_idx, len(cleaned)):
        ch = cleaned[idx]
        if ch in "([{":
            depth += 1
        elif ch in ")]}":
            depth -= 1
            if depth == 0 and idx != len(cleaned) - 1:
                return None
    if depth != 0:
        return None
    base = _normalize_base_name(cleaned[:open_idx])
    inner = cleaned[open_idx + 1 : -1].strip()
    args = [part.strip() for part in _split_top_level(inner, ",")] if inner else []
    return base, args


def _parse_callable_params(param_spec: str) -> list[str] | None:
    cleaned = param_spec.strip()
    if not (cleaned.startswith("[") and cleaned.endswith("]")):
        return None
    inner = cleaned[1:-1].strip()
    if not inner:
        return []
    return [part.strip() for part in _split_top_level(inner, ",")]


def _is_subtype(sub: str, sup: str) -> bool:
    """Return True when a value of type ``sub`` satisfies an expectation of type ``sup``."""
    sub_clean = sub.strip()
    sup_clean = sup.strip()
    if sub_clean == sup_clean:
        return True
    if sup_clean in _TOP_TYPES:
        return True

    sub_union = _split_union_types(sub_clean)
    if len(sub_union) > 1:
        return all(_is_subtype(member, sup_clean) for member in sub_union)

    sup_union = _split_union_types(sup_clean)
    if len(sup_union) > 1:
        return any(_is_subtype(sub_clean, member) for member in sup_union)

    sub_parsed = _parse_generic(sub_clean)
    sup_parsed = _parse_generic(sup_clean)

    # An unparameterized generic class (e.g. SdkFuture) represents Class[Any, ...] per PEP 484.
    if sub_parsed is not None and sup_parsed is None:
        return sub_parsed[0] == _normalize_base_name(sup_clean)
    if sub_parsed is None and sup_parsed is not None:
        return _normalize_base_name(sub_clean) == sup_parsed[0]

    if sub_parsed is None or sup_parsed is None:
        return _normalize_base_name(sub_clean) == _normalize_base_name(sup_clean)

    sub_base, sub_args = sub_parsed
    sup_base, sup_args = sup_parsed

    if (
        sub_base == "Callable"
        and sup_base == "Callable"
        and len(sub_args) == 2
        and len(sup_args) == 2
    ):
        if not _is_subtype(sub_args[1], sup_args[1]):
            return False
        if sup_args[0] == "...":
            return True
        sub_params = _parse_callable_params(sub_args[0])
        sup_params = _parse_callable_params(sup_args[0])
        if sub_params is None or sup_params is None or len(sub_params) != len(sup_params):
            return False
        return all(_is_subtype(tp, sp) for sp, tp in zip(sub_params, sup_params, strict=False))

    if sup_base in _FIRST_ARG_COVARIANT_SUPERTYPES.get(sub_base, frozenset()):
        if sub_args and len(sup_args) == 1:
            return _is_subtype(sub_args[0], sup_args[0])
        return False

    if sub_base == sup_base and sub_base in _COVARIANT_SAME_BASE and len(sub_args) == len(sup_args):
        return all(_is_subtype(sa, ta) for sa, ta in zip(sub_args, sup_args, strict=False))

    return False


def _substitute_type_vars(annotation: str | None, type_vars: dict[str, str] | None) -> str | None:
    """Replace module-level TypeVar names in ``annotation`` with their upper bounds."""
    if not annotation or not type_vars:
        return annotation
    try:
        expr = ast.parse(annotation, mode="eval")
    except SyntaxError:
        return annotation

    resolved_type_vars: dict[str, str] = type_vars

    class _Replacer(ast.NodeTransformer):
        def visit_Name(self, node: ast.Name) -> ast.AST:
            """Replace a TypeVar ``ast.Name`` node with its resolved upper-bound AST."""
            bound = resolved_type_vars.get(node.id)
            if bound is None:
                return node
            try:
                return ast.parse(bound, mode="eval").body
            except SyntaxError:
                return node

    replaced = _Replacer().visit(expr)
    return ast.unparse(replaced)


def _param_type_compatible(
    old_ann: str | None,
    new_ann: str | None,
    *,
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
) -> bool:
    """Contravariant parameter type check: accepting a wider type (or Any) is compatible."""
    if old_ann is None or new_ann is None or old_ann == new_ann:
        return True
    if _is_subtype(old_ann, new_ann):
        return True
    old_sub = _substitute_type_vars(old_ann, old_type_vars)
    new_sub = _substitute_type_vars(new_ann, new_type_vars)
    if (old_sub != old_ann or new_sub != new_ann) and old_sub is not None and new_sub is not None:
        return _is_subtype(old_sub, new_sub)
    return False


def _return_type_compatible(
    old_ann: str | None,
    new_ann: str | None,
    *,
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
) -> bool:
    """Covariant return type check: returning a subtype or narrowing from Any is compatible."""
    if old_ann is None or new_ann is None or old_ann == new_ann:
        return True
    if _is_subtype(new_ann, old_ann):
        return True
    old_sub = _substitute_type_vars(old_ann, old_type_vars)
    new_sub = _substitute_type_vars(new_ann, new_type_vars)
    if (old_sub != old_ann or new_sub != new_ann) and old_sub is not None and new_sub is not None:
        return _is_subtype(new_sub, old_sub)
    return False


def _signature_incompatible_reason(
    old_sig: dict[str, Any],
    new_sig: dict[str, Any],
    *,
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
    allow_zero_arg_property_promotion: bool = False,
    allow_any_param_narrowing: bool = False,
) -> str | None:
    """Return None if ``new_sig`` is backward-compatible with ``old_sig``, else a diagnostic reason."""
    if old_sig["is_async"] != new_sig["is_async"]:
        return f"async modifier changed from {old_sig['is_async']} to {new_sig['is_async']}"

    if old_sig["kind"] != new_sig["kind"]:
        is_audited_promotion = (
            allow_zero_arg_property_promotion
            and old_sig["kind"] == "method"
            and new_sig["kind"] == "property"
            and not old_sig["params"]
            and not new_sig["params"]
        )
        if not is_audited_promotion:
            return f"callable kind changed from '{old_sig['kind']}' to '{new_sig['kind']}'"

    old_params = old_sig["params"]
    new_params = new_sig["params"]

    old_pos = [p for p in old_params if p["kind"] in ("posonly", "pos_or_kw")]
    new_pos = [p for p in new_params if p["kind"] in ("posonly", "pos_or_kw")]
    old_vararg = next((p for p in old_params if p["kind"] == "vararg"), None)
    new_vararg = next((p for p in new_params if p["kind"] == "vararg"), None)
    old_kwonly = {p["name"]: p for p in old_params if p["kind"] == "kwonly"}
    new_kwonly = {p["name"]: p for p in new_params if p["kind"] == "kwonly"}
    new_pos_or_kw = {p["name"]: p for p in new_params if p["kind"] == "pos_or_kw"}
    old_varkw = next((p for p in old_params if p["kind"] == "varkw"), None)
    new_varkw = next((p for p in new_params if p["kind"] == "varkw"), None)

    if old_vararg is not None and new_vararg is None:
        return f"removed variadic positional parameter '*{old_vararg['name']}'"
    if old_varkw is not None and new_varkw is None:
        return f"removed variadic keyword parameter '**{old_varkw['name']}'"

    # Check every old positional parameter is still accepted.
    for idx, op in enumerate(old_pos):
        if idx < len(new_pos):
            np = new_pos[idx]
            if op["kind"] == "pos_or_kw":
                if np["kind"] == "posonly":
                    return f"parameter '{op['name']}' became positional-only"
                if np["name"] != op["name"]:
                    is_synthetic_upgrade = (
                        _SYNTHETIC_PARAM_NAME_RE.match(op["name"]) is not None
                        and _SYNTHETIC_PARAM_NAME_RE.match(np["name"]) is None
                    )
                    if not is_synthetic_upgrade:
                        return f"parameter at position {idx} renamed from '{op['name']}' to '{np['name']}'"
            if op["has_default"] and not np["has_default"]:
                return (
                    f"optional parameter '{op['name']}' lost its default value and became required"
                )
            if not _param_type_compatible(
                op["annotation"],
                np["annotation"],
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
            ) and not (
                allow_any_param_narrowing
                and op["annotation"] == "Any"
                and np["annotation"] is not None
            ):
                return f"parameter '{op['name']}' type changed incompatibly from '{op['annotation']}' to '{np['annotation']}'"
        elif new_vararg is not None:
            # Positional calls still accepted via *args, but keyword calls fail if op was pos_or_kw without **kwargs.
            if op["kind"] == "pos_or_kw" and new_varkw is None and op["name"] not in new_kwonly:
                return f"keyword-callable parameter '{op['name']}' was removed"
        else:
            return f"parameter '{op['name']}' at position {idx} was removed"

    # Any newly added positional parameter beyond len(old_pos) MUST have a default.
    for idx in range(len(old_pos), len(new_pos)):
        np = new_pos[idx]
        if not np["has_default"]:
            return f"added new required positional parameter '{np['name']}' without a default value"

    # Check every old keyword-only parameter is still accepted.
    for name, op in old_kwonly.items():
        np = new_kwonly.get(name) or new_pos_or_kw.get(name)
        if np is None:
            if new_varkw is None:
                return f"keyword-only parameter '{name}' was removed"
            continue
        if op["has_default"] and not np["has_default"]:
            return f"optional keyword-only parameter '{name}' lost its default value and became required"
        if not _param_type_compatible(
            op["annotation"],
            np["annotation"],
            old_type_vars=old_type_vars,
            new_type_vars=new_type_vars,
        ) and not (
            allow_any_param_narrowing and op["annotation"] == "Any" and np["annotation"] is not None
        ):
            return f"keyword-only parameter '{name}' type changed incompatibly from '{op['annotation']}' to '{np['annotation']}'"

    # Any newly added keyword-only parameter MUST have a default.
    for name, np in new_kwonly.items():
        if name not in old_kwonly and not any(op["name"] == name for op in old_pos):
            if not np["has_default"]:
                return f"added new required keyword-only parameter '{name}' without a default value"

    old_ret = old_sig["return_annotation"]
    new_ret = new_sig["return_annotation"]
    if not _return_type_compatible(
        old_ret,
        new_ret,
        old_type_vars=old_type_vars,
        new_type_vars=new_type_vars,
    ):
        return f"return type changed incompatibly from '{old_ret}' to '{new_ret}'"

    return None


def _check_callable_overloads(
    symbol: str,
    code_removed: str,
    code_sig: str,
    old_sigs: list[dict[str, Any]],
    new_sigs: list[dict[str, Any]] | None,
    violations: list[CompatibilityViolation],
    *,
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
    allow_zero_arg_property_promotion: bool = False,
    allow_any_param_narrowing: bool = False,
) -> None:
    if not new_sigs:
        violations.append(
            CompatibilityViolation(
                surface="python",
                code=code_removed,
                symbol=symbol,
                message="public Python callable was removed or renamed",
                remediation=(
                    "Restore the callable or keep a deprecated wrapper (emitting DeprecationWarning) "
                    "that delegates to the replacement."
                ),
            )
        )
        return

    for old_sig in old_sigs:
        reasons: list[str] = []
        matched = False
        for new_sig in new_sigs:
            reason = _signature_incompatible_reason(
                old_sig,
                new_sig,
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
                allow_zero_arg_property_promotion=allow_zero_arg_property_promotion,
                allow_any_param_narrowing=allow_any_param_narrowing,
            )
            if reason is None:
                matched = True
                break
            reasons.append(reason)
        if not matched:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code=code_sig,
                    symbol=symbol,
                    message=f"incompatible signature change: {reasons[0]}",
                    remediation=(
                        "Keep the existing parameter names, defaults, and compatible types "
                        "(add new parameters with default values or keep a deprecated overload/shim)."
                    ),
                )
            )


def _matching_baseline_sig_deprecation(
    new_sig: dict[str, Any],
    old_sigs: list[dict[str, Any]] | None,
    *,
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
) -> dict[str, Any] | None:
    if not old_sigs:
        return None
    for old_sig in old_sigs:
        if (
            _signature_incompatible_reason(
                old_sig,
                new_sig,
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
            )
            is None
        ):
            dep = old_sig.get("deprecation")
            if dep is not None:
                return dep
    return None
