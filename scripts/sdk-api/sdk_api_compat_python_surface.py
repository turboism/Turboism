"""Python SDK package surface discovery, stub/runtime consistency, and serialization."""

from __future__ import annotations

import ast
import json
import re
from pathlib import Path
from typing import Any

from sdk_api_compat_bridge import resolve_python_plugin_cli_files, resolve_python_runtime_files
from sdk_api_compat_java import CompatibilityViolation, CompatPolicy
from sdk_api_compat_python_extract import (
    _DATACLASS_OPTION_DEFAULTS,
    _SYNTHETIC_PARAM_NAME_RE,
    PYTHON_SURFACE_FORMAT,
    PYTHON_SURFACE_SCHEMA_VERSION,
    _extract_module_ast,
    _is_classvar_annotation,
    _literal_values_equal,
    _merge_deprecation,
    _normalize_base_name,
    extract_python_module_from_source,
)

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
    """Serialize an extracted Python SDK surface dictionary as deterministic pretty JSON."""
    return json.dumps(surface, indent=2, sort_keys=True, ensure_ascii=False) + "\n"
