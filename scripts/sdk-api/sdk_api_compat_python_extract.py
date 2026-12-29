"""AST extraction helpers for Python SDK public API surface analysis."""

from __future__ import annotations

import ast
import re
from typing import Any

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


def _normalize_base_name(name: str) -> str:
    """Strip common typing module prefixes (``typing.Sequence`` -> ``Sequence``)."""
    name = name.strip()
    for prefix in ("typing.", "collections.abc.", "builtins."):
        if name.startswith(prefix):
            return name[len(prefix) :]
    return name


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
