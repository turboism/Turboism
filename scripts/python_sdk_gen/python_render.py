"""Python SDK module, class, and .pyi stub rendering."""

from __future__ import annotations

import heapq
from collections import defaultdict
from collections.abc import Callable
from pathlib import Path
from typing import Any

from python_sdk_gen.constants import (
    LEGACY_PYTHON_COMPAT_PYI_OVERLOADS,
    LEGACY_PYTHON_COMPAT_RECORD_OBJECT_METHODS,
    LEGACY_PYTHON_COMPAT_RECORDS,
    PYTHON_RESERVED,
    ROOT,
    SDK_PREFIX,
    to_snake_case,
)
from python_sdk_gen.javadoc import (
    _ROOT_PUBLIC_BASE_EXPORTS,
    _ROOT_PUBLIC_RUNTIME_EXPORTS,
    _format_class_docstring,
    _format_docstring_lines,
    _format_field_docstring,
    _format_method_docstring,
    _format_module_docstring,
    _format_overloaded_method_docstring,
    _lookup_method_doc,
)
from python_sdk_gen.jvm_types import (
    AdmittedConstant,
    AdmittedMember,
    JvmArraySig,
    JvmClassSig,
    JvmPrimitiveSig,
    JvmType,
    JvmTypeSig,
    JvmTypeVarSig,
    JvmWildcardSig,
    parse_class_type_params,
    parse_field_signature,
    parse_type,
)
from python_sdk_gen.manifests import _LEGACY_NESTED_ALIAS_PINS, _is_closable_class
from python_sdk_gen.model import (
    _clean_deprecation_note,
    _extract_deprecation,
    _extract_event_delivery_mode,
    _format_deprecation_message,
    _format_pyi_deprecated_decorator,
    _format_warn_deprecated_call,
    _jvm_type_to_overload_spec,
    _return_type_binary,
    canonical_member_key,
    compute_dispatch_table_hash,
    descriptor_allowed_for_record,
)
from sdk_api_baseline_common import (
    ACC_ABSTRACT,
    ACC_ENUM,
    ACC_INTERFACE,
    ACC_PUBLIC,
)
from sdk_api_baseline_model import ClassInfo
from sdk_api_compat_bridge import resolve_python_runtime_files


def _escape_python_ident(name: str) -> str:
    return name + "_" if name in PYTHON_RESERVED else name


def sdk_module_alias(mod_key: str) -> str:
    """Convert a relative SDK module key into its import alias identifier."""
    if not mod_key:
        return "_sdk_root"
    return "_sdk_" + mod_key.replace("_", "__").replace(".", "_")


def build_sdk_type_index(
    admitted_classes: list[ClassInfo],
) -> dict[str, tuple[str, str]]:
    """Map admitted JVM internal names to ``(mod_key, python_qual_name)``."""
    admitted_by_name = {c.name: c for c in admitted_classes}
    index: dict[str, tuple[str, str]] = {}
    for cls in admitted_classes:
        chain: list[str] = []
        cur = cls.name
        while "$" in cur:
            outer, inner = cur.rsplit("$", 1)
            chain.append(_escape_python_ident(inner))
            if outer in admitted_by_name:
                cur = outer
            else:
                break
        else:
            chain.append(_escape_python_ident(cur.rsplit("/", 1)[-1]))
        rel = cur[len(SDK_PREFIX) :]
        mod_parts = rel.split("/")[:-1]
        mod_key = ".".join(mod_parts)
        qual_name = ".".join(reversed(chain))
        index[cls.name] = (mod_key, qual_name)
    return index


def _split_top_level_union(type_expr: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    start = 0
    for idx, ch in enumerate(type_expr):
        if ch in "([":
            depth += 1
        elif ch in ")]":
            depth = max(0, depth - 1)
        elif ch == "|" and depth == 0:
            part = type_expr[start:idx].strip()
            if part:
                parts.append(part)
            start = idx + 1
    tail = type_expr[start:].strip()
    if tail:
        parts.append(tail)
    return parts


def _merge_return_hints(existing: str, incoming: str) -> str:
    if existing == incoming:
        return existing
    merged: list[str] = []
    for expr in (existing, incoming):
        for part in _split_top_level_union(expr):
            if part not in merged:
                merged.append(part)
    return " | ".join(merged)


def deduplicate_overloads(
    overloads: list[AdmittedMember],
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    *,
    preserved_type_vars: dict[str, str] | None = None,
) -> list[tuple[list[tuple[str, str]], str, list[AdmittedMember]]]:
    """Collapse Java overloads that erase to identical Python parameter type tuples.

    Returns ``[(typed_params, return_hint, source_members), ...]`` where ``typed_params``
    is a list of ``(param_name, type_hint)`` pairs and ``source_members`` preserves the
    contributing ``AdmittedMember`` list for docstring provenance. When two Java overloads
    have identical erased Python parameter types, their return hints are unioned.
    """
    seen_order: list[tuple[str, ...]] = []
    by_param_types: dict[
        tuple[str, ...], tuple[list[tuple[str, str]], str, list[AdmittedMember]]
    ] = {}
    for m in overloads:
        param_hints = [
            python_type_hint(
                pt,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=m.generic_params[idx] if m.generic_params is not None else None,
                type_var_bounds=m.type_var_bounds,
                preserved_type_vars=preserved_type_vars,
            )
            for idx, pt in enumerate(m.params)
        ]
        key = tuple(param_hints)
        ret_hint = python_type_hint(
            m.return_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            generic_type=m.generic_return_type,
            type_var_bounds=m.type_var_bounds,
            preserved_type_vars=preserved_type_vars,
            is_return=True,
        )
        if key not in by_param_types:
            seen_order.append(key)
            by_param_types[key] = (
                list(zip(m.param_names, param_hints, strict=False)),
                ret_hint,
                [m],
            )
        else:
            existing_params, existing_ret, existing_sources = by_param_types[key]
            existing_sources.append(m)
            by_param_types[key] = (
                existing_params,
                _merge_return_hints(existing_ret, ret_hint),
                existing_sources,
            )
    return [by_param_types[k] for k in seen_order]


def _build_overload_bind_metadata(
    deduped: list[tuple[list[tuple[str, str]], str, list[AdmittedMember]]],
) -> tuple[tuple[tuple[str, ...], int], ...]:
    """Build deterministic deduplicated ``(param_names, required_count)`` metadata for runtime kwargs binding."""
    seen: set[tuple[tuple[str, ...], int]] = set()
    entries: list[tuple[tuple[str, ...], int]] = []
    for typed_param_list, _ret, _sources in deduped:
        pnames = tuple(pn for pn, _ in typed_param_list)
        entry = (pnames, len(pnames))
        if entry not in seen:
            seen.add(entry)
            entries.append(entry)
    return tuple(entries)


_PRIMITIVE_TYPE_HINTS: dict[str, str] = {
    "V": "None",
    "Z": "bool",
    "B": "int",
    "S": "int",
    "C": "str",
    "I": "int",
    "J": "int",
    "F": "float",
    "D": "float",
}

_NON_GENERIC_CLASS_HINTS: dict[str, str] = {
    "java/lang/Void": "None",
    "java/lang/String": "str",
    "java/lang/Boolean": "bool",
    "java/lang/Byte": "int",
    "java/lang/Short": "int",
    "java/lang/Character": "str",
    "java/lang/Integer": "int",
    "java/lang/Long": "int",
    "java/lang/Float": "float",
    "java/lang/Double": "float",
    "java/lang/Object": "Any",
    "java/lang/Enum": "SdkEnum",
    "java/util/OptionalInt": "int | None",
    "java/util/OptionalLong": "int | None",
    "java/util/OptionalDouble": "float | None",
    "java/nio/file/Path": "str",
    "java/net/URI": "str",
    "java/time/Duration": "float",
    "java/time/Instant": "float",
    "java/util/Locale": "str",
    "java/nio/charset/Charset": "str",
    "java/lang/Runnable": "Callable[[], None]",
    "java/lang/AutoCloseable": "Callable[[], None]",
    "java/util/function/BooleanSupplier": "Callable[[], bool]",
    "java/lang/Throwable": "BaseException",
    "java/lang/Exception": "BaseException",
    "java/io/InputStream": "bytes | bytearray | memoryview",
    "java/io/OutputStream": "SdkWritableStream",
    "java/io/Reader": "str | bytes",
}


# SDK classes emitted as Generic[_T] in .pyi stubs: internal_name -> (java_tv, py_tv, bound_expr).
_PYI_GENERIC_SDK_CLASSES: dict[str, tuple[str, str, str]] = {
    "dev/turboism/sdk/event/EventSubscriberHandler": (
        "T",
        "_E",
        "EventBus.TurboismEvent",
    ),
}

# Methods that preserve PEP 484 TypeVar bindings in .pyi stubs:
# (owner_internal_name, python_method_name) -> {java_tv_name: (py_tv_name, bound_expr)}.
_PYI_GENERIC_METHOD_TYPE_VARS: dict[tuple[str, str], dict[str, tuple[str, str]]] = {
    ("dev/turboism/sdk/event/EventBus", "subscribe"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
    ("dev/turboism/sdk/event/EventSubscriberRegistrar", "register"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
    ("dev/turboism/sdk/event/EventSubscriberHandler", "handle"): {
        "T": ("_E", "EventBus.TurboismEvent"),
    },
}

# Single-overload methods whose ``payload`` parameter accepts ``dict[str, Any] | None = None``
# and must be validated/encoded with ``_wrap_custom_event_payload`` before bridge invocation.
_CUSTOM_EVENT_PAYLOAD_PARAM_METHODS: dict[tuple[str, str], str] = {
    ("dev/turboism/sdk/event/EventBus", "publish_custom"): "payload",
    ("dev/turboism/sdk/event/PluginCustomEvent", "sanitize_payload"): "payload",
}


def _render_class_hint(
    internal: str,
    type_args: tuple[JvmTypeSig, ...],
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None,
    resolving: frozenset[str],
    *,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    def _arg(idx: int, *, arg_is_return: bool = False) -> str:
        if idx < len(type_args):
            return _render_generic_type_hint(
                type_args[idx],
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                type_var_bounds,
                resolving,
                preserved_type_vars=preserved_type_vars,
                is_return=arg_is_return,
            )
        return "Any"

    if internal == "java/util/Optional":
        inner = _arg(0, arg_is_return=is_return)
        if inner == "None":
            return "None"
        if "None" in _split_top_level_union(inner):
            return inner
        return f"{inner} | None"
    if internal == "java/util/List":
        return f"list[{_arg(0, arg_is_return=is_return)}]"
    if internal == "java/util/Set":
        elem = _arg(0, arg_is_return=is_return)
        return f"set[{elem}] | list[{elem}]"
    if internal == "java/util/Map":
        return f"dict[{_arg(0)}, {_arg(1, arg_is_return=is_return)}]"
    if internal == "java/util/function/Consumer":
        return f"Callable[[{_arg(0)}], None]"
    if internal == "java/util/function/BiConsumer":
        return f"Callable[[{_arg(0)}, {_arg(1)}], None]"
    if internal == "java/util/function/Function":
        return f"Callable[[{_arg(0)}], {_arg(1)}]"
    if internal == "java/util/function/Predicate":
        return f"Callable[[{_arg(0)}], bool]"
    if internal == "java/util/function/Supplier":
        return f"Callable[[], {_arg(0)}]"
    if internal == "java/lang/Class":
        return f"type[{_arg(0)}] | str"
    if internal in (
        "java/util/concurrent/CompletionStage",
        "java/util/concurrent/CompletableFuture",
    ):
        return f"SdkFuture[{_arg(0, arg_is_return=is_return)}]"
    if internal == "java/io/InputStream":
        return "SdkInputStream" if is_return else "bytes | bytearray | memoryview"
    if internal in _NON_GENERIC_CLASS_HINTS:
        return _NON_GENERIC_CLASS_HINTS[internal]
    if sdk_type_index is not None and internal in sdk_type_index:
        target_mod_key, qual_name = sdk_type_index[internal]
        if target_mod_key == current_mod_key:
            rendered = qual_name
        else:
            alias = sdk_module_alias(target_mod_key)
            if pyi_imports is not None:
                full_mod = f"turboism.{target_mod_key}" if target_mod_key else "turboism"
                pyi_imports[alias] = full_mod
            rendered = f"{alias}.{qual_name}"
        if internal in _PYI_GENERIC_SDK_CLASSES and type_args:
            return f"{rendered}[{_arg(0)}]"
        return rendered
    return "Any"


def _render_generic_type_hint(
    sig: JvmTypeSig,
    sdk_type_index: dict[str, tuple[str, str]] | None,
    current_mod_key: str,
    pyi_imports: dict[str, str] | None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None,
    resolving: frozenset[str] = frozenset(),
    *,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    if isinstance(sig, JvmPrimitiveSig):
        return _PRIMITIVE_TYPE_HINTS.get(sig.base_kind, "Any")
    if isinstance(sig, JvmArraySig):
        if isinstance(sig.element, JvmPrimitiveSig):
            if sig.element.base_kind == "B":
                return "bytes | bytearray | memoryview"
            if sig.element.base_kind in ("F", "D", "I"):
                return "Sequence[float | int] | Any"
        elem_hint = _render_generic_type_hint(
            sig.element,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
        return f"list[{elem_hint}]"
    if isinstance(sig, JvmWildcardSig):
        if sig.variance == "*" or sig.bound is None:
            return "Any"
        return _render_generic_type_hint(
            sig.bound,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    if isinstance(sig, JvmTypeVarSig):
        if preserved_type_vars and sig.name in preserved_type_vars:
            return preserved_type_vars[sig.name]
        if sig.name in resolving or not type_var_bounds:
            return "Any"
        bounds = type_var_bounds.get(sig.name)
        if not bounds:
            return "Any"
        chosen: JvmTypeSig | None = None
        for b in bounds:
            if isinstance(b, JvmClassSig) and b.internal_name == "java/lang/Object":
                continue
            chosen = b
            break
        if chosen is None:
            return "Any"
        return _render_generic_type_hint(
            chosen,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            resolving | {sig.name},
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    return _render_class_hint(
        sig.internal_name,
        sig.type_args,
        sdk_type_index,
        current_mod_key,
        pyi_imports,
        type_var_bounds,
        resolving,
        preserved_type_vars=preserved_type_vars,
        is_return=is_return,
    )


def python_type_hint(
    t: JvmType,
    sdk_type_index: dict[str, tuple[str, str]] | None = None,
    current_mod_key: str = "",
    pyi_imports: dict[str, str] | None = None,
    *,
    generic_type: JvmTypeSig | None = None,
    type_var_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None,
    preserved_type_vars: dict[str, str] | None = None,
    is_return: bool = False,
) -> str:
    """Render a Python type annotation string for a JVM type and optional generic signature."""
    if generic_type is not None:
        return _render_generic_type_hint(
            generic_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            type_var_bounds,
            preserved_type_vars=preserved_type_vars,
            is_return=is_return,
        )
    if t.array_dims > 0:
        if t.array_dims == 1 and t.base_kind == "B":
            return "bytes | bytearray | memoryview"
        if t.array_dims == 1 and t.base_kind in ("F", "D", "I"):
            return "Sequence[float | int] | Any"
        elem = JvmType(t.descriptor[1:], t.array_dims - 1, t.base_kind, t.internal_name)
        return f"list[{python_type_hint(elem, sdk_type_index, current_mod_key, pyi_imports, is_return=is_return)}]"
    if t.base_kind in _PRIMITIVE_TYPE_HINTS:
        return _PRIMITIVE_TYPE_HINTS[t.base_kind]
    internal = t.internal_name or "java/lang/Object"
    return _render_class_hint(
        internal,
        (),
        sdk_type_index,
        current_mod_key,
        pyi_imports,
        type_var_bounds,
        frozenset(),
        is_return=is_return,
    )


def _safe_ident(name: str) -> str:
    return name + "_" if name in PYTHON_RESERVED else name


def _simple_py_name(internal_name: str) -> str:
    return _safe_ident(internal_name.rsplit("/", 1)[-1].rsplit("$", 1)[-1])


def _top_level_internal(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    cur = internal_name
    while "$" in cur:
        outer = cur.rsplit("$", 1)[0]
        if outer not in admitted_by_name:
            break
        cur = outer
    return cur


def _module_key_for_class(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    top = _top_level_internal(internal_name, admitted_by_name)
    rel = top[len(SDK_PREFIX) :]
    return ".".join(rel.split("/")[:-1])


def _qual_name_in_module(internal_name: str, admitted_by_name: dict[str, ClassInfo]) -> str:
    parts: list[str] = []
    cur = internal_name
    while True:
        parts.append(_simple_py_name(cur))
        if "$" not in cur:
            break
        outer = cur.rsplit("$", 1)[0]
        if outer not in admitted_by_name:
            break
        cur = outer
    parts.reverse()
    return ".".join(parts)


def _classify_admitted_classes(
    admitted_classes: list[ClassInfo],
) -> dict[str, str]:
    kinds: dict[str, str] = {}
    for cls in admitted_classes:
        if cls.access & ACC_ENUM:
            kinds[cls.name] = "enum"
        elif cls.is_record and (
            descriptor_allowed_for_record(cls, admitted_classes)
            or cls.name in LEGACY_PYTHON_COMPAT_RECORDS
        ):
            kinds[cls.name] = "rec"
        elif (cls.super_name or "").endswith("Exception") or cls.name.endswith("Exception"):
            kinds[cls.name] = "exc"
        else:
            kinds[cls.name] = "obj"
    return kinds


def compute_emitted_bases(
    admitted_classes: list[ClassInfo],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
) -> dict[str, list[str]]:
    """Compute admitted Python base classes for every admitted SDK type.

    Enums inherit SdkEnum plus their admitted SDK interfaces in declaration order;
    frozen record dataclasses inherit SdkRecord plus their admitted SDK interfaces in
    declaration order; exceptions inherit only from admitted exception superclasses;
    SdkObject types inherit from their admitted Java superclass and superinterfaces
    in declaration order.
    """
    emitted: dict[str, list[str]] = {}
    for cls in admitted_classes:
        kind = kinds[cls.name]
        bases: list[str] = []
        if kind in ("enum", "rec"):
            for iface in cls.interfaces:
                if iface in admitted_by_name and kinds[iface] == "obj" and iface not in bases:
                    bases.append(iface)
        elif kind == "exc":
            if (
                cls.super_name
                and cls.super_name in admitted_by_name
                and kinds[cls.super_name] == "exc"
            ):
                bases.append(cls.super_name)
        else:
            if (
                cls.super_name
                and cls.super_name in admitted_by_name
                and kinds[cls.super_name] == "obj"
            ):
                bases.append(cls.super_name)
            for iface in cls.interfaces:
                if iface in admitted_by_name and kinds[iface] == "obj" and iface not in bases:
                    bases.append(iface)
        emitted[cls.name] = bases
    return emitted


def validate_c3_mro(
    admitted_classes: list[ClassInfo],
    emitted_bases: dict[str, list[str]],
    kinds: dict[str, str],
    closable_names: set[str] | None = None,
) -> dict[str, list[str]]:
    """Validate Python C3 Method Resolution Order at generation time for every admitted class."""
    root_for_kind = {
        "enum": "__SdkEnum__",
        "rec": "__SdkRecord__",
        "exc": "__SdkException__",
        "obj": "__SdkObject__",
    }
    cache: dict[str, list[str]] = {root: [root] for root in root_for_kind.values()}
    cache["__ClosableSdkObject__"] = ["__ClosableSdkObject__", "__SdkObject__"]
    visiting: set[str] = set()
    resolved_closable = closable_names or set()

    def c3_merge(seqs: list[list[str]], target: str) -> list[str]:
        """Merge MRO candidate sequences using Python's C3 linearization algorithm."""
        work = [list(s) for s in seqs if s]
        out: list[str] = []
        while work:
            candidate: str | None = None
            for seq in work:
                head = seq[0]
                if not any(head in other[1:] for other in work):
                    candidate = head
                    break
            if candidate is None:
                raise ValueError(f"Python C3 MRO conflict for {target}: cannot linearize {work}")
            out.append(candidate)
            for seq in work:
                if seq[0] == candidate:
                    seq.pop(0)
            work = [s for s in work if s]
        return out

    def linearize(name: str) -> list[str]:
        """Compute and memoize the C3 MRO linearization for ``cls_name``."""
        if name in cache:
            return cache[name]
        if name in visiting:
            raise ValueError(f"Inheritance cycle detected involving {name}")
        visiting.add(name)
        kind = kinds[name]
        if kind in ("enum", "rec"):
            bases = [root_for_kind[kind], *emitted_bases.get(name, [])]
        elif kind == "obj":
            raw_bases = emitted_bases.get(name, [])
            is_closable = name in resolved_closable
            if raw_bases:
                if is_closable and not any(b in resolved_closable for b in raw_bases):
                    bases = [*raw_bases, "__ClosableSdkObject__"]
                else:
                    bases = list(raw_bases)
            else:
                bases = ["__ClosableSdkObject__"] if is_closable else ["__SdkObject__"]
        else:
            bases = emitted_bases.get(name) or [root_for_kind[kind]]
        seqs = [linearize(b) for b in bases] + [list(bases)]
        mro = [name, *c3_merge(seqs, name)]
        visiting.remove(name)
        cache[name] = mro
        return mro

    for cls in admitted_classes:
        linearize(cls.name)
    return cache


def topological_sort_classes(
    classes: list[ClassInfo],
    deps_fn: Callable[[ClassInfo], set[str]],
) -> list[ClassInfo]:
    """Deterministically topologically sort classes so every dependency precedes its dependents."""
    by_name = {c.name: c for c in classes}
    in_degree: dict[str, int] = {c.name: 0 for c in classes}
    dependents: dict[str, list[str]] = defaultdict(list)

    for c in classes:
        for dep in deps_fn(c):
            if dep in by_name and dep != c.name:
                in_degree[c.name] += 1
                dependents[dep].append(c.name)

    heap = [name for name, deg in in_degree.items() if deg == 0]
    heapq.heapify(heap)
    ordered: list[ClassInfo] = []
    while heap:
        cur = heapq.heappop(heap)
        ordered.append(by_name[cur])
        for nxt in dependents[cur]:
            in_degree[nxt] -= 1
            if in_degree[nxt] == 0:
                heapq.heappush(heap, nxt)

    if len(ordered) != len(classes):
        remaining = sorted(set(by_name) - {c.name for c in ordered})
        raise ValueError(f"Cyclic same-module inheritance among classes: {remaining}")
    return ordered


def _collect_record_inherited_methods(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> list[AdmittedMember]:
    """Collect non-overridden public instance methods inherited by a record from admitted interfaces."""
    direct_sigs = {
        (m.name, m.descriptor)
        for m in members_by_owner.get(cls.name, [])
        if not m.is_static and not m.is_constructor and not m.is_field_getter
    }
    inherited: list[AdmittedMember] = []
    seen_sigs = set(direct_sigs)
    visited_ifaces: set[str] = set()
    queue = [i for i in cls.interfaces if i in admitted_by_name]
    while queue:
        iface_name = queue.pop(0)
        if iface_name in visited_ifaces:
            continue
        visited_ifaces.add(iface_name)
        for m in members_by_owner.get(iface_name, []):
            if m.is_static or m.is_constructor or m.is_field_getter:
                continue
            sig = (m.name, m.descriptor)
            if sig not in seen_sigs:
                seen_sigs.add(sig)
                inherited.append(m)
        iface_cls = admitted_by_name[iface_name]
        for parent_iface in iface_cls.interfaces:
            if parent_iface in admitted_by_name and parent_iface not in visited_ifaces:
                queue.append(parent_iface)
    return inherited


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


def _resolve_base_expr(
    base_internal: str,
    current_mod: str,
    enclosing_chain: list[str],
    deferred_to_module_scope: bool,
    admitted_by_name: dict[str, ClassInfo],
    cross_mod_aliases: dict[str, str],
) -> str:
    base_mod = _module_key_for_class(base_internal, admitted_by_name)
    base_top = _top_level_internal(base_internal, admitted_by_name)
    qual = _qual_name_in_module(base_internal, admitted_by_name)
    if base_mod != current_mod:
        alias = cross_mod_aliases[base_top]
        if "." in qual:
            return alias + "." + qual.split(".", 1)[1]
        return alias
    if not deferred_to_module_scope and enclosing_chain and "$" in base_internal:
        parent = base_internal.rsplit("$", 1)[0]
        if parent == enclosing_chain[-1]:
            return _simple_py_name(base_internal)
    return qual


def _collect_admitted_ancestors(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
) -> set[str]:
    """Collect all admitted direct and transitive ancestor interfaces and superclasses of ``cls``."""
    ancestors: set[str] = set()
    queue: list[str] = [i for i in cls.interfaces if i in admitted_by_name]
    if cls.super_name and cls.super_name in admitted_by_name:
        queue.append(cls.super_name)
    while queue:
        anc_name = queue.pop(0)
        if anc_name in ancestors:
            continue
        ancestors.add(anc_name)
        anc_cls = admitted_by_name[anc_name]
        for parent_iface in anc_cls.interfaces:
            if parent_iface in admitted_by_name and parent_iface not in ancestors:
                queue.append(parent_iface)
        if (
            anc_cls.super_name
            and anc_cls.super_name in admitted_by_name
            and anc_cls.super_name not in ancestors
        ):
            queue.append(anc_cls.super_name)
    return ancestors


def _is_zero_arg_instance_accessor_group(overloads: list[AdmittedMember]) -> bool:
    """Return True if ``overloads`` is a single non-static, zero-arg, non-void instance method."""
    if len(overloads) != 1:
        return False
    m = overloads[0]
    if m.is_static or m.is_constructor or m.is_field_getter:
        return False
    if len(m.params) != 0:
        return False
    return m.return_type.descriptor != "V"


def collect_record_promoted_properties(
    admitted_classes: list[ClassInfo],
    admitted_by_name: dict[str, ClassInfo],
    kinds: dict[str, str],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> dict[str, set[str]]:
    """Collect ``owner_internal -> {snake_name}`` methods to emit as read-only ``@property``.

    Whenever an admitted ``SdkRecord`` declares a record component whose Python ``snake_name``
    matches a zero-arg instance accessor method declared on any direct or transitive admitted
    ancestor interface, that accessor is promoted to a read-only ``@property`` on:
      - the declaring ancestor interface(s),
      - every admitted non-record subtype (e.g. ``BeforeVeto`` proxies, sub-interfaces) declaring
        a matching zero-arg instance accessor, and
      - any admitted record declaring a non-component zero-arg override of that accessor.

    Parameterized methods, static factory methods, void methods, and methods without a colliding
    admitted record component are never promoted.
    """
    grouped_by_owner: dict[str, dict[str, list[AdmittedMember]]] = {}
    for cls in admitted_classes:
        grouped: dict[str, list[AdmittedMember]] = defaultdict(list)
        for m in members_by_owner.get(cls.name, []):
            if m.is_constructor or m.is_field_getter:
                continue
            grouped[m.snake_name].append(m)
        grouped_by_owner[cls.name] = grouped

    ancestors_by_class: dict[str, set[str]] = {
        cls.name: _collect_admitted_ancestors(cls, admitted_by_name) for cls in admitted_classes
    }

    promoted_by_ancestor: dict[str, set[str]] = defaultdict(set)
    for cls in admitted_classes:
        if kinds.get(cls.name) != "rec":
            continue
        rec_fields = {to_snake_case(comp.name) for comp in cls.attributes.record_components}
        if not rec_fields:
            continue
        for anc_name in ancestors_by_class[cls.name]:
            anc_grouped = grouped_by_owner.get(anc_name, {})
            for snake_name in rec_fields:
                ovs = anc_grouped.get(snake_name)
                if ovs and _is_zero_arg_instance_accessor_group(ovs):
                    promoted_by_ancestor[anc_name].add(snake_name)

    if not promoted_by_ancestor:
        return {}

    promoted_by_owner: dict[str, set[str]] = defaultdict(set)
    for cls in admitted_classes:
        candidate_names: set[str] = set(promoted_by_ancestor.get(cls.name, ()))
        for anc_name in ancestors_by_class[cls.name]:
            if anc_name in promoted_by_ancestor:
                candidate_names.update(promoted_by_ancestor[anc_name])
        if not candidate_names:
            continue
        rec_fields = (
            {to_snake_case(comp.name) for comp in cls.attributes.record_components}
            if kinds.get(cls.name) == "rec"
            else set()
        )
        cls_grouped = grouped_by_owner.get(cls.name, {})
        for snake_name in candidate_names:
            if snake_name in rec_fields:
                continue
            ovs = cls_grouped.get(snake_name)
            if ovs and _is_zero_arg_instance_accessor_group(ovs):
                promoted_by_owner[cls.name].add(snake_name)

    return dict(promoted_by_owner)


def _collect_record_inherited_static_method_names(
    cls: ClassInfo,
    admitted_by_name: dict[str, ClassInfo],
    members_by_owner: dict[str, list[AdmittedMember]],
) -> set[str]:
    """Collect Python snake_case names of static factory methods declared on admitted ancestor interfaces."""
    names: set[str] = set()
    for iface_name in _collect_admitted_ancestors(cls, admitted_by_name):
        for m in members_by_owner.get(iface_name, []):
            if m.is_constructor or m.is_field_getter or not m.is_static:
                continue
            names.add(m.snake_name)
    return names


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
    current_mod_key = current_mod
    py_lines: list[str] = []
    pyi_lines: list[str] = []
    deferred_py_classes: list[ClassInfo] = []
    simple_name = _simple_py_name(cls.name)
    py_class_name = deferred_class_name or simple_name
    deferred_to_module_scope = deferred_class_name is not None
    bname = cls.name.replace("/", ".")
    cls_members = list(members_by_owner.get(cls.name, []))
    cls_constants = constants_by_owner.get(cls.name, [])

    # Topologically sort direct nested classes so sibling bases precede sibling subclasses
    raw_nested = children_by_outer.get(cls.name, [])
    nested_internal_names = {c.name for c in raw_nested}
    nested = topological_sort_classes(
        raw_nested,
        lambda c: {b for b in emitted_bases.get(c.name, []) if b in nested_internal_names},
    )
    nested_py_names: set[str] = {_simple_py_name(c.name) for c in nested}

    kind = kinds[cls.name]
    is_enum = kind == "enum"
    is_rec = kind == "rec"
    is_exc = kind == "exc"
    record_field_names: set[str] = set()

    if is_rec:
        cls_members.extend(
            _collect_record_inherited_methods(cls, admitted_by_name, members_by_owner)
        )

    # Determine which nested classes must be deferred in .py because they inherit from an enclosing
    # class (or from another already-deferred sibling).
    active_enclosing = set(enclosing_chain) | {cls.name}
    deferred_nested_set: set[str] = set()
    for child in nested:
        child_bases = emitted_bases.get(child.name, [])
        if any(b in active_enclosing or b in deferred_nested_set for b in child_bases):
            deferred_nested_set.add(child.name)

    enum_constants: list[tuple[str, bool, str, bool, str]] = []
    cls_deprecated, cls_dep_since, cls_dep_for_removal = _extract_deprecation(cls.attributes)
    cls_type_doc = ((javadoc_catalog or {}).get("types") or {}).get(cls.name)
    cls_dep_note = _clean_deprecation_note(
        cls_type_doc.get("deprecated") if isinstance(cls_type_doc, dict) else ""
    )
    cls_py_qual = _qual_name_in_module(cls.name, admitted_by_name)
    class_doc = _format_class_docstring(cls, javadoc_catalog, is_rec=is_rec)
    class_doc_lines = _format_docstring_lines(class_doc, indent + "    ")
    cls_pyi_dep = (
        _format_pyi_deprecated_decorator(
            cls_py_qual, cls_dep_since, cls_dep_note, cls_dep_for_removal
        )
        if cls_deprecated
        else None
    )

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

    if is_enum:
        raw_bases = emitted_bases.get(cls.name, [])
        if raw_bases:
            py_base_list = ", ".join(
                [
                    "SdkEnum",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            deferred_to_module_scope,
                            admitted_by_name,
                            cross_mod_aliases,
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
                            current_mod,
                            enclosing_chain,
                            False,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
        else:
            py_base_list = "SdkEnum"
            pyi_base_list = "SdkEnum"
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")
        owner_fields_doc = ((javadoc_catalog or {}).get("fields") or {}).get(cls.name)
        for f in cls.fields:
            if not ((f.access & ACC_ENUM) and (f.access & ACC_PUBLIC)):
                continue
            f_dep, f_since, f_for_removal = _extract_deprecation(f.attributes)
            fdoc = owner_fields_doc.get(f.name) if isinstance(owner_fields_doc, dict) else None
            f_note = _clean_deprecation_note(
                fdoc.get("deprecated") if isinstance(fdoc, dict) else ""
            )
            enum_constants.append((f.name, f_dep, f_since, f_for_removal, f_note))
        enum_type_ann = _qual_name_in_module(cls.name, admitted_by_name)
        for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
            safe_c = _safe_ident(c_name)
            field_doc = _format_field_docstring(cls.name, c_name, javadoc_catalog)
            if f_dep or cls_deprecated:
                use_since = f_since if f_dep else cls_dep_since
                use_note = f_note or (cls_dep_note if cls_deprecated else "")
                use_for_removal = f_for_removal if f_dep else cls_dep_for_removal
                field_doc = _with_deprecation_doc(
                    field_doc, f"{cls_py_qual}.{safe_c}", use_since, use_note, use_for_removal
                )
            field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
            py_lines.append(f"{indent}    {safe_c}: Any")
            py_lines.extend(field_doc_lines)
            pyi_lines.append(f"{indent}    {safe_c}: {enum_type_ann}")
            pyi_lines.extend(field_doc_lines)
        if not enum_constants and not nested and not cls_members and not cls_constants:
            py_lines.append(f"{indent}    pass")
    elif is_rec:
        raw_bases = emitted_bases.get(cls.name, [])
        if raw_bases:
            py_base_list = ", ".join(
                [
                    "SdkRecord",
                    *(
                        _resolve_base_expr(
                            b,
                            current_mod,
                            enclosing_chain,
                            deferred_to_module_scope,
                            admitted_by_name,
                            cross_mod_aliases,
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
                            current_mod,
                            enclosing_chain,
                            False,
                            admitted_by_name,
                            cross_mod_aliases,
                        )
                        for b in raw_bases
                    ),
                ]
            )
            inherited_static_method_names = _collect_record_inherited_static_method_names(
                cls, admitted_by_name, members_by_owner
            )
        else:
            py_base_list = "SdkRecord"
            pyi_base_list = "SdkRecord"
            inherited_static_method_names = set()
        comps = cls.attributes.record_components
        rec_type_params = parse_class_type_params(cls.attributes.signature) or None
        py_lines.append(f"{indent}@dataclass(frozen=True)")
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__: ClassVar[str] = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}@dataclass(frozen=True)")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")
        for comp in comps:
            sc = to_snake_case(comp.name)
            record_field_names.add(sc)
            t, _ = parse_type(comp.descriptor)
            comp_generic = parse_field_signature(comp.attributes.signature)
            hint = python_type_hint(
                t,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=comp_generic,
                type_var_bounds=rec_type_params,
            )
            py_lines.append(f"{indent}    {sc}: Any = None")
            if sc in inherited_static_method_names:
                pyi_lines.append(f"{indent}    {sc}: {hint} = ...  # type: ignore[assignment]")
            else:
                pyi_lines.append(f"{indent}    {sc}: {hint} = ...")
        if cls_deprecated:
            warn_call: str | None = _format_warn_deprecated_call(
                cls_py_qual, cls_dep_since, cls_dep_note, cls_dep_for_removal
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
        if not comps and not nested and not cls_constants and not cls_deprecated:
            py_lines.append(f"{indent}    pass")
    else:
        raw_bases = emitted_bases.get(cls.name, [])
        is_closable_obj = (not is_exc) and (cls.name in closable_names)
        if raw_bases:
            py_base_parts = [
                _resolve_base_expr(
                    b,
                    current_mod,
                    enclosing_chain,
                    deferred_to_module_scope,
                    admitted_by_name,
                    cross_mod_aliases,
                )
                for b in raw_bases
            ]
            pyi_base_parts = [
                _resolve_base_expr(
                    b,
                    current_mod,
                    enclosing_chain,
                    False,
                    admitted_by_name,
                    cross_mod_aliases,
                )
                for b in raw_bases
            ]
            if is_closable_obj and not any(b in closable_names for b in raw_bases):
                py_base_parts.append("ClosableSdkObject")
                pyi_base_parts.append("ClosableSdkObject")
            py_base_list = ", ".join(py_base_parts)
            pyi_base_list = ", ".join(pyi_base_parts)
        else:
            py_base_list = (
                "SdkException"
                if is_exc
                else ("ClosableSdkObject" if is_closable_obj else "SdkObject")
            )
            pyi_base_list = py_base_list
        generic_cls_spec = _PYI_GENERIC_SDK_CLASSES.get(cls.name)
        if generic_cls_spec is not None:
            _java_tv, py_tv, bound_expr = generic_cls_spec
            if pyi_type_vars is not None:
                pyi_type_vars[py_tv] = bound_expr
            pyi_base_list = f"{pyi_base_list}, Generic[{py_tv}]"
        py_lines.append(f"{indent}class {py_class_name}({py_base_list}):")
        py_lines.extend(class_doc_lines)
        py_lines.append(f'{indent}    __turboism_type__ = "{bname}"')
        if cls_pyi_dep:
            pyi_lines.append(f"{indent}{cls_pyi_dep}")
        pyi_lines.append(f"{indent}class {simple_name}({pyi_base_list}):")
        pyi_lines.extend(class_doc_lines)
        pyi_lines.append(f"{indent}    __turboism_type__: ClassVar[str]")

    # Emit public static final constants (compile-time literals and runtime-initialized descriptors)
    for const in cls_constants:
        hint = python_type_hint(
            const.jvm_type,
            sdk_type_index,
            current_mod_key,
            pyi_imports,
            generic_type=const.generic_type,
            type_var_bounds=const.type_var_bounds,
        )
        ann = f"ClassVar[{hint}]" if is_rec else f"Final[{hint}]"
        field_doc = _format_field_docstring(cls.name, const.name, javadoc_catalog)
        const_is_dep = const.deprecated or cls_deprecated
        const_dep_kwargs = ""
        if const_is_dep:
            owner_fields = ((javadoc_catalog or {}).get("fields") or {}).get(cls.name)
            fdoc = owner_fields.get(const.name) if isinstance(owner_fields, dict) else None
            f_note = _clean_deprecation_note(
                fdoc.get("deprecated") if isinstance(fdoc, dict) else ""
            )
            use_since = const.deprecated_since if const.deprecated else cls_dep_since
            use_note = f_note or (cls_dep_note if cls_deprecated else "")
            use_for_removal = (
                const.deprecated_for_removal if const.deprecated else cls_dep_for_removal
            )
            const_dep_kwargs = (
                f", deprecated_symbol={f'{cls_py_qual}.{const.python_name}'!r}"
                f", deprecated_since={use_since!r}"
                f", deprecated_replacement={use_note!r}"
                f", deprecated_for_removal={use_for_removal!r}"
            )
            field_doc = _with_deprecation_doc(
                field_doc,
                f"{cls_py_qual}.{const.python_name}",
                use_since,
                use_note,
                use_for_removal,
            )
        field_doc_lines = _format_docstring_lines(field_doc, indent + "    ")
        if const.literal_expr is not None:
            if const_is_dep:
                if is_rec:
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
            if is_rec:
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

    # Nested types: emit inline ones in .py and all nested ones in .pyi
    next_enclosing = [*enclosing_chain, cls.name]
    for child in nested:
        if child.name in deferred_nested_set:
            # In .pyi keep nested inside outer class; defer .py emission until after outer class body
            _skip_py, c_pyi, _sub_def = render_class_def(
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
            pyi_lines.extend(c_pyi)
            deferred_py_classes.append(child)
        else:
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
            py_lines.extend(c_py)
            pyi_lines.extend(c_pyi)
            deferred_py_classes.extend(sub_deferred)

    # Group methods by snake_name
    grouped_methods: dict[str, list[AdmittedMember]] = defaultdict(list)
    for m in cls_members:
        if is_enum and m.name in ("values", "valueOf"):
            continue
        if (is_rec or is_exc) and m.is_constructor:
            continue
        if is_rec and not m.is_static and m.snake_name in record_field_names and len(m.params) == 0:
            continue
        grouped_methods[m.snake_name].append(m)

    used_names: set[str] = record_field_names | nested_py_names | set(grouped_methods.keys())

    def _append_pyi_def(signature: str, doc_text: str | None) -> None:
        doc_lines = _format_docstring_lines(doc_text, indent + "        ")
        if doc_lines:
            pyi_lines.append(signature)
            pyi_lines.extend(doc_lines)
            pyi_lines.append(f"{indent}        ...")
        else:
            pyi_lines.append(f"{signature} ...")

    def _overload_doc_for_stub(
        source_members: list[AdmittedMember],
    ) -> str | None:
        if not javadoc_catalog or not source_members:
            return None
        if len(source_members) == 1:
            m = source_members[0]
            return _format_method_docstring(
                m, _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
            )
        return _format_overloaded_method_docstring(
            source_members, admitted_by_name, javadoc_catalog
        )

    def _member_deprecation_call(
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
        if cls_deprecated:
            return _format_warn_deprecated_call(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _member_pyi_deprecated(
        member: AdmittedMember,
        emitted_symbol: str,
        doc: dict[str, Any] | None,
    ) -> str | None:
        if member.deprecated:
            note = _clean_deprecation_note(doc.get("deprecated") if isinstance(doc, dict) else "")
            return _format_pyi_deprecated_decorator(
                emitted_symbol, member.deprecated_since, note, member.deprecated_for_removal
            )
        if cls_deprecated:
            return _format_pyi_deprecated_decorator(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _overload_pyi_deprecated(
        source_members: list[AdmittedMember],
        emitted_symbol: str,
    ) -> str | None:
        if source_members and all(m.deprecated for m in source_members):
            first = source_members[0]
            first_doc = _lookup_method_doc(first, admitted_by_name, javadoc_catalog)
            note = _clean_deprecation_note(
                first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
            )
            return _format_pyi_deprecated_decorator(
                emitted_symbol,
                first.deprecated_since,
                note,
                all(m.deprecated_for_removal for m in source_members),
            )
        if cls_deprecated:
            return _format_pyi_deprecated_decorator(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        return None

    def _overloaded_deprecation_call(
        members_group: list[AdmittedMember],
        emitted_symbol: str,
    ) -> str | None:
        if members_group and all(m.deprecated for m in members_group):
            first = members_group[0]
            first_doc = _lookup_method_doc(first, admitted_by_name, javadoc_catalog)
            note = _clean_deprecation_note(
                first_doc.get("deprecated") if isinstance(first_doc, dict) else ""
            )
            return _format_warn_deprecated_call(
                emitted_symbol,
                first.deprecated_since,
                note,
                all(m.deprecated_for_removal for m in members_group),
            )
        if cls_deprecated:
            return _format_warn_deprecated_call(
                emitted_symbol, cls_dep_since, cls_dep_note, cls_dep_for_removal
            )
        dep_members = [m for m in members_group if m.deprecated]
        if dep_members:
            rules: list[tuple[tuple[str | None, ...], str, str, str, bool]] = []
            for m in dep_members:
                mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
                note = _clean_deprecation_note(
                    mdoc.get("deprecated") if isinstance(mdoc, dict) else ""
                )
                specs = tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
                rules.append(
                    (specs, emitted_symbol, m.deprecated_since, note, m.deprecated_for_removal)
                )
            active_specs = tuple(
                tuple(_jvm_type_to_overload_spec(pt) for pt in m.params)
                for m in members_group
                if not m.deprecated
            )
            return (
                f"_warn_deprecated_overload(args, {tuple(rules)!r}, {active_specs!r}, stacklevel=3)"
            )
        return None

    for snake_name, overloads in sorted(grouped_methods.items()):
        if snake_name == "__init__":
            if len(overloads) == 1:
                m = overloads[0]
                sig_params = ", ".join(["self", *m.param_names])
                arg_tuple = ", ".join(m.param_names)
                if len(m.param_names) == 1:
                    arg_tuple += ","
                raw_mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
                mdoc = _format_method_docstring(m, raw_mdoc)
                warn_call = _member_deprecation_call(m, cls_py_qual, raw_mdoc)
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
                            f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds)}"
                            for idx, (pn, pt) in enumerate(
                                zip(m.param_names, m.params, strict=False)
                            )
                        ],
                    ]
                )
                pyi_dep = _member_pyi_deprecated(m, cls_py_qual, raw_mdoc)
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                _append_pyi_def(f"{indent}    def __init__({typed_params}) -> None:", mdoc)
            else:
                ctor_read_only = all(m.is_read_only for m in overloads)
                ov_doc = _format_overloaded_method_docstring(
                    overloads, admitted_by_name, javadoc_catalog
                )
                warn_call = _overloaded_deprecation_call(overloads, cls_py_qual)
                deduped = deduplicate_overloads(
                    overloads, sdk_type_index, current_mod_key, pyi_imports
                )
                ov_meta = _build_overload_bind_metadata(deduped)
                py_lines.append(
                    f"{indent}    def __init__(self, *args: Any, **kwargs: Any) -> None:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.__init__", {ov_meta!r}, args, kwargs)'
                )
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f'{indent}        _h = _invoke_overload("{bname}", "<init>", None, args, read_only={ctor_read_only!r})'
                )
                py_lines.append(f"{indent}        super().__init__(_extract_handle(_h))")
                for typed_param_list, _ret, source_members in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if len(deduped) > 1:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_dep = _overload_pyi_deprecated(source_members, cls_py_qual)
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(f"{indent}    def __init__({typed_params}) -> None:", stub_doc)
            continue

        all_static = all(m.is_static for m in overloads)
        emitted_name = snake_name
        if is_rec and snake_name in record_field_names:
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
            m = overloads[0]
            ret_hint = python_type_hint(
                m.return_type,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                generic_type=m.generic_return_type,
                type_var_bounds=m.type_var_bounds,
                preserved_type_vars=preserved_type_vars,
                is_return=True,
            )
            ret_bin = _return_type_binary(m.return_type)
            ret_kw = f', return_type="{ret_bin}"' if (not m.is_read_only and ret_bin) else ""
            raw_mdoc = _lookup_method_doc(m, admitted_by_name, javadoc_catalog)
            mdoc = _format_method_docstring(m, raw_mdoc)
            warn_call = _member_deprecation_call(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
            if all_static:
                custom_payload_param = _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS.get(
                    (cls.name, emitted_name)
                )
                py_lines.append(f"{indent}    @staticmethod")
                sig_params = ", ".join(
                    f"{pn}: dict[str, Any] | None = None" if pn == custom_payload_param else pn
                    for pn in m.param_names
                )
                encoded_args = [
                    f"_wrap_custom_event_payload({pn})" if pn == custom_payload_param else pn
                    for pn in m.param_names
                ]
                arg_tuple = ", ".join(encoded_args) + ("," if len(encoded_args) == 1 else "")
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
                    else f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
                    for idx, (pn, pt) in enumerate(zip(m.param_names, m.params, strict=False))
                )
                if legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                pyi_dep = _member_pyi_deprecated(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                pyi_lines.append(f"{indent}    @staticmethod")
                _append_pyi_def(
                    f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                    mdoc,
                )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
            else:
                is_promoted_property = (
                    promoted_properties is not None
                    and emitted_name in promoted_properties.get(cls.name, ())
                    and len(m.params) == 0
                    and not legacy_pyi_overloads
                )
                custom_payload_param = _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS.get(
                    (cls.name, emitted_name)
                )
                sig_params = ", ".join(
                    [
                        "self",
                        *[
                            f"{pn}: dict[str, Any] | None = None"
                            if pn == custom_payload_param
                            else pn
                            for pn in m.param_names
                        ],
                    ]
                )
                encoded_args = [
                    f"_wrap_custom_event_payload({pn})" if pn == custom_payload_param else pn
                    for pn in m.param_names
                ]
                arg_tuple = ", ".join(encoded_args) + ("," if len(encoded_args) == 1 else "")
                if is_promoted_property:
                    py_lines.append(f"{indent}    @property")
                py_lines.append(f"{indent}    def {emitted_name}({sig_params}) -> Any:")
                py_lines.extend(_format_docstring_lines(mdoc, indent + "        "))
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                if is_exc and len(m.params) == 0:
                    if emitted_name == "message":
                        py_lines.append(
                            f'{indent}        return self._sdk_fields.get("message", str(self))'
                        )
                    else:
                        py_lines.append(
                            f'{indent}        return self._sdk_fields.get("{emitted_name}")'
                        )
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
                            else f"{pn}: {python_type_hint(pt, sdk_type_index, current_mod_key, pyi_imports, generic_type=m.generic_params[idx] if m.generic_params is not None else None, type_var_bounds=m.type_var_bounds, preserved_type_vars=preserved_type_vars)}"
                            for idx, (pn, pt) in enumerate(
                                zip(m.param_names, m.params, strict=False)
                            )
                        ],
                    ]
                )
                if legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                pyi_dep = _member_pyi_deprecated(m, f"{cls_py_qual}.{emitted_name}", raw_mdoc)
                if is_promoted_property:
                    pyi_lines.append(f"{indent}    @property")
                if pyi_dep:
                    pyi_lines.append(f"{indent}    {pyi_dep}")
                _append_pyi_def(
                    f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                    mdoc,
                )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
        else:
            java_name = overloads[0].name
            owner_bname = overloads[0].owner_binary
            ov_read_only = all(m.is_read_only for m in overloads)
            ret_bins = {_return_type_binary(m.return_type) for m in overloads}
            common_ret = next(iter(ret_bins)) if len(ret_bins) == 1 else ""
            ret_kw = f', return_type="{common_ret}"' if (not ov_read_only and common_ret) else ""
            deduped = deduplicate_overloads(
                overloads,
                sdk_type_index,
                current_mod_key,
                pyi_imports,
                preserved_type_vars=preserved_type_vars,
            )
            has_multi_pyi = len(deduped) + len(legacy_pyi_overloads) > 1
            ov_doc = _format_overloaded_method_docstring(
                overloads, admitted_by_name, javadoc_catalog
            )
            warn_call = _overloaded_deprecation_call(overloads, f"{cls_py_qual}.{emitted_name}")
            ov_meta = _build_overload_bind_metadata(deduped)
            if all_static:
                py_lines.append(f"{indent}    @staticmethod")
                py_lines.append(
                    f"{indent}    def {emitted_name}(*args: Any, **kwargs: Any) -> Any:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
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
                        source_members, f"{cls_py_qual}.{emitted_name}"
                    )
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(
                        f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                        stub_doc,
                    )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if cls_pyi_dep:
                        pyi_lines.append(f"{indent}    {cls_pyi_dep}")
                    pyi_lines.append(f"{indent}    @staticmethod")
                    pyi_lines.append(f"{indent}    {legacy_sig}")
            else:
                py_lines.append(
                    f"{indent}    def {emitted_name}(self, *args: Any, **kwargs: Any) -> Any:"
                )
                py_lines.extend(_format_docstring_lines(ov_doc, indent + "        "))
                py_lines.append(f"{indent}        if kwargs:")
                py_lines.append(
                    f'{indent}            args = _bind_overload_args("{cls_py_qual}.{emitted_name}", {ov_meta!r}, args, kwargs)'
                )
                if warn_call:
                    py_lines.append(f"{indent}        {warn_call}")
                py_lines.append(
                    f'{indent}        return self._invoke_overload("{owner_bname}", "{java_name}", args, read_only={ov_read_only!r}{ret_kw})'
                )
                for typed_param_list, ret_hint, source_members in deduped:
                    typed_params = ", ".join(
                        ["self", *[f"{pn}: {ph}" for pn, ph in typed_param_list]]
                    )
                    if has_multi_pyi:
                        pyi_lines.append(f"{indent}    @overload")
                    pyi_dep = _overload_pyi_deprecated(
                        source_members, f"{cls_py_qual}.{emitted_name}"
                    )
                    if pyi_dep:
                        pyi_lines.append(f"{indent}    {pyi_dep}")
                    stub_doc = _overload_doc_for_stub(source_members)
                    _append_pyi_def(
                        f"{indent}    def {emitted_name}({typed_params}) -> {ret_hint}:",
                        stub_doc,
                    )
                for legacy_sig in legacy_pyi_overloads:
                    pyi_lines.append(f"{indent}    @overload")
                    if cls_pyi_dep:
                        pyi_lines.append(f"{indent}    {cls_pyi_dep}")
                    pyi_lines.append(f"{indent}    {legacy_sig}")

    if is_enum:
        for c_name, f_dep, f_since, f_for_removal, f_note in enum_constants:
            safe_c = _safe_ident(c_name)
            enum_val_expr = f'{py_class_name}("{bname}", "{c_name}")'
            if f_dep or cls_deprecated:
                use_since = f_since if f_dep else cls_dep_since
                use_note = f_note or (cls_dep_note if cls_deprecated else "")
                use_for_removal = f_for_removal if f_dep else cls_dep_for_removal
                py_lines.append(
                    f"{indent}{py_class_name}.{safe_c} = _SdkDeprecatedConstant("
                    f"{enum_val_expr}"
                    f", deprecated_symbol={f'{cls_py_qual}.{safe_c}'!r}"
                    f", deprecated_since={use_since!r}"
                    f", deprecated_replacement={use_note!r}"
                    f", deprecated_for_removal={use_for_removal!r}"
                    f")"
                )
            else:
                py_lines.append(f"{indent}{py_class_name}.{safe_c} = {enum_val_expr}")

    return py_lines, pyi_lines, deferred_py_classes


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

    def collect_subtree(c: ClassInfo) -> list[ClassInfo]:
        """Collect a top-level class and all of its admitted nested descendant classes."""
        out = [c]
        for ch in children_by_outer.get(c.name, []):
            out.extend(collect_subtree(ch))
        return out

    mod_doc_lines = _format_docstring_lines(_format_module_docstring(mod_key, javadoc_catalog), "")
    custom_payload_owners = {owner for owner, _ in _CUSTOM_EVENT_PAYLOAD_PARAM_METHODS}
    needs_custom_event_payload_wrapper = any(
        node.name in custom_payload_owners for cls in classes_here for node in collect_subtree(cls)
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

    # Collect explicit cross-module base imports needed by top-level or nested classes in this module
    local_top_names = {_simple_py_name(c.name) for c in classes_here}
    cross_mod_targets: dict[
        str, tuple[str, str]
    ] = {}  # base_top_internal -> (base_mod, base_top_simple)
    for cls in classes_here:
        for node in collect_subtree(cls):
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

    # Topologically sort top-level classes so same-module base classes precede subclasses
    local_top_internals = {c.name for c in classes_here}

    def same_module_deps(c: ClassInfo) -> set[str]:
        """Return same-module top-level base class dependencies for ``cls``."""
        deps: set[str] = set()
        for node in collect_subtree(c):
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

    py_lines.append("")
    pyi_lines.append("")
    py_lines.extend(body_py_lines)
    pyi_lines.extend(body_pyi_lines)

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

    py_lines.append("")
    pyi_lines.append("")
    return "\n".join(py_lines), "\n".join(pyi_lines)
