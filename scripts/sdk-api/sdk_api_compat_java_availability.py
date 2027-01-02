"""Effective Cubism version availability resolution, semver helpers, and retirement context."""

from __future__ import annotations

import sys
from collections.abc import Iterable
from dataclasses import dataclass
from pathlib import Path

_SCRIPTS_PATH = next(
    (p for p in Path(__file__).resolve().parents if (p / "turboism_dev").is_dir()),
    None,
)
if _SCRIPTS_PATH is None:
    raise ValueError(f"no scripts/turboism_dev directory above {Path(__file__).resolve()}")
_SCRIPTS_DIR = str(_SCRIPTS_PATH)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from sdk_api_compat_java_models import (
    MIN_DEPRECATION_MINOR_WINDOW,
    CompatibilityViolation,
    CompatPolicy,
    CubismEditorInfo,
    CubismNarrowingExceptionEntry,
    EffectiveCubismAvailability,
    JavaApiSurface,
    JavaFieldRecord,
    JavaMethodRecord,
    JavaRecordComponentRecord,
    RetirementManifest,
    _deprecation_window_elapsed,
    _parse_semver,
)
from sdk_api_compat_java_parse import parse_cubism_editor_annotation, parse_deprecated_annotation
from sdk_api_compat_java_policy import find_plugin_callers
from turboism_dev.versions import cubism_version_key


def _lexical_enclosing_types(class_name: str) -> tuple[str, ...]:
    if "$" not in class_name:
        return ()
    parts = class_name.split("$")
    return tuple("$".join(parts[:i]) for i in range(1, len(parts)))


def _collect_cubism_hierarchy_types(surface: JavaApiSurface, class_name: str) -> list[str]:
    """Collect ``class_name``, its lexically enclosing types, superclasses, and transitive superinterfaces."""
    visited: set[str] = set()
    ordered: list[str] = []

    def _visit(name: str) -> None:
        if name in visited:
            return
        visited.add(name)
        for enclosing in _lexical_enclosing_types(name):
            _visit(enclosing)
        cls = surface.classes.get(name)
        if cls is not None:
            if cls.super_name and cls.super_name != "-":
                _visit(cls.super_name)
            for iface in cls.interfaces:
                _visit(iface)
            ordered.append(name)

    _visit(class_name)
    return ordered


def _collect_class_cubism_declarations(
    surface: JavaApiSurface, class_name: str
) -> list[CubismEditorInfo]:
    declarations: list[CubismEditorInfo] = []
    for type_name in _collect_cubism_hierarchy_types(surface, class_name):
        cls = surface.classes.get(type_name)
        if cls is None:
            continue
        info = parse_cubism_editor_annotation(cls.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    return declarations


def _collect_method_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    method: JavaMethodRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    if method.is_constructor:
        info = parse_cubism_editor_annotation(method.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
        return declarations
    seen_method_owners: set[str] = set()
    for type_name in _collect_cubism_hierarchy_types(surface, owner_name):
        if type_name in seen_method_owners:
            continue
        seen_method_owners.add(type_name)
        candidate = surface.methods.get((type_name, method.name, method.descriptor))
        if candidate is None:
            continue
        info = parse_cubism_editor_annotation(candidate.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    if method.owner not in seen_method_owners:
        info = parse_cubism_editor_annotation(method.annotations)
        if info is not None and info.is_restrictive:
            declarations.append(info)
    return declarations


def _collect_field_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    field: JavaFieldRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    info = parse_cubism_editor_annotation(field.annotations)
    if info is not None and info.is_restrictive:
        declarations.append(info)
    return declarations


def _collect_record_component_cubism_declarations(
    surface: JavaApiSurface,
    owner_name: str,
    component: JavaRecordComponentRecord,
) -> list[CubismEditorInfo]:
    declarations = _collect_class_cubism_declarations(surface, owner_name)
    info = parse_cubism_editor_annotation(component.annotations)
    if info is not None and info.is_restrictive:
        declarations.append(info)
    return declarations


def resolve_effective_cubism_availability(
    declarations: Iterable[CubismEditorInfo],
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Intersect restrictive ``@CubismEditor`` declarations into effective availability."""
    reviewed = tuple(sorted(set(reviewed_versions), key=cubism_version_key))
    restrictive = [d for d in declarations if d.is_restrictive]
    if not restrictive:
        return EffectiveCubismAvailability(
            supported_reviewed=frozenset(reviewed),
            is_exact=False,
            exact_versions=frozenset(),
            lower_bound=None,
            upper_bound=None,
            excluded=frozenset(),
            is_empty=False,
        )

    is_exact = False
    exact_set: set[str] | None = None
    lower_bound: str | None = None
    upper_bound: str | None = None
    excluded: set[str] = set()

    for decl in restrictive:
        excluded.update(decl.exclude)
        if decl.value:
            is_exact = True
            decl_values = set(decl.value)
            exact_set = decl_values if exact_set is None else (exact_set & decl_values)
        if decl.from_version:
            if lower_bound is None or cubism_version_key(decl.from_version) > cubism_version_key(
                lower_bound
            ):
                lower_bound = decl.from_version
        if decl.to_version:
            if upper_bound is None or cubism_version_key(decl.to_version) < cubism_version_key(
                upper_bound
            ):
                upper_bound = decl.to_version

    if is_exact:
        assert exact_set is not None
        filtered_exact = {
            v
            for v in exact_set
            if v not in excluded
            and (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
            and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
        }
        supported_reviewed = frozenset(v for v in reviewed if v in filtered_exact)
        return EffectiveCubismAvailability(
            supported_reviewed=supported_reviewed,
            is_exact=True,
            exact_versions=frozenset(filtered_exact),
            lower_bound=None,
            upper_bound=None,
            excluded=frozenset(),
            is_empty=not filtered_exact,
        )

    if (
        lower_bound is not None
        and upper_bound is not None
        and cubism_version_key(lower_bound) > cubism_version_key(upper_bound)
    ):
        return EffectiveCubismAvailability(
            supported_reviewed=frozenset(),
            is_exact=False,
            exact_versions=frozenset(),
            lower_bound=lower_bound,
            upper_bound=upper_bound,
            excluded=frozenset(),
            is_empty=True,
        )

    active_excludes = frozenset(
        v
        for v in excluded
        if (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
        and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
    )
    supported_reviewed = frozenset(
        v
        for v in reviewed
        if v not in active_excludes
        and (lower_bound is None or cubism_version_key(v) >= cubism_version_key(lower_bound))
        and (upper_bound is None or cubism_version_key(v) <= cubism_version_key(upper_bound))
    )
    return EffectiveCubismAvailability(
        supported_reviewed=supported_reviewed,
        is_exact=False,
        exact_versions=frozenset(),
        lower_bound=lower_bound,
        upper_bound=upper_bound,
        excluded=active_excludes,
        is_empty=False,
    )


def resolve_effective_class_cubism_availability(
    surface: JavaApiSurface,
    class_name: str,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Resolve effective ``@CubismEditor`` availability for *class_name*."""
    return resolve_effective_cubism_availability(
        _collect_class_cubism_declarations(surface, class_name),
        reviewed_versions,
    )


def resolve_effective_method_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    method: JavaMethodRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Resolve effective ``@CubismEditor`` availability for *method* on *owner_name*."""
    return resolve_effective_cubism_availability(
        _collect_method_cubism_declarations(surface, owner_name, method),
        reviewed_versions,
    )


def resolve_effective_field_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    field: JavaFieldRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Resolve effective ``@CubismEditor`` availability for *field* on *owner_name*."""
    return resolve_effective_cubism_availability(
        _collect_field_cubism_declarations(surface, owner_name, field),
        reviewed_versions,
    )


def resolve_effective_record_component_cubism_availability(
    surface: JavaApiSurface,
    owner_name: str,
    component: JavaRecordComponentRecord,
    reviewed_versions: Iterable[str] = (),
) -> EffectiveCubismAvailability:
    """Resolve effective ``@CubismEditor`` availability for *component* on *owner_name*."""
    return resolve_effective_cubism_availability(
        _collect_record_component_cubism_declarations(surface, owner_name, component),
        reviewed_versions,
    )


def _compare_cubism_availability(
    old: EffectiveCubismAvailability,
    new: EffectiveCubismAvailability,
) -> tuple[list[str], list[str], list[str]]:
    """Return ``(lost_reviewed, lost_unreviewed_versions, bound_narrowings)``."""
    if old.is_empty:
        return [], [], []

    lost_reviewed = sorted(old.supported_reviewed - new.supported_reviewed, key=cubism_version_key)
    lost_exact_unreviewed: set[str] = set()
    bound_narrowings: list[str] = []

    if old.is_exact:
        for version in old.exact_versions:
            if not new.permits_version(version) and version not in old.supported_reviewed:
                lost_exact_unreviewed.add(version)
        return (
            lost_reviewed,
            sorted(lost_exact_unreviewed, key=cubism_version_key),
            bound_narrowings,
        )

    # old is a range (possibly unbounded on one or both ends).
    if new.is_empty:
        bound_narrowings.append("effective supported range became empty")
        return lost_reviewed, [], bound_narrowings

    if new.is_exact:
        bound_narrowings.append(
            "range/unrestricted declaration was narrowed to an exact value list"
        )
        return lost_reviewed, [], bound_narrowings

    # Both old and new are non-empty ranges.
    if old.lower_bound is None and new.lower_bound is not None:
        bound_narrowings.append(f"lower bound narrowed from unbounded to from='{new.lower_bound}'")
    elif (
        old.lower_bound is not None
        and new.lower_bound is not None
        and cubism_version_key(new.lower_bound) > cubism_version_key(old.lower_bound)
    ):
        bound_narrowings.append(
            f"lower bound raised from from='{old.lower_bound}' to from='{new.lower_bound}'"
        )

    if old.upper_bound is None and new.upper_bound is not None:
        bound_narrowings.append(f"upper bound narrowed from unbounded to to='{new.upper_bound}'")
    elif (
        old.upper_bound is not None
        and new.upper_bound is not None
        and cubism_version_key(new.upper_bound) < cubism_version_key(old.upper_bound)
    ):
        bound_narrowings.append(
            f"upper bound lowered from to='{old.upper_bound}' to to='{new.upper_bound}'"
        )

    added_unreviewed_excludes = sorted(
        (v for v in new.excluded if old.permits_version(v) and v not in old.supported_reviewed),
        key=cubism_version_key,
    )
    return lost_reviewed, added_unreviewed_excludes, bound_narrowings


def _is_cubism_narrowing_exempted(
    compat_policy: CompatPolicy | None,
    *,
    symbol: str,
    kind: str,
    lost_reviewed: list[str],
    lost_unreviewed: list[str],
    bound_narrowings: list[str],
    fallback_type_symbols: Iterable[str] = (),
) -> bool:
    if compat_policy is None:
        return False
    all_lost = set(lost_reviewed) | set(lost_unreviewed)
    has_bound_narrowing = bool(bound_narrowings)

    def _entry_covers(entry: CubismNarrowingExceptionEntry | None) -> bool:
        if entry is None:
            return False
        if not all_lost.issubset(entry.removed_versions):
            return False
        if has_bound_narrowing and not entry.allow_bound_narrowing and not all_lost:
            return False
        return True

    if _entry_covers(compat_policy.find_cubism_narrowing_exception(symbol, kind)):
        return True
    for type_symbol in fallback_type_symbols:
        if _entry_covers(compat_policy.find_cubism_narrowing_exception(type_symbol, "type")):
            return True
    return False


def _record_cubism_narrowing_if_any(
    *,
    symbol: str,
    kind: str,
    old_avail: EffectiveCubismAvailability,
    new_avail: EffectiveCubismAvailability,
    compat_policy: CompatPolicy | None,
    violations: list[CompatibilityViolation],
    fallback_type_symbols: Iterable[str] = (),
) -> None:
    lost_reviewed, lost_unreviewed, bound_narrowings = _compare_cubism_availability(
        old_avail, new_avail
    )
    if not lost_reviewed and not lost_unreviewed and not bound_narrowings:
        return
    if _is_cubism_narrowing_exempted(
        compat_policy,
        symbol=symbol,
        kind=kind,
        lost_reviewed=lost_reviewed,
        lost_unreviewed=lost_unreviewed,
        bound_narrowings=bound_narrowings,
        fallback_type_symbols=fallback_type_symbols,
    ):
        return

    details: list[str] = []
    if lost_reviewed:
        details.append(f"removed reviewed Cubism Editor version(s): {', '.join(lost_reviewed)}")
    if lost_unreviewed:
        details.append(f"newly excluded version(s): {', '.join(lost_unreviewed)}")
    if bound_narrowings:
        details.append("; ".join(bound_narrowings))
    violations.append(
        CompatibilityViolation(
            surface="java",
            code="JAVA_CUBISM_VERSION_SUPPORT_NARROWED",
            symbol=symbol,
            message=f"@CubismEditor effective support narrowed ({'; '.join(details)})",
            remediation=(
                "Preserve compatibility with previously supported Cubism Editor versions "
                "(e.g. provide a fallback/degraded path for older hosts), or register an audited "
                "exception with rationale in sdk/api-contracts/compat-policy.json for a major-version "
                "or baseline-correction change."
            ),
        )
    )


@dataclass
class _RetirementContext:
    manifest: RetirementManifest | None
    current_version: str | None
    baseline_version: str | None
    plugins_dir: Path | None
    plugin_source_cache: dict[Path, str]

    def evaluate(
        self,
        *,
        symbol: str,
        kind: str,
        baseline_annotations: str,
        fallback_owner_annotations: str | None = None,
    ) -> tuple[bool, str | None, str | None]:
        """Return ``(allowed, block_reason, block_remediation)`` for a removed symbol."""
        if self.manifest is None:
            return False, None, None
        entry = self.manifest.find(symbol, kind)
        if entry is None:
            return False, None, None

        cur_ver = _parse_semver(self.current_version) if self.current_version else None
        base_ver = _parse_semver(self.baseline_version) if self.baseline_version else None
        if cur_ver is None or base_ver is None:
            return (
                False,
                (
                    f"retirement entry targets major {entry.remove_in_major}, but current version "
                    f"({self.current_version!r}) or baseline version ({self.baseline_version!r}) "
                    "is not a valid SemVer version"
                ),
                (
                    "Provide valid SemVer current and baseline versions and only remove retired "
                    f"symbols when crossing into major >= {entry.remove_in_major}."
                ),
            )

        if cur_ver[0] < entry.remove_in_major or cur_ver[0] <= base_ver[0]:
            return (
                False,
                (
                    f"retirement entry targets major {entry.remove_in_major}, but current version "
                    f"{self.current_version} has not crossed a major version boundary from "
                    f"baseline {self.baseline_version}"
                ),
                (
                    "Keep the @Deprecated symbol intact in the current major line; removal is "
                    f"only permitted when current major >= {entry.remove_in_major} and > baseline major "
                    f"({base_ver[0]})."
                ),
            )

        dep = parse_deprecated_annotation(baseline_annotations)
        if (dep is None or not dep.for_removal) and fallback_owner_annotations is not None:
            owner_dep = parse_deprecated_annotation(fallback_owner_annotations)
            if owner_dep is not None and owner_dep.for_removal:
                dep = owner_dep

        if dep is None or not dep.for_removal:
            return (
                False,
                (
                    "retirement entry blocked because the baseline symbol is not marked "
                    "@Deprecated(since = ..., forRemoval = true)"
                ),
                (
                    "First ship a baseline with @Deprecated(since = ..., forRemoval = true) "
                    f"and wait at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) before retiring."
                ),
            )

        since_ver = _parse_semver(dep.since) if dep.since else None
        if since_ver is None or not _deprecation_window_elapsed(
            since_ver, cur_ver, MIN_DEPRECATION_MINOR_WINDOW
        ):
            return (
                False,
                (
                    f"retirement entry blocked because the minimum {MIN_DEPRECATION_MINOR_WINDOW}-minor-release "
                    f"deprecation window since {dep.since!r} has not elapsed for {self.current_version}"
                ),
                (
                    f"Wait until at least {MIN_DEPRECATION_MINOR_WINDOW} minor release(s) after "
                    f"a valid @Deprecated(since = ...) version before retiring."
                ),
            )

        if (
            entry.check_plugin_callers
            and self.plugins_dir is not None
            and self.plugins_dir.is_dir()
        ):
            callers = find_plugin_callers(
                self.plugins_dir,
                entry,
                _cache=self.plugin_source_cache,
            )
            if callers:
                preview = ", ".join(callers[:5])
                if len(callers) > 5:
                    preview += f" (+{len(callers) - 5} more)"
                return (
                    False,
                    f"retirement entry blocked because residual callers remain in plugins/: {preview}",
                    (
                        f"Migrate all in-repo plugin callers to {entry.replacement} before removing "
                        f"{symbol}."
                    ),
                )

        return True, None, None
