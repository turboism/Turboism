#!/usr/bin/env python3
"""Reviewed release gates: R1 integrity, R2 patch closure, R3 literal ban, R4 task coverage.

Generated trust roots and materialized records are checked against their sources.
Exceptions must match live sites; version-monotonicity-exceptions.json retains its
existing evidence/pending semantics. SDK annotation coverage remains a separate gate.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import generate_reviewed_releases as generated
from materialize_verification_records import check_records, render_records
from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from reviewed_releases.common import (
    COMPACT_LITERAL,
    COMPACT_TOKEN,
    HOST_TASKS,
    RELEASES,
    ROOT,
    TARGET_CLASSES_DIR,
    VERIFICATION_DIR,
    ReleaseCheckError,
    admitted_versions,
    compact_to_dotted,
    parse_dotted,
    read_source,
)
from reviewed_releases.index_inventory import (
    INVENTORY_MIGRATED_MARKERS,
    INVENTORY_PATH,
    INVENTORY_ROW,
    _inventory_java_path,
    index_check,
    index_IndexError_,
    index_MANIFEST_ROOT,
    index_manifest_verification_ids,
    index_on_disk_records,
    index_RECORD_FILENAME,
    index_record_ids,
    index_TEMPLATE_RECORD_PIN,
    index_template_record_pins,
    index_TEMPLATE_ROOT,
    index_VERIFICATION_DIR,
    index_VERIFICATION_ID_LITERAL,
    inventory_check,
)
from reviewed_releases.r1_completeness import (
    r1_AVAILABILITY_POLICY,
    r1_CANONICAL,
    r1_check,
    r1_CLOSE_ROUTE_DELEGATION,
    r1_CLOSE_ROUTE_SHARED,
    r1_CLOSE_ROUTE_SWITCH,
    r1_collect,
    r1_COMPATIBILITY_CATALOG,
    r1_compatibility_catalog,
    r1_CompletenessError,
    r1_derived_consumers,
    r1_family_range_coverage,
    r1_HOST_VALIDATION_PY,
    r1_HOST_VALIDATION_TASKS,
    r1_host_validation_tasks,
    r1_INDEX_MD,
    r1_index_md,
    r1_INDEX_VERSION,
    r1_materialized_record_versions,
    r1_PROBE_CLOSE_ROUTES,
    r1_probe_close_routes,
    r1_RECORD_FILENAME,
    r1_RELEASES,
    r1_REVIEWED_HOST_ARTIFACTS,
    r1_reviewed_host_artifacts,
    r1_shared_close_route_versions,
    r1_target_class_tables,
    r1_TARGET_CLASSES_DIR,
)
from reviewed_releases.r2_monotonicity import (
    _R2_EVIDENCE_PATH,
    r2_ANNOTATION_OPEN,
    r2_annotation_versions,
    r2_apply_exceptions,
    r2_check,
    r2_cites_checkable_source,
    r2_collect,
    r2_collect_host_validation_tasks,
    r2_collect_java,
    r2_collect_mcp_coverage,
    r2_collect_target_classes,
    r2_collect_verification_records,
    r2_COLLECTION_OPEN,
    r2_CONST_REF,
    r2_DOTTED_LITERAL,
    r2_EXCEPTIONS_FILE,
    r2_Finding,
    r2_HOST_VALIDATION_TASKS,
    r2_JAVA_EXCLUDE,
    r2_java_findings,
    r2_JAVA_ROOT_GLOBS,
    r2_JAVA_ROOTS,
    r2_java_roots,
    r2_line_of,
    r2_literal_versions,
    r2_load_exceptions,
    r2_match_paren,
    r2_MCP_SDK_COVERAGE,
    r2_MonotonicityError,
    r2_RANGE_LITERAL,
    r2_range_versions,
    r2_RECORD_FILENAME,
    r2_REVIEWED_HOST_ARTIFACTS,
    r2_TARGET_CLASSES_DIR,
    r2_TARGET_CLASSES_KIND,
    r2_VERIFICATION_DIR,
    strip_reviewed_ranges,
)
from reviewed_releases.r3_literals import (
    r3_bare_version_sets,
    r3_check,
    r3_check_version_branch_guard,
    r3_check_version_constant_gates,
    r3_collect_sites,
    r3_FROZEN_RANGE_BRANCH_SITES,
    r3_GENERIC_RUNNER_NAME,
    r3_LITERAL_EXCEPTIONS,
    r3_LITERAL_EXCEPTIONS_FORMAT,
    r3_LiteralExceptionError,
    r3_load_literal_exceptions,
    r3_PREFIX_CHECK,
    r3_PREVIEW_WRAPPERS_DIR,
    r3_RANGE_BRANCH,
    r3_SHELL_COMPACT_VERSION,
    r3_SHELL_DOTTED_VERSION,
    r3_sort_versions,
    r3_VERSION_CONSTANT_EXEMPT,
    r3_VERSION_CONSTANT_GATE,
    r3_VERSION_PREFIX_LITERAL,
    wrapper_versions,
)
from reviewed_releases.r4_derivation import (
    _ORIGINAL_RENDER_RECORDS,
    _R4_ROOT_DERIVED_CACHE,
    r4_check,
    r4_derive_all_task_versions,
    r4_derive_task_versions,
    r4_MANIFEST_PATH,
    r4_MATRIX_PATH,
    r4_ROOT,
    r4_TASK_EXPLICIT_CAPABILITIES,
    r4_TASK_TARGET_CLASSES,
    r4_update,
)
from turboism_dev.java_source import strip_java_comments as strip_comments
from turboism_dev.versions import (
    cubism_version_key,
    dotted_to_compact,
    missing_higher,
    parse_cubism_version,
    reviewed_range_versions,
)


def check(root: Path) -> list[str]:
    """Run all reviewed-release governance gates (R1-R4) against ``root``."""
    failures = ["R1: " + p for p in r1_check(root)]
    failures.extend("R1: " + p for p in index_check(root))
    failures.extend("R1: " + p for p in r1_family_range_coverage(root))
    failures.extend("R1: " + p for p in inventory_check(root))
    _, live = r2_check(root)
    failures.extend("R2: " + f.message() for f in live)
    failures.extend("R3: " + p for p in r3_check(root))
    failures.extend("R3: " + p for p in r3_check_version_branch_guard(root))
    failures.extend("R3: " + p for p in r3_check_version_constant_gates(root))
    failures.extend("R4: " + p for p in r4_check(root))
    return failures


def main() -> int:
    """CLI entry point for the reviewed-releases governance gate."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", type=Path, default=ROOT)
    parser.add_argument(
        "--update-host-tasks",
        action="store_true",
        help="refresh task version declarations from R4 source intersections",
    )
    args = parser.parse_args()
    try:
        if args.update_host_tasks:
            return r4_update(args.root.resolve())
        failures = check(args.root.resolve())
    except (ValueError, OSError, ReleaseCheckError) as exc:
        failures = [str(exc)]
    for failure in failures:
        print("FAIL: " + failure)
    if failures:
        return 1
    print("PASS: reviewed releases R1–R4")
    return 0


derive_all_task_versions = r4_derive_all_task_versions
derive_task_versions = r4_derive_task_versions

__all__ = [
    "COMPACT_LITERAL",
    "COMPACT_TOKEN",
    "HOST_TASKS",
    "INVENTORY_MIGRATED_MARKERS",
    "INVENTORY_PATH",
    "INVENTORY_ROW",
    "RELEASES",
    "ROOT",
    "SOURCE_RELATIVE",
    "TARGET_CLASSES_DIR",
    "VERIFICATION_DIR",
    "_ORIGINAL_RENDER_RECORDS",
    "_R2_EVIDENCE_PATH",
    "_R4_ROOT_DERIVED_CACHE",
    "ReleaseCheckError",
    "_inventory_java_path",
    "admitted_versions",
    "check",
    "check_records",
    "compact_to_dotted",
    "cubism_version_key",
    "derive_all_task_versions",
    "derive_task_versions",
    "dotted_to_compact",
    "generated",
    "index_IndexError_",
    "index_MANIFEST_ROOT",
    "index_RECORD_FILENAME",
    "index_TEMPLATE_RECORD_PIN",
    "index_TEMPLATE_ROOT",
    "index_VERIFICATION_DIR",
    "index_VERIFICATION_ID_LITERAL",
    "index_check",
    "index_manifest_verification_ids",
    "index_on_disk_records",
    "index_record_ids",
    "index_template_record_pins",
    "inventory_check",
    "load_releases",
    "main",
    "missing_higher",
    "parse_cubism_version",
    "parse_dotted",
    "r1_AVAILABILITY_POLICY",
    "r1_CANONICAL",
    "r1_CLOSE_ROUTE_DELEGATION",
    "r1_CLOSE_ROUTE_SHARED",
    "r1_CLOSE_ROUTE_SWITCH",
    "r1_COMPATIBILITY_CATALOG",
    "r1_CompletenessError",
    "r1_HOST_VALIDATION_PY",
    "r1_HOST_VALIDATION_TASKS",
    "r1_INDEX_MD",
    "r1_INDEX_VERSION",
    "r1_PROBE_CLOSE_ROUTES",
    "r1_RECORD_FILENAME",
    "r1_RELEASES",
    "r1_REVIEWED_HOST_ARTIFACTS",
    "r1_TARGET_CLASSES_DIR",
    "r1_check",
    "r1_collect",
    "r1_compatibility_catalog",
    "r1_derived_consumers",
    "r1_family_range_coverage",
    "r1_host_validation_tasks",
    "r1_index_md",
    "r1_materialized_record_versions",
    "r1_probe_close_routes",
    "r1_reviewed_host_artifacts",
    "r1_shared_close_route_versions",
    "r1_target_class_tables",
    "r2_ANNOTATION_OPEN",
    "r2_COLLECTION_OPEN",
    "r2_CONST_REF",
    "r2_DOTTED_LITERAL",
    "r2_EXCEPTIONS_FILE",
    "r2_Finding",
    "r2_HOST_VALIDATION_TASKS",
    "r2_JAVA_EXCLUDE",
    "r2_JAVA_ROOTS",
    "r2_JAVA_ROOT_GLOBS",
    "r2_MCP_SDK_COVERAGE",
    "r2_MonotonicityError",
    "r2_RANGE_LITERAL",
    "r2_RECORD_FILENAME",
    "r2_REVIEWED_HOST_ARTIFACTS",
    "r2_TARGET_CLASSES_DIR",
    "r2_TARGET_CLASSES_KIND",
    "r2_VERIFICATION_DIR",
    "r2_annotation_versions",
    "r2_apply_exceptions",
    "r2_check",
    "r2_cites_checkable_source",
    "r2_collect",
    "r2_collect_host_validation_tasks",
    "r2_collect_java",
    "r2_collect_mcp_coverage",
    "r2_collect_target_classes",
    "r2_collect_verification_records",
    "r2_java_findings",
    "r2_java_roots",
    "r2_line_of",
    "r2_literal_versions",
    "r2_load_exceptions",
    "r2_match_paren",
    "r2_range_versions",
    "r3_FROZEN_RANGE_BRANCH_SITES",
    "r3_GENERIC_RUNNER_NAME",
    "r3_LITERAL_EXCEPTIONS",
    "r3_LITERAL_EXCEPTIONS_FORMAT",
    "r3_LiteralExceptionError",
    "r3_PREFIX_CHECK",
    "r3_PREVIEW_WRAPPERS_DIR",
    "r3_RANGE_BRANCH",
    "r3_SHELL_COMPACT_VERSION",
    "r3_SHELL_DOTTED_VERSION",
    "r3_VERSION_CONSTANT_EXEMPT",
    "r3_VERSION_CONSTANT_GATE",
    "r3_VERSION_PREFIX_LITERAL",
    "r3_bare_version_sets",
    "r3_check",
    "r3_check_version_branch_guard",
    "r3_check_version_constant_gates",
    "r3_collect_sites",
    "r3_load_literal_exceptions",
    "r3_sort_versions",
    "r4_MANIFEST_PATH",
    "r4_MATRIX_PATH",
    "r4_ROOT",
    "r4_TASK_EXPLICIT_CAPABILITIES",
    "r4_TASK_TARGET_CLASSES",
    "r4_check",
    "r4_derive_all_task_versions",
    "r4_derive_task_versions",
    "r4_update",
    "read_source",
    "render_records",
    "reviewed_range_versions",
    "strip_comments",
    "strip_reviewed_ranges",
    "wrapper_versions",
]


if __name__ == "__main__":
    raise SystemExit(main())
