"""SDK bytecode admission filtering, model collection, and dispatch-table hashing."""

from __future__ import annotations

import hashlib
import math
import struct
from collections import defaultdict
from pathlib import Path
from typing import Any

from python_sdk_gen.constants import (
    FORBIDDEN_DESCRIPTOR_TOKENS,
    PYTHON_RESERVED,
    SDK_PREFIX,
    to_snake_case,
)
from python_sdk_gen.javadoc import _lookup_method_doc_for_sig
from python_sdk_gen.jvm_types import (
    AdmittedConstant,
    AdmittedMember,
    JvmType,
    JvmTypeSig,
    ResolvedTypeDescriptor,
    _jvm_type_contains_forbidden_param_type,
    _record_contains_forbidden_param_type,
    _sig_contains_forbidden_param_type,
    is_admitted_class,
    parse_class_signature,
    parse_class_type_params,
    parse_field_signature,
    parse_method_descriptor,
    parse_method_signature,
    parse_strict_field_signature,
    parse_strict_method_signature,
    parse_type,
    resolve_class_type_env,
    resolve_sig_type,
    signature_types_allowed,
)
from python_sdk_gen.manifests import (
    _DEFAULT_PERMISSION_POLICY,
    _DEFAULT_READ_ONLY_MANIFEST,
    PermissionPolicyDerivedManifests,
    ReadOnlyManifest,
    ThreadAffinityManifest,
    _is_pure_memory_builder_class,
    classify_method_read_only,
    load_permission_policy_manifests,
    load_read_only_manifest,
    load_thread_affinity_manifest,
    merge_read_only_manifest_with_policy,
    method_forbids_ui_thread,
    method_requires_ui_thread,
    validate_thread_affinity_manifest,
)
from sdk_api_baseline_common import (
    ACC_ABSTRACT,
    ACC_BRIDGE,
    ACC_ENUM,
    ACC_FINAL,
    ACC_INTERFACE,
    ACC_PUBLIC,
    ACC_STATIC,
    ACC_SYNTHETIC,
)
from sdk_api_baseline_model import Attributes, ClassInfo, ConstantPool, MethodInfo
from sdk_api_baseline_parse import load_parsed_classes
from sdk_api_compat_java import DEPRECATED_DESCRIPTOR, decode_encoded_string

_EVENT_DELIVERY_DESCRIPTOR = "Ldev/turboism/sdk/event/TurboismEvent$Delivery;"
_EVENT_DELIVERY_MODE_DESCRIPTOR = "Ldev/turboism/sdk/event/TurboismEvent$DeliveryMode;"
_VALID_EVENT_DELIVERY_MODES: frozenset[str] = frozenset(
    {
        "ASYNC",
        "SYNCHRONOUS_OBSERVATION",
        "SYNCHRONOUS_LIFECYCLE_BARRIER",
        "SYNCHRONOUS_INTERCEPT",
    }
)


def _extract_event_delivery_mode(attributes: Attributes) -> str | None:
    """Return declared TurboismEvent.DeliveryMode constant name from bytecode annotations."""
    prefix = f"enum:{len(_EVENT_DELIVERY_MODE_DESCRIPTOR)}:{_EVENT_DELIVERY_MODE_DESCRIPTOR}:"
    for ann in attributes.visible_annotations:
        if ann.descriptor != _EVENT_DELIVERY_DESCRIPTOR:
            continue
        for attr_name, enc_val in ann.pairs:
            if attr_name == "value" and enc_val.startswith(prefix):
                rest = enc_val[len(prefix) :]
                const_name = (
                    decode_encoded_string(rest)
                    if rest.startswith("string:")
                    else rest.partition(":")[2]
                )
                if const_name in _VALID_EVENT_DELIVERY_MODES:
                    return const_name
                raise ValueError(f"Unsupported @TurboismEvent.Delivery value: {enc_val!r}")
    return None


def _extract_deprecation(attributes: Attributes) -> tuple[bool, str, bool]:
    """Return ``(is_deprecated, since, for_removal)`` from JVM bytecode annotations."""
    for ann in attributes.visible_annotations:
        if ann.descriptor != DEPRECATED_DESCRIPTOR:
            continue
        since = ""
        for_removal = False
        for attr_name, enc_val in ann.pairs:
            if attr_name == "since" and enc_val.startswith("string:"):
                since = decode_encoded_string(enc_val)
            elif attr_name == "forRemoval":
                for_removal = enc_val == "boolean:true"
        return True, since, for_removal
    return False, "", False


def _clean_deprecation_note(raw: str | None) -> str:
    if not raw:
        return ""
    return " ".join(str(raw).split())


def _format_deprecation_message(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    parts = [f"{symbol} is deprecated"]
    if since:
        parts.append(f"since {since}")
    if for_removal:
        parts.append("(scheduled for removal)")
    message = " ".join(parts) + "."
    if replacement:
        message = f"{message} {replacement}"
    return message


def _format_pyi_deprecated_decorator(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    msg = _format_deprecation_message(symbol, since, replacement, for_removal)
    return f"@deprecated({msg!r})"


def _jvm_type_to_overload_spec(jvm_type: JvmType) -> str | None:
    if jvm_type.array_dims == 1 and jvm_type.base_kind == "B":
        return "bytes"
    if jvm_type.array_dims > 0:
        return "seq"
    if jvm_type.base_kind == "Z":
        return "bool"
    if jvm_type.base_kind in ("B", "S", "I", "J"):
        return "int"
    if jvm_type.base_kind in ("F", "D"):
        return "float"
    if jvm_type.base_kind == "C":
        return "str"
    if jvm_type.base_kind == "L" and jvm_type.internal_name:
        cn = jvm_type.internal_name
        if cn in ("java/lang/String", "java/lang/CharSequence"):
            return "str"
        if cn in ("java/lang/Boolean",):
            return "bool"
        if cn in ("java/lang/Integer", "java/lang/Long", "java/lang/Short", "java/lang/Byte"):
            return "int"
        if cn in ("java/lang/Float", "java/lang/Double"):
            return "float"
        if cn in ("java/util/List", "java/util/Set", "java/util/Collection", "java/lang/Iterable"):
            return "seq"
        if cn == "java/util/Map":
            return "map"
        if cn.startswith(SDK_PREFIX):
            return cn.replace("/", ".")
    return None


def _format_warn_deprecated_call(
    symbol: str,
    since: str,
    replacement: str,
    for_removal: bool,
) -> str:
    args = [repr(symbol), repr(since), repr(replacement)]
    if for_removal:
        args.append("for_removal=True")
    args.append("stacklevel=3")
    return f"_warn_deprecated({', '.join(args)})"


def decode_constant_value(cp: ConstantPool, const_index: int, descriptor: str) -> str:
    """Decode a ``ConstantValue`` attribute entry from a class constant pool."""
    tag, raw = cp.entry(const_index)
    if tag == 3:  # CONSTANT_Integer
        signed = raw - (1 << 32) if raw >= (1 << 31) else raw
        if descriptor == "Z":
            return "True" if signed != 0 else "False"
        if descriptor == "C":
            return repr(chr(raw & 0xFFFF))
        return str(signed)
    if tag == 4:  # CONSTANT_Float
        val = struct.unpack(">f", struct.pack(">I", raw))[0]
        if math.isnan(val):
            return 'float("nan")'
        if math.isinf(val):
            return 'float("inf")' if val > 0 else 'float("-inf")'
        return repr(val)
    if tag == 5:  # CONSTANT_Long
        signed = raw - (1 << 64) if raw >= (1 << 63) else raw
        return str(signed)
    if tag == 6:  # CONSTANT_Double
        val = struct.unpack(">d", struct.pack(">Q", raw))[0]
        if math.isnan(val):
            return 'float("nan")'
        if math.isinf(val):
            return 'float("inf")' if val > 0 else 'float("-inf")'
        return repr(val)
    if tag == 8:  # CONSTANT_String
        return repr(cp.utf(raw))
    raise ValueError(f"Unsupported ConstantValue pool tag {tag} for descriptor {descriptor}")


def descriptor_allowed(desc: str, by_name: dict[str, ClassInfo]) -> bool:
    """Return whether a method descriptor only references admitted and capability-safe types."""
    if any(tok in desc for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
        return False
    params, ret = (
        parse_method_descriptor(desc) if desc.startswith("(") else ([], parse_type(desc)[0])
    )
    for t in params:
        if _jvm_type_contains_forbidden_param_type(t, by_name, set()):
            return False
    for t in [*params, ret]:
        if (
            t.base_kind == "L"
            and t.internal_name is not None
            and t.internal_name.startswith(SDK_PREFIX)
        ):
            target = by_name.get(t.internal_name)
            if target is None or not is_admitted_class(target, by_name):
                return False
    return True


def _return_type_binary(return_type: JvmType) -> str:
    if return_type.array_dims == 0 and return_type.base_kind == "L" and return_type.internal_name:
        return return_type.internal_name.replace("/", ".")
    return ""


def sanitize_param_names(
    method: MethodInfo,
    count: int,
    fallback_names: list[str] | None = None,
) -> list[str]:
    """Normalize Java parameter names into unique, valid Python identifier names."""
    raw = [name for name, _acc in method.attributes.method_parameters]
    result: list[str] = []
    used: set[str] = {"self", "cls"}
    for idx in range(count):
        src_name: str | None = None
        if idx < len(raw) and raw[idx]:
            src_name = raw[idx]
        elif fallback_names and idx < len(fallback_names) and fallback_names[idx]:
            src_name = fallback_names[idx]
        candidate = to_snake_case(src_name) if src_name else f"arg_{idx}"
        if not candidate.isidentifier() or candidate in PYTHON_RESERVED or candidate in used:
            base = candidate if candidate.isidentifier() else f"arg_{idx}"
            candidate = f"{base}_{idx}"
            while candidate in used or candidate in PYTHON_RESERVED:
                candidate = f"{candidate}_"
        used.add(candidate)
        result.append(candidate)
    return result


_RECORD_OBJECT_METHODS: frozenset[tuple[str, str]] = frozenset(
    {
        ("equals", "(Ljava/lang/Object;)Z"),
        ("hashCode", "()I"),
        ("toString", "()Ljava/lang/String;"),
    }
)


def _collect_class_methods(
    cls: ClassInfo,
    *,
    by_name: dict[str, ClassInfo],
    active_manifest: ReadOnlyManifest,
    active_thread_affinity_manifest: ThreadAffinityManifest,
    javadoc_catalog: dict[str, Any] | None,
    next_id: int,
    members: list[AdmittedMember],
    matched_manifest_keys: set[tuple[str, str, str | None]],
    unclassified_cubism: list[str],
) -> int:
    """Collect all admitted public constructors and methods for one SDK class."""
    owner_binary = cls.name.replace("/", ".")
    owner_java = owner_binary.replace("$", ".")
    is_iface = bool(cls.access & ACC_INTERFACE)
    is_abstract_cls = bool(cls.access & ACC_ABSTRACT) and not is_iface
    owner_is_pure_builder = _is_pure_memory_builder_class(cls, by_name)
    class_type_env = resolve_class_type_env(cls, by_name)
    class_type_params = parse_class_type_params(cls.attributes.signature)

    for m in sorted(cls.methods, key=lambda item: (item.name, item.descriptor)):
        if not (m.access & ACC_PUBLIC):
            continue
        if m.access & (ACC_BRIDGE | ACC_SYNTHETIC):
            continue
        if m.name == "<clinit>":
            continue
        is_ctor = m.name == "<init>"
        if is_ctor and (is_iface or is_abstract_cls or (cls.access & ACC_ENUM)):
            continue
        if (m.name, m.descriptor) in _RECORD_OBJECT_METHODS and cls.is_record:
            continue
        if not descriptor_allowed(m.descriptor, by_name):
            continue
        params, ret = parse_method_descriptor(m.descriptor)
        if m.attributes.signature:
            m_tparams, sig_params, sig_ret, sig_throws = parse_strict_method_signature(
                m.attributes.signature
            )
            if len(sig_params) != len(params):
                raise ValueError(
                    f"Signature parameter count mismatch on {cls.name}.{m.name}{m.descriptor}: "
                    f"signature '{m.attributes.signature}' has {len(sig_params)} params"
                )
            if not signature_types_allowed(
                [*sig_params, sig_ret, *sig_throws],
                m_tparams,
                by_name,
            ):
                continue
            if any(_sig_contains_forbidden_param_type(sp, by_name, set()) for sp in sig_params):
                continue
            method_type_env = {**class_type_env, **m_tparams}
            param_type_descriptors = [
                resolve_sig_type(sp, method_type_env, by_name=by_name) for sp in sig_params
            ]
        else:
            param_type_descriptors = [ResolvedTypeDescriptor(p) for p in params]
        method_sig = parse_method_signature(
            m.attributes.signature, expected_param_count=len(params)
        )
        merged_bounds: dict[str, tuple[JvmTypeSig, ...]] | None = None
        if class_type_params or (method_sig is not None and method_sig.type_params):
            merged_bounds = {
                **class_type_params,
                **(method_sig.type_params if method_sig else {}),
            }
        is_static = bool(m.access & ACC_STATIC)
        fallback_param_names: list[str] | None = None
        if params and javadoc_catalog is not None:
            has_all_bytecode_names = len(m.attributes.method_parameters) >= len(params) and all(
                name for name, _acc in m.attributes.method_parameters[: len(params)]
            )
            if not has_all_bytecode_names:
                doc_entry = _lookup_method_doc_for_sig(
                    owner_internal=cls.name,
                    java_name="<init>" if is_ctor else m.name,
                    params=params,
                    param_names=[],
                    is_constructor=is_ctor,
                    class_by_name=by_name,
                    javadoc_catalog=javadoc_catalog,
                )
                if doc_entry is not None:
                    doc_pnames = doc_entry.get("paramNames")
                    if isinstance(doc_pnames, list) and len(doc_pnames) == len(params):
                        fallback_param_names = [str(n) for n in doc_pnames]
        p_names = sanitize_param_names(m, len(params), fallback_names=fallback_param_names)
        snake = "__init__" if is_ctor else to_snake_case(m.name)
        owner_is_value = cls.is_record or bool(cls.access & ACC_ENUM)
        forbids_ui_thread = (
            False
            if owner_is_value
            else method_forbids_ui_thread(
                cls.name,
                m.name,
                is_static,
                is_ctor,
                descriptor=m.descriptor,
                manifest=active_thread_affinity_manifest,
            )
        )
        ui_thread = (
            False
            if (owner_is_value or forbids_ui_thread)
            else method_requires_ui_thread(
                cls.name,
                m.name,
                is_static,
                is_ctor,
                descriptor=m.descriptor,
                manifest=active_thread_affinity_manifest,
            )
        )
        read_only, explicitly_classified, matched_key = classify_method_read_only(
            cls.name,
            m.name,
            is_static,
            is_ctor,
            ret,
            owner_is_value,
            descriptor=m.descriptor,
            params=params,
            owner_is_pure_builder=owner_is_pure_builder,
            manifest=active_manifest,
        )
        if matched_key is not None:
            matched_manifest_keys.add(matched_key)
        if not explicitly_classified:
            unclassified_cubism.append(f"{cls.name}#{m.name}{m.descriptor}")
        m_dep, m_dep_since, m_dep_for_removal = _extract_deprecation(m.attributes)
        members.append(
            AdmittedMember(
                method_id=next_id,
                owner_internal=cls.name,
                owner_binary=owner_binary,
                owner_java=owner_java,
                owner_is_interface=is_iface,
                name=m.name,
                snake_name=snake,
                descriptor=m.descriptor,
                is_static=is_static,
                is_constructor=is_ctor,
                params=params,
                param_names=p_names,
                return_type=ret,
                requires_ui_thread=ui_thread,
                forbids_ui_thread=forbids_ui_thread,
                is_read_only=read_only,
                param_type_descriptors=param_type_descriptors,
                generic_params=method_sig.params if method_sig is not None else None,
                generic_return_type=method_sig.return_type if method_sig is not None else None,
                type_var_bounds=merged_bounds,
                deprecated=m_dep,
                deprecated_since=m_dep_since,
                deprecated_for_removal=m_dep_for_removal,
            )
        )
        next_id += 1
    return next_id


def _collect_class_constants(
    cls: ClassInfo,
    *,
    cp: Any,
    by_name: dict[str, ClassInfo],
    next_id: int,
    members: list[AdmittedMember],
    constants_by_owner: dict[str, list[AdmittedConstant]],
) -> int:
    """Collect all admitted ``public static final`` constants and field getters for one SDK class."""
    owner_binary = cls.name.replace("/", ".")
    owner_java = owner_binary.replace("$", ".")
    is_iface = bool(cls.access & ACC_INTERFACE)
    class_type_params = parse_class_type_params(cls.attributes.signature)

    for f in sorted(cls.fields, key=lambda item: (item.declaration_index, item.name)):
        if not ((f.access & ACC_PUBLIC) and (f.access & ACC_STATIC) and (f.access & ACC_FINAL)):
            continue
        if f.access & (ACC_ENUM | ACC_SYNTHETIC):
            continue
        if not descriptor_allowed(f.descriptor, by_name):
            continue
        py_name = f.name + "_" if f.name in PYTHON_RESERVED else f.name
        ftype, _ = parse_type(f.descriptor)
        f_generic = parse_field_signature(f.attributes.signature)
        f_bounds = class_type_params or None
        f_dep, f_dep_since, f_dep_for_removal = _extract_deprecation(f.attributes)
        if f.attributes.constant_index is not None:
            literal_expr = decode_constant_value(cp, f.attributes.constant_index, f.descriptor)
            constants_by_owner[cls.name].append(
                AdmittedConstant(
                    owner_internal=cls.name,
                    name=f.name,
                    python_name=py_name,
                    descriptor=f.descriptor,
                    jvm_type=ftype,
                    literal_expr=literal_expr,
                    method_id=None,
                    generic_type=f_generic,
                    type_var_bounds=f_bounds,
                    deprecated=f_dep,
                    deprecated_since=f_dep_since,
                    deprecated_for_removal=f_dep_for_removal,
                )
            )
        else:
            field_method_id = next_id
            next_id += 1
            members.append(
                AdmittedMember(
                    method_id=field_method_id,
                    owner_internal=cls.name,
                    owner_binary=owner_binary,
                    owner_java=owner_java,
                    owner_is_interface=is_iface,
                    name=f.name,
                    snake_name=py_name,
                    descriptor=f.descriptor,
                    is_static=True,
                    is_constructor=False,
                    params=[],
                    param_names=[],
                    return_type=ftype,
                    requires_ui_thread=False,
                    is_field_getter=True,
                    is_read_only=True,
                    generic_return_type=f_generic,
                    type_var_bounds=f_bounds,
                    deprecated=f_dep,
                    deprecated_since=f_dep_since,
                    deprecated_for_removal=f_dep_for_removal,
                )
            )
            constants_by_owner[cls.name].append(
                AdmittedConstant(
                    owner_internal=cls.name,
                    name=f.name,
                    python_name=py_name,
                    descriptor=f.descriptor,
                    jvm_type=ftype,
                    literal_expr=None,
                    method_id=field_method_id,
                    generic_type=f_generic,
                    type_var_bounds=f_bounds,
                    deprecated=f_dep,
                    deprecated_since=f_dep_since,
                    deprecated_for_removal=f_dep_for_removal,
                )
            )
    return next_id


def _validate_read_only_manifest_coverage(
    active_manifest: ReadOnlyManifest,
    matched_manifest_keys: set[tuple[str, str, str | None]],
    unclassified_cubism: list[str],
) -> None:
    """Fail closed when the read-only manifest has stale keys or unclassified Cubism methods."""
    errors: list[str] = []
    stale_keys = sorted(
        active_manifest.all_keys() - matched_manifest_keys,
        key=lambda item: (item[0], item[1], item[2] or ""),
    )
    if stale_keys:
        formatted_stale = "\n".join(
            f"  - {owner}#{method}{desc or ''}" for owner, method, desc in stale_keys
        )
        errors.append(
            f"Stale entries in read-only manifest ({len(stale_keys)}):\n{formatted_stale}"
        )
    if unclassified_cubism:
        formatted_unclassified = "\n".join(f"  - {sig}" for sig in sorted(unclassified_cubism))
        errors.append(
            "Unclassified non-void dev.turboism.sdk.cubism.* methods not covered by "
            f"safe default rules or read-only manifest ({len(unclassified_cubism)}):\n"
            f"{formatted_unclassified}\n"
            "Verify Java runtime permission checks (require*Read vs require*Write) and "
            "register each method in scripts/python-sdk-read-only-manifest.json."
        )
    if errors:
        raise ValueError("\n\n".join(errors))


def collect_sdk_model(
    sdk_input: Path,
    *,
    javadoc_catalog: dict[str, Any] | None = None,
    read_only_manifest: ReadOnlyManifest | Path | None = None,
    thread_affinity_manifest: ThreadAffinityManifest | Path | None = None,
    permission_policy: PermissionPolicyDerivedManifests | Path | None = None,
    validate_manifest: bool = False,
) -> tuple[
    list[ClassInfo],
    list[AdmittedMember],
    dict[str, list[AdmittedConstant]],
    dict[str, ClassInfo],
]:
    """Parse compiled ``:sdk`` classes and collect all admitted types, members, and constants."""
    if isinstance(permission_policy, Path):
        active_policy = load_permission_policy_manifests(permission_policy)
    elif permission_policy is not None:
        active_policy = permission_policy
    else:
        active_policy = _DEFAULT_PERMISSION_POLICY

    if isinstance(read_only_manifest, Path):
        active_manifest = merge_read_only_manifest_with_policy(
            load_read_only_manifest(read_only_manifest), active_policy
        )
    elif read_only_manifest is not None:
        if not read_only_manifest.policy_by_owner_method:
            active_manifest = merge_read_only_manifest_with_policy(
                read_only_manifest, active_policy
            )
        else:
            active_manifest = read_only_manifest
    elif permission_policy is not None:
        active_manifest = merge_read_only_manifest_with_policy(
            load_read_only_manifest(), active_policy
        )
    else:
        active_manifest = _DEFAULT_READ_ONLY_MANIFEST

    if isinstance(thread_affinity_manifest, Path):
        active_thread_affinity_manifest = load_thread_affinity_manifest(thread_affinity_manifest)
    elif thread_affinity_manifest is not None:
        active_thread_affinity_manifest = thread_affinity_manifest
    else:
        active_thread_affinity_manifest = active_policy.thread_affinity_manifest

    parsed_list, _sha, _size = load_parsed_classes(sdk_input, "dev.turboism.sdk")
    parsed_by_name = {p.info.name: p for p in parsed_list}
    by_name: dict[str, ClassInfo] = {p.info.name: p.info for p in parsed_list}
    admitted_classes = sorted(
        (info for info in by_name.values() if is_admitted_class(info, by_name)),
        key=lambda c: c.name,
    )

    members: list[AdmittedMember] = []
    constants_by_owner: dict[str, list[AdmittedConstant]] = defaultdict(list)
    matched_manifest_keys: set[tuple[str, str, str | None]] = set()
    unclassified_cubism: list[str] = []
    next_id = 0

    for cls in admitted_classes:
        next_id = _collect_class_methods(
            cls,
            by_name=by_name,
            active_manifest=active_manifest,
            active_thread_affinity_manifest=active_thread_affinity_manifest,
            javadoc_catalog=javadoc_catalog,
            next_id=next_id,
            members=members,
            matched_manifest_keys=matched_manifest_keys,
            unclassified_cubism=unclassified_cubism,
        )
        next_id = _collect_class_constants(
            cls,
            cp=parsed_by_name[cls.name].cp,
            by_name=by_name,
            next_id=next_id,
            members=members,
            constants_by_owner=constants_by_owner,
        )

    if validate_manifest:
        _validate_read_only_manifest_coverage(
            active_manifest, matched_manifest_keys, unclassified_cubism
        )
        validate_thread_affinity_manifest(members, active_thread_affinity_manifest, by_name=by_name)

    return admitted_classes, members, constants_by_owner, by_name


def canonical_member_key(member: AdmittedMember) -> str:
    """Return the canonical signature key for one admitted SDK callable or static field getter."""
    kind = "F" if member.is_field_getter else "M"
    return f"{member.owner_binary}#{member.name}:{member.descriptor}:{kind}"


def compute_dispatch_table_hash(members: list[AdmittedMember]) -> str:
    """Compute a deterministic SHA-256 hex digest over the ordered canonical member keys."""

    payload = "\n".join(canonical_member_key(m) for m in members).encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def descriptor_allowed_for_record(rc: ClassInfo, admitted_classes: list[ClassInfo]) -> bool:
    """Return whether a Java record's components only reference admitted, bridge-safe types."""
    admitted_by_name = {c.name: c for c in admitted_classes}
    admitted_set = set(admitted_by_name)
    # Check canonical constructor exists and is public
    comp_desc = "(" + "".join(c.descriptor for c in rc.attributes.record_components) + ")V"
    has_public_canonical = any(
        m.name == "<init>" and m.descriptor == comp_desc and (m.access & ACC_PUBLIC)
        for m in rc.methods
    )
    if not has_public_canonical:
        return False
    rc_tparams = parse_class_signature(rc.attributes.signature) if rc.attributes.signature else {}
    if rc_tparams and not signature_types_allowed([], rc_tparams, admitted_by_name, admitted_set):
        return False
    for c in rc.attributes.record_components:
        if any(tok in c.descriptor for tok in FORBIDDEN_DESCRIPTOR_TOKENS):
            return False
        t, _ = parse_type(c.descriptor)
        if (
            t.base_kind == "L"
            and t.internal_name is not None
            and t.internal_name.startswith(SDK_PREFIX)
            and t.internal_name not in admitted_set
        ):
            return False
        if c.attributes.signature:
            sig_type = parse_strict_field_signature(c.attributes.signature)
            if not signature_types_allowed([sig_type], {}, admitted_by_name, admitted_set):
                return False
    return not _record_contains_forbidden_param_type(rc, admitted_by_name)
