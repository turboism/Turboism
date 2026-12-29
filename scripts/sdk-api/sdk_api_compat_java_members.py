"""Field, record component, method, and abstract-method compatibility checks."""

from __future__ import annotations

from collections.abc import Iterable

from sdk_api_compat_java_availability import (
    _collect_cubism_hierarchy_types,
    _record_cubism_narrowing_if_any,
    _RetirementContext,
    resolve_effective_field_cubism_availability,
    resolve_effective_method_cubism_availability,
    resolve_effective_record_component_cubism_availability,
)
from sdk_api_compat_java_models import (
    VISIBILITY_RANK,
    CompatibilityViolation,
    CompatPolicy,
    JavaApiSurface,
    JavaFieldRecord,
    JavaMethodRecord,
)
from sdk_api_compat_java_parse import _format_annotation_default


def _find_inherited_field(surface: JavaApiSurface, owner: str, name: str) -> JavaFieldRecord | None:
    for parent in surface.supertypes_of(owner):
        candidate = surface.fields.get((parent, name))
        if candidate is not None:
            return candidate
    return None


def _check_fields(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.fields):
        old = baseline.fields[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED (or retired with its owning type).
            continue
        new = current.fields.get(key)
        if new is None:
            new = _find_inherited_field(current, old.owner, old.name)
        if new is None:
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="field",
                baseline_annotations=old.annotations,
            )
            if allowed:
                continue
            message = f"public/protected field (descriptor {old.descriptor}) was removed or renamed"
            remediation = "Restore the field or keep it as a @Deprecated backward-compatible alias."
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue

        if old.descriptor != new.descriptor:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"field type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve the original field type; add a new field/accessor if a different type is needed.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="field generic signature changed incompatibly",
                    remediation="Preserve the existing generic field type signature.",
                )
            )

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"field visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep field visibility at least '{old.visibility}'.",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="field changed between static and instance",
                    remediation="Preserve the static modifier on public/protected fields.",
                )
            )

        if "final" not in old.flags and "final" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_FIELD_MADE_FINAL",
                    symbol=old.display_name,
                    message="mutable public/protected field was made 'final'",
                    remediation="Keep the field non-final so existing callers writing to it do not fail.",
                )
            )

        if old.constant != "none" and new.constant != old.constant:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_CONSTANT_VALUE_CHANGED",
                    symbol=old.display_name,
                    message=f"compile-time constant value changed from {old.constant} to {new.constant}",
                    remediation="Never change the value of a public compile-time constant (callers inline it); introduce a new constant.",
                )
            )

        if old.enum_ordinal != "-" and new.enum_ordinal != old.enum_ordinal:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ENUM_ORDINAL_CHANGED",
                    symbol=old.display_name,
                    message=f"enum constant ordinal shifted from {old.enum_ordinal} to {new.enum_ordinal}",
                    remediation="Append new enum constants at the end of the enum declaration to preserve existing ordinals.",
                )
            )

        old_cubism = resolve_effective_field_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_field_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="field",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _check_record_components(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.record_components):
        old = baseline.record_components[key]
        if old.owner not in current.classes:
            continue
        new = current.record_components.get(key)
        if new is None:
            if compat_policy is not None and compat_policy.is_java_narrowing_exception(
                old.display_name, "record_component"
            ):
                continue
            accessor = baseline.methods.get((old.owner, old.name, f"(){old.descriptor}"))
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="record_component",
                baseline_annotations=old.annotations,
                fallback_owner_annotations=accessor.annotations if accessor is not None else None,
            )
            if allowed:
                continue
            message = f"record component '{old.name}' ({old.descriptor}) was removed or renamed"
            remediation = "Preserve existing record components in order; append new components at the end with a delegating constructor for the old signature."
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue
        if old.descriptor != new.descriptor or old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_TYPE_CHANGED",
                    symbol=old.display_name,
                    message=f"record component type changed from '{old.descriptor}' to '{new.descriptor}'",
                    remediation="Preserve existing record component types.",
                )
            )
        if old.index != new.index:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_RECORD_COMPONENT_REORDERED",
                    symbol=old.display_name,
                    message=f"record component moved from position {old.index} to {new.index}",
                    remediation="Keep existing record components in their original positional order and append new ones at the end.",
                )
            )

        old_cubism = resolve_effective_record_component_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_record_component_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="record_component",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _find_inherited_method(
    surface: JavaApiSurface,
    owner: str,
    name: str,
    descriptor: str,
) -> JavaMethodRecord | None:
    if name == "<init>":
        return None
    for parent in surface.supertypes_of(owner):
        candidate = surface.methods.get((parent, name, descriptor))
        if candidate is not None and "static" not in candidate.flags:
            return candidate
    return None


def _check_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for key in sorted(baseline.methods):
        old = baseline.methods[key]
        if old.owner not in current.classes:
            # Already reported as JAVA_TYPE_REMOVED (or retired with its owning type).
            continue
        new = current.methods.get(key)
        if new is None and "static" not in old.flags:
            new = _find_inherited_method(current, old.owner, old.name, old.descriptor)
        if new is None:
            kind = "constructor" if old.is_constructor else "method"
            if compat_policy is not None and compat_policy.is_java_narrowing_exception(
                old.display_name, kind
            ):
                continue
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind=kind,
                baseline_annotations=old.annotations,
            )
            if allowed:
                continue
            same_name = current.methods_by_owner_name(old.owner, old.name)
            if old.is_constructor:
                code = "JAVA_CONSTRUCTOR_REMOVED"
                detail = (
                    "constructor signature changed or was removed (existing overloads: "
                    + ", ".join(m.descriptor for m in same_name[:3])
                    + ")"
                    if same_name
                    else "public/protected constructor was removed"
                )
                remediation = (
                    "Keep a @Deprecated delegating constructor with the previous parameter types "
                    "forwarding to the new constructor."
                )
            elif same_name:
                code = "JAVA_METHOD_SIGNATURE_CHANGED"
                detail = (
                    f"method signature {old.descriptor} no longer exists "
                    f"(found overloads: {', '.join(m.descriptor for m in same_name[:3])})"
                )
                remediation = (
                    "Keep the previous method signature as a @Deprecated delegating overload "
                    "forwarding to the new signature."
                )
            else:
                code = "JAVA_METHOD_REMOVED"
                detail = "public/protected method was removed or renamed"
                remediation = (
                    "Restore the method or keep it as a @Deprecated delegating method "
                    "forwarding to the replacement."
                )
            if block_reason is not None:
                detail = f"{detail} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code=code,
                    symbol=old.display_name,
                    message=detail,
                    remediation=remediation,
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (mark @Deprecated if retiring).",
                )
            )

        if ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="member changed between static and instance",
                    remediation="Preserve the static modifier; add a new method if both forms are needed.",
                )
            )

        old_owner = baseline.classes[old.owner]
        if (
            "final" not in old.flags
            and "final" in new.flags
            and "final" not in old_owner.flags
            and "static" not in old.flags
            and not old.is_constructor
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_FINAL",
                    symbol=old.display_name,
                    message="overridable method on a non-final class was made 'final'",
                    remediation="Keep the method non-final so subclasses overriding it do not break.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete or default method was made 'abstract'",
                    remediation="Provide a concrete or default implementation.",
                )
            )

        if "varargs" in old.flags and "varargs" not in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_VARARGS_REMOVED",
                    symbol=old.display_name,
                    message="varargs modifier ('...') was removed from method parameter",
                    remediation="Restore varargs ('...') on the final array parameter.",
                )
            )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic method signature changed incompatibly",
                    remediation="Preserve the existing generic parameter/return signature or add a new method.",
                )
            )

        added_throws = sorted(set(new.throws) - set(old.throws))
        if added_throws:
            formatted = ", ".join(t.replace("/", ".") for t in added_throws)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_METHOD_THROWS_ADDED",
                    symbol=old.display_name,
                    message=f"added new declared exception(s) in throws clause: {formatted}",
                    remediation="Do not add checked exceptions to an existing method's throws clause; add a new overload instead.",
                )
            )

        if (
            old.annotation_default.startswith("annotation-default:value:")
            and new.annotation_default == "annotation-default:none"
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_DEFAULT_REMOVED",
                    symbol=old.display_name,
                    message="annotation member default value was removed",
                    remediation="Keep a default value on existing annotation members.",
                )
            )
        elif (
            old.annotation_default.startswith("annotation-default:value:")
            and new.annotation_default.startswith("annotation-default:value:")
            and old.annotation_default != new.annotation_default
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_DEFAULT_CHANGED",
                    symbol=old.display_name,
                    message=(
                        "annotation member default value changed from "
                        f"'{_format_annotation_default(old.annotation_default)}' to "
                        f"'{_format_annotation_default(new.annotation_default)}'"
                    ),
                    remediation=(
                        "Preserve the existing default value on public annotation members; "
                        "add a new annotation element or new annotation type if different default semantics are needed."
                    ),
                )
            )

        old_cubism = resolve_effective_method_cubism_availability(
            baseline, old.owner, old, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_method_cubism_availability(
            current, old.owner, new, reviewed_cubism_versions
        )
        owner_hierarchy_symbols = [
            current.classes[t].display_name
            for t in _collect_cubism_hierarchy_types(current, old.owner)
            if t in current.classes
        ]
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="constructor" if old.is_constructor else "method",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
            fallback_type_symbols=owner_hierarchy_symbols,
        )


def _has_accessible_constructor(surface: JavaApiSurface, class_name: str) -> bool:
    return any(
        m.is_constructor and m.visibility in ("public", "protected")
        for m in surface.methods_of(class_name)
    )


def _is_abstract_instance_method(method: JavaMethodRecord) -> bool:
    return (
        not method.is_constructor
        and "static" not in method.flags
        and "abstract" in method.flags
        and "default" not in method.flags
    )


def _unimplemented_abstract_methods(
    surface: JavaApiSurface, class_name: str
) -> dict[tuple[str, str], str]:
    """Return ``{(name, descriptor): declaring_owner}`` for abstract methods external implementors must implement."""
    if class_name not in surface.classes:
        return {}

    superclass_chain: list[str] = []
    seen_superclasses: set[str] = set()
    cursor = class_name
    while cursor in surface.classes and cursor not in seen_superclasses:
        seen_superclasses.add(cursor)
        superclass_chain.append(cursor)
        parent = surface.classes[cursor].super_name
        if not parent or parent == "-":
            break
        cursor = parent

    reachable_types: set[str] = set()
    stack: list[str] = [class_name]
    while stack:
        current_name = stack.pop()
        if current_name in reachable_types:
            continue
        cls = surface.classes.get(current_name)
        if cls is None:
            continue
        reachable_types.add(current_name)
        if cls.super_name and cls.super_name != "-" and cls.super_name not in reachable_types:
            stack.append(cls.super_name)
        for iface in cls.interfaces:
            if iface not in reachable_types:
                stack.append(iface)

    signatures: set[tuple[str, str]] = set()
    methods_by_type_sig: dict[tuple[str, str, str], JavaMethodRecord] = {}
    for type_name in reachable_types:
        for method in surface.methods_of(type_name):
            if method.is_constructor or "static" in method.flags:
                continue
            sig = (method.name, method.descriptor)
            signatures.add(sig)
            methods_by_type_sig[(type_name, method.name, method.descriptor)] = method

    unimplemented: dict[tuple[str, str], str] = {}
    reachable_interfaces = [t for t in reachable_types if "interface" in surface.classes[t].flags]
    iface_supertypes: dict[str, set[str]] = {
        t: surface.supertypes_of(t) for t in reachable_interfaces
    }

    for name, descriptor in sorted(signatures):
        resolved_in_class_chain = False
        for owner in superclass_chain:
            owner_method = methods_by_type_sig.get((owner, name, descriptor))
            if owner_method is None:
                continue
            resolved_in_class_chain = True
            if _is_abstract_instance_method(owner_method):
                unimplemented[(name, descriptor)] = owner
            break
        if resolved_in_class_chain:
            continue

        declaring_ifaces = [
            t for t in reachable_interfaces if (t, name, descriptor) in methods_by_type_sig
        ]
        if not declaring_ifaces:
            continue

        maximal_ifaces = [
            iface
            for iface in declaring_ifaces
            if not any(
                other != iface and iface in iface_supertypes[other] for other in declaring_ifaces
            )
        ]
        abstract_owners = sorted(
            iface
            for iface in maximal_ifaces
            if _is_abstract_instance_method(methods_by_type_sig[(iface, name, descriptor)])
        )
        if abstract_owners:
            unimplemented[(name, descriptor)] = abstract_owners[0]

    return unimplemented


def _check_added_abstract_methods(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
) -> None:
    for key in sorted(set(current.methods) - set(baseline.methods)):
        method = current.methods[key]
        old_owner = baseline.classes.get(method.owner)
        if old_owner is None or "annotation" not in old_owner.flags:
            continue
        if method.annotation_default == "annotation-default:none" and "abstract" in method.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_ANNOTATION_MEMBER_WITHOUT_DEFAULT",
                    symbol=method.display_name,
                    message="added new annotation element without a default value",
                    remediation="Provide a 'default' value on newly added annotation elements.",
                )
            )

    for class_name in sorted(baseline.classes):
        old_owner = baseline.classes[class_name]
        if class_name not in current.classes:
            continue
        if "annotation" in old_owner.flags or "sealed" in old_owner.flags:
            continue

        is_interface = "interface" in old_owner.flags
        is_extensible_class = (
            not is_interface
            and "final" not in old_owner.flags
            and "enum" not in old_owner.flags
            and "record" not in old_owner.flags
            and _has_accessible_constructor(baseline, old_owner.name)
        )
        if not is_interface and not is_extensible_class:
            continue

        old_abstract = _unimplemented_abstract_methods(baseline, class_name)
        new_abstract = _unimplemented_abstract_methods(current, class_name)
        for name, descriptor in sorted(set(new_abstract) - set(old_abstract)):
            declaring_owner = new_abstract[(name, descriptor)]
            if declaring_owner == class_name and (class_name, name, descriptor) in baseline.methods:
                # Direct concrete/default -> abstract transition is already reported as JAVA_METHOD_MADE_ABSTRACT.
                continue
            symbol = f"{old_owner.display_name}#{name}{descriptor}"
            via_suffix = (
                f" (inherited via supertype '{declaring_owner.replace('/', '.')}')"
                if declaring_owner != class_name
                else ""
            )
            if is_interface:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ABSTRACT_METHOD_ADDED",
                        symbol=symbol,
                        message=(
                            "added abstract method without 'default' implementation to existing "
                            f"non-sealed public interface{via_suffix}"
                        ),
                        remediation=(
                            "Provide a 'default' implementation on the interface method (or on "
                            "the introducing superinterface) so existing implementors remain "
                            "source- and binary-compatible."
                        ),
                    )
                )
            else:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ABSTRACT_METHOD_ADDED",
                        symbol=symbol,
                        message=(
                            "added abstract method to existing extensible public/protected "
                            f"class{via_suffix}"
                        ),
                        remediation=(
                            "Provide a concrete or default implementation instead of an "
                            "unimplemented abstract method so existing subclasses do not break."
                        ),
                    )
                )


def format_violations(violations: Iterable[CompatibilityViolation]) -> str:
    """Format a sequence of compatibility violations into newline-separated diagnostic text."""
    return "\n".join(v.format_line() for v in violations)
