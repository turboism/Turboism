#!/usr/bin/env python3
"""Structural CI coverage contract: workflow execution, manifest gate graph and sources."""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

_TEST_DIR = str(Path(__file__).resolve().parent)
if _TEST_DIR not in sys.path:
    sys.path.insert(0, _TEST_DIR)

from ci_coverage_tests.gate_and_source_checks import (
    build_script_bodies,
    check_declarations,
    check_gate_ownership,
    check_gates,
    check_manifest,
    check_plugin_registry,
    check_shard_partition,
    check_sources,
    check_via_owners,
    expand_gate_tasks,
    member_names,
)
from ci_coverage_tests.manifest_and_parser import (
    FORMAL_RELEASE_GATE,
    ORDINARY_GATES,
    ROOT,
    SHARD_GATES,
    aggregate_graph,
    dependency_graph,
    gate_options,
    load_manifest,
    reachable,
    workflow_gates,
)
from ci_coverage_tests.ruleset_contract_checks import (
    check_audit_rulesets_workflow_contract,
    check_main_ruleset_merge_queue_contract,
)
from ci_coverage_tests.selftest_core import (
    check_affected_selector_integration_gate_coverage,
    check_affected_selector_root_gate_coverage,
    check_code_quality_rule_sync,
    check_python_sdk_bindings_inputs,
    self_test,
)
from ci_coverage_tests.workflow_checks import (
    check_workflow,
    check_workflow_run_expressions,
)


def contract(root: Path) -> None:
    self_test()
    check_workflow_run_expressions(root)
    manifest = load_manifest(root)
    gates = workflow_gates(root, gate_options(manifest))
    assert gates["ci.yml"] == set(SHARD_GATES), (
        f"CI must launch both shard aggregates: {sorted(gates['ci.yml'])}"
    )
    check_workflow(root, gates)
    check_main_ruleset_merge_queue_contract(root)
    check_audit_rulesets_workflow_contract(root)
    check_declarations(root, manifest)
    check_gate_ownership(root, manifest, gates)
    check_via_owners(manifest)
    bodies = build_script_bodies(root)
    # The manifest owns what an aggregate covers; the scripts still own the edges between two
    # non-aggregate tasks, so a member's own helper chain stays visible without a manifest line.
    graph = dependency_graph(bodies) | aggregate_graph(manifest)
    check_manifest(manifest, graph)
    check_shard_partition(root, manifest, graph)
    covered = check_gates(bodies, manifest, graph)
    aggregates = set(manifest.aggregates)
    ci_tasks = expand_gate_tasks(root, reachable(graph, gates["ci.yml"]) - aggregates)
    ordinary_tasks = expand_gate_tasks(root, reachable(graph, set(ORDINARY_GATES)) - aggregates)
    assert ci_tasks == ordinary_tasks, (
        "CI must execute the exact devCheck plus checkCompletedCommit closure; "
        f"missing: {sorted(ordinary_tasks - ci_tasks)}; "
        f"unexpected: {sorted(ci_tasks - ordinary_tasks)}"
    )
    # CI shards and the merged channel workflow must cover the complete formal release closure.
    executed = expand_gate_tasks(
        root, reachable(graph, gates["ci.yml"] | gates["unified-channel-checks.yml"]) - aggregates
    )
    release = expand_gate_tasks(root, reachable(graph, {FORMAL_RELEASE_GATE}) - aggregates)
    assert executed == release, (
        "CI and channel workflows must cover the complete release closure; "
        f"missing: {sorted(release - executed)}; unexpected: {sorted(executed - release)}"
    )
    check_sources(root, bodies, member_names(covered))
    check_plugin_registry(root)
    if str(root) not in sys.path:
        sys.path.insert(0, str(root))
    from scripts import select_affected_tests
    from scripts.test import check_code_quality

    check_code_quality_rule_sync(
        (root / "gradle/verification/code-quality.gradle.kts").read_text(encoding="utf-8"),
        check_code_quality.ALL_RULES,
    )
    check_python_sdk_bindings_inputs(
        (root / "runtime/build.gradle.kts").read_text(encoding="utf-8"),
        (root / "scripts/python_sdk_gen/packaging.py").read_text(encoding="utf-8"),
    )
    check_affected_selector_root_gate_coverage(
        manifest,
        select_affected_tests.ROOT_GATE_RULES,
        select_affected_tests.ROOT_GATE_EXCLUSIONS,
    )
    check_affected_selector_integration_gate_coverage(
        manifest,
        select_affected_tests.INTEGRATION_GATE_RULES,
    )


class CiCoverageContractTest(unittest.TestCase):
    """Runs the structural contract under `python3 -m unittest scripts/test/test_ci_coverage.py`."""

    def test_ci_coverage_contract(self) -> None:
        contract(ROOT)


def main() -> int:
    root = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else ROOT
    contract(root)
    print(
        "PASS: workflow gate ownership, release closure equivalence, channel topology and test source coverage"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
