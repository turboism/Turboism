"""Top-level Java SDK compatibility checker, deprecation lifecycle, and class-level rules."""

from __future__ import annotations

import sys
from collections.abc import Iterable
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.versions import cubism_version_key

from sdk_api_compat_java_availability import (
    _RetirementContext,
    _deprecation_window_elapsed,
    _parse_semver,
    _record_cubism_narrowing_if_any,
    resolve_effective_class_cubism_availability,
)
from sdk_api_compat_java_members import (
    _check_added_abstract_methods,
    _check_fields,
    _check_methods,
    _check_record_components,
)
from sdk_api_compat_java_models import (
    MIN_DEPRECATION_MINOR_WINDOW,
    RETENTION_POLICY_RANK,
    TYPE_KIND_FLAGS,
    VISIBILITY_RANK,
    CompatibilityViolation,
    CompatPolicy,
    JavaApiSurface,
    JavaClassRecord,
    RetirementManifest,
)
from sdk_api_compat_java_parse import (
    parse_deprecated_annotation,
    parse_retention_policy_annotation,
    parse_target_annotation,
)

def check_java_compatibility(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    *,
    current_version: str | None = None,
    baseline_version: str | None = None,
    retirements: RetirementManifest | None = None,
    plugins_dir: Path | None = None,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: Iterable[str] | None = None,
) -> list[CompatibilityViolation]:
    """Compare ``baseline`` against ``current`` and return all breaking-change violations."""
    violations: list[CompatibilityViolation] = []
    reviewed_versions = (
        tuple(sorted(set(reviewed_cubism_versions), key=cubism_version_key))
        if reviewed_cubism_versions is not None
        else ()
    )
    retirement_ctx = _RetirementContext(
        manifest=retirements,
        current_version=current_version,
        baseline_version=baseline_version,
        plugins_dir=plugins_dir,
        plugin_source_cache={},
    )
    _check_classes(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_fields(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_record_components(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_methods(
        baseline,
        current,
        violations,
        retirement_ctx,
        compat_policy=compat_policy,
        reviewed_cubism_versions=reviewed_versions,
    )
    _check_added_abstract_methods(baseline, current, violations)
    _check_deprecation_lifecycle(baseline, current, violations, current_version=current_version)
    return violations


def _check_deprecation_lifecycle(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    *,
    current_version: str | None = None,
) -> None:
    cur_ver = _parse_semver(current_version) if current_version else None
    suggested_since = current_version if cur_ver is not None else "0.71.0"

    entries: list[tuple[str, str, str | None]] = []
    for name in sorted(current.classes):
        cls = current.classes[name]
        old_cls = baseline.classes.get(name)
        entries.append(
            (
                cls.display_name,
                cls.annotations,
                old_cls.annotations if old_cls is not None else None,
            )
        )
    for key in sorted(current.fields):
        fld = current.fields[key]
        old_fld = baseline.fields.get(key)
        entries.append(
            (
                fld.display_name,
                fld.annotations,
                old_fld.annotations if old_fld is not None else None,
            )
        )
    for key in sorted(current.record_components):
        comp = current.record_components[key]
        old_comp = baseline.record_components.get(key)
        entries.append(
            (
                comp.display_name,
                comp.annotations,
                old_comp.annotations if old_comp is not None else None,
            )
        )
    for method_key in sorted(current.methods):
        meth = current.methods[method_key]
        old_meth = baseline.methods.get(method_key)
        entries.append(
            (
                meth.display_name,
                meth.annotations,
                old_meth.annotations if old_meth is not None else None,
            )
        )

    for symbol, new_annotations, old_annotations in entries:
        new_dep = parse_deprecated_annotation(new_annotations)
        if new_dep is None:
            continue
        since_ver = _parse_semver(new_dep.since) if new_dep.since else None
        if not new_dep.since:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_MISSING_SINCE",
                    symbol=symbol,
                    message="@Deprecated annotation is missing a required 'since' SemVer attribute",
                    remediation=(
                        f'Declare @Deprecated(since = "{suggested_since}") and document the replacement '
                        "in the @deprecated Javadoc tag."
                    ),
                )
            )
        elif since_ver is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_DEPRECATED_INVALID_SINCE",
                    symbol=symbol,
                    message=f"@Deprecated(since = {new_dep.since!r}) is not a valid MAJOR.MINOR.PATCH SemVer version",
                    remediation=f'Use a canonical SemVer version such as @Deprecated(since = "{suggested_since}").',
                )
            )

        if not new_dep.for_removal:
            continue
        old_dep = (
            parse_deprecated_annotation(old_annotations) if old_annotations is not None else None
        )
        if old_dep is not None and old_dep.for_removal:
            continue
        if old_dep is None:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        "marked @Deprecated(forRemoval = true) without first shipping a non-removal "
                        "@Deprecated(since = ...) release"
                    ),
                    remediation=(
                        f'First deprecate with @Deprecated(since = "{suggested_since}") (forRemoval = false) '
                        f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) before promoting to forRemoval = true."
                    ),
                )
            )
        elif (
            cur_ver is not None
            and since_ver is not None
            and not _deprecation_window_elapsed(since_ver, cur_ver)
        ):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_PREMATURE_FOR_REMOVAL",
                    symbol=symbol,
                    message=(
                        f"promoted to @Deprecated(forRemoval = true) in {current_version} before completing "
                        f"the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release deprecation window since {new_dep.since}"
                    ),
                    remediation=(
                        f'Keep @Deprecated(since = "{new_dep.since}") without forRemoval = true until at least '
                        f"{MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after {new_dep.since}."
                    ),
                )
            )


def _enclosing_retired_type_annotations(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    class_name: str,
    retirement_ctx: _RetirementContext,
) -> str | None:
    if "$" not in class_name or retirement_ctx.manifest is None:
        return None
    enclosing_name = class_name.rsplit("$", 1)[0]
    if enclosing_name in current.classes:
        return None
    enclosing = baseline.classes.get(enclosing_name)
    if enclosing is None:
        return None
    if retirement_ctx.manifest.find(enclosing.display_name, "type") is None:
        return None
    return enclosing.annotations


def _check_classes(
    baseline: JavaApiSurface,
    current: JavaApiSurface,
    violations: list[CompatibilityViolation],
    retirement_ctx: _RetirementContext,
    *,
    compat_policy: CompatPolicy | None = None,
    reviewed_cubism_versions: tuple[str, ...] = (),
) -> None:
    for name in sorted(baseline.classes):
        old = baseline.classes[name]
        new = current.classes.get(name)
        if new is None:
            allowed, block_reason, block_remediation = retirement_ctx.evaluate(
                symbol=old.display_name,
                kind="type",
                baseline_annotations=old.annotations,
                fallback_owner_annotations=_enclosing_retired_type_annotations(
                    baseline, current, name, retirement_ctx
                ),
            )
            if allowed:
                continue
            message = "public/protected SDK type was removed or renamed"
            remediation = (
                "Restore the type or keep it as a @Deprecated backward-compatible shim/delegate "
                "so third-party plugins continue to link and compile."
            )
            if block_reason is not None:
                message = f"{message} ({block_reason})"
                remediation = block_remediation or remediation
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_REMOVED",
                    symbol=old.display_name,
                    message=message,
                    remediation=remediation,
                )
            )
            continue

        if VISIBILITY_RANK[new.visibility] < VISIBILITY_RANK[old.visibility]:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_VISIBILITY_NARROWED",
                    symbol=old.display_name,
                    message=f"type visibility narrowed from '{old.visibility}' to '{new.visibility}'",
                    remediation=f"Keep visibility at least '{old.visibility}' (deprecate if retiring).",
                )
            )

        old_kind = old.flags & TYPE_KIND_FLAGS
        if not old_kind and old.super_name == "java/lang/Record":
            old_kind = frozenset({"record"})
        new_kind = new.flags & TYPE_KIND_FLAGS
        if not new_kind and new.super_name == "java/lang/Record":
            new_kind = frozenset({"record"})
        if old_kind != new_kind:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_KIND_CHANGED",
                    symbol=old.display_name,
                    message=f"type kind changed from {sorted(old_kind) or ['class']} to {sorted(new_kind) or ['class']}",
                    remediation="Preserve the original type kind; introduce a new type instead of changing class/interface/enum/record/annotation kind.",
                )
            )

        if "final" not in old.flags and "final" in new.flags and "sealed" not in old.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_FINAL",
                    symbol=old.display_name,
                    message="non-final SDK class was made 'final', breaking external subclasses",
                    remediation="Remove 'final' or introduce a new final replacement type.",
                )
            )

        if "abstract" not in old.flags and "abstract" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_ABSTRACT",
                    symbol=old.display_name,
                    message="concrete SDK class was made 'abstract', breaking direct instantiation",
                    remediation="Keep the class concrete or provide a compatible replacement type.",
                )
            )

        if "sealed" not in old.flags and "sealed" in new.flags:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_MADE_SEALED",
                    symbol=old.display_name,
                    message="non-sealed SDK type was made 'sealed', breaking external implementations/subclasses",
                    remediation="Keep the type unsealed so existing third-party implementors remain valid.",
                )
            )

        if "$" in name and ("static" in old.flags) != ("static" in new.flags):
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_NESTED_STATIC_CHANGED",
                    symbol=old.display_name,
                    message="nested type changed between static and non-static",
                    remediation="Preserve the static modifier on public/protected nested types.",
                )
            )

        if old.super_name != new.super_name:
            # Inserting an intermediate superclass that still extends old.super_name is compatible.
            if old.super_name not in current.superclasses_of(name):
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_SUPERTYPE_CHANGED",
                        symbol=old.display_name,
                        message=f"superclass changed from '{old.super_name.replace('/', '.')}' to '{new.super_name.replace('/', '.')}'",
                        remediation="Preserve the previous superclass in the inheritance chain.",
                    )
                )

        new_supertypes = current.supertypes_of(name)
        removed_ifaces = [iface for iface in old.interfaces if iface not in new_supertypes]
        if removed_ifaces:
            formatted = ", ".join(i.replace("/", ".") for i in removed_ifaces)
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_INTERFACE_REMOVED",
                    symbol=old.display_name,
                    message=f"no longer implements/extends required interface(s): {formatted}",
                    remediation="Keep implementing/extending all previously exposed interfaces.",
                )
            )

        if "sealed" in old.flags and "sealed" in new.flags:
            removed_permitted = sorted(set(old.permitted) - set(new.permitted))
            if removed_permitted:
                formatted = ", ".join(p.replace("/", ".") for p in removed_permitted)
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_PERMITTED_SUBCLASS_REMOVED",
                        symbol=old.display_name,
                        message=f"sealed type removed permitted subclass(es): {formatted}",
                        remediation="Keep previously permitted subclasses in the permits clause.",
                    )
                )
            added_permitted = sorted(set(new.permitted) - set(old.permitted))
            if added_permitted and not (
                compat_policy is not None
                and compat_policy.is_extensible_sealed_type(old.display_name)
            ):
                formatted = ", ".join(p.replace("/", ".") for p in added_permitted)
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_PERMITTED_SUBCLASS_ADDED",
                        symbol=old.display_name,
                        message=(
                            f"sealed type added new permitted subclass(es): {formatted} "
                            "(breaks exhaustive Java 21+ pattern-matching switch without default)"
                        ),
                        remediation=(
                            "Avoid adding new permitted subclasses to closed sealed types, or "
                            "explicitly register this type with an audit rationale under "
                            "'extensible_sealed_types' in sdk/api-contracts/compat-policy.json "
                            "(callers must include a default branch in switch)."
                        ),
                    )
                )

        if "annotation" in old.flags and "annotation" in new.flags:
            old_targets = parse_target_annotation(old.annotations)
            new_targets = parse_target_annotation(new.annotations)
            if old_targets is None and new_targets is not None:
                formatted_new = ", ".join(sorted(new_targets)) or "<none>"
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ANNOTATION_TARGET_NARROWED",
                        symbol=old.display_name,
                        message=(
                            f"@Target narrowed from unrestricted (no @Target) to [{formatted_new}]"
                        ),
                        remediation=(
                            "Keep all previously allowed @Target element types; "
                            "introduce a new annotation type if stricter placement is required."
                        ),
                    )
                )
            elif old_targets is not None and new_targets is not None:
                removed_targets = sorted(old_targets - new_targets)
                if removed_targets:
                    violations.append(
                        CompatibilityViolation(
                            surface="java",
                            code="JAVA_ANNOTATION_TARGET_NARROWED",
                            symbol=old.display_name,
                            message=(
                                "@Target narrowed by removing allowed element type(s): "
                                f"{', '.join(removed_targets)}"
                            ),
                            remediation=(
                                "Preserve all previously allowed @Target element types so existing "
                                "plugin usages remain source-compatible."
                            ),
                        )
                    )

            old_retention = parse_retention_policy_annotation(old.annotations)
            new_retention = parse_retention_policy_annotation(new.annotations)
            if RETENTION_POLICY_RANK[new_retention] < RETENTION_POLICY_RANK[old_retention]:
                violations.append(
                    CompatibilityViolation(
                        surface="java",
                        code="JAVA_ANNOTATION_RETENTION_DOWNGRADED",
                        symbol=old.display_name,
                        message=(
                            f"@Retention downgraded from '{old_retention}' to '{new_retention}'"
                        ),
                        remediation=(
                            f"Keep @Retention at least '{old_retention}' so bytecode/runtime "
                            "consumers continue to observe the annotation."
                        ),
                    )
                )

        old_cubism = resolve_effective_class_cubism_availability(
            baseline, name, reviewed_cubism_versions
        )
        new_cubism = resolve_effective_class_cubism_availability(
            current, name, reviewed_cubism_versions
        )
        _record_cubism_narrowing_if_any(
            symbol=old.display_name,
            kind="type",
            old_avail=old_cubism,
            new_avail=new_cubism,
            compat_policy=compat_policy,
            violations=violations,
        )

        if old.signature != new.signature:
            violations.append(
                CompatibilityViolation(
                    surface="java",
                    code="JAVA_TYPE_GENERIC_SIGNATURE_CHANGED",
                    symbol=old.display_name,
                    message="generic type signature changed incompatibly",
                    remediation="Preserve the existing generic type parameters and bounds on the public type.",
                )
            )
