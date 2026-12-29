"""Python SDK class and .pyi stub rendering helpers."""

from __future__ import annotations

from collections import defaultdict
from typing import Any

from python_sdk_gen.constants import (
    LEGACY_PYTHON_COMPAT_PYI_OVERLOADS,
    LEGACY_PYTHON_COMPAT_RECORD_OBJECT_METHODS,
    to_snake_case,
)
from python_sdk_gen.javadoc import (
    _format_class_docstring,
    _format_docstring_lines,
    _format_field_docstring,
)
from python_sdk_gen.jvm_types import (
    AdmittedConstant,
    AdmittedMember,
    parse_class_type_params,
    parse_field_signature,
    parse_type,
)
from python_sdk_gen.manifests import _is_closable_class
from python_sdk_gen.model import (
    _clean_deprecation_note,
    _extract_deprecation,
    _format_deprecation_message,
    _format_pyi_deprecated_decorator,
    _format_warn_deprecated_call,
)
from python_sdk_gen.python_method_render import (
    _ClassRenderContext,
    _render_ctor_group,
    _render_overloaded_method,
    _render_single_method,
)
from python_sdk_gen.python_types import (
    _PYI_GENERIC_METHOD_TYPE_VARS,
    _PYI_GENERIC_SDK_CLASSES,
    _collect_record_inherited_methods,
    _collect_record_inherited_static_method_names,
    _qual_name_in_module,
    _resolve_base_expr,
    _safe_ident,
    _simple_py_name,
    build_sdk_type_index,
    python_type_hint,
    topological_sort_classes,
)
from sdk_api_baseline_common import ACC_ENUM, ACC_PUBLIC
from sdk_api_baseline_model import ClassInfo


def _with_deprecation_doc(
    base_doc: str | None,
    symbol: str,
    since: str,
    note: str,
    for_removal: bool,
) -> str:
    dep_line = _format_deprecation_message(symbol, since, note, for_removal)
    if base_doc:
        if "Deprecated:" in base_doc or dep_line in base_doc:
            return base_doc
        return f"{base_doc}\n\nDeprecated:\n    {dep_line}"
    return f"Deprecated:\n    {dep_line}"


def _render_enum_header(
    ctx: _ClassRenderContext,
    class_doc_lines: list[str],
    nested: list[ClassInfo],
    cls_members: list[AdmittedMember],
    cls_constants: list[AdmittedConstant],
    py_lines: list[str],
    pyi_lines: list[str],
) -> list[tuple[str, bool, str, bool, str]]:
    """Emit enum class header and constant declarations, returning enum constant metadata."""
    cls = ctx.cls
    indent = ctx.indent
    raw_bases = ctx.emitted_bases.get(cls.name, [])
    if raw_bases:
        py_base_list = ", ".join(
            [
                "SdkEnum",
                *(
                    _resolve_base_expr(
                        b,
                        ctx.current_mod,
                        ctx.enclosing_chain,
                        ctx.deferred_to_module_scope,
                        ctx.admitted_by_name,
                        ctx.cross_mod_aliases,
                    )
                    for b in raw_bases
                ),
            ]
        )
        pyi_base_list = ", ".join(
            [
                "SdkEnum",
                *(
                    _resolve_base_expr(
                        b,
                        ctx.current_mod,
                        ctx.enclosing_chain,
                        False,
                        ctx.admitted_by_name,
                        ctx.cross_mod_aliases,
                    )
                    for b in raw_bases
                ),
            ]
        )
    else:
        py_base_list = "SdkEnum"
        pyi_base_list = "SdkEnum"
    py_lines.append(f"{indent}class {ctx.py_class_name}({py_base_list}):")
    py_lines.extend(class_doc_lines)
    py_lines.append(f'{indent}    __turboism_type__ = "{ctx.bname}"')
    if ctx.cls_pyi_dep:
        pyi_lines.append(f"{indent}{ctx.cls_pyi_dep}")
    pyi_lines.append(f"{indent}class {ctx.simple_name}({pyi_base_list}):")
    pyi_lines.extend(class_doc_lines)
    pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")

    enum_constants: list[tuple[str, bool, str, bool, str]] = []
    owner_fields_doc = ((ctx.javadoc_catalog or {}).get("fields") or {}).get(cls.name)
    for f in cls.fields:
        if not ((f.access & ACC_ENUM) and (f.access & ACC_PUBLIC)):
            continue
        f_dep, f_since, f_for_removal = _extract_deprecation(f.attributes)
        fdoc = owner_fields_doc.get(f.name) if isinstance(owner_fields_doc, dict) else None
        f_note = _clean_deprecation_note(fdoc.get("deprecated") if isinstance(fdoc, dict) else "")
        enum_constants.append((f.name, f_dep, f_since, f_for_removal, f_note))

    enum_type_ann = _qual_name_in_module(cls.name, ctx.admitted_by_name)
    for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
        safe_c = _safe_ident(c_name)
        field_doc = _format_field_docstring(cls.name, c_name, ctx.javadoc_catalog)
        if f_dep or ctx.cls_deprecated:
            use_since = f_since if f_dep else ctx.cls_dep_since
            use_note = f_note or (ctx.cls_dep_note if ctx.cls_deprecated else "")
            use_for_removal = f_for_removal if f_dep else ctx.cls_dep_for_removal
            field_doc = _with_deprecation_doc(
                field_doc, f"{ctx.cls_py_qual}.{safe_c}", use_since, use_note, use_for_removal
            )
        field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
        py_lines.append(f"{indent}    {safe_c}: Any")
        py_lines.extend(field_doc_lines)
        pyi_lines.append(f"{indent}    {safe_c}: {enum_type_ann}")
        pyi_lines.extend(field_doc_lines)
    if not enum_constants and not nested and not cls_members and not cls_constants:
        py_lines.append(f"{indent}    pass")
    return enum_constants


def _render_record_header(
    ctx: _ClassRenderContext,
    class_doc_lines: list[str],
    nested: list[ClassInfo],
    cls_constants: list[AdmittedConstant],
    members_by_owner: dict[str, list[AdmittedMember]],
    py_lines: list[str],
    pyi_lines: list[str],
) -> set[str]:
    """Emit dataclass record header, fields, and compat object methods, returning field names."""
    cls = ctx.cls
    indent = ctx.indent
    raw_bases = ctx.emitted_bases.get(cls.name, [])
    if raw_bases:
        py_base_list = ", ".join(
            [
                "SdkRecord",
                *(
                    _resolve_base_expr(
                        b,
                        ctx.current_mod,
                        ctx.enclosing_chain,
                        ctx.deferred_to_module_scope,
                        ctx.admitted_by_name,
                        ctx.cross_mod_aliases,
                    )
                    for b in raw_bases
                ),
            ]
        )
        pyi_base_list = ", ".join(
            [
                "SdkRecord",
                *(
                    _resolve_base_expr(
                        b,
                        ctx.current_mod,
                        ctx.enclosing_chain,
                        False,
                        ctx.admitted_by_name,
                        ctx.cross_mod_aliases,
                    )
                    for b in raw_bases
                ),
            ]
        )
        inherited_static_method_names = _collect_record_inherited_static_method_names(
            cls, ctx.admitted_by_name, members_by_owner
        )
    else:
        py_base_list = "SdkRecord"
        pyi_base_list = "SdkRecord"
        inherited_static_method_names = set()

    comps = cls.attributes.record_components
    rec_type_params = parse_class_type_params(cls.attributes.signature) or None
    py_lines.append(f"{indent}@dataclass(frozen=True)")
    py_lines.append(f"{indent}class {ctx.py_class_name}({py_base_list}):")
    py_lines.extend(class_doc_lines)
    py_lines.append(f'{indent}    __turboism_type__: ClassVar[str] = "{ctx.bname}"')
    if ctx.cls_pyi_dep:
        pyi_lines.append(f"{indent}{ctx.cls_pyi_dep}")
    pyi_lines.append(f"{indent}@dataclass(frozen=True)")
    pyi_lines.append(f"{indent}class {ctx.simple_name}({pyi_base_list}):")
    pyi_lines.extend(class_doc_lines)
    pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")

    record_field_names: set[str] = set()
    for comp in comps:
        sc = to_snake_case(comp.name)
        record_field_names.add(sc)
        t, _ = parse_type(comp.descriptor)
        comp_generic = parse_field_signature(comp.attributes.signature)
        hint = python_type_hint(
            t,
            ctx.sdk_type_index,
            ctx.current_mod,
            ctx.pyi_imports,
            generic_type=comp_generic,
            type_var_bounds=rec_type_params,
        )
        py_lines.append(f"{indent}    {sc}: Any = None")
        if sc in inherited_static_method_names:
            pyi_lines.append(f"{indent}    {sc}: {hint} = ...  # type: ignore[assignment]")
        else:
            pyi_lines.append(f"{indent}    {sc}: {hint} = ...")
    if ctx.cls_deprecated:
        warn_call = _format_warn_deprecated_call(
            ctx.cls_py_qual, ctx.cls_dep_since, ctx.cls_dep_note, ctx.cls_dep_for_removal
        )
        py_lines.append(f"{indent}    def __post_init__(self) -> None:")
        py_lines.append(f"{indent}        {warn_call}")
    if cls.name in LEGACY_PYTHON_COMPAT_RECORD_OBJECT_METHODS:
        py_lines.append(f"{indent}    def equals(self, o: Any) -> bool:")
        py_lines.append(f"{indent}        return self == o")
        py_lines.append(f"{indent}    def hash_code(self) -> int:")
        py_lines.append(f"{indent}        return self._record_hash_code()")
        py_lines.append(f"{indent}    def to_string(self) -> str:")
        py_lines.append(f"{indent}        return repr(self)")
        pyi_lines.append(f"{indent}    def equals(self, o: Any) -> bool: ...")
        pyi_lines.append(f"{indent}    def hash_code(self) -> int: ...")
        pyi_lines.append(f"{indent}    def to_string(self) -> str: ...")
    if not comps and not nested and not cls_constants and not ctx.cls_deprecated:
        py_lines.append(f"{indent}    pass")
    return record_field_names


def _render_object_header(
    ctx: _ClassRenderContext,
    class_doc_lines: list[str],
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Emit standard SDK object or exception class header."""
    cls = ctx.cls
    indent = ctx.indent
    raw_bases = ctx.emitted_bases.get(cls.name, [])
    is_closable_obj = (not ctx.is_exc) and (cls.name in ctx.closable_names)
    if raw_bases:
        py_base_parts = [
            _resolve_base_expr(
                b,
                ctx.current_mod,
                ctx.enclosing_chain,
                ctx.deferred_to_module_scope,
                ctx.admitted_by_name,
                ctx.cross_mod_aliases,
            )
            for b in raw_bases
        ]
        pyi_base_parts = [
            _resolve_base_expr(
                b,
                ctx.current_mod,
                ctx.enclosing_chain,
                False,
                ctx.admitted_by_name,
                ctx.cross_mod_aliases,
            )
            for b in raw_bases
        ]
        if is_closable_obj and not any(b in ctx.closable_names for b in raw_bases):
            py_base_parts.append("ClosableSdkObject")
            pyi_base_parts.append("ClosableSdkObject")
        py_base_list = ", ".join(py_base_parts)
        pyi_base_list = ", ".join(pyi_base_parts)
    else:
        py_base_list = (
            "SdkException"
            if ctx.is_exc
            else ("ClosableSdkObject" if is_closable_obj else "SdkObject")
        )
        pyi_base_list = py_base_list
    generic_cls_spec = _PYI_GENERIC_SDK_CLASSES.get(cls.name)
    if generic_cls_spec is not None:
        _java_tv, py_tv, bound_expr = generic_cls_spec
        if ctx.pyi_type_vars is not None:
            ctx.pyi_type_vars[py_tv] = bound_expr
        pyi_base_list = f"{pyi_base_list}, Generic[{py_tv}]"
    py_lines.append(f"{indent}class {ctx.py_class_name}({py_base_list}):")
    py_lines.extend(class_doc_lines)
    py_lines.append(f'{indent}    __turboism_type__ = "{ctx.bname}"')
    if ctx.cls_pyi_dep:
        pyi_lines.append(f"{indent}{ctx.cls_pyi_dep}")
    pyi_lines.append(f"{indent}class {ctx.simple_name}({pyi_base_list}):")
    pyi_lines.extend(class_doc_lines)
    pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")


def _render_class_constants(
    ctx: _ClassRenderContext,
    cls_constants: list[AdmittedConstant],
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Emit public static final constants (compile-time literals and runtime descriptors)."""
    cls = ctx.cls
    indent = ctx.indent
    for const in cls_constants:
        hint = python_type_hint(
            const.jvm_type,
            ctx.sdk_type_index,
            ctx.current_mod,
            ctx.pyi_imports,
            generic_type=const.generic_type,
            type_var_bounds=const.type_var_bounds,
        )
        ann = f"ClassVar[{hint}]" if ctx.is_rec else f"Final[{hint}]"
        field_doc = _format_field_docstring(cls.name, const.name, ctx.javadoc_catalog)
        const_is_dep = const.deprecated or ctx.cls_deprecated
        const_dep_kwargs = ""
        if const_is_dep:
            owner_fields = ((ctx.javadoc_catalog or {}).get("fields") or {}).get(cls.name)
            fdoc = owner_fields.get(const.name) if isinstance(owner_fields, dict) else None
            f_note = _clean_deprecation_note(
                fdoc.get("deprecated") if isinstance(fdoc, dict) else ""
            )
            use_since = const.deprecated_since if const.deprecated else ctx.cls_dep_since
            use_note = f_note or (ctx.cls_dep_note if ctx.cls_deprecated else "")
            use_for_removal = (
                const.deprecated_for_removal if const.deprecated else ctx.cls_dep_for_removal
            )
            const_dep_kwargs = (
                f", deprecated_symbol={f'{ctx.cls_py_qual}.{const.python_name}'!r}"
                f", deprecated_since={use_since!r}"
                f", deprecated_replacement={use_note!r}"
                f", deprecated_for_removal={use_for_removal!r}"
            )
            field_doc = _with_deprecation_doc(
                field_doc,
                f"{ctx.cls_py_qual}.{const.python_name}",
                use_since,
                use_note,
                use_for_removal,
            )
        field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
        if const.literal_expr is not None:
            if const_is_dep:
                if ctx.is_rec:
                    py_lines.append(
                        f"{indent}    {const.python_name} = _SdkDeprecatedConstant({const.literal_expr}{const_dep_kwargs})"
                    )
                else:
                    py_lines.append(
                        f"{indent}    {const.python_name}: {ann} = _SdkDeprecatedConstant({const.literal_expr}{const_dep_kwargs})  # type: ignore[assignment]"
                    )
            else:
                py_lines.append(f"{indent}    {const.python_name}: {ann} = {const.literal_expr}")
        else:
            assert const.method_id is not None
            if ctx.is_rec:
                py_lines.append(
                    f"{indent}    {const.python_name} = _SdkStaticField({const.method_id}{const_dep_kwargs})"
                )
            else:
                py_lines.append(
                    f"{indent}    {const.python_name}: {ann} = _SdkStaticField({const.method_id}{const_dep_kwargs})  # type: ignore[assignment]"
                )
        py_lines.extend(field_doc_lines)
        pyi_lines.append(f"{indent}    {const.python_name}: {ann}")
        pyi_lines.extend(field_doc_lines)


def _render_enum_assignments(
    ctx: _ClassRenderContext,
    enum_constants: list[tuple[str, bool, str, bool, str]],
    py_lines: list[str],
) -> None:
    """Emit post-class enum member instantiation assignments."""
    indent = ctx.indent
    for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
        safe_c = _safe_ident(c_name)
        enum_val_expr = f'{ctx.py_class_name}("{ctx.bname}", "{c_name}")'
        if f_dep or ctx.cls_deprecated:
            use_since = f_since if f_dep else ctx.cls_dep_since
            use_note = f_note or (ctx.cls_dep_note if ctx.cls_deprecated else "")
            use_for_removal = f_for_removal if f_dep else ctx.cls_dep_for_removal
            py_lines.append(
                f"{indent}{ctx.py_class_name}.{safe_c} = _SdkDeprecatedConstant("
                f"{enum_val_expr}"
                f", deprecated_symbol={f'{ctx.cls_py_qual}.{safe_c}'!r}"
                f", deprecated_since={use_since!r}"
                f", deprecated_replacement={use_note!r}"
                f", deprecated_for_removal={use_for_removal!r}"
                f")"
            )
        else:
            py_lines.append(f"{indent}{ctx.py_class_name}.{safe_c} = {enum_val_expr}")


def render_class_def(
    cls: ClassInfo,
    indent: str,
    current_mod: str,
    enclosing_chain: list[str],
    children_by_outer: dict[str, list[ClassInfo]],
    members_by_owner: dict[str, list[AdmittedMember]],
    constants_by_owner: dict[str, list[AdmittedConstant]],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    emitted_bases: dict[str, list[str]],
    cross_mod_aliases: dict[str, str],
    *,
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    pyi_imports: dict[str, str] | None = None,
    pyi_type_vars: dict[str, str] | None = None,
    deferred_class_name: str | None = None,
    javadoc_catalog: dict[str, Any] | None = None,
    promoted_properties: dict[str, set[str]] | None = None,
    closable_names: set[str] | None = None,
) -> tuple[list[str], list[str], list[ClassInfo]]:
    """Render runtime ``.py`` and stub ``.pyi`` class definitions for one admitted SDK type."""
    if sdk_type_index is None:
        sdk_type_index = build_sdk_type_index(list(admitted_by_name.values()))
    if closable_names is None:
        closable_names = {
            c.name
            for c in admitted_by_name.values()
            if kinds.get(c.name) == "obj" and _is_closable_class(c, admitted_by_name)
        }

    simple_name = _simple_py_name(cls.name)
    kind = kinds[cls.name]
    cls_deprecated, cls_dep_since, cls_dep_for_removal = _extract_deprecation(cls.attributes)
    cls_type_doc = ((javadoc_catalog or {}).get("types") or {}).get(cls.name)
    cls_dep_note = _clean_deprecation_note(
        cls_type_doc.get("deprecated") if isinstance(cls_type_doc, dict) else ""
    )
    cls_py_qual = _qual_name_in_module(cls.name, admitted_by_name)
    ctx = _ClassRenderContext(
        cls=cls,
        indent=indent,
        current_mod=current_mod,
        enclosing_chain=enclosing_chain,
        admitted_by_name=admitted_by_name,
        kinds=kinds,
        emitted_bases=emitted_bases,
        cross_mod_aliases=cross_mod_aliases,
        sdk_type_index=sdk_type_index,
        pyi_imports=pyi_imports,
        pyi_type_vars=pyi_type_vars,
        deferred_to_module_scope=deferred_class_name is not None,
        javadoc_catalog=javadoc_catalog,
        promoted_properties=promoted_properties,
        closable_names=closable_names,
        bname=cls.name.replace("/", "."),
        simple_name=simple_name,
        py_class_name=deferred_class_name or simple_name,
        is_enum=kind == "enum",
        is_rec=kind == "rec",
        is_exc=kind == "exc",
        cls_deprecated=cls_deprecated,
        cls_dep_since=cls_dep_since,
        cls_dep_note=cls_dep_note,
        cls_dep_for_removal=cls_dep_for_removal,
        cls_py_qual=cls_py_qual,
        cls_pyi_dep=(
            _format_pyi_deprecated_decorator(
                cls_py_qual, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
            if cls_deprecated
            else None
        ),
    )

    py_lines: list[str] = []
    pyi_lines: list[str] = []
    deferred_py_classes: list[ClassInfo] = []
    cls_members = list(members_by_owner.get(cls.name, []))
    cls_constants = constants_by_owner.get(cls.name, [])

    raw_nested = children_by_outer.get(cls.name, [])
    nested_internal_names = {c.name for c in raw_nested}
    nested = topological_sort_classes(
        raw_nested,
        lambda c: {b for b in emitted_bases.get(c.name, []) if b in nested_internal_names},
    )
    nested_py_names: set[str] = {_simple_py_name(c.name) for c in nested}

    if ctx.is_rec:
        cls_members.extend(
            _collect_record_inherited_methods(cls, admitted_by_name, members_by_owner)
        )

    active_enclosing = set(enclosing_chain) | {cls.name}
    deferred_nested_set: set[str] = set()
    for child in nested:
        child_bases = emitted_bases.get(child.name, [])
        if any(b in active_enclosing or b in deferred_nested_set for b in child_bases):
            deferred_nested_set.add(child.name)

    class_doc = _format_class_docstring(cls, javadoc_catalog, is_rec=ctx.is_rec)
    class_doc_lines = _format_docstring_lines(class_doc, indent + "    ")

    enum_constants: list[tuple[str, bool, str, bool, str]] = []
    record_field_names: set[str] = set()
    if ctx.is_enum:
        enum_constants = _render_enum_header(
            ctx, class_doc_lines, nested, cls_members, cls_constants, py_lines, pyi_lines
        )
    elif ctx.is_rec:
        record_field_names = _render_record_header(
            ctx, class_doc_lines, nested, cls_constants, members_by_owner, py_lines, pyi_lines
        )
    else:
        _render_object_header(ctx, class_doc_lines, py_lines, pyi_lines)

    _render_class_constants(ctx, cls_constants, py_lines, pyi_lines)

    next_enclosing = [*enclosing_chain, cls.name]
    for child in nested:
        c_py, c_pyi, sub_deferred = render_class_def(
            child,
            indent + "    ",
            current_mod,
            next_enclosing,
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
        if child.name in deferred_nested_set:
            pyi_lines.extend(c_pyi)
            deferred_py_classes.append(child)
        else:
            py_lines.extend(c_py)
            pyi_lines.extend(c_pyi)
            deferred_py_classes.extend(sub_deferred)

    grouped_methods: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in cls_members:
        if ctx.is_enum and m.name in ("values", "valueOf"):
            continue
        if (ctx.is_rec or ctx.is_exc) and m.is_constructor:
            continue
        if (
            ctx.is_rec
            and not m.is_static
            and m.snake_name in record_field_names
            and len(m.params) == 0
        ):
            continue
        grouped_methods[m.snake_name].append(m)

    used_names: set[str] = record_field_names | nested_py_names | set(grouped_methods.keys())
    for snake_name, overloads in sorted(grouped_methods.items()):
        if snake_name == "__init__":
            _render_ctor_group(ctx, overloads, py_lines, pyi_lines)
            continue

        all_static = all(m.is_static for m in overloads)
        emitted_name = snake_name
        if ctx.is_rec and snake_name in record_field_names:
            suffix = "_factory" if all_static else "_method"
            candidate = f"{snake_name}{suffix}"
            counter = 2
            while candidate in used_names:
                candidate = f"{snake_name}{suffix}_{counter}"
                counter += 1
            emitted_name = candidate
            used_names.add(emitted_name)

        legacy_pyi_overloads = LEGACY_PYTHON_COMPAT_PYI_OVERLOADS.get((cls.name, emitted_name), ())
        method_tvar_spec = _PYI_GENERIC_METHOD_TYPE_VARS.get((cls.name, emitted_name))
        preserved_type_vars: dict[str, str] | None = None
        if method_tvar_spec is not None:
            preserved_type_vars = {}
            for java_tv, (py_tv, bound_expr) in method_tvar_spec.items():
                preserved_type_vars[java_tv] = py_tv
                if pyi_type_vars is not None:
                    pyi_type_vars[py_tv] = bound_expr

        if len(overloads) == 1:
            _render_single_method(
                ctx,
                overloads[0],
                emitted_name,
                all_static,
                legacy_pyi_overloads,
                preserved_type_vars,
                py_lines,
                pyi_lines,
            )
        else:
            _render_overloaded_method(
                ctx,
                overloads,
                emitted_name,
                all_static,
                legacy_pyi_overloads,
                preserved_type_vars,
                py_lines,
                pyi_lines,
            )

    if ctx.is_enum:
        _render_enum_assignments(ctx, enum_constants, py_lines)

    return py_lines, pyi_lines, deferred_py_classes
