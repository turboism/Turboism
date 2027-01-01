"""Workflow, release-gate, channel-topology, and ruleset checks."""

from __future__ import annotations

import ast
import json
import re
import textwrap
from pathlib import Path

import yaml

from ci_coverage_tests.manifest_and_parser import (
    AFFECTED_TEST_SELECTOR,
    BUILDSRC_SPOTLESS_TASK,
    BUILDSRC_TEST_TASK,
    COMPLETED_COMMIT_EVENT_CONDITION,
    FORBIDDEN_BROAD_CHANNEL_PATHS,
    FORMAL_RELEASE_GATE,
    HISTORY_BOUNDARY_WORKFLOWS,
    MAIN_RULESET_CONFIG,
    MAIN_SAFE_CONCURRENCY_WORKFLOWS,
    NON_PR_EVENT_CONDITION,
    ORDINARY_GATES,
    PACKAGING_GATE,
    PR_CONCURRENCY_CANCEL,
    PR_EVENT_CONDITION,
    PR_TASK_ARRAY,
    PUSH_SHA_CONCURRENCY_TOKEN,
    SHA_ISOLATED_PUSH_CONCURRENCY_WORKFLOWS,
    gate_commands,
    job_runs,
    workflow_document,
)


def check_no_inline_run_expressions(document: dict, workflow_name: str = "<workflow>") -> None:
    """Reject GitHub Actions `${{ ... }}` interpolation inside shell `run:` blocks."""
    offenses: list[str] = []
    for job_name, job in (document.get("jobs") or {}).items():
        if not isinstance(job, dict):
            continue
        for index, step in enumerate(job.get("steps") or []):
            if not isinstance(step, dict):
                continue
            run = step.get("run")
            if not isinstance(run, str) or "${{" not in run:
                continue
            step_label = step.get("name") or f"step[{index}]"
            for line in run.splitlines():
                if "${{" in line:
                    offenses.append(f"{workflow_name} ({job_name} / {step_label}): {line.strip()}")
    assert not offenses, (
        "workflow step `run:` blocks must pass `${{ ... }}` values through `env:`, not inline:\n  "
        + "\n  ".join(offenses)
    )


def check_workflow_run_expressions(root: Path) -> None:
    """Every workflow file keeps `${{ ... }}` expressions out of shell `run:` blocks."""
    for path in sorted((root / ".github/workflows").glob("*.yml")):
        check_no_inline_run_expressions(
            yaml.safe_load(path.read_text(encoding="utf-8")) or {}, path.name
        )


# Documentation PRs need the same worktree scan that Gradle normally provides.
WORKTREE_SCAN = "scripts/check_remote_hygiene.py --worktree"
DOCS_CONDITION = "steps.pr.outputs.docs == 'base' || steps.pr.outputs.docs == 'plugin'"
PLUGIN_DOCS_CONDITION = "steps.pr.outputs.docs == 'plugin'"
DEDUP_MARKERS = (
    ("node --test distribution/test/*.test.mjs", "the Node distribution suite"),
    ("wrangler@4.127.0 deploy --dry-run", "the Worker dry-run"),
    (WORKTREE_SCAN, "the worktree hygiene scan"),
)

CHANNEL_SWITCH_CHAIN = ["beta", "nightly", "stable"]


def check_workflow(root: Path, gates: dict[str, set[str]]) -> None:
    workflow = workflow_document(root, "ci.yml")
    triggers = workflow.get("on", workflow.get(True, {}))
    assert "pull_request" in triggers and "merge_group" in triggers and "push" in triggers, (
        "missing ordinary CI event (expected pull_request, merge_group, and push)"
    )
    assert not triggers["pull_request"], "pull requests must not be path/branch filtered"
    assert not triggers["merge_group"], "merge queue groups must not be filtered"
    assert triggers["push"] == {"branches": ["main"]}, "main pushes must run CI"
    assert workflow.get("permissions") == {"contents": "read"}, "CI must be read-only"
    assert "secrets." not in str(workflow["jobs"]["dev-check"]), (
        "ordinary devCheck CI must not consume secrets"
    )
    assert "devCheck" in {job.get("name") for job in workflow["jobs"].values()}, (
        "the required devCheck check name must stay"
    )
    assert gates["ci.yml"] == set(ORDINARY_GATES), (
        f"CI must execute both ordinary aggregates: {sorted(gates['ci.yml'])}"
    )
    ci_commands = gate_commands(workflow, allow_event_partition=True)
    assert any(ORDINARY_GATES <= set(command) for command in ci_commands), (
        "CI must execute both aggregates in one main invocation"
    )
    pr_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == PR_EVENT_CONDITION and "./gradlew" in step.get("run", "")
    ]
    completed_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == COMPLETED_COMMIT_EVENT_CONDITION and "./gradlew" in step.get("run", "")
    ]
    assert len(pr_steps) == 1 and pr_steps[0]["run"].count("./gradlew") == 1, (
        "PR CI must run the selected checks in one Gradle invocation"
    )
    affected_step = pr_steps[0]
    assert f"{AFFECTED_TEST_SELECTOR} --pr --base" in affected_step["run"]
    assert 'mapfile -t TASKS <<< "$SELECTED"' in affected_step["run"]
    assert [
        "--no-daemon",
        PR_TASK_ARRAY,
        "--console=plain",
        "--init-script",
        "gradle/init-ci-cache.gradle.kts",
    ] in ci_commands, "PR CI must pass the selected tasks and CI cache init script to Gradle"
    assert (
        "github.event.pull_request.base.sha" in str(affected_step.get("env", {}))
        or "github.event.pull_request.base.sha" in affected_step["run"]
    ), "PR affected-module step must diff against github.event.pull_request.base.sha"
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and (step.get("with") or {}).get("fetch-depth") == 0
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
    ), (
        "CI checkout must set fetch-depth: 0 so PR base commits are reachable for affected-module diffing"
    )
    assert len(completed_steps) == 1 and all(
        t in completed_steps[0]["run"]
        for t in (*ORDINARY_GATES, BUILDSRC_TEST_TASK, BUILDSRC_SPOTLESS_TASK)
    ), (
        "merge_group and main push CI must run :buildSrc:test, :buildSrc:spotlessCheck, devCheck and checkCompletedCommit in one invocation"
    )
    completed_env = completed_steps[0].get("env") or {}
    sdk_base_ref = str(completed_env.get("TURBOISM_SDK_API_BASE_REF", ""))
    assert "github.event.merge_group.base_sha" in sdk_base_ref, (
        "completed-commit CI step must bind TURBOISM_SDK_API_BASE_REF to github.event.merge_group.base_sha on merge_group"
    )
    gifsicle_steps = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("if") == COMPLETED_COMMIT_EVENT_CONDITION and "gifsicle" in step.get("run", "")
    ]
    assert len(gifsicle_steps) == 1, (
        "merge_group and main push CI must install gifsicle before running checkCompletedCommit"
    )
    guard_runs = [
        step
        for job in workflow["jobs"].values()
        for step in job.get("steps", [])
        if step.get("run", "").strip() == "python3 scripts/test/test_ci_coverage.py"
    ]
    assert guard_runs and all(
        not step.get("if") and not step.get("continue-on-error") for step in guard_runs
    ), "CI must execute its coverage guard"
    for job in workflow["jobs"].values():
        assert not job.get("permissions"), "job must inherit read-only permissions"

    # One owner per responsibility: the required lane, the release-only delta and the
    # formal candidate. Any other workflow launching an aggregate duplicates a closure.
    assert gates["unified-channel-checks.yml"] == {PACKAGING_GATE}, (
        "unified must execute the release packaging gate and no other closure"
    )
    assert gates["release.yml"] == {FORMAL_RELEASE_GATE}, (
        "release.yml must execute the complete release gate"
    )
    assert {name for name, found in gates.items() if found} == {
        "ci.yml",
        "unified-channel-checks.yml",
        "release.yml",
    }, "an extra workflow executes an aggregate gate"

    steps = workflow["jobs"]["dev-check"]["steps"]
    docs_checks = {
        DOCS_CONDITION: (
            WORKTREE_SCAN,
            "scripts.test.test_check_markdown_links",
            "scripts/test/check_markdown_links.py",
        ),
        PLUGIN_DOCS_CONDITION: (
            "scripts.test.test_check_official_plugin_readmes",
            "scripts.test.test_sync_plugin_api",
            "scripts/test/check_official_plugin_readmes.py",
            "scripts/sync_plugin_api.py",
        ),
    }
    for condition, commands in docs_checks.items():
        (step,) = [item for item in steps if item.get("if") == condition]
        assert not step.get("continue-on-error")
        assert all(command in step["run"] for command in commands), condition
    assert job_runs(workflow["jobs"]["dev-check"]).count(WORKTREE_SCAN) == 1
    for marker, label in DEDUP_MARKERS:
        expected_owners = ["unified-channel-checks.yml"]
        if marker == WORKTREE_SCAN:
            expected_owners.insert(0, "ci.yml")
        owners = [
            path.name
            for path in sorted((root / ".github/workflows").glob("*.yml"))
            if marker in path.read_text(encoding="utf-8")
        ]
        assert owners == expected_owners, f"{label} has unexpected owners: {owners}"
    unified = workflow_document(root, "unified-channel-checks.yml")
    runs = "\n".join(job_runs(job) for job in unified["jobs"].values())
    # Unique archival responsibility: exact source plus the tag history bundle.
    for marker in ("git archive HEAD", "git bundle create artifacts/history.bundle"):
        assert marker in runs, f"unified must keep its source/history archive: {marker}"
    events = unified.get("on", unified.get(True)) or {}
    for event in ("pull_request", "push"):
        event_paths = set((events.get(event) or {}).get("paths") or [])
        forbidden = sorted(event_paths & FORBIDDEN_BROAD_CHANNEL_PATHS)
        assert not forbidden, (
            f"unified {event} paths must stay scoped to channel/release inputs: {forbidden}"
        )
    check_channel_topology(unified)
    check_main_concurrency(root)
    check_job_timeouts(root)
    check_history_gate(root)
    check_plugin_version_bump_workflow(root)
    release_workflow = workflow_document(root, "release.yml")
    host_table_reusable = workflow_document(root, "host-table-jar-verification.yml")
    check_windows_release_gate(release_workflow)
    check_host_table_jar_verification_gate(workflow, release_workflow, host_table_reusable)
    check_fast_stable_promotion(release_workflow)


def _workflow_path_matches(pattern: str, path: str) -> bool:
    """Match a repository-relative path against a GitHub Actions `paths` glob."""
    regex_parts: list[str] = ["^"]
    index = 0
    length = len(pattern)
    while index < length:
        if pattern.startswith("**/", index):
            regex_parts.append("(?:.+/)?")
            index += 3
        elif pattern[index : index + 2] == "**":
            regex_parts.append(".*")
            index += 2
        elif pattern[index] == "*":
            regex_parts.append("[^/]*")
            index += 1
        elif pattern[index] == "?":
            regex_parts.append("[^/]")
            index += 1
        else:
            regex_parts.append(re.escape(pattern[index]))
            index += 1
    regex_parts.append("$")
    return re.match("".join(regex_parts), path) is not None


def _workflow_paths_cover(paths: list[str], candidate: str) -> bool:
    """Return True if an ordered GitHub Actions `paths` list matches `candidate`."""
    matched = False
    for pattern in paths:
        if pattern.startswith("!"):
            if _workflow_path_matches(pattern[1:], candidate):
                matched = False
        elif _workflow_path_matches(pattern, candidate):
            matched = True
    return matched


def _extract_scope_shared_inputs(scope_run: str) -> tuple[set[str], set[str]]:
    """Extract `shared_exact` and `shared_prefixes` literals from the scope Python heredoc."""
    match = re.search(
        r"python3\s+-\s+<<['\"]?([A-Za-z_]\w*)['\"]?[^\n]*\n(.*?)\n[ \t]*\1[ \t]*(?:\n|\Z)",
        scope_run,
        re.DOTALL,
    )
    assert match, "check-plugin-version-bumps.yml scope step must embed a Python heredoc"
    tree = ast.parse(textwrap.dedent(match.group(2)))
    extracted: dict[str, set[str]] = {}
    for node in ast.walk(tree):
        if not isinstance(node, ast.Assign):
            continue
        for target in node.targets:
            if isinstance(target, ast.Name) and target.id in {"shared_exact", "shared_prefixes"}:
                value = ast.literal_eval(node.value)
                assert isinstance(value, (set, frozenset, list, tuple)) and value, (
                    f"check-plugin-version-bumps.yml scope step {target.id} must be a non-empty string collection"
                )
                assert all(isinstance(item, str) and item for item in value), (
                    f"check-plugin-version-bumps.yml scope step {target.id} must contain only non-empty strings"
                )
                extracted[target.id] = set(value)
    assert "shared_exact" in extracted, (
        "check-plugin-version-bumps.yml scope step must define shared_exact"
    )
    assert "shared_prefixes" in extracted, (
        "check-plugin-version-bumps.yml scope step must define shared_prefixes"
    )
    return extracted["shared_exact"], extracted["shared_prefixes"]


def _check_shared_inputs_covered(
    workflow_name: str,
    trigger_label: str,
    paths: list[str],
    shared_exact: set[str],
    shared_prefixes: set[str],
) -> None:
    """Assert every scope shared_exact and shared_prefixes entry is covered by workflow `paths`."""
    missing_exact = sorted(
        entry for entry in shared_exact if not _workflow_paths_cover(paths, entry)
    )
    assert not missing_exact, (
        f"{workflow_name} {trigger_label} does not cover scope shared_exact entries: {missing_exact}"
    )
    missing_prefixes: list[str] = []
    for prefix in sorted(shared_prefixes):
        normalized = prefix if prefix.endswith("/") else f"{prefix}/"
        if not (
            _workflow_paths_cover(paths, f"{normalized}file")
            and _workflow_paths_cover(paths, f"{normalized}nested/file")
        ):
            missing_prefixes.append(prefix)
    assert not missing_prefixes, (
        f"{workflow_name} {trigger_label} does not cover scope shared_prefixes entries: {missing_prefixes}"
    )


def check_plugin_version_bump_workflow(root: Path) -> None:
    """Guard the path-filtered PR live-catalog version-bump dry-run workflow."""
    workflow = workflow_document(root, "check-plugin-version-bumps.yml")
    publish_workflow = workflow_document(root, "publish-selected-plugins.yml")

    triggers = workflow.get("on", workflow.get(True)) or {}
    assert set(triggers) == {"pull_request"}, (
        "version-bump dry-run workflow must trigger on pull_request only"
    )
    pr_path_list = list((triggers.get("pull_request") or {}).get("paths") or [])
    pr_paths = set(pr_path_list)
    publish_triggers = publish_workflow.get("on", publish_workflow.get(True)) or {}
    publish_path_list = list((publish_triggers.get("push") or {}).get("paths") or [])
    publish_paths = set(publish_path_list)
    missing_paths = sorted(publish_paths - pr_paths)
    assert not missing_paths, (
        f"check-plugin-version-bumps.yml missing publish-selected-plugins.yml paths: {missing_paths}"
    )

    assert workflow.get("permissions") == {"contents": "read"}, (
        "PR catalog dry-run must be read-only"
    )
    assert "secrets." not in str(workflow), "PR catalog dry-run must not consume secrets"
    concurrency = workflow.get("concurrency") or {}
    assert concurrency.get("cancel-in-progress") is True, (
        "PR catalog dry-run must set cancel-in-progress: true"
    )
    publish_concurrency = publish_workflow.get("concurrency") or {}
    assert publish_concurrency.get("cancel-in-progress") is False, (
        "publish-selected-plugins.yml must keep cancel-in-progress: false"
    )

    sha_pin = re.compile(r"^[^@]+@[0-9a-f]{40}$")
    all_steps = [step for job in workflow["jobs"].values() for step in job.get("steps", [])]
    for step in all_steps:
        uses = step.get("uses")
        if uses:
            assert sha_pin.match(uses), f"action must be pinned by full 40-char commit SHA: {uses}"
            assert not uses.startswith("actions/upload-artifact@"), (
                "PR catalog dry-run must not upload artifacts"
            )
    checkout_steps = [
        step for step in all_steps if step.get("uses", "").startswith("actions/checkout@")
    ]
    assert checkout_steps and all(
        (step.get("with") or {}).get("persist-credentials") is False for step in checkout_steps
    ), "PR catalog dry-run checkout must set persist-credentials: false"

    runs = "\n".join(job_runs(job) for job in workflow["jobs"].values())
    for marker in (
        "scripts/release/prepare-market-release.py",
        "--plan",
        "--check-only",
        "--catalog https://plugin.turboism.dev/api/v2/catalog.json",
        "validatePluginMeta verifyFirstPartyPluginMetadata",
        ":jar",
    ):
        assert marker in runs, (
            f"check-plugin-version-bumps.yml lost required command marker: {marker}"
        )

    scope_steps = [step for step in all_steps if step.get("id") == "scope"]
    assert len(scope_steps) == 1, (
        "check-plugin-version-bumps.yml must define a single scope selection step"
    )
    scope_env = scope_steps[0].get("env") or {}
    assert scope_env.get("HEAD_SHA") == "${{ github.event.pull_request.head.sha }}", (
        "check-plugin-version-bumps.yml scope step must pass github.event.pull_request.head.sha as HEAD_SHA"
    )
    scope_run = scope_steps[0].get("run", "")
    assert '"HEAD^1", "HEAD"' in scope_run, (
        "check-plugin-version-bumps.yml scope step must diff HEAD^1..HEAD on synthetic PR merge commits"
    )
    for non_plugin_path in (
        '".github/workflows/check-plugin-version-bumps.yml"',
        '".github/workflows/publish-selected-plugins.yml"',
        '"scripts/release/prepare-market-release.py"',
        '"scripts/test/test_prepare_market_release.py"',
    ):
        assert non_plugin_path not in scope_run, (
            f"check-plugin-version-bumps.yml scope step must not force mode=all on non-plugin file {non_plugin_path}"
        )
    assert '"gradle/gates.txt"' in scope_run and "non_plugin_gradle_exact" in scope_run, (
        "check-plugin-version-bumps.yml scope step must exclude verification-only gradle/gates.txt from mode=all"
    )
    for excluded_governance in (
        '"gradle/boundaries/"',
        '"gradle/verification/"',
        '"gradle/module-boundaries.gradle.kts"',
        '"gradle/architecture-governance.gradle.kts"',
        '"gradle/dependency-inventory.gradle.kts"',
    ):
        assert excluded_governance in scope_run, (
            f"check-plugin-version-bumps.yml scope step must exclude non-plugin governance path {excluded_governance}"
        )
    assert "--base-build-root" in runs, (
        "check-plugin-version-bumps.yml must isolate pre-existing base drift via --base-build-root on mode=all"
    )

    shared_exact, shared_prefixes = _extract_scope_shared_inputs(scope_run)
    assert "gradle/" not in shared_prefixes, (
        "check-plugin-version-bumps.yml must not treat the entire gradle/ tree as shared plugin inputs"
    )
    assert {"gradle/common-java.gradle.kts", "gradle/libs.versions.toml"}.issubset(shared_exact), (
        "check-plugin-version-bumps.yml must keep gradle/common-java.gradle.kts and gradle/libs.versions.toml as shared_exact"
    )
    assert "buildSrc/" in shared_prefixes, (
        "check-plugin-version-bumps.yml must include buildSrc/ in shared_prefixes"
    )
    _check_shared_inputs_covered(
        "check-plugin-version-bumps.yml",
        "on.pull_request.paths",
        pr_path_list,
        shared_exact,
        shared_prefixes,
    )
    publish_runs = "\n".join(job_runs(job) for job in publish_workflow["jobs"].values())
    assert (
        "validatePluginMeta verifyFirstPartyPluginMetadata checkOfficialPluginReadmes"
        in publish_runs
    ), "publish-selected-plugins.yml must run checkOfficialPluginReadmes before staging plugin JARs"

    _check_shared_inputs_covered(
        "publish-selected-plugins.yml",
        "on.push.paths",
        publish_path_list,
        shared_exact,
        shared_prefixes,
    )


def check_fast_stable_promotion(workflow: dict) -> None:
    """Guard the fast Beta-to-Stable job so it stays Stable-only and Beta-verified."""
    jobs = workflow["jobs"]
    fast = jobs["build-fast-stable"]
    assert set(fast["needs"]) == {"preflight", "allocate-build"}, (
        "fast stable job must depend on preflight and allocate-build"
    )
    fast_if = fast.get("if", "")
    for required in (
        "needs.preflight.outputs.should_build == 'true'",
        "needs.preflight.outputs.build_mode == 'fast-stable'",
        "needs.preflight.outputs.channel == 'stable'",
    ):
        assert required in fast_if, f"fast stable job condition lost {required}"
    assert fast.get("permissions") == {"contents": "read", "actions": "read"}, (
        "fast stable job must stay read-only with actions:read for Beta verification"
    )
    runs = job_runs(fast)
    for marker in (
        "scripts/release/product-build.py verify-beta-source",
        "packaging/windows-installer/assemble-release.sh",
        "scripts/release/verify-release.py",
        "scripts/release/prepare-market-release.py",
        "scripts/release/promote-github-release.py candidate-tag",
        "scripts/release/turboism-release.py build",
        "scripts/release/build-identity.py receipt",
    ):
        assert marker in runs, f"fast stable job lost required step: {marker}"
    signing = jobs["sign-framework-update"]
    assert "build-fast-stable" in signing["needs"], (
        "framework signing job must accept fast stable candidates"
    )
    assert "!failure() && !cancelled()" in signing.get("if", ""), (
        "framework signing job must fail closed when either build path fails"
    )


def check_windows_release_gate(workflow: dict) -> None:
    """Keep native file locking and installer cases on every publication path."""
    name = "windows-release-verification"
    jobs = workflow["jobs"]
    # The gate reads the source, never the candidate payload, so it belongs beside the
    # Linux build rather than in front of it. Publication and promotion must wait for it.
    assert name not in jobs["build"]["needs"], (
        "native Windows verification must not serialize the candidate build"
    )
    for gated in ("sign-framework-update", "verify-release-candidate", "publish-nightly"):
        assert name in jobs[gated]["needs"], f"{gated} must wait for native Windows verification"
        condition = jobs[gated].get("if", "")
        assert "!failure()" in condition or f"needs.{name}.result" in condition, (
            f"{gated} must fail closed when native Windows verification fails"
        )
    assert "always()" not in jobs["build"].get("if", ""), (
        "candidate packaging must not ignore gate failure"
    )
    job = jobs[name]
    assert job["runs-on"].startswith("windows-"), "native release verification requires Windows"
    assert job["needs"] == "preflight" and job["if"] == jobs["build"]["if"], (
        "test every channel that produces a candidate"
    )
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and step.get("with", {}).get("ref") == "${{ github.sha }}"
        for step in job["steps"]
    ), "native verification must use the exact source revision"
    commands = "\n".join(
        step.get("run", "")
        for step in job["steps"]
        if not step.get("if") and not step.get("continue-on-error")
    )
    for verification in (
        "test-installer-import.ps1",
        "test-bat-integration.ps1",
        "test-shortcut-recovery.ps1",
        "FrameworkInstallationReceiptLoaderTest",
        "FrameworkUpdateApplierTest",
        "FrameworkUpdateNextLaunchTest",
    ):
        assert verification in commands, f"Windows release gate lost {verification}"


def check_host_table_jar_verification_gate(
    ci_workflow: dict, release_workflow: dict, reusable_workflow: dict
) -> None:
    """Ensure the 21-JAR host table verification reusable workflow is fail-closed and wired into CI and release."""
    name = "host-table-jar-verification"
    reusable_ref = "./.github/workflows/host-table-jar-verification.yml"

    reusable_on = reusable_workflow.get("on", reusable_workflow.get(True)) or {}
    assert "workflow_call" in reusable_on, (
        "host-table-jar-verification.yml must be a workflow_call reusable workflow"
    )
    assert "workflow_dispatch" in reusable_on, (
        "host-table-jar-verification.yml must expose an event-driven manual workflow_dispatch dry-run trigger"
    )
    assert "schedule" not in reusable_on, (
        "host-table-jar-verification.yml must remain strictly event-driven with no schedule/cron polling"
    )
    assert reusable_workflow.get("permissions") == {"contents": "read"}, (
        "host-table-jar-verification.yml must keep minimal contents: read permissions"
    )
    reusable_inputs = (reusable_on["workflow_call"] or {}).get("inputs") or {}
    require_token_input = reusable_inputs.get("require_token") or {}
    assert require_token_input.get("default") is True, (
        "host-table-jar-verification.yml must default require_token to true (fail-closed)"
    )
    dispatch_inputs = (reusable_on["workflow_dispatch"] or {}).get("inputs") or {}
    dispatch_require_token = dispatch_inputs.get("require_token") or {}
    assert dispatch_require_token.get("default") is True, (
        "host-table-jar-verification.yml workflow_dispatch must default require_token to true"
    )
    assert "source_sha" not in dispatch_inputs, (
        "host-table-jar-verification.yml workflow_dispatch must bind source_sha to github.sha without arbitrary override"
    )
    reusable_job = reusable_workflow["jobs"].get("verify-host-tables")
    assert reusable_job is not None, (
        "host-table-jar-verification.yml is missing verify-host-tables job"
    )
    reusable_if = str(reusable_job.get("if", ""))
    assert "github.repository == 'turboism/Turboism'" in reusable_if, (
        "host-table-jar-verification.yml must be restricted to turboism/Turboism"
    )
    assert "inputs.source_sha == github.sha" in reusable_if, (
        "host-table-jar-verification.yml must bind inputs.source_sha to github.sha"
    )
    assert "github.event_name == 'workflow_dispatch'" in reusable_if, (
        "host-table-jar-verification.yml must gate manual workflow_dispatch runs explicitly"
    )
    assert "github.ref == 'refs/heads/main'" in reusable_if, (
        "host-table-jar-verification.yml workflow_dispatch must be restricted to refs/heads/main"
    )
    reusable_runs = job_runs(reusable_job)
    (scope,) = [step for step in reusable_job["steps"] if step.get("id") == "scope"]
    assert scope["if"] == (
        "github.event_name == 'pull_request' && !inputs.require_token && "
        "steps.artifact-token.outputs.available == 'true'"
    ), "Only optional PR checks can skip host verification"
    assert "git diff --quiet --no-renames" in scope["run"]
    assert "steps.scope.outputs.skip != 'true'" in next(
        step["if"]
        for step in reusable_job["steps"]
        if "verifyReviewedCubismArtifacts" in step.get("run", "")
    )
    for marker in (
        "verifyReviewedCubismArtifacts",
        "checkCubismVersionCoverage",
        "-PturboismRequireCubismJars=true",
    ):
        assert marker in reusable_runs, f"host-table-jar-verification.yml lost {marker}"
    assert "exit 1" in reusable_runs and "REQUIRE_TOKEN" in reusable_runs, (
        "host-table-jar-verification.yml must fail closed when require_token is true and token is missing"
    )
    for summary_marker in (
        "GITHUB_STEP_SUMMARY",
        "CUBISM_HOST_ARTIFACTS_TOKEN",
        "turboism/cubism-host-artifacts",
        "contents: read",
        "gh workflow run host-table-jar-verification.yml --repo turboism/Turboism --ref main",
    ):
        assert summary_marker in reusable_runs, (
            f"host-table-jar-verification.yml step summary guidance lost {summary_marker}"
        )
    assert 'test "$SOURCE_SHA" = "$GITHUB_SHA"' in reusable_runs, (
        "host-table-jar-verification.yml must verify SOURCE_SHA matches GITHUB_SHA"
    )
    assert 'test "$(git rev-parse HEAD)" = "$SOURCE_SHA"' in reusable_runs, (
        "host-table-jar-verification.yml must verify checked-out HEAD matches SOURCE_SHA"
    )
    assert any(
        step.get("uses", "").startswith("actions/checkout@")
        and (step.get("with") or {}).get("repository") == "turboism/cubism-host-artifacts"
        for step in reusable_job.get("steps", [])
    ), "host-table-jar-verification.yml must check out turboism/cubism-host-artifacts"

    ci_job = ci_workflow["jobs"].get(name)
    assert ci_job is not None, f"ci.yml is missing {name}"
    ci_if = str(ci_job.get("if", ""))
    assert "github.repository == 'turboism/Turboism'" in ci_if, (
        "ci.yml host-table-jar-verification must be restricted to turboism/Turboism"
    )
    assert "github.event_name == 'push'" in ci_if, (
        "ci.yml host-table-jar-verification must run on main pushes"
    )
    assert "github.event_name == 'merge_group'" in ci_if, (
        "ci.yml host-table-jar-verification must run on merge_group events"
    )
    assert "github.event.pull_request.head.repo.full_name == github.repository" in ci_if, (
        "ci.yml host-table-jar-verification must skip fork pull requests"
    )
    assert ci_job.get("uses") == reusable_ref, f"ci.yml {name} must call {reusable_ref}"
    assert ci_job.get("secrets") == "inherit", f"ci.yml {name} must use secrets: inherit"
    assert (ci_job.get("with") or {}).get("source_sha") == "${{ github.sha }}", (
        f"ci.yml {name} must pass source_sha: ${{{{ github.sha }}}}"
    )
    assert (ci_job.get("with") or {}).get("require_token") is False, (
        f"ci.yml {name} must pass require_token: false so PRs without the secret rely on devCheck offline gate"
    )

    release_jobs = release_workflow["jobs"]
    assert name in release_jobs, f"release.yml is missing {name}"
    assert name not in release_jobs["build"]["needs"], (
        "host-table-jar-verification must run beside the candidate build, not serialize it"
    )
    for gated in ("sign-framework-update", "verify-release-candidate", "publish-nightly"):
        assert name in release_jobs[gated]["needs"], f"{gated} must wait for {name}"
        condition = release_jobs[gated].get("if", "")
        assert f"needs.{name}.result" in condition, f"{gated} must fail closed when {name} fails"
    rel_job = release_jobs[name]
    assert rel_job["needs"] == "preflight" and rel_job["if"] == release_jobs["build"]["if"], (
        f"release.yml {name} must test every channel that produces a candidate"
    )
    assert rel_job.get("uses") == reusable_ref, f"release.yml {name} must call {reusable_ref}"
    assert rel_job.get("secrets") == "inherit", f"release.yml {name} must use secrets: inherit"
    assert (rel_job.get("with") or {}).get("source_sha") == "${{ github.sha }}", (
        f"release.yml {name} must pass source_sha: ${{{{ github.sha }}}}"
    )
    assert (rel_job.get("with") or {}).get("require_token") is True, (
        f"release.yml {name} must pass literal require_token: true (fail-closed)"
    )


def check_channel_topology(document: dict) -> None:
    """One serial no-clean channel chain and one real per-channel package matrix."""
    chains = {
        name: job
        for name, job in document["jobs"].items()
        if "FrameworkBuildInfoTest" in job_runs(job)
    }
    assert len(chains) == 1, (
        f"the no-clean channel chain must run in exactly one job: {sorted(chains)}"
    )
    job = next(iter(chains.values()))
    assert not job.get("strategy"), "the channel switch chain must not be duplicated per channel"
    found = re.findall(r"-PturboismChannel=([a-z]+)", job_runs(job))
    assert found == CHANNEL_SWITCH_CHAIN, f"the chain must run beta->nightly->stable once: {found}"
    # A QA identity injected first makes the beta/nightly runs fail the channel
    # consistency check instead of exercising a real switch.
    runs = [step.get("run", "") for step in job["steps"]]
    chain = next(index for index, run in enumerate(runs) if "FrameworkBuildInfoTest" in run)
    identity = next(
        (index for index, run in enumerate(runs) if "TURBOISM_BUILD_CHANNEL=" in run), None
    )
    assert identity is None or chain < identity, (
        "the QA identity must be injected after the no-clean channel chain"
    )

    packages = [
        (name, job)
        for name, job in document["jobs"].items()
        if ((job.get("strategy") or {}).get("matrix") or {}).get("channel")
    ]
    assert len(packages) == 1, (
        f"exactly one channel package matrix is allowed: {[n for n, _ in packages]}"
    )
    name, package = packages[0]
    assert package["strategy"]["matrix"]["channel"] == ["stable", "beta", "nightly"], (
        "channel matrix changed"
    )
    assert package.get("if") == NON_PR_EVENT_CONDITION, (
        "three-channel package matrix must run on main pushes only, never on pull requests"
    )
    assert "release-gates" in str(package.get("needs")), (
        "channel packages must consume the shared upstream gate"
    )
    package_runs = job_runs(package)
    for marker in (
        "assemble-release.sh",
        "scripts/release/verify-release.py",
        "scripts/test/verify_built_identity.py",
    ):
        assert marker in package_runs, (
            f"channel packaging lost real artifact verification: {marker}"
        )


def check_main_concurrency(root: Path) -> None:
    """PR-and-main workflows must cancel superseded PR runs only, and isolate main pushes per commit."""
    for name in MAIN_SAFE_CONCURRENCY_WORKFLOWS:
        document = workflow_document(root, name)
        concurrency = document.get("concurrency") or {}
        assert concurrency.get("cancel-in-progress") == PR_CONCURRENCY_CANCEL, (
            f"{name} must set concurrency.cancel-in-progress to {PR_CONCURRENCY_CANCEL!r} "
            f"so main push builds queue instead of cancelling; got {concurrency.get('cancel-in-progress')!r}"
        )
        if name in SHA_ISOLATED_PUSH_CONCURRENCY_WORKFLOWS:
            group = str(concurrency.get("group", ""))
            assert PUSH_SHA_CONCURRENCY_TOKEN in group, (
                f"{name} must isolate main push concurrency per github.sha "
                f"({PUSH_SHA_CONCURRENCY_TOKEN!r}) so rapid merges cannot evict queued runs; "
                f"got {group!r}"
            )


def check_job_timeouts(root: Path) -> None:
    """Every runner job across .github/workflows/ must declare an explicit timeout-minutes."""
    missing: list[str] = []
    for path in sorted((root / ".github/workflows").glob("*.yml")):
        document = yaml.safe_load(path.read_text(encoding="utf-8"))
        for job_name, job in (document.get("jobs") or {}).items():
            if "runs-on" not in job:
                continue
            timeout = job.get("timeout-minutes")
            if isinstance(timeout, bool) or not isinstance(timeout, int) or timeout <= 0:
                missing.append(f"{path.name}:{job_name} (timeout-minutes={timeout!r})")
    assert not missing, "runner jobs missing explicit positive timeout-minutes: " + ", ".join(
        missing
    )


def check_history_gate(root: Path) -> None:
    """The required history gate scans reachable history and rotates its boundary cache."""
    document = workflow_document(root, "remote-hygiene.yml")
    triggers = document.get("on", document.get(True)) or {}
    assert "pull_request" in triggers, "history hygiene must gate every pull request"
    assert "merge_group" in triggers and not triggers["merge_group"], (
        "history hygiene must gate every merge_group without filters"
    )
    assert triggers.get("push") == {"branches": ["main"]}, (
        "history hygiene push trigger must target main only to avoid duplicate PR branch runs"
    )
    job = next(iter(document["jobs"].values()))
    assert job.get("name") == "scan reachable history", "the required history check name must stay"
    assert "scripts/check_remote_hygiene.py --all" in job_runs(job), (
        "the history gate must scan reachable history"
    )
    for name, fingerprint in HISTORY_BOUNDARY_WORKFLOWS:
        steps = [
            step
            for job in workflow_document(root, name)["jobs"].values()
            for step in job.get("steps", [])
        ]
        assert any("--boundary-file" in step.get("run", "") for step in steps), (
            f"{name} must consume the verified boundary file"
        )
        cache = next(
            step
            for step in steps
            if "remote-hygiene-boundary.json" in str((step.get("with") or {}).get("path", ""))
        )
        key, restore = str(cache["with"]["key"]), str(cache["with"].get("restore-keys", ""))
        for token in (fingerprint, "github.sha", "github.run_id", "github.run_attempt"):
            assert token in key, (
                f"{name} boundary cache key must include {token} to rotate per commit and run"
            )
        assert fingerprint in restore, (
            f"{name} boundary cache must restore by the rules fingerprint"
        )


def check_main_ruleset_merge_queue_contract(
    root: Path,
    ruleset_config: dict | None = None,
    workflows: dict[str, dict] | None = None,
) -> None:
    """Every required status check in protect-main must have an unfiltered merge_group workflow."""
    if ruleset_config is None:
        ruleset_path = root / MAIN_RULESET_CONFIG
        assert ruleset_path.is_file(), (
            f"missing declarative main ruleset config: {MAIN_RULESET_CONFIG}"
        )
        ruleset_config = json.loads(ruleset_path.read_text(encoding="utf-8"))

    baseline = ruleset_config.get("baseline") or {}
    assert baseline.get("ruleset_name") == "protect-main", (
        f"{MAIN_RULESET_CONFIG} must declare ruleset_name='protect-main'"
    )
    assert baseline.get("enforcement") == "active", (
        f"{MAIN_RULESET_CONFIG} must keep protect-main enforcement='active'"
    )
    assert baseline.get("bypass_actors") == [], (
        f"{MAIN_RULESET_CONFIG} must preserve zero bypass actors (bypass_actors: [])"
    )

    rules_by_type = {
        rule["type"]: rule
        for rule in baseline.get("rules") or []
        if isinstance(rule, dict) and rule.get("type")
    }
    assert "merge_queue" in rules_by_type, (
        f"{MAIN_RULESET_CONFIG} must declare an active merge_queue rule"
    )
    mq_params = rules_by_type["merge_queue"].get("parameters") or {}
    assert mq_params.get("grouping_strategy") == "ALLGREEN", (
        f"protect-main merge_queue must use grouping_strategy='ALLGREEN', "
        f"got {mq_params.get('grouping_strategy')!r}"
    )
    mq_timeout = mq_params.get("check_response_timeout_minutes")
    assert isinstance(mq_timeout, int) and not isinstance(mq_timeout, bool) and mq_timeout > 0, (
        f"protect-main merge_queue must set positive check_response_timeout_minutes, got {mq_timeout!r}"
    )
    min_entries = mq_params.get("min_entries_to_merge")
    max_build = mq_params.get("max_entries_to_build")
    max_merge = mq_params.get("max_entries_to_merge")
    assert isinstance(min_entries, int) and not isinstance(min_entries, bool) and min_entries >= 1
    assert isinstance(max_build, int) and not isinstance(max_build, bool) and max_build >= 1
    assert (
        isinstance(max_merge, int) and not isinstance(max_merge, bool) and max_merge >= min_entries
    )

    assert "required_status_checks" in rules_by_type, (
        f"{MAIN_RULESET_CONFIG} must declare required_status_checks"
    )
    required_checks = (rules_by_type["required_status_checks"].get("parameters") or {}).get(
        "required_status_checks"
    ) or []
    assert required_checks, f"{MAIN_RULESET_CONFIG} required_status_checks must not be empty"

    if workflows is None:
        workflows = {
            path.name: yaml.safe_load(path.read_text(encoding="utf-8")) or {}
            for path in sorted((root / ".github/workflows").glob("*.yml"))
        }

    jobs_by_context: dict[str, list[tuple[str, str, dict, dict]]] = {}
    for wf_name, wf_doc in workflows.items():
        for job_id, job_doc in (wf_doc.get("jobs") or {}).items():
            if not isinstance(job_doc, dict):
                continue
            context = str(job_doc.get("name") or job_id)
            jobs_by_context.setdefault(context, []).append((wf_name, job_id, job_doc, wf_doc))

    for check in required_checks:
        context = str(check.get("context", "")).strip()
        assert context, f"{MAIN_RULESET_CONFIG} contains a required status check with empty context"
        matches = jobs_by_context.get(context) or []
        assert matches, (
            f"protect-main required status check {context!r} has no matching job in "
            f".github/workflows/*.yml; add a workflow job named {context!r} with an unfiltered "
            f"`merge_group:` trigger before requiring it in {MAIN_RULESET_CONFIG}"
        )
        for wf_name, job_id, job_doc, wf_doc in matches:
            triggers = wf_doc.get("on", wf_doc.get(True)) or {}
            assert "merge_group" in triggers, (
                f"workflow {wf_name} owns required check {context!r} (job {job_id}) but does not "
                f"declare a `merge_group:` trigger; without `merge_group:` the merge queue will "
                f"stall waiting for {context!r}"
            )
            assert not triggers["merge_group"], (
                f"workflow {wf_name} owns required check {context!r} (job {job_id}) and must not "
                f"filter `merge_group:` (got {triggers['merge_group']!r})"
            )
            concurrency = wf_doc.get("concurrency")
            if isinstance(concurrency, dict) and "cancel-in-progress" in concurrency:
                cancel = concurrency["cancel-in-progress"]
                assert cancel is False or cancel == PR_CONCURRENCY_CANCEL, (
                    f"workflow {wf_name} owns required check {context!r} and must not cancel "
                    f"merge_group runs (set concurrency.cancel-in-progress to "
                    f"{PR_CONCURRENCY_CANCEL!r} or false; got {cancel!r})"
                )
            job_timeout = job_doc.get("timeout-minutes")
            if isinstance(job_timeout, int) and not isinstance(job_timeout, bool):
                assert job_timeout <= mq_timeout, (
                    f"workflow {wf_name} job {job_id} ({context!r}) timeout-minutes={job_timeout} "
                    f"exceeds protect-main merge_queue check_response_timeout_minutes={mq_timeout}"
                )


def check_audit_rulesets_workflow_contract(
    root: Path,
    workflow: dict | None = None,
) -> None:
    """Enforce read-only, least-privilege drift audit invariants on audit-rulesets.yml."""
    wf_name = "audit-rulesets.yml"
    wf_doc = workflow_document(root, wf_name) if workflow is None else workflow
    assert wf_doc.get("permissions") == {"contents": "read"}, (
        f"{wf_name} must fix top-level permissions to contents: read"
    )
    triggers = wf_doc.get("on", wf_doc.get(True)) or {}
    for required_trigger in ("schedule", "workflow_dispatch", "push", "pull_request"):
        assert required_trigger in triggers, f"{wf_name} must declare '{required_trigger}' trigger"
    assert "merge_group" not in triggers, (
        f"{wf_name} is non-required and must not declare a merge_group trigger"
    )
    expected_paths = {
        "tooling/rulesets/**",
        "scripts/sync_downstream_rulesets.py",
        ".github/workflows/audit-rulesets.yml",
    }
    push_trigger = triggers["push"] or {}
    assert push_trigger.get("branches") == ["main"], (
        f"{wf_name} push trigger must target branches: [main]"
    )
    assert expected_paths <= set(push_trigger.get("paths") or ()), (
        f"{wf_name} push paths must include {sorted(expected_paths)}"
    )
    pr_trigger = triggers["pull_request"] or {}
    assert expected_paths <= set(pr_trigger.get("paths") or ()), (
        f"{wf_name} pull_request paths must include {sorted(expected_paths)}"
    )

    jobs = wf_doc.get("jobs") or {}
    assert jobs, f"{wf_name} must declare at least one job"
    all_steps: list[dict] = []
    for job_id, job_doc in jobs.items():
        assert isinstance(job_doc, dict), f"{wf_name} job {job_id} must be a mapping"
        assert "permissions" not in job_doc, (
            f"{wf_name} job {job_id} must not override top-level read-only permissions"
        )
        assert job_doc.get("runs-on") == "ubuntu-24.04", (
            f"{wf_name} job {job_id} must pin runs-on: ubuntu-24.04"
        )
        assert "secrets." not in str(job_doc), f"{wf_name} job {job_id} must not reference secrets"
        for step in job_doc.get("steps") or []:
            assert isinstance(step, dict)
            run_cmd = str(step.get("run") or "")
            assert "--mode apply" not in run_cmd, (
                f"{wf_name} must stay read-only and never invoke --mode apply"
            )
            if str(step.get("uses") or "").startswith("actions/checkout@"):
                assert (step.get("with") or {}).get("persist-credentials") is False, (
                    f"{wf_name} checkout step must set persist-credentials: false"
                )
            all_steps.append(step)

    run_commands = [str(step.get("run") or "") for step in all_steps]
    assert any(
        "scripts/sync_downstream_rulesets.py --main --validate-config" in cmd
        for cmd in run_commands
    ), f"{wf_name} must run --main --validate-config"
    assert any(
        "scripts/sync_downstream_rulesets.py --validate-config" in cmd for cmd in run_commands
    ), f"{wf_name} must run downstream --validate-config"
    assert any(
        "scripts/sync_downstream_rulesets.py --print-remediation-summary --github-step-summary"
        in cmd
        for cmd in run_commands
    ), (
        f"{wf_name} must write downstream PR remediation summary when downstream-rulesets.json changes"
    )
    assert any("scripts/test/test_sync_downstream_rulesets.py" in cmd for cmd in run_commands), (
        f"{wf_name} must run scripts/test/test_sync_downstream_rulesets.py"
    )

    audit_steps = [
        step
        for step in all_steps
        if "scripts/sync_downstream_rulesets.py --main --mode audit" in str(step.get("run") or "")
    ]
    assert len(audit_steps) == 1, f"{wf_name} must run --main --mode audit in one step"
    audit_if = str(audit_steps[0].get("if") or "")
    assert (
        "refs/heads/main" in audit_if
        and "schedule" in audit_if
        and "workflow_dispatch" in audit_if
        and "push" in audit_if
    ), f"{wf_name} live audit step must be gated to main schedule/workflow_dispatch/push events"
    assert (audit_steps[0].get("env") or {}).get("GITHUB_TOKEN") == "${{ github.token }}", (
        f"{wf_name} live audit step must pass GITHUB_TOKEN: ${{{{ github.token }}}}"
    )

    for downstream_job_id, expected_repos, expect_continue_on_error in (
        (
            "audit-downstream-web-repos",
            ("turboism/turboism-www", "turboism/turboism-docs"),
            False,
        ),
        (
            "audit-downstream-pending-repos",
            ("turboism/turboism-plugin-directory", "turboism/cubism-host-artifacts"),
            True,
        ),
    ):
        assert downstream_job_id in jobs, f"{wf_name} must declare job '{downstream_job_id}'"
        ds_job = jobs[downstream_job_id]
        ds_if = str(ds_job.get("if") or "")
        assert (
            "refs/heads/main" in ds_if
            and "schedule" in ds_if
            and "workflow_dispatch" in ds_if
            and "push" in ds_if
        ), (
            f"{wf_name} job {downstream_job_id} must be gated to main "
            "schedule/workflow_dispatch/push events"
        )
        ds_audit_steps = [
            step
            for step in ds_job.get("steps") or []
            if "scripts/sync_downstream_rulesets.py --mode audit" in str(step.get("run") or "")
        ]
        assert len(ds_audit_steps) == 1, (
            f"{wf_name} job {downstream_job_id} must run --mode audit in one step"
        )
        ds_step = ds_audit_steps[0]
        ds_cmd = str(ds_step.get("run") or "")
        for repo in expected_repos:
            assert f"--repo {repo}" in ds_cmd, (
                f"{wf_name} job {downstream_job_id} must audit --repo {repo}"
            )
        assert "--github-step-summary" in ds_cmd, (
            f"{wf_name} job {downstream_job_id} must pass --github-step-summary"
        )
        assert (ds_step.get("env") or {}).get("GITHUB_TOKEN") == "${{ github.token }}", (
            f"{wf_name} job {downstream_job_id} must pass GITHUB_TOKEN: ${{{{ github.token }}}}"
        )
        actual_continue = bool(ds_step.get("continue-on-error", False))
        assert actual_continue is expect_continue_on_error, (
            f"{wf_name} job {downstream_job_id} continue-on-error must be "
            f"{expect_continue_on_error}, got {actual_continue}"
        )
