"""Python SDK public API surface extractor and backward-compatibility checker.

Inspects the generated ``turboism`` Python SDK package (``.py`` + ``.pyi`` stubs) and the
hand-written runtime module (``scripts/python_sdk_template/_runtime.py``) purely via ``ast``
(no runtime imports or side effects) and detects breaking changes against a baseline snapshot.
"""

from __future__ import annotations

import ast
import json
import re
from pathlib import Path
from typing import Any

from sdk_api_compat_bridge import resolve_python_plugin_cli_files, resolve_python_runtime_files
from sdk_api_compat_java import (
    MIN_DEPRECATION_MINOR_WINDOW,
    CompatibilityViolation,
    CompatPolicy,
    _deprecation_window_elapsed,
    _parse_semver,
)

_SYNTHETIC_PARAM_NAME_RE = re.compile(r"^arg_\d+$")
_SINCE_RE = re.compile(r"\bsince\s+([^\s,;()]+)", re.IGNORECASE)
_FOR_REMOVAL_RE = re.compile(
    r"\b(?:scheduled\s+for\s+removal|for\s+removal|for_removal\s*=\s*true)\b",
    re.IGNORECASE,
)


PYTHON_SURFACE_FORMAT = "turboism.python-sdk-api-surface"
PYTHON_SURFACE_SCHEMA_VERSION = 3

_DATACLASS_OPTION_DEFAULTS: dict[str, bool] = {
    "init": True,
    "eq": True,
    "order": False,
    "frozen": False,
    "kw_only": False,
    "slots": False,
}

_ENUM_BASE_NAMES: frozenset[str] = frozenset(
    {
        "Enum",
        "IntEnum",
        "StrEnum",
        "Flag",
        "IntFlag",
        "ReprEnum",
        "SdkEnum",
    }
)

# Dunder protocol methods that form part of the public Python API contract.
PUBLIC_DUNDERS = frozenset(
    {
        "__init__",
        "__enter__",
        "__exit__",
        "__aenter__",
        "__aexit__",
        "__await__",
        "__iter__",
        "__next__",
        "__len__",
        "__getitem__",
        "__setitem__",
        "__delitem__",
        "__contains__",
        "__call__",
        "__bool__",
    }
)

# Internal typing / codegen helper imports that are not public SDK exports.
_IGNORED_IMPORT_MODULES = frozenset(
    {
        "__future__",
        "dataclasses",
        "sys",
        "typing",
        "typing_extensions",
        "warnings",
        "collections.abc",
    }
)
_IGNORED_EXPORT_NAMES = frozenset(
    {
        "Any",
        "Callable",
        "ClassVar",
        "Final",
        "Iterator",
        "Sequence",
        "dataclass",
        "deprecated",
        "overload",
        "register_generated_class",
        "annotations",
    }
)


def _is_public_name(name: str) -> bool:
    return bool(name) and not name.startswith("_")


def _is_public_method_name(name: str) -> bool:
    return _is_public_name(name) or name in PUBLIC_DUNDERS


def _unparse_opt(node: ast.AST | None) -> str | None:
    if node is None:
        return None
    return ast.unparse(node)


def _decorator_names(decorators: list[ast.expr]) -> list[str]:
    names: list[str] = []
    for dec in decorators:
        if isinstance(dec, ast.Name):
            names.append(dec.id)
        elif isinstance(dec, ast.Attribute):
            names.append(dec.attr)
        elif isinstance(dec, ast.Call):
            if isinstance(dec.func, ast.Name):
                names.append(dec.func.id)
            elif isinstance(dec.func, ast.Attribute):
                names.append(dec.func.attr)
    return names


def _const_str(node: ast.AST | None) -> str | None:
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return node.value
    return None


def _const_bool(node: ast.AST | None) -> bool | None:
    if isinstance(node, ast.Constant) and isinstance(node.value, bool):
        return node.value
    return None


def _extract_safe_literal(node: ast.expr | None) -> tuple[bool, Any]:
    """Extract a JSON-safe static literal value from an AST expression without dynamic evaluation."""
    if node is None:
        return False, None
    if isinstance(node, ast.Constant):
        if node.value is None or isinstance(node.value, (bool, int, float, str)):
            return True, node.value
        return False, None
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
        ok, operand = _extract_safe_literal(node.operand)
        if ok and isinstance(operand, (int, float)) and not isinstance(operand, bool):
            return True, (+operand if isinstance(node.op, ast.UAdd) else -operand)
        return False, None
    if isinstance(node, ast.Tuple):
        items: list[Any] = []
        for elt in node.elts:
            ok, val = _extract_safe_literal(elt)
            if not ok:
                return False, None
            items.append(val)
        return True, items
    if isinstance(node, ast.BinOp) and isinstance(
        node.op, (ast.Add, ast.Sub, ast.Mult, ast.LShift, ast.RShift, ast.BitOr, ast.BitAnd)
    ):
        ok_l, left = _extract_safe_literal(node.left)
        ok_r, right = _extract_safe_literal(node.right)
        if (
            ok_l
            and ok_r
            and isinstance(left, int)
            and isinstance(right, int)
            and not isinstance(left, bool)
            and not isinstance(right, bool)
        ):
            if isinstance(node.op, ast.Add):
                return True, left + right
            if isinstance(node.op, ast.Sub):
                return True, left - right
            if isinstance(node.op, ast.Mult):
                return True, left * right
            if isinstance(node.op, ast.LShift) and 0 <= right <= 64:
                return True, left << right
            if isinstance(node.op, ast.RShift) and 0 <= right <= 64:
                return True, left >> right
            if isinstance(node.op, ast.BitOr):
                return True, left | right
            if isinstance(node.op, ast.BitAnd):
                return True, left & right
        return False, None
    return False, None


def _extract_sdk_enum_value(node: ast.expr | None) -> tuple[bool, Any]:
    """Extract the canonical wire value ``[enum_type, member_name]`` from an ``SdkEnum`` call."""
    if not isinstance(node, ast.Call):
        return False, None
    inner: ast.expr = node
    func = node.func
    fname = (
        func.id
        if isinstance(func, ast.Name)
        else (func.attr if isinstance(func, ast.Attribute) else None)
    )
    if fname == "_SdkDeprecatedConstant" and node.args:
        inner = node.args[0]
    if not isinstance(inner, ast.Call) or len(inner.args) != 2 or inner.keywords:
        return False, None
    enum_type = _const_str(inner.args[0])
    member_name = _const_str(inner.args[1])
    if enum_type is not None and member_name is not None:
        return True, [enum_type, member_name]
    return False, None


def _extract_dataclass_options(decorators: list[ast.expr]) -> dict[str, bool] | None:
    """Return normalized ``@dataclass`` option booleans if the class is a dataclass, else None."""
    for dec in decorators:
        if isinstance(dec, ast.Name) and dec.id == "dataclass":
            return dict(_DATACLASS_OPTION_DEFAULTS)
        if isinstance(dec, ast.Attribute) and dec.attr == "dataclass":
            return dict(_DATACLASS_OPTION_DEFAULTS)
        if isinstance(dec, ast.Call):
            func = dec.func
            fname = (
                func.id
                if isinstance(func, ast.Name)
                else (func.attr if isinstance(func, ast.Attribute) else None)
            )
            if fname == "dataclass":
                opts = dict(_DATACLASS_OPTION_DEFAULTS)
                for kw in dec.keywords:
                    if kw.arg in opts:
                        bval = _const_bool(kw.value)
                        if bval is not None:
                            opts[kw.arg] = bval
                return opts
    return None


def _literal_values_equal(old_val: Any, new_val: Any) -> bool:
    """Compare two extracted literal values with strict type equality (e.g. ``True != 1``)."""
    if type(old_val) is not type(new_val):
        return False
    if isinstance(old_val, list):
        return len(old_val) == len(new_val) and all(
            _literal_values_equal(a, b) for a, b in zip(old_val, new_val, strict=False)
        )
    return bool(old_val == new_val)


def _is_enum_class(cls_record: dict[str, Any]) -> bool:
    for base in cls_record.get("bases", []):
        cleaned = _normalize_base_name(base)
        simple = cleaned.split("[", 1)[0].rsplit(".", 1)[-1]
        if simple in _ENUM_BASE_NAMES:
            return True
    return False


def _make_deprecation(
    *,
    since: str = "",
    for_removal: bool = False,
    message: str = "",
) -> dict[str, Any]:
    return {
        "deprecated": True,
        "since": since.strip(),
        "for_removal": bool(for_removal),
        "message": " ".join(message.split()),
    }


def _parse_deprecation_message(message: str) -> dict[str, Any]:
    cleaned = " ".join(message.split())
    since = ""
    match = _SINCE_RE.search(cleaned)
    if match:
        since = match.group(1).rstrip(".")
    for_removal = bool(_FOR_REMOVAL_RE.search(cleaned))
    return _make_deprecation(since=since, for_removal=for_removal, message=cleaned)


def _extract_decorator_deprecation(decorators: list[ast.expr]) -> dict[str, Any] | None:
    for dec in decorators:
        if not isinstance(dec, ast.Call):
            continue
        func = dec.func
        fname = (
            func.id
            if isinstance(func, ast.Name)
            else (func.attr if isinstance(func, ast.Attribute) else None)
        )
        if fname != "deprecated":
            continue
        msg = _const_str(dec.args[0]) if dec.args else None
        since_kw: str | None = None
        for_removal_kw: bool | None = None
        for kw in dec.keywords:
            if kw.arg == "message" and msg is None:
                msg = _const_str(kw.value)
            elif kw.arg == "since":
                since_kw = _const_str(kw.value)
            elif kw.arg == "for_removal":
                for_removal_kw = _const_bool(kw.value)
        parsed = _parse_deprecation_message(msg or "")
        if since_kw is not None:
            parsed["since"] = since_kw.strip()
        if for_removal_kw is not None:
            parsed["for_removal"] = for_removal_kw
        return parsed
    return None


def _extract_warn_call_deprecation(body: list[ast.stmt]) -> dict[str, Any] | None:
    for stmt in body:
        if not isinstance(stmt, ast.Expr) or not isinstance(stmt.value, ast.Call):
            continue
        call = stmt.value
        func = call.func
        fname = (
            func.id
            if isinstance(func, ast.Name)
            else (func.attr if isinstance(func, ast.Attribute) else None)
        )
        if fname != "_warn_deprecated":
            continue
        since = _const_str(call.args[1]) if len(call.args) >= 2 else ""
        replacement = _const_str(call.args[2]) if len(call.args) >= 3 else ""
        for_removal = False
        for kw in call.keywords:
            if kw.arg == "since":
                val = _const_str(kw.value)
                if val is not None:
                    since = val
            elif kw.arg == "replacement":
                val = _const_str(kw.value)
                if val is not None:
                    replacement = val
            elif kw.arg == "for_removal":
                bval = _const_bool(kw.value)
                if bval is not None:
                    for_removal = bval
        return _make_deprecation(
            since=since or "",
            for_removal=for_removal,
            message=replacement or "",
        )
    return None


def _extract_descriptor_deprecation(value: ast.expr | None) -> dict[str, Any] | None:
    if not isinstance(value, ast.Call):
        return None
    func = value.func
    fname = (
        func.id
        if isinstance(func, ast.Name)
        else (func.attr if isinstance(func, ast.Attribute) else None)
    )
    if fname not in ("_SdkStaticField", "_SdkDeprecatedConstant"):
        return None
    symbol = ""
    since = ""
    replacement = ""
    for_removal = False
    for kw in value.keywords:
        if kw.arg in ("deprecated_symbol", "symbol"):
            symbol = _const_str(kw.value) or ""
        elif kw.arg in ("deprecated_since", "since"):
            since = _const_str(kw.value) or ""
        elif kw.arg in ("deprecated_replacement", "replacement"):
            replacement = _const_str(kw.value) or ""
        elif kw.arg in ("deprecated_for_removal", "for_removal"):
            bval = _const_bool(kw.value)
            if bval is not None:
                for_removal = bval
    if fname == "_SdkDeprecatedConstant" or symbol or since or for_removal:
        return _make_deprecation(since=since, for_removal=for_removal, message=replacement)
    return None


def _extract_docstring_deprecation(doc: str | None) -> dict[str, Any] | None:
    if not doc:
        return None
    lines = [line.strip() for line in doc.splitlines()]
    for idx, line in enumerate(lines):
        if line == "Deprecated:" and idx + 1 < len(lines):
            note = " ".join(part for part in lines[idx + 1 :] if part)
            if note:
                return _parse_deprecation_message(note)
        if "is deprecated" in line.lower():
            return _parse_deprecation_message(line)
    return None


def _merge_deprecation(
    primary: dict[str, Any] | None,
    secondary: dict[str, Any] | None,
) -> dict[str, Any] | None:
    if primary is None:
        return dict(secondary) if secondary is not None else None
    if secondary is None:
        return dict(primary)
    return _make_deprecation(
        since=primary.get("since") or secondary.get("since") or "",
        for_removal=bool(primary.get("for_removal") or secondary.get("for_removal")),
        message=primary.get("message") or secondary.get("message") or "",
    )


def _following_docstring(stmts: list[ast.stmt], idx: int) -> str | None:
    if idx + 1 >= len(stmts):
        return None
    nxt = stmts[idx + 1]
    if isinstance(nxt, ast.Expr):
        return _const_str(nxt.value)
    return None


def _extract_signature(
    node: ast.FunctionDef | ast.AsyncFunctionDef,
    *,
    is_method: bool,
) -> dict[str, Any]:
    decs = _decorator_names(node.decorator_list)
    if is_method:
        if "staticmethod" in decs:
            kind = "staticmethod"
        elif "classmethod" in decs:
            kind = "classmethod"
        elif "property" in decs:
            kind = "property"
        else:
            kind = "method"
    else:
        kind = "function"

    args = node.args
    posonly = list(args.posonlyargs)
    normal = list(args.args)
    all_pos = posonly + normal
    pos_defaults_count = len(args.defaults)
    first_default_idx = len(all_pos) - pos_defaults_count

    params: list[dict[str, Any]] = []
    start_idx = (
        1 if (is_method and kind in ("method", "classmethod", "property") and all_pos) else 0
    )
    for idx in range(start_idx, len(all_pos)):
        arg = all_pos[idx]
        p_kind = "posonly" if idx < len(posonly) else "pos_or_kw"
        params.append(
            {
                "name": arg.arg,
                "kind": p_kind,
                "has_default": idx >= first_default_idx,
                "annotation": _unparse_opt(arg.annotation),
            }
        )

    if args.vararg is not None:
        params.append(
            {
                "name": args.vararg.arg,
                "kind": "vararg",
                "has_default": False,
                "annotation": _unparse_opt(args.vararg.annotation),
            }
        )

    for kw_arg, kw_default in zip(args.kwonlyargs, args.kw_defaults, strict=False):
        params.append(
            {
                "name": kw_arg.arg,
                "kind": "kwonly",
                "has_default": kw_default is not None,
                "annotation": _unparse_opt(kw_arg.annotation),
            }
        )

    if args.kwarg is not None:
        params.append(
            {
                "name": args.kwarg.arg,
                "kind": "varkw",
                "has_default": False,
                "annotation": _unparse_opt(args.kwarg.annotation),
            }
        )

    sig: dict[str, Any] = {
        "kind": kind,
        "is_async": isinstance(node, ast.AsyncFunctionDef),
        "params": params,
        "return_annotation": _unparse_opt(node.returns),
    }
    dep = _merge_deprecation(
        _extract_decorator_deprecation(node.decorator_list),
        _extract_warn_call_deprecation(node.body),
    )
    if dep is not None:
        sig["deprecation"] = dep
    return sig


def _attr_chain(node: ast.expr) -> list[str] | None:
    """Return dotted public attribute chain (e.g. ``['Outer', 'Inner']``) or None."""
    parts: list[str] = []
    cur: ast.expr = node
    while isinstance(cur, ast.Attribute):
        if not _is_public_name(cur.attr):
            return None
        parts.append(cur.attr)
        cur = cur.value
    if not isinstance(cur, ast.Name) or not _is_public_name(cur.id):
        return None
    parts.append(cur.id)
    parts.reverse()
    return parts


def _is_classvar_annotation(annotation: str | None) -> bool:
    if not annotation:
        return False
    cleaned = _normalize_base_name(annotation)
    return cleaned == "ClassVar" or cleaned.startswith("ClassVar[")


def _is_initvar_annotation(annotation: str | None) -> bool:
    if not annotation:
        return False
    cleaned = _normalize_base_name(annotation)
    return cleaned == "InitVar" or cleaned.startswith("InitVar[")


def _is_kw_only_sentinel(annotation: str | None) -> bool:
    if not annotation:
        return False
    return _normalize_base_name(annotation) == "KW_ONLY"


def _extract_dataclass_field_flags(value: ast.expr | None) -> tuple[bool, bool]:
    """Return ``(init, kw_only)`` flags from a ``dataclasses.field(...)`` call."""
    fld_init = True
    fld_kw_only = False
    if not isinstance(value, ast.Call):
        return fld_init, fld_kw_only
    func = value.func
    is_field = (isinstance(func, ast.Name) and func.id == "field") or (
        isinstance(func, ast.Attribute) and func.attr == "field"
    )
    if not is_field:
        return fld_init, fld_kw_only
    for kw in value.keywords:
        if (
            kw.arg == "init"
            and isinstance(kw.value, ast.Constant)
            and isinstance(kw.value.value, bool)
        ):
            fld_init = kw.value.value
        elif (
            kw.arg == "kw_only"
            and isinstance(kw.value, ast.Constant)
            and isinstance(kw.value.value, bool)
        ):
            fld_kw_only = kw.value.value
    return fld_init, fld_kw_only


def _extract_class(
    cls_node: ast.ClassDef,
    qual_prefix: str,
    classes_out: dict[str, dict[str, Any]],
    *,
    name_override: str | None = None,
) -> None:
    cls_name = name_override or cls_node.name
    qualname = f"{qual_prefix}.{cls_name}" if qual_prefix else cls_name
    dc_options = _extract_dataclass_options(cls_node.decorator_list)
    is_dataclass = dc_options is not None
    seen_kw_only_sentinel = False
    bases = [ast.unparse(b) for b in cls_node.bases]

    cls_dep = _extract_decorator_deprecation(cls_node.decorator_list)
    fields: dict[str, dict[str, Any]] = {}
    methods: dict[str, list[dict[str, Any]]] = {}
    overloads: dict[str, list[dict[str, Any]]] = {}
    field_order = 0

    for idx, stmt in enumerate(cls_node.body):
        if isinstance(stmt, ast.ClassDef):
            if _is_public_name(stmt.name):
                _extract_class(stmt, qualname, classes_out)
        elif isinstance(stmt, (ast.FunctionDef, ast.AsyncFunctionDef)):
            if stmt.name == "__post_init__" and cls_dep is None:
                cls_dep = _extract_warn_call_deprecation(stmt.body)
            if not _is_public_method_name(stmt.name):
                continue
            stmt_decs = _decorator_names(stmt.decorator_list)
            # Ignore property setters/deleters when recording getter signatures.
            if any(
                isinstance(d, ast.Attribute) and d.attr in ("setter", "deleter")
                for d in stmt.decorator_list
            ):
                continue
            sig = _extract_signature(stmt, is_method=True)
            if "overload" in stmt_decs:
                overloads.setdefault(stmt.name, []).append(sig)
            else:
                methods[stmt.name] = [sig]
        elif isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name):
            fname = stmt.target.id
            ann_str = _unparse_opt(stmt.annotation)
            if is_dataclass and _is_kw_only_sentinel(ann_str):
                seen_kw_only_sentinel = True
                continue
            if not _is_public_name(fname):
                continue
            fld: dict[str, Any] = {
                "annotation": ann_str,
                "has_default": stmt.value is not None,
                "order": field_order,
            }
            if is_dataclass:
                fld_init, fld_kw_only = _extract_dataclass_field_flags(stmt.value)
                if not fld_init:
                    fld["init"] = False
                if fld_kw_only or seen_kw_only_sentinel:
                    fld["kw_only"] = True
            has_val, lit_val = _extract_safe_literal(stmt.value)
            if has_val:
                fld["value"] = lit_val
            fld_dep = _merge_deprecation(
                _extract_descriptor_deprecation(stmt.value),
                _extract_docstring_deprecation(_following_docstring(cls_node.body, idx)),
            )
            if fld_dep is not None:
                fld["deprecation"] = fld_dep
            fields[fname] = fld
            field_order += 1
        elif isinstance(stmt, ast.Assign):
            fld_dep = _merge_deprecation(
                _extract_descriptor_deprecation(stmt.value),
                _extract_docstring_deprecation(_following_docstring(cls_node.body, idx)),
            )
            has_val, lit_val = _extract_safe_literal(stmt.value)
            has_enum_val, enum_val = _extract_sdk_enum_value(stmt.value)
            for target in stmt.targets:
                if isinstance(target, ast.Name) and _is_public_name(target.id):
                    if target.id not in fields:
                        fld = {
                            "annotation": None,
                            "has_default": True,
                            "order": field_order,
                        }
                        if has_val:
                            fld["value"] = lit_val
                        if fld_dep is not None:
                            fld["deprecation"] = dict(fld_dep)
                        fields[target.id] = fld
                        field_order += 1
                    else:
                        if has_val and "value" not in fields[target.id]:
                            fields[target.id]["value"] = lit_val
                        if fld_dep is not None:
                            fields[target.id]["deprecation"] = _merge_deprecation(
                                fields[target.id].get("deprecation"), fld_dep
                            )
                elif isinstance(target, ast.Attribute):
                    parts = _attr_chain(target)
                    if parts is not None and len(parts) >= 2:
                        nested_owner = f"{qualname}.{'.'.join(parts[:-1])}"
                        attr_name = parts[-1]
                        owner_cls = classes_out.get(nested_owner)
                        if owner_cls is not None and attr_name in owner_cls["fields"]:
                            if has_enum_val:
                                owner_cls["fields"][attr_name]["value"] = enum_val
                            elif has_val:
                                owner_cls["fields"][attr_name]["value"] = lit_val
                            if fld_dep is not None:
                                owner_cls["fields"][attr_name]["deprecation"] = _merge_deprecation(
                                    owner_cls["fields"][attr_name].get("deprecation"), fld_dep
                                )

    for name, sigs in overloads.items():
        methods[name] = sigs

    cls_record: dict[str, Any] = {
        "bases": bases,
        "is_dataclass": is_dataclass,
        "fields": dict(sorted(fields.items())),
        "methods": dict(sorted(methods.items())),
    }
    if dc_options is not None:
        cls_record["dataclass_options"] = dc_options
    if cls_dep is not None:
        cls_record["deprecation"] = cls_dep
    classes_out[qualname] = cls_record


def _extract_type_var_bound(call: ast.Call) -> str | None:
    """If ``call`` is ``TypeVar(...)``, return its bound annotation string (or ``Any``)."""
    func = call.func
    is_tv = (isinstance(func, ast.Name) and func.id == "TypeVar") or (
        isinstance(func, ast.Attribute) and func.attr == "TypeVar"
    )
    if not is_tv:
        return None
    for kw in call.keywords:
        if kw.arg == "bound":
            if isinstance(kw.value, ast.Constant) and isinstance(kw.value.value, str):
                return kw.value.value
            return ast.unparse(kw.value)
    return "Any"


def _extract_module_ast(tree: ast.Module) -> dict[str, Any]:
    exports: set[str] = set()
    constants: dict[str, dict[str, Any]] = {}
    functions: dict[str, list[dict[str, Any]]] = {}
    overloads: dict[str, list[dict[str, Any]]] = {}
    classes: dict[str, dict[str, Any]] = {}
    type_vars: dict[str, str] = {}
    deferred_classes: dict[str, ast.ClassDef] = {}
    deferred_field_values: dict[str, dict[str, Any]] = {}
    deferred_field_deps: dict[str, dict[str, dict[str, Any]]] = {}
    explicit_all: list[str] | None = None

    for idx, stmt in enumerate(tree.body):
        if isinstance(stmt, ast.ClassDef):
            if _is_public_name(stmt.name):
                exports.add(stmt.name)
                _extract_class(stmt, "", classes)
            elif stmt.name.startswith("_Nested__"):
                deferred_classes[stmt.name] = stmt
        elif isinstance(stmt, (ast.FunctionDef, ast.AsyncFunctionDef)):
            if not _is_public_name(stmt.name):
                continue
            exports.add(stmt.name)
            decs = _decorator_names(stmt.decorator_list)
            sig = _extract_signature(stmt, is_method=False)
            if "overload" in decs:
                overloads.setdefault(stmt.name, []).append(sig)
            else:
                functions[stmt.name] = [sig]
        elif isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name):
            name = stmt.target.id
            if _is_public_name(name):
                exports.add(name)
                c_rec: dict[str, Any] = {"annotation": _unparse_opt(stmt.annotation)}
                has_val, lit_val = _extract_safe_literal(stmt.value)
                if has_val:
                    c_rec["value"] = lit_val
                c_dep = _merge_deprecation(
                    _extract_descriptor_deprecation(stmt.value),
                    _extract_docstring_deprecation(_following_docstring(tree.body, idx)),
                )
                if c_dep is not None:
                    c_rec["deprecation"] = c_dep
                constants[name] = c_rec
        elif isinstance(stmt, ast.Assign):
            if (
                len(stmt.targets) == 1
                and isinstance(stmt.targets[0], ast.Name)
                and isinstance(stmt.value, ast.Call)
            ):
                tv_bound = _extract_type_var_bound(stmt.value)
                if tv_bound is not None:
                    type_vars[stmt.targets[0].id] = tv_bound
                    continue
            deferred_node = (
                deferred_classes.get(stmt.value.id) if isinstance(stmt.value, ast.Name) else None
            )
            assign_dep = _merge_deprecation(
                _extract_descriptor_deprecation(stmt.value),
                _extract_docstring_deprecation(_following_docstring(tree.body, idx)),
            )
            has_val, lit_val = _extract_safe_literal(stmt.value)
            has_enum_val, enum_val = _extract_sdk_enum_value(stmt.value)
            for target in stmt.targets:
                if isinstance(target, ast.Name):
                    if target.id == "__all__" and isinstance(stmt.value, (ast.List, ast.Tuple)):
                        explicit_all = [
                            elt.value
                            for elt in stmt.value.elts
                            if isinstance(elt, ast.Constant) and isinstance(elt.value, str)
                        ]
                    elif _is_public_name(target.id):
                        exports.add(target.id)
                        c_entry = constants.setdefault(target.id, {"annotation": None})
                        if has_val:
                            c_entry["value"] = lit_val
                        if assign_dep is not None:
                            c_entry["deprecation"] = _merge_deprecation(
                                c_entry.get("deprecation"), assign_dep
                            )
                elif isinstance(target, ast.Attribute):
                    if (
                        isinstance(target.value, ast.Name)
                        and target.value.id in deferred_classes
                        and _is_public_name(target.attr)
                    ):
                        if has_enum_val:
                            deferred_field_values.setdefault(target.value.id, {})[target.attr] = (
                                enum_val
                            )
                        elif has_val:
                            deferred_field_values.setdefault(target.value.id, {})[target.attr] = (
                                lit_val
                            )
                        if assign_dep is not None:
                            deferred_field_deps.setdefault(target.value.id, {})[target.attr] = (
                                assign_dep
                            )
                        continue
                    parts = _attr_chain(target)
                    if deferred_node is not None and parts is not None and len(parts) >= 2:
                        qual_key = ".".join(parts)
                        _extract_class(
                            deferred_node,
                            ".".join(parts[:-1]),
                            classes,
                            name_override=parts[-1],
                        )
                        extracted_cls = classes.get(qual_key)
                        if extracted_cls is not None and isinstance(stmt.value, ast.Name):
                            for df_name, df_val in deferred_field_values.get(
                                stmt.value.id, {}
                            ).items():
                                if df_name in extracted_cls["fields"]:
                                    extracted_cls["fields"][df_name]["value"] = df_val
                            for df_name, df_dep in deferred_field_deps.get(
                                stmt.value.id, {}
                            ).items():
                                if df_name in extracted_cls["fields"]:
                                    extracted_cls["fields"][df_name]["deprecation"] = (
                                        _merge_deprecation(
                                            extracted_cls["fields"][df_name].get("deprecation"),
                                            df_dep,
                                        )
                                    )
                    elif parts is not None and len(parts) >= 2:
                        owner_qual = ".".join(parts[:-1])
                        attr_name = parts[-1]
                        owner_cls = classes.get(owner_qual)
                        if owner_cls is not None and attr_name in owner_cls["fields"]:
                            if has_enum_val:
                                owner_cls["fields"][attr_name]["value"] = enum_val
                            elif has_val:
                                owner_cls["fields"][attr_name]["value"] = lit_val
                            if assign_dep is not None:
                                owner_cls["fields"][attr_name]["deprecation"] = _merge_deprecation(
                                    owner_cls["fields"][attr_name].get("deprecation"), assign_dep
                                )
        elif isinstance(stmt, ast.ImportFrom):
            mod = stmt.module or ""
            if mod in _IGNORED_IMPORT_MODULES:
                continue
            if mod == "turboism" or mod.startswith("turboism."):
                for alias in stmt.names:
                    if alias.name == "*":
                        continue
                    bound = alias.asname or alias.name
                    if _is_public_name(bound) and bound not in _IGNORED_EXPORT_NAMES:
                        exports.add(bound)
        elif isinstance(stmt, ast.Import):
            for alias in stmt.names:
                if alias.name.startswith("turboism.") and alias.asname:
                    if _is_public_name(alias.asname):
                        exports.add(alias.asname)

    for name, sigs in overloads.items():
        functions[name] = sigs

    if explicit_all is not None:
        exports = set(explicit_all)

    result: dict[str, Any] = {
        "exports": sorted(exports),
        "constants": dict(sorted(constants.items())),
        "functions": dict(sorted(functions.items())),
        "classes": dict(sorted(classes.items())),
    }
    if type_vars:
        result["type_vars"] = dict(sorted(type_vars.items()))
    return result


def extract_python_module_from_source(module_name: str, source: str) -> dict[str, Any]:
    """Extract a single-module canonical Python API surface from source text."""
    tree = ast.parse(source, filename=f"{module_name}.py")
    return {
        "format": PYTHON_SURFACE_FORMAT,
        "schemaVersion": PYTHON_SURFACE_SCHEMA_VERSION,
        "modules": {module_name: _extract_module_ast(tree)},
    }


def _non_typing_bases(bases: list[str]) -> set[str]:
    """Return runtime-significant base classes, ignoring typing-only ``Generic[...]`` bases."""
    result: set[str] = set()
    for base in bases:
        cleaned = _normalize_base_name(base)
        simple = cleaned.split("[", 1)[0].rsplit(".", 1)[-1]
        if simple == "Generic":
            continue
        result.add(cleaned)
    return result


def _runtime_accepts_stub_signature(
    py_sig: dict[str, Any],
    pyi_sig: dict[str, Any],
) -> str | None:
    """Return None if runtime ``py_sig`` can accept all calls valid for stub ``pyi_sig``, else a reason."""
    if py_sig["is_async"] != pyi_sig["is_async"]:
        return (
            f"async modifier diverges between runtime .py ({py_sig['is_async']}) "
            f"and stub .pyi ({pyi_sig['is_async']})"
        )
    if py_sig["kind"] != pyi_sig["kind"]:
        return (
            f"callable kind diverges between runtime .py ('{py_sig['kind']}') "
            f"and stub .pyi ('{pyi_sig['kind']}')"
        )

    py_params = py_sig["params"]
    pyi_params = pyi_sig["params"]

    py_pos = [p for p in py_params if p["kind"] in ("posonly", "pos_or_kw")]
    pyi_pos = [p for p in pyi_params if p["kind"] in ("posonly", "pos_or_kw")]
    py_vararg = next((p for p in py_params if p["kind"] == "vararg"), None)
    pyi_vararg = next((p for p in pyi_params if p["kind"] == "vararg"), None)
    py_kwonly = {p["name"]: p for p in py_params if p["kind"] == "kwonly"}
    pyi_kwonly = {p["name"]: p for p in pyi_params if p["kind"] == "kwonly"}
    py_pos_or_kw = {p["name"]: p for p in py_params if p["kind"] == "pos_or_kw"}
    pyi_pos_or_kw = {p["name"]: p for p in pyi_params if p["kind"] == "pos_or_kw"}
    py_varkw = next((p for p in py_params if p["kind"] == "varkw"), None)
    pyi_varkw = next((p for p in pyi_params if p["kind"] == "varkw"), None)

    if pyi_vararg is not None and py_vararg is None:
        return f"stub .pyi declares '*{pyi_vararg['name']}' but runtime .py has no *args"
    if pyi_varkw is not None and py_varkw is None:
        return f"stub .pyi declares '**{pyi_varkw['name']}' but runtime .py has no **kwargs"

    for idx, sp in enumerate(pyi_pos):
        if idx < len(py_pos):
            rp = py_pos[idx]
            if sp["kind"] == "pos_or_kw":
                if rp["kind"] == "posonly" and py_varkw is None:
                    return (
                        f"stub .pyi parameter '{sp['name']}' is keyword-callable but runtime .py "
                        f"parameter '{rp['name']}' is positional-only"
                    )
                if rp["name"] != sp["name"] and py_varkw is None and sp["name"] not in py_kwonly:
                    return (
                        f"stub .pyi parameter '{sp['name']}' at position {idx} does not match "
                        f"runtime .py parameter '{rp['name']}'"
                    )
            if sp["has_default"] and not rp["has_default"]:
                return (
                    f"stub .pyi parameter '{sp['name']}' has a default value but runtime .py "
                    f"parameter '{rp['name']}' is required"
                )
        elif py_vararg is not None:
            # Runtime uses *args dynamic overload dispatch (standard for generated multi-overload wrappers).
            continue
        else:
            return (
                f"stub .pyi positional parameter '{sp['name']}' at position {idx} is not accepted "
                "by runtime .py"
            )

    for idx in range(len(pyi_pos), len(py_pos)):
        rp = py_pos[idx]
        if not rp["has_default"]:
            return (
                f"runtime .py requires positional parameter '{rp['name']}' at position {idx} "
                "which is absent from stub .pyi"
            )

    for name, sp in pyi_kwonly.items():
        rp = py_kwonly.get(name) or py_pos_or_kw.get(name)
        if rp is None:
            if py_varkw is None:
                return f"stub .pyi keyword-only parameter '{name}' is not accepted by runtime .py"
            continue
        if sp["has_default"] and not rp["has_default"]:
            return f"stub .pyi optional keyword-only parameter '{name}' is required in runtime .py"

    for name, rp in py_kwonly.items():
        if not rp["has_default"] and name not in pyi_kwonly and name not in pyi_pos_or_kw:
            return f"runtime .py requires keyword-only parameter '{name}' which is absent from stub .pyi"

    return None


def _check_stub_runtime_callable_consistency(
    symbol: str,
    py_sigs: list[dict[str, Any]],
    pyi_sigs: list[dict[str, Any]],
    divergences: list[dict[str, str]],
) -> None:
    for pyi_sig in pyi_sigs:
        reasons: list[str] = []
        matched = False
        for py_sig in py_sigs:
            reason = _runtime_accepts_stub_signature(py_sig, pyi_sig)
            if reason is None:
                matched = True
                break
            reasons.append(reason)
        if not matched:
            divergences.append({"symbol": symbol, "detail": reasons[0]})


def _discover_public_python_modules(pkg_root: Path) -> list[tuple[str, Path]]:
    """Discover all public ``.py`` modules (plus ``__init__.py`` and root ``_runtime.py``)."""
    pkg_name = pkg_root.name
    discovered: list[tuple[str, Path]] = []
    for py_file in sorted(pkg_root.rglob("*.py")):
        rel = py_file.relative_to(pkg_root)
        parent_parts = rel.parent.parts
        if any(part.startswith("_") for part in parent_parts):
            continue
        if py_file.name == "__init__.py":
            mod_name = pkg_name if not parent_parts else f"{pkg_name}.{'.'.join(parent_parts)}"
            discovered.append((mod_name, py_file))
        elif rel == Path("_runtime.py"):
            discovered.append((f"{pkg_name}._runtime", py_file))
        elif not py_file.name.startswith("_"):
            stem = py_file.stem
            mod_name = (
                f"{pkg_name}.{stem}"
                if not parent_parts
                else f"{pkg_name}.{'.'.join(parent_parts)}.{stem}"
            )
            discovered.append((mod_name, py_file))
    discovered.sort(key=lambda item: item[0])
    return discovered


def extract_python_package_surface(pkg_root: Path) -> dict[str, Any]:
    """Extract the canonical public API surface from a generated ``turboism/`` package directory."""
    if not pkg_root.is_dir():
        raise FileNotFoundError(f"Python SDK package directory not found: {pkg_root}")

    modules: dict[str, dict[str, Any]] = {}
    stub_divergences: list[dict[str, str]] = []

    for mod_name, py_file in _discover_public_python_modules(pkg_root):
        py_tree = ast.parse(py_file.read_text(encoding="utf-8"), filename=str(py_file))
        py_data = _extract_module_ast(py_tree)
        if py_file.name in ("_runtime.py", "plugin_cli.py"):
            is_split_facade = any(
                isinstance(node, (ast.Assign, ast.AnnAssign))
                and (
                    (
                        isinstance(node, ast.Assign)
                        and any(
                            isinstance(t, ast.Name) and t.id == "_SUBMODULES" for t in node.targets
                        )
                    )
                    or (
                        isinstance(node, ast.AnnAssign)
                        and isinstance(node.target, ast.Name)
                        and node.target.id == "_SUBMODULES"
                    )
                )
                for node in py_tree.body
            )
            if py_file.name == "_runtime.py":
                has_siblings = any(p.is_file() for p in py_file.parent.glob("_runtime_*.py"))
                sibling_submodules = (
                    resolve_python_runtime_files(py_file, require_submodules=True)[1:]
                    if (is_split_facade or has_siblings)
                    else []
                )
            else:
                has_siblings = any(
                    p.is_file() and p.name != "_plugin_cli_data.py"
                    for p in py_file.parent.glob("_plugin_cli_*.py")
                )
                sibling_submodules = (
                    resolve_python_plugin_cli_files(py_file, require_submodules=True)[1:]
                    if (is_split_facade or has_siblings)
                    else []
                )
            if sibling_submodules:
                exported_names = set(py_data["exports"])
                for sub_file in sibling_submodules:
                    sub_data = _extract_module_ast(
                        ast.parse(sub_file.read_text(encoding="utf-8"), filename=str(sub_file))
                    )
                    for const_name, const_info in sub_data["constants"].items():
                        if (
                            not exported_names or const_name in exported_names
                        ) and const_name not in py_data["constants"]:
                            py_data["constants"][const_name] = const_info
                    for fn_name, fn_sigs in sub_data["functions"].items():
                        if (
                            not exported_names or fn_name in exported_names
                        ) and fn_name not in py_data["functions"]:
                            py_data["functions"][fn_name] = fn_sigs
                    for cls_name, cls_info in sub_data["classes"].items():
                        if (
                            not exported_names or cls_name in exported_names
                        ) and cls_name not in py_data["classes"]:
                            py_data["classes"][cls_name] = cls_info
                    for tv_name, tv_bound in sub_data.get("type_vars", {}).items():
                        py_type_vars = py_data.setdefault("type_vars", {})
                        if tv_name not in py_type_vars:
                            py_type_vars[tv_name] = tv_bound
                    if not exported_names:
                        py_data["exports"] = sorted(
                            set(py_data["exports"]) | set(sub_data["exports"])
                        )

        pyi_file = py_file.with_suffix(".pyi")
        if pyi_file.is_file():
            pyi_data = _extract_module_ast(
                ast.parse(pyi_file.read_text(encoding="utf-8"), filename=str(pyi_file))
            )
            # Use .pyi for rich typed signatures/overloads/fields, intersected with runtime .py exports
            # and symbol tables so a symbol dropped from runtime .py is never hidden by a stale .pyi.
            merged_exports = sorted(set(py_data["exports"]) & set(pyi_data["exports"]))
            merged_constants: dict[str, dict[str, Any]] = {}
            for name, info in sorted(pyi_data["constants"].items()):
                py_info = py_data["constants"].get(name)
                if py_info is None:
                    continue
                c_merged: dict[str, Any] = {"annotation": info["annotation"]}
                if "value" in py_info:
                    c_merged["value"] = py_info["value"]
                elif "value" in info:
                    c_merged["value"] = info["value"]
                c_dep = _merge_deprecation(info.get("deprecation"), py_info.get("deprecation"))
                if c_dep is not None:
                    c_merged["deprecation"] = c_dep
                merged_constants[name] = c_merged

            def _merge_sig_list(
                pyi_sigs: list[dict[str, Any]],
                py_sigs: list[dict[str, Any]],
            ) -> list[dict[str, Any]]:
                py_dep = (
                    py_sigs[0].get("deprecation")
                    if len(py_sigs) == 1 and len(pyi_sigs) == 1
                    else None
                )
                out: list[dict[str, Any]] = []
                for sig in pyi_sigs:
                    copied = dict(sig)
                    dep = _merge_deprecation(sig.get("deprecation"), py_dep)
                    if dep is not None:
                        copied["deprecation"] = dep
                    out.append(copied)
                return out

            merged_functions: dict[str, list[dict[str, Any]]] = {}
            for name, sigs in sorted(pyi_data["functions"].items()):
                py_sigs = py_data["functions"].get(name)
                if py_sigs is None:
                    continue
                _check_stub_runtime_callable_consistency(
                    f"{mod_name}.{name}", py_sigs, sigs, stub_divergences
                )
                merged_functions[name] = _merge_sig_list(sigs, py_sigs)

            merged_classes: dict[str, dict[str, Any]] = {}
            for cls_name, pyi_cls in sorted(pyi_data["classes"].items()):
                py_cls = py_data["classes"].get(cls_name)
                if py_cls is None:
                    continue
                cls_symbol = f"{mod_name}.{cls_name}"

                if _non_typing_bases(py_cls["bases"]) != _non_typing_bases(pyi_cls["bases"]):
                    stub_divergences.append(
                        {
                            "symbol": cls_symbol,
                            "detail": (
                                f"class bases diverge between runtime .py ({py_cls['bases']}) "
                                f"and stub .pyi ({pyi_cls['bases']})"
                            ),
                        }
                    )

                if py_cls["is_dataclass"] != pyi_cls["is_dataclass"]:
                    stub_divergences.append(
                        {
                            "symbol": cls_symbol,
                            "detail": (
                                f"@dataclass decoration diverges between runtime .py "
                                f"({py_cls['is_dataclass']}) and stub .pyi ({pyi_cls['is_dataclass']})"
                            ),
                        }
                    )
                elif py_cls["is_dataclass"] and pyi_cls["is_dataclass"]:
                    py_dc_opts = py_cls.get("dataclass_options") or dict(_DATACLASS_OPTION_DEFAULTS)
                    pyi_dc_opts = pyi_cls.get("dataclass_options") or dict(
                        _DATACLASS_OPTION_DEFAULTS
                    )
                    if py_dc_opts != pyi_dc_opts:
                        stub_divergences.append(
                            {
                                "symbol": cls_symbol,
                                "detail": (
                                    f"@dataclass modifiers diverge between runtime .py ({py_dc_opts}) "
                                    f"and stub .pyi ({pyi_dc_opts})"
                                ),
                            }
                        )
                    py_dc_order = [
                        fname
                        for fname, fld in sorted(
                            py_cls["fields"].items(),
                            key=lambda item: (item[1].get("order", 0), item[0]),
                        )
                        if fld.get("annotation") is not None
                        and not _is_classvar_annotation(fld.get("annotation"))
                    ]
                    pyi_dc_order = [
                        fname
                        for fname, fld in sorted(
                            pyi_cls["fields"].items(),
                            key=lambda item: (item[1].get("order", 0), item[0]),
                        )
                        if not _is_classvar_annotation(fld.get("annotation"))
                    ]
                    if py_dc_order != pyi_dc_order:
                        stub_divergences.append(
                            {
                                "symbol": cls_symbol,
                                "detail": (
                                    f"@dataclass field order diverges between runtime .py "
                                    f"({py_dc_order}) and stub .pyi ({pyi_dc_order})"
                                ),
                            }
                        )

                merged_fields: dict[str, dict[str, Any]] = {}
                for fname, pyi_fld in sorted(pyi_cls["fields"].items()):
                    py_fld = py_cls["fields"].get(fname)
                    if py_fld is None:
                        continue
                    f_merged: dict[str, Any] = {
                        "annotation": pyi_fld["annotation"],
                        "has_default": bool(py_fld["has_default"] and pyi_fld["has_default"]),
                        "order": pyi_fld["order"],
                    }
                    if "value" in py_fld:
                        f_merged["value"] = py_fld["value"]
                    elif "value" in pyi_fld:
                        f_merged["value"] = pyi_fld["value"]
                    if py_fld.get("init") is False or pyi_fld.get("init") is False:
                        f_merged["init"] = False
                    if py_fld.get("kw_only") is True or pyi_fld.get("kw_only") is True:
                        f_merged["kw_only"] = True
                    f_dep = _merge_deprecation(
                        py_fld.get("deprecation"), pyi_fld.get("deprecation")
                    )
                    if f_dep is not None:
                        f_merged["deprecation"] = f_dep
                    merged_fields[fname] = f_merged

                merged_methods: dict[str, list[dict[str, Any]]] = {}
                for mname, msigs in sorted(pyi_cls["methods"].items()):
                    py_msigs = py_cls["methods"].get(mname)
                    if py_msigs is None:
                        continue
                    _check_stub_runtime_callable_consistency(
                        f"{cls_symbol}.{mname}", py_msigs, msigs, stub_divergences
                    )
                    merged_methods[mname] = _merge_sig_list(msigs, py_msigs)

                is_dc = bool(py_cls["is_dataclass"] and pyi_cls["is_dataclass"])
                cls_merged: dict[str, Any] = {
                    "bases": pyi_cls["bases"],
                    "is_dataclass": is_dc,
                    "fields": merged_fields,
                    "methods": merged_methods,
                }
                if is_dc:
                    cls_merged["dataclass_options"] = dict(
                        py_cls.get("dataclass_options")
                        or pyi_cls.get("dataclass_options")
                        or _DATACLASS_OPTION_DEFAULTS
                    )
                c_dep = _merge_deprecation(pyi_cls.get("deprecation"), py_cls.get("deprecation"))
                if c_dep is not None:
                    cls_merged["deprecation"] = c_dep
                merged_classes[cls_name] = cls_merged
            merged_mod: dict[str, Any] = {
                "exports": merged_exports,
                "constants": merged_constants,
                "functions": merged_functions,
                "classes": merged_classes,
            }
            if pyi_data.get("type_vars"):
                merged_mod["type_vars"] = dict(pyi_data["type_vars"])
            modules[mod_name] = merged_mod
        else:
            modules[mod_name] = py_data

    surface: dict[str, Any] = {
        "format": PYTHON_SURFACE_FORMAT,
        "schemaVersion": PYTHON_SURFACE_SCHEMA_VERSION,
        "modules": dict(sorted(modules.items())),
    }
    if stub_divergences:
        surface["stub_divergences"] = sorted(
            stub_divergences, key=lambda item: (item["symbol"], item["detail"])
        )
    return surface


def serialize_python_surface(surface: dict[str, Any]) -> str:
    return json.dumps(surface, indent=2, sort_keys=True, ensure_ascii=False) + "\n"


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


def _normalize_base_name(name: str) -> str:
    cleaned = name.strip()
    for prefix in _STRIPPED_QUALIFIERS:
        if cleaned.startswith(prefix):
            return cleaned[len(prefix) :]
    return cleaned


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

    class _Replacer(ast.NodeTransformer):
        def visit_Name(self, node: ast.Name) -> ast.AST:
            bound = type_vars.get(node.id)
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
    for entry in policy.python_constant_exceptions:
        mod_name, sep, const_name = entry.symbol.rpartition(".")
        mod = current_modules.get(mod_name) if sep else None
        const_rec = mod.get("constants", {}).get(const_name) if mod is not None else None
        if const_rec is None:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "python_constant_exceptions entry does not match any public constant "
                        "in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry from "
                        f"python_constant_exceptions in {policy_path_label}."
                    ),
                )
            )
        elif entry.to_non_literal:
            if "value" in const_rec:
                violations.append(
                    CompatibilityViolation(
                        surface="python",
                        code="PY_COMPAT_POLICY_INVALID",
                        symbol=entry.symbol,
                        message=(
                            "python_constant_exceptions entry expects a non-literal constant "
                            f"in the current Python SDK surface, but current value is {const_rec['value']!r}"
                        ),
                        remediation=(
                            f"Update or remove the '{entry.symbol}' entry in "
                            f"python_constant_exceptions in {policy_path_label}."
                        ),
                    )
                )
        elif "value" not in const_rec or not _literal_values_equal(
            const_rec["value"], entry.to_value
        ):
            actual_repr = repr(const_rec["value"]) if "value" in const_rec else "<non-literal>"
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        f"python_constant_exceptions entry pins target value {entry.to_value!r}, "
                        f"but current Python SDK surface value is {actual_repr}"
                    ),
                    remediation=(
                        f"Audit the new value transition and update '{entry.symbol}' in "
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
    for entry in policy.python_property_promotion_exceptions:
        if entry.symbol not in active_property_symbols:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "python_property_promotion_exceptions entry does not match any active "
                        "@property member in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry from "
                        f"python_property_promotion_exceptions in {policy_path_label}."
                    ),
                )
            )
    for entry in policy.python_narrowing_exceptions:
        matched_class: dict[str, Any] | None = None
        member_name: str | None = None
        for mod_name, mod_data in current_modules.items():
            prefix = f"{mod_name}."
            if not entry.symbol.startswith(prefix):
                continue
            rest = entry.symbol[len(prefix) :]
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
                    symbol=entry.symbol,
                    message=(
                        "python_narrowing_exceptions entry does not refer to a known class in "
                        "the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{entry.symbol}' in python_narrowing_exceptions in "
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
                    symbol=entry.symbol,
                    message=(
                        "python_narrowing_exceptions entry still exists on the target class in "
                        "the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove the stale '{entry.symbol}' entry from "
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
    for entry in policy.python_param_narrowing_exceptions:
        if entry.symbol not in active_callable_symbols:
            violations.append(
                CompatibilityViolation(
                    surface="python",
                    code="PY_COMPAT_POLICY_INVALID",
                    symbol=entry.symbol,
                    message=(
                        "python_param_narrowing_exceptions entry does not match any active "
                        "callable in the current Python SDK surface"
                    ),
                    remediation=(
                        f"Remove or correct '{entry.symbol}' in python_param_narrowing_exceptions "
                        f"in {policy_path_label}."
                    ),
                )
            )
    return violations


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

        # 1. Module exports
        new_exports = set(new_mod.get("exports", []))
        for export_name in sorted(old_mod.get("exports", [])):
            if export_name not in new_exports:
                # Avoid duplicate noise if the exact symbol is also reported as a removed class/function/constant.
                if (
                    export_name in old_mod.get("classes", {})
                    or export_name in old_mod.get("functions", {})
                    or export_name in old_mod.get("constants", {})
                ):
                    continue
                # Historical v1 snapshots generated before .py/.pyi intersection recorded
                # codegen boilerplate imports that only existed in one side (SdkEnumValue in .py,
                # SdkFuture in submodule .pyi). Root turboism.SdkFuture and _runtime classes remain enforced.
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
        old_consts = old_mod.get("constants", {})
        new_consts = new_mod.get("constants", {})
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

        # 3. Module functions
        old_type_vars = old_mod.get("type_vars") or {}
        new_type_vars = new_mod.get("type_vars") or {}
        old_funcs = old_mod.get("functions", {})
        new_funcs = new_mod.get("functions", {})
        for fname in sorted(old_funcs):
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
                                message=(
                                    f"@dataclass modifier '{opt}' tightened from False to True"
                                ),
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
                                message=(
                                    f"@dataclass modifier '{opt}' disabled from True to False"
                                ),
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

            # Fields / enum constants / class attributes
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
                        old_fields.items(),
                        key=lambda item: (item[1].get("order", 0), item[0]),
                    )
                    if not _is_classvar_annotation(fld.get("annotation"))
                ]
                new_dc_ordered = [
                    name
                    for name, fld in sorted(
                        new_fields.items(),
                        key=lambda item: (item[1].get("order", 0), item[0]),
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
                if not _return_type_compatible(
                    old_fld.get("annotation"), new_fld.get("annotation")
                ):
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
                    if "value" not in new_fld or not _literal_values_equal(
                        old_val, new_fld["value"]
                    ):
                        new_val_repr = (
                            repr(new_fld["value"]) if "value" in new_fld else "<non-literal>"
                        )
                        violations.append(
                            CompatibilityViolation(
                                surface="python",
                                code="PY_ENUM_VALUE_CHANGED",
                                symbol=f"{cls_symbol}.{fld_name}",
                                message=(
                                    f"enum member literal value changed from {old_val!r} "
                                    f"to {new_val_repr}"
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

            # Methods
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
                                "kwonly"
                                if (cls_kw_only or fld.get("kw_only", False))
                                else "pos_or_kw"
                            ),
                        }
                        for fld_name, fld in sorted(
                            new_fields.items(),
                            key=lambda item: (item[1].get("order", 0), item[0]),
                        )
                        if not _is_classvar_annotation(fld.get("annotation"))
                        and fld.get("init", True)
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
