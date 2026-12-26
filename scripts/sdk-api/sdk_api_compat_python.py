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

from sdk_api_compat_java import CompatibilityViolation

_SYNTHETIC_PARAM_NAME_RE = re.compile(r"^arg_\d+$")


PYTHON_SURFACE_FORMAT = "turboism.python-sdk-api-surface"
PYTHON_SURFACE_SCHEMA_VERSION = 1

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
        "typing",
        "typing_extensions",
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

    for kw_arg, kw_default in zip(args.kwonlyargs, args.kw_defaults):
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

    return {
        "kind": kind,
        "is_async": isinstance(node, ast.AsyncFunctionDef),
        "params": params,
        "return_annotation": _unparse_opt(node.returns),
    }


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


def _extract_class(
    cls_node: ast.ClassDef,
    qual_prefix: str,
    classes_out: dict[str, dict[str, Any]],
    *,
    name_override: str | None = None,
) -> None:
    cls_name = name_override or cls_node.name
    qualname = f"{qual_prefix}.{cls_name}" if qual_prefix else cls_name
    decs = _decorator_names(cls_node.decorator_list)
    is_dataclass = "dataclass" in decs
    bases = [ast.unparse(b) for b in cls_node.bases]

    fields: dict[str, dict[str, Any]] = {}
    methods: dict[str, list[dict[str, Any]]] = {}
    overloads: dict[str, list[dict[str, Any]]] = {}
    field_order = 0

    for stmt in cls_node.body:
        if isinstance(stmt, ast.ClassDef):
            if _is_public_name(stmt.name):
                _extract_class(stmt, qualname, classes_out)
        elif isinstance(stmt, (ast.FunctionDef, ast.AsyncFunctionDef)):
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
            if not _is_public_name(fname):
                continue
            fields[fname] = {
                "annotation": _unparse_opt(stmt.annotation),
                "has_default": stmt.value is not None,
                "order": field_order,
            }
            field_order += 1
        elif isinstance(stmt, ast.Assign):
            for target in stmt.targets:
                if isinstance(target, ast.Name) and _is_public_name(target.id):
                    if target.id not in fields:
                        fields[target.id] = {
                            "annotation": None,
                            "has_default": True,
                            "order": field_order,
                        }
                        field_order += 1

    for name, sigs in overloads.items():
        methods[name] = sigs

    classes_out[qualname] = {
        "bases": bases,
        "is_dataclass": is_dataclass,
        "fields": dict(sorted(fields.items())),
        "methods": dict(sorted(methods.items())),
    }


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
    explicit_all: list[str] | None = None

    for stmt in tree.body:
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
                constants[name] = {"annotation": _unparse_opt(stmt.annotation)}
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
                        constants.setdefault(target.id, {"annotation": None})
                elif isinstance(target, ast.Attribute) and deferred_node is not None:
                    parts = _attr_chain(target)
                    if parts is not None and len(parts) >= 2:
                        _extract_class(
                            deferred_node,
                            ".".join(parts[:-1]),
                            classes,
                            name_override=parts[-1],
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


def extract_python_package_surface(pkg_root: Path) -> dict[str, Any]:
    """Extract the canonical public API surface from a generated ``turboism/`` package directory."""
    if not pkg_root.is_dir():
        raise FileNotFoundError(f"Python SDK package directory not found: {pkg_root}")

    modules: dict[str, dict[str, Any]] = {}
    pkg_name = pkg_root.name

    # Collect every module directory containing __init__.py / __init__.pyi, plus _runtime.py.
    for init_py in sorted(pkg_root.rglob("__init__.py")):
        rel_dir = init_py.parent.relative_to(pkg_root)
        mod_name = pkg_name if rel_dir == Path(".") else f"{pkg_name}.{'.'.join(rel_dir.parts)}"
        py_data = _extract_module_ast(
            ast.parse(init_py.read_text(encoding="utf-8"), filename=str(init_py))
        )

        init_pyi = init_py.with_suffix(".pyi")
        if init_pyi.is_file():
            pyi_data = _extract_module_ast(
                ast.parse(init_pyi.read_text(encoding="utf-8"), filename=str(init_pyi))
            )
            # Use .pyi for rich typed signatures/overloads/fields, intersected with runtime .py exports
            # and symbol tables so a symbol dropped from runtime .py is never hidden by a stale .pyi.
            merged_exports = sorted(set(py_data["exports"]) & set(pyi_data["exports"]))
            merged_constants = {
                name: info
                for name, info in sorted(pyi_data["constants"].items())
                if name in py_data["constants"]
            }
            merged_functions = {
                name: sigs
                for name, sigs in sorted(pyi_data["functions"].items())
                if name in py_data["functions"]
            }
            merged_classes: dict[str, dict[str, Any]] = {}
            for cls_name, pyi_cls in sorted(pyi_data["classes"].items()):
                py_cls = py_data["classes"].get(cls_name)
                if py_cls is None:
                    continue
                merged_fields: dict[str, dict[str, Any]] = {}
                for fname, pyi_fld in sorted(pyi_cls["fields"].items()):
                    py_fld = py_cls["fields"].get(fname)
                    if py_fld is None:
                        continue
                    merged_fields[fname] = {
                        "annotation": pyi_fld["annotation"],
                        "has_default": bool(py_fld["has_default"] and pyi_fld["has_default"]),
                        "order": pyi_fld["order"],
                    }
                merged_methods = {
                    mname: msigs
                    for mname, msigs in sorted(pyi_cls["methods"].items())
                    if mname in py_cls["methods"]
                }
                merged_classes[cls_name] = {
                    "bases": pyi_cls["bases"],
                    "is_dataclass": bool(py_cls["is_dataclass"] and pyi_cls["is_dataclass"]),
                    "fields": merged_fields,
                    "methods": merged_methods,
                }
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

    runtime_py = pkg_root / "_runtime.py"
    if runtime_py.is_file():
        modules[f"{pkg_name}._runtime"] = _extract_module_ast(
            ast.parse(runtime_py.read_text(encoding="utf-8"), filename=str(runtime_py))
        )

    return {
        "format": PYTHON_SURFACE_FORMAT,
        "schemaVersion": PYTHON_SURFACE_SCHEMA_VERSION,
        "modules": dict(sorted(modules.items())),
    }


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
# Narrow, one-time annotation-correction allowlist for unreleased Python SDK
# stubs where the code generator previously emitted an inaccurate return hint
# (never returned at runtime and absent from the latest published release tag).
# Keyed by (symbol, old_return_annotation, new_return_annotation).
_ALLOWED_RETURN_TYPE_MIGRATIONS: frozenset[tuple[str, str, str]] = frozenset(
    {
        (
            "turboism.cubism.backup.BackupArtifactHandle.open_stream",
            "bytes | bytearray | memoryview",
            "SdkInputStream",
        ),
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
        return all(_is_subtype(tp, sp) for sp, tp in zip(sub_params, sup_params))

    if sup_base in _FIRST_ARG_COVARIANT_SUPERTYPES.get(sub_base, frozenset()):
        if sub_args and len(sup_args) == 1:
            return _is_subtype(sub_args[0], sup_args[0])
        return False

    if sub_base == sup_base and sub_base in _COVARIANT_SAME_BASE and len(sub_args) == len(sup_args):
        return all(_is_subtype(sa, ta) for sa, ta in zip(sub_args, sup_args))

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
    symbol: str = "",
    old_type_vars: dict[str, str] | None = None,
    new_type_vars: dict[str, str] | None = None,
) -> str | None:
    """Return None if ``new_sig`` is backward-compatible with ``old_sig``, else a diagnostic reason."""
    if old_sig["is_async"] != new_sig["is_async"]:
        return f"async modifier changed from {old_sig['is_async']} to {new_sig['is_async']}"

    if old_sig["kind"] != new_sig["kind"]:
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
        ):
            return f"keyword-only parameter '{name}' type changed incompatibly from '{op['annotation']}' to '{np['annotation']}'"

    # Any newly added keyword-only parameter MUST have a default.
    for name, np in new_kwonly.items():
        if name not in old_kwonly and not any(op["name"] == name for op in old_pos):
            if not np["has_default"]:
                return f"added new required keyword-only parameter '{name}' without a default value"

    old_ret = old_sig["return_annotation"]
    new_ret = new_sig["return_annotation"]
    if (
        not _return_type_compatible(
            old_ret,
            new_ret,
            old_type_vars=old_type_vars,
            new_type_vars=new_type_vars,
        )
        and (symbol, old_ret, new_ret) not in _ALLOWED_RETURN_TYPE_MIGRATIONS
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
                symbol=symbol,
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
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


def check_python_compatibility(
    baseline: dict[str, Any],
    current: dict[str, Any],
) -> list[CompatibilityViolation]:
    """Compare a baseline Python SDK surface against ``current`` and return breaking violations."""
    violations: list[CompatibilityViolation] = []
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

        # 3. Module functions
        old_type_vars = old_mod.get("type_vars") or {}
        new_type_vars = new_mod.get("type_vars") or {}
        old_funcs = old_mod.get("functions", {})
        new_funcs = new_mod.get("functions", {})
        for fname in sorted(old_funcs):
            _check_callable_overloads(
                symbol=f"{mod_name}.{fname}",
                code_removed="PY_FUNCTION_REMOVED",
                code_sig="PY_FUNCTION_SIGNATURE_CHANGED",
                old_sigs=old_funcs[fname],
                new_sigs=new_funcs.get(fname),
                violations=violations,
                old_type_vars=old_type_vars,
                new_type_vars=new_type_vars,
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

            new_bases = set(new_cls.get("bases", []))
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
                    violations.append(
                        CompatibilityViolation(
                            surface="python",
                            code="PY_FIELD_REMOVED",
                            symbol=f"{cls_symbol}.{fld_name}",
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
                _check_callable_overloads(
                    symbol=f"{cls_symbol}.{mname}",
                    code_removed="PY_METHOD_REMOVED",
                    code_sig="PY_METHOD_SIGNATURE_CHANGED",
                    old_sigs=old_methods[mname],
                    new_sigs=new_methods.get(mname),
                    violations=violations,
                    old_type_vars=old_type_vars,
                    new_type_vars=new_type_vars,
                )

    return violations
