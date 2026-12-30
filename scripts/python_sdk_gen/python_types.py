"""Python SDK type-hint rendering, overload deduplication, and class-hierarchy helpers."""

from __future__ import annotations

import heapq
from collections import defaultdict
from collections.abc import Callable

from python_sdk_gen.constants import (
    LEGACY_PYTHON_COMPAT_RECORDS,
    PYTHON_RESERVED,
    SDK_PREFIX,
    to_snake_case,
)
from python_sdk_gen.jvm_types import (
    AdmittedMember,
    JvmArraySig,
    JvmClassSig,
    JvmPrimitiveSig,
    JvmType,
    JvmTypeSig,
    JvmTypeVarSig,
    JvmWildcardSig,
)
from python_sdk_gen.model import descriptor_allowed_for_record
from sdk_api_baseline_common import ACC_ENUM
from sdk_api_baseline_model import ClassInfo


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
