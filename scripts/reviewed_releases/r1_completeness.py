"""R1 completeness checks for reviewed Cubism releases."""

from __future__ import annotations

import json
import re
from pathlib import Path

import generate_reviewed_releases as generated
from materialize_verification_records import render_records
from reviewed_releases.common import (
    COMPACT_LITERAL,
    COMPACT_TOKEN,
    HOST_TASKS,
    RELEASES,
    TARGET_CLASSES_DIR,
    ReleaseCheckError,
    admitted_versions,
    compact_to_dotted,
    facade_attr,
    parse_dotted,
    read_source,
)
from reviewed_releases.r2_monotonicity import r2_range_versions
from turboism_dev import class_pins
from turboism_dev.family_records import resolve_family_records
from turboism_dev.java_source import strip_java_comments as strip_comments
from turboism_dev.json_io import read_json

r1_CANONICAL = "reviewed-releases.json"
r1_RELEASES = RELEASES
r1_REVIEWED_HOST_ARTIFACTS = Path(
    "runtime/src/main/java/dev/turboism/mapping/verification/contract/ReviewedHostArtifacts.java"
)
r1_COMPATIBILITY_CATALOG = Path("scripts/verification-sources/families/compatibility-catalog.json")
r1_AVAILABILITY_POLICY = Path(
    "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy/CubismEditorAvailabilityPolicy.java"
)
r1_HOST_VALIDATION_TASKS = HOST_TASKS
r1_HOST_VALIDATION_PY = Path("scripts/preview/host_validation.py")
r1_INDEX_MD = Path("compatibility/cubism/index.md")
r1_TARGET_CLASSES_DIR = TARGET_CLASSES_DIR
r1_PROBE_CLOSE_ROUTES = (
    Path(
        "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/"
        "WindowsParameterValidationProbe.java"
    ),
    Path(
        "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/"
        "WindowsRecentPreviewValidationProbe.java"
    ),
    Path(
        "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/"
        "WindowsHistoryNativeUiHostClose.java"
    ),
)
r1_CLOSE_ROUTE_SHARED = Path(
    "testing/integration-tests/src/test/java/dev/turboism/tests/plugin/"
    "WindowsHistoryNativeUiHostClose.java"
)
r1_CLOSE_ROUTE_SWITCH = re.compile(
    r"hostCloseRoute\(final String hostVersion\).*?switch \(hostVersion\) \{(.*?)\};",
    re.DOTALL,
)
# A probe may delegate to the reviewed mapping instead of restating the switch. The delegation
# target must still own the switch, so the admitted set keeps one reviewed statement.
r1_CLOSE_ROUTE_DELEGATION = re.compile(r"\bWindowsHistoryNativeUiHostClose\.hostCloseRoute\(")


r1_RECORD_FILENAME = re.compile(r'"cubism-(\d+\.\d+\.\d+)-[^"]+\.json"')
r1_INDEX_VERSION = re.compile(r"\b5\.\d{1,2}\.\d{2}\b")


r1_CompletenessError = ReleaseCheckError


def r1_reviewed_host_artifacts(root: Path) -> tuple[set[str], list[str]]:
    """Load canonical reviewed versions and verify generated release artifacts match."""
    try:
        versions = admitted_versions(root)
        return versions, generated.check(root)
    except (ValueError, OSError) as exc:
        raise r1_CompletenessError(str(exc)) from exc


def r1_compatibility_catalog(root: Path) -> set[str]:
    """Extract the Cubism version set listed in the compatibility catalog family."""
    try:
        document = json.loads(read_source(root, r1_COMPATIBILITY_CATALOG))
    except json.JSONDecodeError as exc:
        raise r1_CompletenessError(f"{r1_COMPATIBILITY_CATALOG}: invalid JSON: {exc}") from exc
    try:
        records = resolve_family_records(document, root=root)
    except (OSError, ValueError) as exc:
        raise r1_CompletenessError(f"{r1_COMPATIBILITY_CATALOG}: {exc}") from exc
    if not records:
        raise r1_CompletenessError(f"{r1_COMPATIBILITY_CATALOG}: records list not found")
    versions = set()
    for entry in records:
        match = re.fullmatch(r"cubism-(5\.\d{1,2}\.\d{2})-[^.]+\.json", str(entry))
        if match:
            versions.add(match.group(1))
    return versions


def r1_derived_consumers(root: Path) -> list[str]:
    """Reject a stale consumer that stops using the generated table."""
    expected = {
        r1_AVAILABILITY_POLICY: "REVIEWED_VERSIONS = ReviewedReleaseTable.versions()",
        Path(
            "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy/ReviewedCubismReleases.java"
        ): "ReviewedReleaseTable.find(version)",
        Path(
            "runtime/src/main/java/dev/turboism/mapping/verification/contract/CorePublicApiTrustRoots.java"
        ): "ReviewedReleaseTable.find(profile)",
        Path(
            "runtime/src/main/java/dev/turboism/adapter/cubism/core/CoreVersionExpectation.java"
        ): "ReviewedReleaseTable.find(profile)",
        r1_HOST_VALIDATION_PY: "reviewed_host_artifacts.load()",
    }
    return [
        f"{path}: must derive reviewed versions from the table"
        for path, expression in expected.items()
        if expression not in read_source(root, path)
    ]


def r1_materialized_record_versions(root: Path) -> set[str]:
    """Return Cubism versions present in materialized verification record filenames."""
    return {
        v
        for path in (root / "build/generated/verification").glob("*.json")
        for v in r1_RECORD_FILENAME.findall(f'"{path.name}"')
    }


def r1_host_validation_tasks(root: Path) -> tuple[set[str], list[str]]:
    """Collect dotted versions declared across host-validation task entries and any format errors."""
    try:
        document = json.loads(read_source(root, r1_HOST_VALIDATION_TASKS))
    except json.JSONDecodeError as exc:
        raise r1_CompletenessError(f"{r1_HOST_VALIDATION_TASKS}: invalid JSON: {exc}") from exc
    versions: set[str] = set()
    problems = []
    for name, task in sorted(document.get("tasks", {}).items()):
        for token in task.get("versions", []):
            if not COMPACT_TOKEN.fullmatch(str(token)):
                problems.append(
                    f"{r1_HOST_VALIDATION_TASKS}: task {name} has non-exact version {token!r}"
                )
                continue
            versions.add(compact_to_dotted(str(token)))
    return versions, problems


def r1_index_md(root: Path) -> set[str]:
    """Extract Cubism version strings referenced in ``compatibility/cubism/index.md``."""
    return set(r1_INDEX_VERSION.findall(read_source(root, r1_INDEX_MD)))


def r1_target_class_tables(root: Path) -> tuple[set[str], list[str]]:
    """Union of version keys across target-classes/*.json plus per-file problems.

    A compact table covers every admitted version through ``default``; an override
    may only name an admitted version and must differ from ``default``. A legacy
    flat table keeps its own key set, which the caller compares as a subset.
    """
    base = root / r1_TARGET_CLASSES_DIR
    versions: set[str] = set()
    problems: list[str] = []
    if not base.is_dir():
        problems.append(f"{r1_TARGET_CLASSES_DIR}: directory missing")
        return versions, problems
    admitted = admitted_versions(root)
    ordered_admitted = sorted(admitted, key=parse_dotted)
    for pin in sorted(base.glob("*.json")):
        try:
            document = read_json(pin)
        except json.JSONDecodeError as exc:
            problems.append(f"{r1_TARGET_CLASSES_DIR}/{pin.name}: invalid JSON: {exc}")
            continue
        if not isinstance(document, dict):
            problems.append(f"{r1_TARGET_CLASSES_DIR}/{pin.name}: top-level object expected")
            continue
        try:
            flat = class_pins.expand(
                document, ordered_admitted, mapping_root=root / class_pins.MAPPING_DIR_REL
            )
        except class_pins.ClassPinError as exc:
            problems.append(f"{r1_TARGET_CLASSES_DIR}/{pin.name}: {exc}")
            continue
        versions.update(admitted if class_pins.is_compact(document) else flat)
    return versions, problems


def r1_probe_close_routes(root: Path) -> dict[str, set[str]]:
    """Compact version codes admitted by each probe's hostCloseRoute statement."""
    routes: dict[str, set[str]] = {}
    shared: set[str] | None = None
    for relative in r1_PROBE_CLOSE_ROUTES:
        try:
            text = read_source(root, relative)
        except r1_CompletenessError:
            continue  # Minimal fixture roots legitimately lack probe sources.
        match = r1_CLOSE_ROUTE_SWITCH.search(text)
        if match is not None:
            versions = {
                compact_to_dotted(token) for token in COMPACT_LITERAL.findall(match.group(1))
            }
            if relative == r1_CLOSE_ROUTE_SHARED:
                shared = versions
        elif r1_CLOSE_ROUTE_DELEGATION.search(text):
            if shared is None:
                shared = r1_shared_close_route_versions(root)
            versions = shared
        else:
            raise r1_CompletenessError(f"{relative}: hostCloseRoute switch not found")
        routes[f"{relative} hostCloseRoute versions"] = versions
    return routes


def r1_shared_close_route_versions(root: Path) -> set[str]:
    """Versions admitted by the shared reviewed close-route mapping."""
    text = read_source(root, r1_CLOSE_ROUTE_SHARED)
    match = r1_CLOSE_ROUTE_SWITCH.search(text)
    if match is None:
        raise r1_CompletenessError(f"{r1_CLOSE_ROUTE_SHARED}: hostCloseRoute switch not found")
    return {compact_to_dotted(token) for token in COMPACT_LITERAL.findall(match.group(1))}


def r1_collect(root: Path) -> tuple[dict[str, set[str]], list[str]]:
    """Collect version rosters from all R1 completeness sites alongside structural problems."""
    canonical, problems = r1_reviewed_host_artifacts(root)
    tasks, task_problems = r1_host_validation_tasks(root)
    pins, pin_problems = r1_target_class_tables(root)
    problems.extend(r1_derived_consumers(root))
    problems.extend(task_problems)
    problems.extend(pin_problems)
    sites = {
        r1_CANONICAL: canonical,
        "compatibility-catalog.json record versions": r1_compatibility_catalog(root),
        "materialized verification records": r1_materialized_record_versions(root),
        "host-validation-tasks.json task versions (subset)": tasks,
        "compatibility/cubism/index.md": r1_index_md(root),
        "target-classes/*.json version keys (subset)": pins,
        **r1_probe_close_routes(root),
    }
    return sites, problems


def r1_family_range_coverage(root: Path) -> list[str]:
    """Family-owned range selections require materialized VERIFIED_STATIC records."""
    admitted = admitted_versions(root)
    active_render = facade_attr("render_records", render_records)
    records = {name: json.loads(raw) for name, raw in active_render(root).items()}
    problems = []
    for path in sorted((root / "scripts/verification-sources/families").glob("*.json")):
        family = read_json(path)
        covered = {
            records[name]["cubismVersion"]
            for name in resolve_family_records(family, root=root)
            if name in records and records[name].get("status") == "VERIFIED_STATIC"
        }
        sources = [
            Path("scripts/verification-sources/templates") / name
            for name in family.get("files", [])
            if (root / "scripts/verification-sources/templates" / name).is_file()
        ]
        sources.extend(Path(name) for name in family.get("coverageSources", []))
        for relative in sources:
            text = strip_comments(read_source(root, relative))
            missing = r2_range_versions(text, admitted) - covered
            if missing:
                problems.append(
                    f"{relative}: {family['family']} range admits versions without "
                    f"VERIFIED_STATIC family records: {sorted(missing)}"
                )
    return problems


def r1_check(root: Path) -> list[str]:
    """Run R1 completeness checks comparing all version rosters against the canonical release table."""
    sites, problems = r1_collect(root)
    canonical = sites[r1_CANONICAL]
    violations = list(problems)
    for name, versions in sites.items():
        if name == r1_CANONICAL:
            continue
        if name.endswith("(subset)"):
            if not versions <= canonical:
                violations.append(
                    f"{name} names unadmitted versions "
                    f"{sorted(versions - canonical)}; "
                    f"admitted set is {sorted(canonical)}"
                )
            continue
        if versions != canonical:
            missing = sorted(canonical - versions)
            extra = sorted(versions - canonical)
            detail = []
            if missing:
                detail.append(f"missing {missing}")
            if extra:
                detail.append(f"unadmitted {extra}")
            violations.append(
                f"{name} restates {sorted(versions)}; "
                f"admitted set is {sorted(canonical)} ({'; '.join(detail)})"
            )
    return violations
