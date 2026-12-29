"""Python SDK module, class, and .pyi stub rendering."""

from __future__ import annotations

from collections import defaultdict
from pathlib import Path
from typing import Any

from python_sdk_gen.constants import ROOT, SDK_PREFIX
from python_sdk_gen.javadoc import (
    _ROOT_PUBLIC_BASE_EXPORTS,
    _ROOT_PUBLIC_RUNTIME_EXPORTS,
    _format_docstring_lines,
    _format_module_docstring,
)
from python_sdk_gen.jvm_types import AdmittedConstant, AdmittedMember
from python_sdk_gen.manifests import _LEGACY_NESTED_ALIAS_PINS, _is_closable_class
from python_sdk_gen.model import (
    _extract_event_delivery_mode,
    canonical_member_key,
    compute_dispatch_table_hash,
)
from python_sdk_gen.python_class_render import render_class_def
from python_sdk_gen.python_types import (
    _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS,
    _NON_GENERIC_CLASS_HINTS,
    _PRIMITIVE_TYPE_HINTS,
    _PYI_GENERIC_METHOD_TYPE_VARS,
    _PYI_GENERIC_SDK_CLASSES,
    _build_overload_bind_metadata,
    _classify_admitted_classes,
    _collect_admitted_ancestors,
    _collect_record_inherited_methods,
    _collect_record_inherited_static_method_names,
    _escape_python_ident,
    _is_zero_arg_instance_accessor_group,
    _merge_return_hints,
    _module_key_for_class,
    _qual_name_in_module,
    _render_class_hint,
    _render_generic_type_hint,
    _resolve_base_expr,
    _safe_ident,
    _simple_py_name,
    _split_top_level_union,
    _top_level_internal,
    build_sdk_type_index,
    collect_record_promoted_properties,
    compute_emitted_bases,
    deduplicate_overloads,
    python_type_hint,
    sdk_module_alias,
    topological_sort_classes,
    validate_c3_mro,
)
from sdk_api_baseline_common import ACC_ABSTRACT, ACC_INTERFACE
from sdk_api_baseline_model import ClassInfo
from sdk_api_compat_bridge import resolve_python_runtime_files

__all__ = [
    "_CUSTOM_EVENT_PAYLOAD_PARAM_METHODS",
    "_NON_GENERIC_CLASS_HINTS",
    "_PRIMITIVE_TYPE_HINTS",
    "_PYI_GENERIC_METHOD_TYPE_VARS",
    "_PYI_GENERIC_SDK_CLASSES",
    "_build_overload_bind_metadata",
    "_classify_admitted_classes",
    "_collect_admitted_ancestors",
    "_collect_record_inherited_methods",
    "_collect_record_inherited_static_method_names",
    "_escape_python_ident",
    "_is_zero_arg_instance_accessor_group",
    "_merge_return_hints",
    "_module_key_for_class",
    "_qual_name_in_module",
    "_render_class_hint",
    "_render_generic_type_hint",
    "_resolve_base_expr",
    "_safe_ident",
    "_simple_py_name",
    "_split_top_level_union",
    "_top_level_internal",
    "build_sdk_type_index",
    "collect_record_promoted_properties",
    "compute_emitted_bases",
    "deduplicate_overloads",
    "python_type_hint",
    "render_class_def",
    "render_module_files",
    "render_python_sdk_package",
    "sdk_module_alias",
    "topological_sort_classes",
    "validate_c3_mro",
]


def render_python_sdk_package(
    admitted_classes: list[ClassInfo],
    members: list[AdmittedMember],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    output_dir: Path,
    *,
    javadoc_catalog: dict[str, Any] | None = None,
    all_by_name: dict[str, ClassInfo] | None = None,
) -> None:
    """Render the complete ``turboism`` Python SDK package + ``.pyi`` stubs + embedded worker runtime."""
    pkg_root = output_dir / "turboism"
    pkg_root.mkdir(parents=True, exist_ok=True)
    (pkg_root / "py.typed").write_text("", encoding="utf-8")

    # Group top-level classes by Python subpackage (dev.turboism.sdk.<subpkg> -> turboism.<subpkg>)
    by_module: dict[str, list[ClassInfo]] = defaultdict(list)
    children_by_outer: dict[str, list[ClassInfo]] = defaultdict(list)
    members_by_owner: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in members:
        if not m.is_field_getter:
            members_by_owner[m.owner_internal].append(m)

    admitted_by_name = {c.name: c for c in admitted_classes}
    lookup_by_name = all_by_name if all_by_name is not None else admitted_by_name
    kinds = _classify_admitted_classes(admitted_classes)
    closable_names = {
        c.name
        for c in admitted_classes
        if kinds[c.name] == "obj" and _is_closable_class(c, lookup_by_name)
    }
    emitted_bases = compute_emitted_bases(admitted_classes, admitted_by_name, kinds)
    validate_c3_mro(admitted_classes, emitted_bases, kinds, closable_names=closable_names)
    sdk_type_index = build_sdk_type_index(admitted_classes)
    promoted_properties = collect_record_promoted_properties(
        admitted_classes, admitted_by_name, kinds, members_by_owner
    )
    for cls in admitted_classes:
        if "$" in cls.name:
            outer = cls.name.rsplit("$", 1)[0]
            if outer in admitted_by_name:
                children_by_outer[outer].append(cls)
                continue
        rel = cls.name[len(SDK_PREFIX) :]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)  # "" for root dev.turboism.sdk.*
        by_module[mod_key].append(cls)

    # Ensure every intermediate package directory has __init__.py and __init__.pyi
    all_mod_keys: set[str] = {""}
    for mod_key in list(by_module.keys()):
        if mod_key:
            parts = mod_key.split(".")
            for i in range(1, len(parts) + 1):
                all_mod_keys.add(".".join(parts[:i]))

    for mod_key in sorted(all_mod_keys):
        mod_dir = pkg_root if not mod_key else pkg_root / Path(*mod_key.split("."))
        mod_dir.mkdir(parents=True, exist_ok=True)
        classes_here = by_module.get(mod_key, [])
        child_submodules = sorted(
            {
                other.split(".")[len(mod_key.split(".")) if mod_key else 0]
                for other in all_mod_keys
                if other
                and (
                    (not mod_key and "." not in other)
                    or (
                        mod_key
                        and other.startswith(mod_key + ".")
                        and "." not in other[len(mod_key) + 1 :]
                    )
                )
            }
        )
        py_code, pyi_code = render_module_files(
            mod_key,
            classes_here,
            child_submodules,
            children_by_outer,
            members_by_owner,
            constants_by_owner,
            admitted_by_name,
            kinds,
            emitted_bases,
            sdk_type_index=sdk_type_index,
            javadoc_catalog=javadoc_catalog,
            promoted_properties=promoted_properties,
            closable_names=closable_names,
        )
        (mod_dir / "__init__.py").write_text(py_code, encoding="utf-8")
        (mod_dir / "__init__.pyi").write_text(pyi_code, encoding="utf-8")

    # Emit compact dispatch-table fingerprint, canonical member keys, and admitted TurboismEvent types
    table_hash = compute_dispatch_table_hash(members)
    event_types = _collect_turboism_event_types(admitted_by_name)
    event_delivery_modes = _collect_event_delivery_modes(admitted_by_name, event_types)
    dispatch_table_lines = [
        '"""Build-time generated dispatch table fingerprint and canonical member keys."""',
        "from __future__ import annotations",
        "",
        f"TABLE_HASH: str = {table_hash!r}",
        "MEMBER_KEYS: tuple[str, ...] = (",
        *[f"    {canonical_member_key(m)!r}," for m in members],
        ")",
        "EVENT_TYPES: frozenset[str] = frozenset((",
        *[f"    {et!r}," for et in event_types],
        "))",
        "EVENT_DELIVERY_MODES: dict[str, str] = {",
        *[f"    {et!r}: {mode!r}," for et, mode in event_delivery_modes.items()],
        "}",
        "",
    ]
    (pkg_root / "_dispatch_table.py").write_text("\n".join(dispatch_table_lines), encoding="utf-8")

    # Copy pure-Python runtime core (and decomposed _runtime_*.py submodules) and emit sdk-files.txt
    template_dir = ROOT / "scripts/python_sdk_template"
    for runtime_file in resolve_python_runtime_files(
        template_dir / "_runtime.py", require_submodules=True
    ):
        (pkg_root / runtime_file.name).write_bytes(runtime_file.read_bytes())
    manifest_entries = sorted(
        path.relative_to(output_dir).as_posix() for path in pkg_root.rglob("*") if path.is_file()
    )
    (output_dir / "sdk-files.txt").write_text("\n".join(manifest_entries) + "\n", encoding="utf-8")


_TURBOISM_EVENT_ROOTS: frozenset[str] = frozenset(
    {
        "dev/turboism/sdk/event/EventBus$TurboismEvent",
        "dev/turboism/sdk/event/TurboismEvent",
    }
)


def _collect_turboism_event_types(
    admitted_by_name: dict[str, ClassInfo],
) -> tuple[str, ...]:
    """Return sorted JVM binary names of all admitted classes assignable to TurboismEvent."""
    memo: dict[str, bool] = {}

    def _is_event_type(internal_name: str, visiting: set[str]) -> bool:
        if internal_name in _TURBOISM_EVENT_ROOTS:
            return True
        if internal_name in memo:
            return memo[internal_name]
        if internal_name in visiting:
            return False
        cls = admitted_by_name.get(internal_name)
        if cls is None:
            return False
        visiting.add(internal_name)
        result = False
        if cls.super_name and _is_event_type(cls.super_name, visiting):
            result = True
        else:
            for iface in cls.interfaces:
                if _is_event_type(iface, visiting):
                    result = True
                    break
        visiting.remove(internal_name)
        memo[internal_name] = result
        return result

    event_types = [
        name.replace("/", ".") for name in admitted_by_name if _is_event_type(name, set())
    ]
    event_types.sort()
    return tuple(event_types)


def _collect_event_delivery_modes(
    admitted_by_name: dict[str, ClassInfo],
    event_types: tuple[str, ...],
) -> dict[str, str]:
    """Extract declared @TurboismEvent.Delivery modes for all concrete admitted SDK event types."""
    modes: dict[str, str] = {}
    missing: list[str] = []
    for binary_name in event_types:
        internal_name = binary_name.replace(".", "/")
        if internal_name in _TURBOISM_EVENT_ROOTS:
            continue
        cls = admitted_by_name.get(internal_name)
        if cls is None:
            continue
        if cls.access & (ACC_INTERFACE | ACC_ABSTRACT):
            continue
        mode = _extract_event_delivery_mode(cls.attributes)
        if mode is None:
            missing.append(binary_name)
        else:
            modes[binary_name] = mode
    if missing:
        raise ValueError(
            "Concrete SDK TurboismEvent classes missing @TurboismEvent.Delivery: "
            + ", ".join(missing)
        )
    return modes


def _collect_class_subtree(
    cls: ClassInfo,
    children_by_outer: dict[str, list[ClassInfo]],
) -> list[ClassInfo]:
    """Collect a top-level class and all of its admitted nested descendant classes."""
    out = [cls]
    for ch in children_by_outer.get(cls.name, []):
        out.extend(_collect_class_subtree(ch, children_by_outer))
    return out


def _render_module_preamble(
    mod_key: str,
    classes_here: list[ClassInfo],
    children_by_outer: dict[str, list[ClassInfo]],
    admitted_by_name: dict[str, ClassInfo],
    emitted_bases: dict[str, list[str]],
    javadoc_catalog: dict[str, Any] | None,
) -> tuple[list[str], list[str], dict[str, str]]:
    """Build initial module headers, runtime imports, and cross-module base imports."""
    mod_doc_lines = _format_docstring_lines(_format_module_docstring(mod_key, javadoc_catalog), "")
    custom_payload_owners = {owner for owner, _ in _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS}
    needs_custom_event_payload_wrapper = any(
        node.name in custom_payload_owners
        for cls in classes_here
        for node in _collect_class_subtree(cls, children_by_outer)
    )
    py_lines = [
        *mod_doc_lines,
        "from __future__ import annotations",
        "",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Final, Sequence",
        "",
        "from turboism._runtime import (",
        "    ClosableSdkObject,",
        "    SdkEnum,",
        "    SdkEnumValue,",
        "    SdkException,",
        "    SdkObject,",
        "    SdkRecord,",
        "    _extract_handle,",
        "    _invoke_overload,",
        "    _invoke_static,",
        "    _SdkStaticField,",
        *(("    _wrap_custom_event_payload,",) if needs_custom_event_payload_wrapper else ()),
        "    register_generated_class,",
        ")",
    ]
    pyi_lines = [
        *mod_doc_lines,
        "from __future__ import annotations",
        "from dataclasses import dataclass",
        "from typing import Any, Callable, ClassVar, Final, Sequence, overload",
    ]

    if not mod_key:
        py_lines.extend(
            [
                "from turboism._runtime import (",
                *(f"    {name}," for name in _ROOT_PUBLIC_RUNTIME_EXPORTS),
                ")",
            ]
        )
        root_pyi_reexports = sorted({*_ROOT_PUBLIC_BASE_EXPORTS, *_ROOT_PUBLIC_RUNTIME_EXPORTS})
        pyi_lines.extend(
            [
                "from turboism._runtime import (",
                *(f"    {name} as {name}," for name in root_pyi_reexports),
                ")",
            ]
        )
    else:
        pyi_lines.append(
            "from turboism._runtime import ClosableSdkObject, SdkEnum, SdkException, SdkFuture, SdkInputStream, SdkObject, SdkRecord, SdkWritableStream"
        )

    local_top_names = {_simple_py_name(c.name) for c in classes_here}
    cross_mod_targets: dict[str, tuple[str, str]] = {}
    for cls in classes_here:
        for node in _collect_class_subtree(cls, children_by_outer):
            for base_internal in emitted_bases.get(node.name, []):
                base_mod = _module_key_for_class(base_internal, admitted_by_name)
                if base_mod != mod_key:
                    base_top = _top_level_internal(base_internal, admitted_by_name)
                    cross_mod_targets[base_top] = (base_mod, _simple_py_name(base_top))

    cross_mod_aliases: dict[str, str] = {}
    used_aliases = set(local_top_names)
    imports_by_mod: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for base_top, (base_mod, base_simple) in sorted(cross_mod_targets.items()):
        alias = base_simple
        if alias in used_aliases:
            alias = f"_base_{base_mod.replace('.', '_')}_{base_simple}"
        used_aliases.add(alias)
        cross_mod_aliases[base_top] = alias
        imports_by_mod[base_mod].append((base_simple, alias))

    for base_mod, items in sorted(imports_by_mod.items()):
        full_base_mod = f"turboism.{base_mod}" if base_mod else "turboism"
        for base_simple, alias in sorted(items):
            if alias == base_simple:
                py_lines.append(f"from {full_base_mod} import {base_simple}")
                pyi_lines.append(f"from {full_base_mod} import {base_simple}")
            else:
                py_lines.append(f"from {full_base_mod} import {base_simple} as {alias}")
                pyi_lines.append(f"from {full_base_mod} import {base_simple} as {alias}")

    return py_lines, pyi_lines, cross_mod_aliases


def _finalize_module_imports(
    py_lines: list[str],
    pyi_lines: list[str],
    body_py_lines: list[str],
    body_pyi_lines: list[str],
    pyi_imports: dict[str, str],
    pyi_type_vars: dict[str, str],
) -> None:
    """Inject conditional runtime helper imports, TypeVars, and deprecation imports."""
    for alias, full_mod in sorted(pyi_imports.items()):
        pyi_lines.append(f"import {full_mod} as {alias}")

    if pyi_type_vars:
        typing_line_idx = pyi_lines.index(
            "from typing import Any, Callable, ClassVar, Final, Sequence, overload"
        )
        extra_typing = ["TypeVar"]
        if any("Generic[" in line for line in body_pyi_lines):
            extra_typing.insert(0, "Generic")
        pyi_lines[typing_line_idx] = (
            "from typing import Any, Callable, ClassVar, Final, "
            + ", ".join(extra_typing)
            + ", Sequence, overload"
        )
        pyi_lines.append("")
        for tv_name, bound_expr in sorted(pyi_type_vars.items()):
            pyi_lines.append(f'{tv_name} = TypeVar("{tv_name}", bound="{bound_expr}")')

    if any("_bind_overload_args(" in line for line in body_py_lines):
        idx = py_lines.index("    _extract_handle,")
        py_lines.insert(idx, "    _bind_overload_args,")
    if any("_SdkDeprecatedConstant(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _SdkDeprecatedConstant,")
    if any("_warn_deprecated(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _warn_deprecated,")
    if any("_warn_deprecated_overload(" in line for line in body_py_lines):
        idx = py_lines.index("    register_generated_class,")
        py_lines.insert(idx, "    _warn_deprecated_overload,")
    if any("@deprecated(" in line for line in body_pyi_lines):
        idx = pyi_lines.index("from __future__ import annotations") + 1
        pyi_lines[idx:idx] = [
            "import sys",
            "if sys.version_info >= (3, 13):",
            "    from warnings import deprecated",
            "else:",
            "    from typing_extensions import deprecated",
        ]


def _append_module_footer(
    mod_key: str,
    sorted_classes: list[ClassInfo],
    child_submodules: list[str],
    all_regs: list[tuple[str, str]],
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Append class registrations, nested aliases, submodule re-exports, and root ``__all__``."""
    top_level_names = {_simple_py_name(c.name) for c in sorted_classes} | set(child_submodules)
    nested_candidates: dict[str, list[str]] = defaultdict(list)
    for _bname, qual in all_regs:
        if "." in qual:
            leaf = qual.rsplit(".", 1)[-1]
            if leaf not in top_level_names and leaf not in (
                "On",
                "Before",
                "After",
                "Unavailable",
                "Builder",
                "Value",
            ):
                nested_candidates[leaf].append(qual)

    for bname, qual in all_regs:
        py_lines.append(f'register_generated_class("{bname}", {qual})')
    for leaf, quals in sorted(nested_candidates.items()):
        if len(quals) == 1:
            py_lines.append(f"{leaf} = {quals[0]}")
            pyi_lines.append(f"{leaf} = {quals[0]}")
        else:
            pinned = _LEGACY_NESTED_ALIAS_PINS.get((mod_key, leaf))
            if pinned is not None and pinned in quals:
                py_lines.append(f"{leaf} = {pinned}")
                pyi_lines.append(f"{leaf} = {pinned}")

    # Re-export child submodules AFTER top-level classes are defined to prevent circular imports
    if child_submodules:
        py_lines.append("")
        pyi_lines.append("")
    for sub in child_submodules:
        full_mod = f"turboism.{mod_key}.{sub}" if mod_key else f"turboism.{sub}"
        py_lines.append(f"from {full_mod} import *  # noqa: F401, F403")
        py_lines.append(f"import {full_mod} as {sub}  # noqa: F401")
        pyi_lines.append(f"from {full_mod} import *")
        pyi_lines.append(f"import {full_mod} as {sub}")

    if not mod_key:
        root_all_names = sorted(
            {
                *_ROOT_PUBLIC_BASE_EXPORTS,
                *_ROOT_PUBLIC_RUNTIME_EXPORTS,
                *(_simple_py_name(c.name) for c in sorted_classes),
                *child_submodules,
            }
        )
        all_block = [
            "",
            "__all__ = [",
            *(f'    "{name}",' for name in root_all_names),
            "]",
        ]
        py_lines.extend(all_block)
        pyi_lines.extend(all_block)


def render_module_files(
    mod_key: str,
    classes_here: list[ClassInfo],
    child_submodules: list[str],
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    emitted_bases: dict[str, list[str]],
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    javadoc_catalog: dict[str, Any] | None = None,
    promoted_properties: dict[str, set[str]] | None = None,
    closable_names: set[str] | None = None,
) -> tuple[str, str]:
    """Render a generated Python SDK module's ``.py`` and ``.pyi`` source files."""
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(list(admitted_by_name.values()))
    if promoted_properties is None:
        promoted_properties = collect_record_promoted_properties(
            list(admitted_by_name.values()), admitted_by_name, kinds, members_by_owner
        )
    if closable_names is None:
        closable_names = {
            c.name
            for c in admitted_by_name.values()
            if kinds.get(c.name) == "obj" and _is_closable_class(c, admitted_by_name)
        }

    py_lines, pyi_lines, cross_mod_aliases = _render_module_preamble(
        mod_key, classes_here, children_by_outer, admitted_by_name, emitted_bases, javadoc_catalog
    )

    local_top_internals = {c.name for c in classes_here}

    def same_module_deps(c: ClassInfo) -> set[str]:
        """Return same-module top-level base class dependencies for ``cls``."""
        deps: set[str] = set()
        for node in _collect_class_subtree(c, children_by_outer):
            for base_internal in emitted_bases.get(node.name, []):
                base_top = _top_level_internal(base_internal, admitted_by_name)
                if base_top in local_top_internals and base_top != c.name:
                    deps.add(base_top)
        return deps

    sorted_classes = topological_sort_classes(classes_here, same_module_deps)

    def collect_registrations(c: ClassInfo, prefix: str) -> list[tuple[str, str]]:
        """Recursively collect runtime class registration entries for a class and its nested types."""
        sname = _simple_py_name(c.name)
        qual = f"{prefix}.{sname}" if prefix else sname
        regs = [(c.name.replace("/", "."), qual)]
        for ch in children_by_outer.get(c.name, []):
            regs.extend(collect_registrations(ch, qual))
        return regs

    pyi_imports: dict[str, str] = {}
    pyi_type_vars: dict[str, str] = {}
    body_py_lines: list[str] = []
    body_pyi_lines: list[str] = []

    def emit_deferred_nested(deferred_list: list[ClassInfo]) -> None:
        """Emit deferred nested class attachments that reference sibling top-level types."""
        queue = list(deferred_list)
        while queue:
            dcls = queue.pop(0)
            qual = _qual_name_in_module(dcls.name, admitted_by_name)
            simple = _simple_py_name(dcls.name)
            tmp_name = "_Nested__" + qual.replace(".", "__")
            d_py, _d_pyi, more_deferred = render_class_def(
                dcls,
                "",
                mod_key,
                [],
                children_by_outer,
                members_by_owner,
                constants_by_owner,
                admitted_by_name,
                kinds,
                emitted_bases,
                cross_mod_aliases,
                sdk_type_index=sdk_type_index,
                pyi_imports=pyi_imports,
                pyi_type_vars=pyi_type_vars,
                deferred_class_name=tmp_name,
                javadoc_catalog=javadoc_catalog,
                promoted_properties=promoted_properties,
                closable_names=closable_names,
            )
            body_py_lines.extend(d_py)
            body_py_lines.append(f'{tmp_name}.__name__ = "{simple}"')
            body_py_lines.append(f'{tmp_name}.__qualname__ = "{qual}"')
            body_py_lines.append(f"{qual} = {tmp_name}")
            body_py_lines.append(f"del {tmp_name}")
            body_py_lines.append("")
            if more_deferred:
                queue = more_deferred + queue

    all_regs: list[tuple[str, str]] = []
    for cls in sorted_classes:
        c_py, c_pyi, deferred_nested = render_class_def(
            cls,
            "",
            mod_key,
            [],
            children_by_outer,
            members_by_owner,
            constants_by_owner,
            admitted_by_name,
            kinds,
            emitted_bases,
            cross_mod_aliases,
            sdk_type_index=sdk_type_index,
            pyi_imports=pyi_imports,
            pyi_type_vars=pyi_type_vars,
            javadoc_catalog=javadoc_catalog,
            promoted_properties=promoted_properties,
            closable_names=closable_names,
        )
        body_py_lines.extend(c_py)
        body_py_lines.append("")
        if deferred_nested:
            emit_deferred_nested(deferred_nested)
        body_pyi_lines.extend(c_pyi)
        body_pyi_lines.append("")
        all_regs.extend(collect_registrations(cls, ""))

    _finalize_module_imports(
        py_lines, pyi_lines, body_py_lines, body_pyi_lines, pyi_imports, pyi_type_vars
    )
    py_lines.append("")
    pyi_lines.append("")
    py_lines.extend(body_py_lines)
    pyi_lines.extend(body_pyi_lines)

    _append_module_footer(mod_key, sorted_classes, child_submodules, all_regs, py_lines, pyi_lines)
    py_lines.append("")
    pyi_lines.append("")
    return "\n".join(py_lines), "\n".join(pyi_lines)
