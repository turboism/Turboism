"""Python SDK method, constructor, and overload rendering helpers."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from python_sdk_gen.javadoc import (
    _format_docstring_lines,
    _format_method_docstring,
    _format_overloaded_method_docstring,
    _lookup_method_doc,
)
from python_sdk_gen.jvm_types import AdmittedMember
from python_sdk_gen.model import (
    _clean_deprecation_note,
    _format_pyi_deprecated_decorator,
    _format_warn_deprecated_call,
    _jvm_type_to_overload_spec,
    _return_type_binary,
)
from python_sdk_gen.python_types import (
    _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS,
    _build_overload_bind_metadata,
    deduplicate_overloads,
    python_type_hint,
)
from sdk_api_baseline_model import ClassInfo


@dataclass(frozen=True)
class _ClassRenderContext:
    """Immutable per-class rendering context shared across class-body helper renderers."""

    cls: ClassInfo
    indent: str
    current_mod: str
    enclosing_chain: list[str]
    admitted_by_name: dict[str, ClassInfo]
    kinds: dict[str, str]
    emitted_bases: dict[str, list[str]]
    cross_mod_aliases: dict[str, str]
    sdk_type_index: dict[str, tuple[str, str]]
    pyi_imports: dict[str, str] | None
    pyi_type_vars: dict[str, str] | None
    deferred_to_module_scope: bool
    javadoc_catalog: dict[str, Any] | None
    promoted_properties: dict[str, set[str]] | None
    closable_names: set[str]
    bname: str
    simple_name: str
    py_class_name: str
    is_enum: bool
    is_rec: bool
    is_exc: bool
    cls_deprecated: bool
    cls_dep_since: str
    cls_dep_note: str
    cls_dep_for_removal: bool
    cls_py_qual: str
    cls_pyi_dep: str | None


def _append_pyi_def(
    pyi_lines: list[str], indent: str, signature: str, doc_text: str | None
) -> None:
    doc_lines = _format_docstring_lines(doc_text, indent + "        ")
    if doc_lines:
        pyi_lines.append(signature)
        pyi_lines.extend(doc_lines)
        pyi_lines.append(f"{indent}        ...")
    else:
        pyi_lines.append(f"{signature} ...")


def _overload_doc_for_stub(
    ctx: _ClassRenderContext,
    source_members: list[AdmittedMember],
) -> str | None:
    if not ctx.javadoc_catalog or not source_members:
        return None
    if len(source_members) == 1:
        m = source_members[0]
        return _format_method_docstring(
            m, _lookup_method_doc(m, ctx.admitted_by_name, ctx.javadoc_catalog)
        )
    return _format_overloaded_method_docstring(
        source_members, ctx.admitted_by_name, ctx.javadoc_catalog
    )


def _member_deprecation_call(
    ctx: _ClassRenderContext,
    member: AdmittedMember,
    emitted_symbol: str,
    doc: dict[str, Any] | None,
) -> str | None:
    if member.deprecated:
        note = _clean_deprecation_note(doc.get("deprecated") if isinstance(doc, dict) else "")
        return _format_warn_deprecated_call(
            emitted_symbol,
            member.deprecated_since,
            note,
            member.deprecated_for_removal,
        )
    if ctx.cls_deprecated:
        return _format_warn_deprecated_call(
            emitted_symbol, ctx.cls_dep_since, ctx.cls_dep_note, ctx.cls_dep_for_removal
        )
    return None


def _member_pyi_deprecated(
    ctx: _ClassRenderContext,
    member: AdmittedMember,
    emitted_symbol: str,
    doc: dict[str, Any] | None,
) -> str | None:
    if member.deprecated:
        note = _clean_deprecation_note(doc.get("deprecated") if isinstance(doc, dict) else "")
        return _format_pyi_deprecated_decorator(
            emitted_symbol, member.deprecated_since, note, member.deprecated_for_removal
        )
    if ctx.cls_deprecated:
        return _format_pyi_deprecated_decorator(
            emitted_symbol, ctx.cls_dep_since, ctx.cls_dep_note, ctx.cls_dep_for_removal
        )
    return None


def _overload_pyi_deprecated(
    ctx: _ClassRenderContext,
    source_members: list[AdmittedMember],
    emitted_symbol: str,
) -> str | None:
    if source_members and all(m.deprecated for m in source_members):
        first = source_members[0]
        first_doc = _lookup_method_doc(first, ctx.admitted_by_name, ctx.javadoc_catalog)
        note = _clean_deprecation_note(
            first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
        )
        return _format_pyi_deprecated_decorator(
            emitted_symbol,
            first.deprecated_since,
            note,
            all(m.deprecated_for_removal for m in source_members),
        )
    if ctx.cls_deprecated:
        return _format_pyi_deprecated_decorator(
            emitted_symbol, ctx.cls_dep_since, ctx.cls_dep_note, ctx.cls_dep_for_removal
        )
    return None


def _overloaded_deprecation_call(
    ctx: _ClassRenderContext,
    members_group: list[AdmittedMember],
    emitted_symbol: str,
) -> str | None:
    if members_group and all(m.deprecated for m in members_group):
        first = members_group[0]
        first_doc = _lookup_method_doc(first, ctx.admitted_by_name, ctx.javadoc_catalog)
        note = _clean_deprecation_note(
            first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
        )
        return _format_warn_deprecated_call(
            emitted_symbol,
            first.deprecated_since,
            note,
            all(m.deprecated_for_removal for m in members_group),
        )
    if ctx.cls_deprecated:
        return _format_warn_deprecated_call(
            emitted_symbol, ctx.cls_dep_since, ctx.cls_dep_note, ctx.cls_dep_for_removal
        )
    dep_members = [m for m in members_group if m.deprecated]
    if dep_members:
        rules: list[tuple[tuple[str | None, ...], str, str, str, bool]] = []
        for m in dep_members:
            mdoc = _lookup_method_doc(m, ctx.admitted_by_name, ctx.javadoc_catalog)
            note = _clean_deprecation_note(mdoc.get("deprecated") if isinstance(mdoc, dict) else "")
            specs = tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
            rules.append(
                (specs, emitted_symbol, m.deprecated_since, note, m.deprecated_for_removal)
            )
        active_specs = tuple(
            tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
            for m in members_group
            if not m.deprecated
        )
        return f"_warn_deprecated_overload(args, {tuple(rules)!r}, {active_specs!r}, stacklevel=3)"
    return None


def _render_ctor_group(
    ctx: _ClassRenderContext,
    overloads: list[AdmittedMember],
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Emit single or overloaded ``__init__`` definitions and ``.pyi`` stubs."""
    indent = ctx.indent
    if len(overloads) == 1:
        m = overloads[0]
        sig_params = ", ".join(["self", *m.param_names])
        arg_tuple = ", ".join(m.param_names)
        if len(m.param_names) == 1:
            arg_tuple += ","
        raw_mdoc = _lookup_method_doc(m, ctx.admitted_by_name, ctx.javadoc_catalog)
        mdoc = _format_method_docstring(m, raw_mdoc)
        warn_call = _member_deprecation_call(ctx, m, ctx.cls_py_qual, raw_mdoc)
        py_lines.append(f"{indent}    def __init__({sig_params}) -> None:")
        py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
        if warn_call:
            py_lines.append(f"{indent}        {warn_call}")
        py_lines.append(
            f"{indent}        _h = _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r})"
        )
        py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
        typed_params = ", ".join(
            [
                "self",
                *[
                    f"{pn}: {python_type_hint(pt, ctx.sdk_type_index, ctx.current_mod, ctx.pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds)}"
                    for idx, (pn, pt) in enumerate(zip(m.param_names, m.params, strict=False))
                ],
            ]
        )
        pyi_dep = _member_pyi_deprecated(ctx, m, ctx.cls_py_qual, raw_mdoc)
        if pyi_dep:
            pyi_lines.append(f"{indent}    {pyi_dep}")
        _append_pyi_def(
            pyi_lines, indent, f"{indent}    def __init__({typed_params}) -> None:", mdoc
        )
        return

    ctor_read_only = all(m.is_read_only for m in overloads)
    ov_doc = _format_overloaded_method_docstring(
        overloads, ctx.admitted_by_name, ctx.javadoc_catalog
    )
    warn_call = _overloaded_deprecation_call(ctx, overloads, ctx.cls_py_qual)
    deduped = deduplicate_overloads(overloads, ctx.sdk_type_index, ctx.current_mod, ctx.pyi_imports)
    ov_meta = _build_overload_bind_metadata(deduped)
    py_lines.append(f"{indent}    def __init__(self, *args: Any, **kwargs: Any) -> None:")
    py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
    py_lines.append(f"{indent}        if kwargs:")
    py_lines.append(
        f'{indent}            args = _bind_overload_args("{ctx.cls_py_qual}.__init__", {ov_meta!r}, args, kwargs)'
    )
    if warn_call:
        py_lines.append(f"{indent}        {warn_call}")
    py_lines.append(
        f'{indent}        _h = _invoke_overload("{ctx.bname}", "<init>", None, args, read_only={ctor_read_only!r})'
    )
    py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
    for typed_param_list, _ret, source_members in deduped:
        typed_params = ", ".join(["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]])
        if len(deduped) > 1:
            pyi_lines.append(f"{indent}    @overload")
        pyi_dep = _overload_pyi_deprecated(ctx, source_members, ctx.cls_py_qual)
        if pyi_dep:
            pyi_lines.append(f"{indent}    {pyi_dep}")
        stub_doc = _overload_doc_for_stub(ctx, source_members)
        _append_pyi_def(
            pyi_lines, indent, f"{indent}    def __init__({typed_params}) -> None:", stub_doc
        )


def _render_single_method(
    ctx: _ClassRenderContext,
    m: AdmittedMember,
    emitted_name: str,
    all_static: bool,
    legacy_pyi_overloads: tuple[str, ...],
    preserved_type_vars: dict[str, str] | None,
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Emit a single-overload static or instance method and its ``.pyi`` stub."""
    cls = ctx.cls
    indent = ctx.indent
    ret_hint = python_type_hint(
        m.return_type,
        ctx.sdk_type_index,
        ctx.current_mod,
        ctx.pyi_imports,
        generic_type=m.generic_return_type,
        type_var_bounds=m.type_var_bounds,
        preserved_type_vars=preserved_type_vars,
        is_return=True,
    )
    ret_bin = _return_type_binary(m.return_type)
    ret_kw = f', return_type="{ret_bin}"' if (not m.is_read_only and ret_bin) else ""
    raw_mdoc = _lookup_method_doc(m, ctx.admitted_by_name, ctx.javadoc_catalog)
    mdoc = _format_method_docstring(m, raw_mdoc)
    warn_call = _member_deprecation_call(ctx, m, f"{ctx.cls_py_qual}.{emitted_name}", raw_mdoc)
    custom_payload_param = _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS.get((cls.name, emitted_name))
    encoded_args = [
        f"_wrap_custom_event_payload({pn})" if pn == custom_payload_param else pn
        for pn in m.param_names
    ]
    arg_tuple = ", ".join(encoded_args) + ("," if len(encoded_args) == 1 else "")

    if all_static:
        py_lines.append(f"{indent}    @staticmethod")
        sig_params = ", ".join(
            f"{pn}: dict[str, Any] | None = None" if pn == custom_payload_param else pn
            for pn in m.param_names
        )
        py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
        py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
        if warn_call:
            py_lines.append(f"{indent}        {warn_call}")
        py_lines.append(
            f"{indent}        return _invoke_static({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})"
        )
        typed_params = ", ".join(
            f"{pn}: dict[str, Any] | None = None"
            if pn == custom_payload_param
            else f"{pn}: {python_type_hint(pt, ctx.sdk_type_index, ctx.current_mod, ctx.pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
            for idx, (pn, pt) in enumerate(zip(m.param_names, m.params, strict=False))
        )
        if legacy_pyi_overloads:
            pyi_lines.append(f"{indent}    @overload")
        pyi_dep = _member_pyi_deprecated(ctx, m, f"{ctx.cls_py_qual}.{emitted_name}", raw_mdoc)
        if pyi_dep:
            pyi_lines.append(f"{indent}    {pyi_dep}")
        pyi_lines.append(f"{indent}    @staticmethod")
        _append_pyi_def(
            pyi_lines,
            indent,
            f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
            mdoc,
        )
        for legacy_sig in legacy_pyi_overloads:
            pyi_lines.append(f"{indent}    @overload")
            if pyi_dep:
                pyi_lines.append(f"{indent}    {pyi_dep}")
            pyi_lines.append(f"{indent}    @staticmethod")
            pyi_lines.append(f"{indent}    {legacy_sig}")
        return

    is_promoted_property = (
        ctx.promoted_properties is not None
        and emitted_name in ctx.promoted_properties.get(cls.name, ())
        and len(m.params) == 0
        and not legacy_pyi_overloads
    )
    sig_params = ", ".join(
        [
            "self",
            *[
                f"{pn}: dict[str, Any] | None = None" if pn == custom_payload_param else pn
                for pn in m.param_names
            ],
        ]
    )
    if is_promoted_property:
        py_lines.append(f"{indent}    @property")
    py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
    py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
    if warn_call:
        py_lines.append(f"{indent}        {warn_call}")
    if ctx.is_exc and len(m.params) == 0:
        if emitted_name == "message":
            py_lines.append(f'{indent}        return self._sdk_fields.get("message", str(self))')
        else:
            py_lines.append(f'{indent}        return self._sdk_fields.get("{emitted_name}")')
    else:
        py_lines.append(
            f"{indent}        return self._invoke({m.method_id}, ({arg_tuple}), read_only={m.is_read_only!r}{ret_kw})"
        )
    typed_params = ", ".join(
        [
            "self",
            *[
                f"{pn}: dict[str, Any] | None = None"
                if pn == custom_payload_param
                else f"{pn}: {python_type_hint(pt, ctx.sdk_type_index, ctx.current_mod, ctx.pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
                for idx, (pn, pt) in enumerate(zip(m.param_names, m.params, strict=False))
            ],
        ]
    )
    if legacy_pyi_overloads:
        pyi_lines.append(f"{indent}    @overload")
    pyi_dep = _member_pyi_deprecated(ctx, m, f"{ctx.cls_py_qual}.{emitted_name}", raw_mdoc)
    if is_promoted_property:
        pyi_lines.append(f"{indent}    @property")
    if pyi_dep:
        pyi_lines.append(f"{indent}    {pyi_dep}")
    _append_pyi_def(
        pyi_lines, indent, f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:", mdoc
    )
    for legacy_sig in legacy_pyi_overloads:
        pyi_lines.append(f"{indent}    @overload")
        if pyi_dep:
            pyi_lines.append(f"{indent}    {pyi_dep}")
        pyi_lines.append(f"{indent}    {legacy_sig}")


def _render_overloaded_method(
    ctx: _ClassRenderContext,
    overloads: list[AdmittedMember],
    emitted_name: str,
    all_static: bool,
    legacy_pyi_overloads: tuple[str, ...],
    preserved_type_vars: dict[str, str] | None,
    py_lines: list[str],
    pyi_lines: list[str],
) -> None:
    """Emit a multi-overload static or instance method and its ``@overload`` ``.pyi`` stubs."""
    indent = ctx.indent
    java_name = overloads[0].name
    owner_bname = overloads[0].owner_binary
    ov_read_only = all(m.is_read_only for m in overloads)
    ret_bins = {_return_type_binary(m.return_type) for m in overloads}
    common_ret = next(iter(ret_bins)) if len(ret_bins) == 1 else ""
    ret_kw = f', return_type="{common_ret}"' if (not ov_read_only and common_ret) else ""
    deduped = deduplicate_overloads(
        overloads,
        ctx.sdk_type_index,
        ctx.current_mod,
        ctx.pyi_imports,
        preserved_type_vars=preserved_type_vars,
    )
    has_multi_pyi = len(deduped) + len(legacy_pyi_overloads) > 1
    ov_doc = _format_overloaded_method_docstring(
        overloads, ctx.admitted_by_name, ctx.javadoc_catalog
    )
    warn_call = _overloaded_deprecation_call(ctx, overloads, f"{ctx.cls_py_qual}.{emitted_name}")
    ov_meta = _build_overload_bind_metadata(deduped)

    if all_static:
        py_lines.append(f"{indent}    @staticmethod")
        py_lines.append(f"{indent}    def {emitted_name}(*args: Any, **kwargs: Any) -> Any:")
        py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
        py_lines.append(f"{indent}        if kwargs:")
        py_lines.append(
            f'{indent}            args = _bind_overload_args("{ctx.cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
        )
        if warn_call:
            py_lines.append(f"{indent}        {warn_call}")
        py_lines.append(
            f'{indent}        return _invoke_overload("{owner_bname}", "{java_name}", None, args, read_only={ov_read_only!r}{ret_kw})'
        )
        for typed_param_list, ret_hint, source_members in deduped:
            typed_params = ", ".join(f"{pn}: {ph}" for pn, ph in typed_param_list)
            if has_multi_pyi:
                pyi_lines.append(f"{indent}    @overload")
            pyi_dep = _overload_pyi_deprecated(
                ctx, source_members, f"{ctx.cls_py_qual}.{emitted_name}"
            )
            if pyi_dep:
                pyi_lines.append(f"{indent}    {pyi_dep}")
            pyi_lines.append(f"{indent}    @staticmethod")
            stub_doc = _overload_doc_for_stub(ctx, source_members)
            _append_pyi_def(
                pyi_lines,
                indent,
                f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                stub_doc,
            )
        for legacy_sig in legacy_pyi_overloads:
            pyi_lines.append(f"{indent}    @overload")
            if ctx.cls_pyi_dep:
                pyi_lines.append(f"{indent}    {ctx.cls_pyi_dep}")
            pyi_lines.append(f"{indent}    @staticmethod")
            pyi_lines.append(f"{indent}    {legacy_sig}")
        return

    py_lines.append(f"{indent}    def {emitted_name}(self, *args: Any, **kwargs: Any) -> Any:")
    py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
    py_lines.append(f"{indent}        if kwargs:")
    py_lines.append(
        f'{indent}            args = _bind_overload_args("{ctx.cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
    )
    if warn_call:
        py_lines.append(f"{indent}        {warn_call}")
    py_lines.append(
        f'{indent}        return self._invoke_overload("{owner_bname}", "{java_name}", args, read_only={ov_read_only!r}{ret_kw})'
    )
    for typed_param_list, ret_hint, source_members in deduped:
        typed_params = ", ".join(["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]])
        if has_multi_pyi:
            pyi_lines.append(f"{indent}    @overload")
        pyi_dep = _overload_pyi_deprecated(ctx, source_members, f"{ctx.cls_py_qual}.{emitted_name}")
        if pyi_dep:
            pyi_lines.append(f"{indent}    {pyi_dep}")
        stub_doc = _overload_doc_for_stub(ctx, source_members)
        _append_pyi_def(
            pyi_lines,
            indent,
            f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
            stub_doc,
        )
    for legacy_sig in legacy_pyi_overloads:
        pyi_lines.append(f"{indent}    @overload")
        if ctx.cls_pyi_dep:
            pyi_lines.append(f"{indent}    {ctx.cls_pyi_dep}")
        pyi_lines.append(f"{indent}    {legacy_sig}")
