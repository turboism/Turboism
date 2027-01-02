"""Workflow, release-gate, channel-topology, and ruleset checks."""

from __future__ import annotations

import ast
import re
import textwrap
from pathlib import Path

import yaml

from ci_coverage_tests.manifest_and_parser import (
    AFFECTED_TEST_SELECTOR,
    BUILDSRC_SPOTLESS_TASK,
    BUILDSRC_TEST_TASK,
    CI_AGGREGATOR_JOB_ID,
    CI_PLUGINS_JOB_ID,
    CI_PR_JOB_ID,
    CI_RUNNER_JOB_IDS,
    CI_RUNTIME_JOB_ID,
    COMPLETED_COMMIT_EVENT_CONDITION,
    FORBIDDEN_BROAD_CHANNEL_PATHS,
    FORMAL_RELEASE_GATE,
    HISTORY_BOUNDARY_WORKFLOWS,
    MAIN_SAFE_CONCURRENCY_WORKFLOWS,
    NON_PR_EVENT_CONDITION,
    PACKAGING_GATE,
    PR_CONCURRENCY_CANCEL,
    PR_EVENT_CONDITION,
    PR_TASK_ARRAY,
    PUSH_SHA_CONCURRENCY_TOKEN,
    SHA_ISOLATED_PUSH_CONCURRENCY_WORKFLOWS,
    SHARD_GATES,
    SHARD_PLUGINS_GATE,
    SHARD_RUNTIME_GATE,
    gate_commands,
    job_runs,
    workflow_document,
)
from ci_coverage_tests.ruleset_checks import (
    check_audit_rulesets_workflow_contract as check_audit_rulesets_workflow_contract,
)
from ci_coverage_tests.ruleset_checks import (
    check_main_ruleset_merge_queue_contract as check_main_ruleset_merge_queue_contract,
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


def _gradle_steps(job: dict) -> list[dict]:
    """Return the steps that invoke Gradle in one job."""
    return [step for step in job.get("steps", []) if "./gradlew" in step.get("run", "")]


def check_workflow(root: Path, gates: dict[str, set[str]]) -> None:
    workflow = workflow_document(root, "ci.yml")
    jobs = workflow["jobs"]
    triggers = workflow.get("on", workflow.get(True, {}))
    assert "pull_request" in triggers and "merge_group" in triggers and "push" in triggers, (
        "missing ordinary CI event (expected pull_request, merge_group, and push)"
    )
    assert not triggers["pull_request"], "pull requests must not be path/branch filtered"
    assert not triggers["merge_group"], "merge queue groups must not be filtered"
    assert triggers["push"] == {"branches": ["main"]}, "main pushes must run CI"
    assert workflow.get("permissions") == {"contents": "read"}, "CI must be read-only"
    assert "secrets." not in str(workflow), "ordinary CI must not consume secrets"
    assert "devCheck" in {job.get("name") for job in jobs.values()}, (
        "the required devCheck check name must stay"
    )
    assert gates["ci.yml"] == set(SHARD_GATES), (
        f"CI must execute both shard aggregates: {sorted(gates['ci.yml'])}"
    )
    assert gate_commands(workflow, "devCheck", allow_event_partition=True) == []
    assert gate_commands(workflow, "checkCompletedCommit", allow_event_partition=True) == []

    aggregator = jobs[CI_AGGREGATOR_JOB_ID]
    assert aggregator.get("name") == "devCheck", (
        "the aggregator job must own the required devCheck name"
    )
    assert set(aggregator.get("needs") or []) == set(CI_RUNNER_JOB_IDS), (
        "the devCheck aggregator must depend on the PR lane and both completed-commit shards"
    )
    assert aggregator.get("if") == "always()", (
        "the devCheck aggregator must run after skipped lanes"
    )
    assert aggregator.get("runs-on") == "ubuntu-24.04"
    assert not aggregator.get("continue-on-error")
    aggregator_steps = aggregator.get("steps") or []
    assert len(aggregator_steps) == 1, "the devCheck aggregator must stay one lightweight check"
    aggregator_env = aggregator_steps[0].get("env") or {}
    for job_id, env_key in (
        (CI_PR_JOB_ID, "PR_RESULT"),
        (CI_RUNTIME_JOB_ID, "RUNTIME_INTEGRATION_RESULT"),
        (CI_PLUGINS_JOB_ID, "PLUGINS_GATES_RESULT"),
    ):
        assert aggregator_env.get(env_key) == f"${{{{ needs.{job_id}.result }}}}", (
            f"the devCheck aggregator must read needs.{job_id}.result"
        )
    aggregator_run = aggregator_steps[0].get("run", "")
    for marker in ('case "$result" in', "success)", "skipped)", "exit 1", "success_count"):
        assert marker in aggregator_run, (
            f"the devCheck aggregator must fail closed when an upstream lane fails: missing {marker}"
        )

    pr_job = jobs[CI_PR_JOB_ID]
    runtime_job = jobs[CI_RUNTIME_JOB_ID]
    plugins_job = jobs[CI_PLUGINS_JOB_ID]
    assert pr_job.get("if") == PR_EVENT_CONDITION, "the PR lane must run only on pull_request"
    assert runtime_job.get("if") == COMPLETED_COMMIT_EVENT_CONDITION
    assert plugins_job.get("if") == COMPLETED_COMMIT_EVENT_CONDITION
    for job in (pr_job, runtime_job, plugins_job):
        assert job.get("runs-on") == "ubuntu-24.04", "CI runner jobs must use ubuntu-24.04"
        assert "needs" not in job, "parallel CI shards must not serialize on each other"
        timeout = job.get("timeout-minutes")
        assert isinstance(timeout, int) and not isinstance(timeout, bool) and timeout > 0, (
            "CI runner jobs need a positive timeout-minutes"
        )
        checkout_steps = [
            step
            for step in job.get("steps", [])
            if step.get("uses", "").startswith("actions/checkout@")
        ]
        assert len(checkout_steps) == 1
        checkout_with = checkout_steps[0].get("with") or {}
        assert checkout_with.get("ref") == "${{ github.sha }}"
        assert checkout_with.get("fetch-depth") == 0
        assert checkout_with.get("persist-credentials") is False
        java_steps = [
            step
            for step in job.get("steps", [])
            if step.get("uses", "").startswith("actions/setup-java@")
        ]
        assert (
            len(java_steps) == 1 and (java_steps[0].get("with") or {}).get("java-version") == "17"
        )
    for job in jobs.values():
        assert not job.get("permissions"), "job must inherit read-only permissions"
        if "runs-on" in job:
            timeout = job.get("timeout-minutes")
            assert isinstance(timeout, int) and not isinstance(timeout, bool) and timeout > 0, (
                "runner jobs need a positive timeout-minutes"
            )
    for job_id in CI_RUNNER_JOB_IDS:
        job_text = str(jobs[job_id])
        assert "pip install" in job_text and "ast-grep-cli==0.51.4" in job_text, (
            f"{job_id} must install the pinned ast-grep-cli toolchain during setup"
        )
    cache_steps = [
        (job_id, step)
        for job_id, job in jobs.items()
        for step in job.get("steps", [])
        if "scripts/check-gradle-config-cache.sh" in step.get("run", "")
    ]
    assert any(
        job_id == CI_RUNTIME_JOB_ID and not step.get("if") for job_id, step in cache_steps
    ), "the runtime shard must verify Gradle configuration cache compatibility"
    assert any(
        job_id == CI_PR_JOB_ID
        and step.get("if") == "steps.pr.outputs.docs != 'base' && steps.pr.outputs.docs != 'plugin'"
        for job_id, step in cache_steps
    ), "the PR lane must keep the configuration cache compatibility check for Gradle runs"

    pr_steps = [
        step
        for job in jobs.values()
        for step in job.get("steps", [])
        if step.get("if") == PR_EVENT_CONDITION and "./gradlew" in step.get("run", "")
    ]
    assert len(pr_steps) == 1 and pr_steps[0]["run"].count("./gradlew") == 1, (
        "PR CI must run the selected checks in one Gradle invocation"
    )
    assert _gradle_steps(pr_job) == pr_steps, "the PR lane must own the single PR Gradle invocation"
    affected_step = pr_steps[0]
    assert f"{AFFECTED_TEST_SELECTOR} --pr --base" in affected_step["run"]
    assert 'mapfile -t TASKS <<< "$SELECTED"' in affected_step["run"]
    ci_commands = gate_commands(workflow, allow_event_partition=True)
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

    completed_gradle_steps = [
        (job_id, step)
        for job_id, job in jobs.items()
        if job.get("if") == COMPLETED_COMMIT_EVENT_CONDITION
        for step in _gradle_steps(job)
    ]
    assert {job_id for job_id, _ in completed_gradle_steps} == {
        CI_RUNTIME_JOB_ID,
        CI_PLUGINS_JOB_ID,
    } and len(completed_gradle_steps) == 2, (
        "merge_group and main push CI must invoke one Gradle command per parallel shard job"
    )
    runtime_commands = gate_commands(workflow, SHARD_RUNTIME_GATE, allow_event_partition=True)
    assert runtime_commands == [
        [
            "--no-daemon",
            BUILDSRC_TEST_TASK,
            BUILDSRC_SPOTLESS_TASK,
            SHARD_RUNTIME_GATE,
            "--console=plain",
            "--init-script",
            "gradle/init-ci-cache.gradle.kts",
        ]
    ], (
        "the runtime shard must run :buildSrc:test, :buildSrc:spotlessCheck, and devCheckRuntimeIntegration"
    )
    plugins_commands = gate_commands(workflow, SHARD_PLUGINS_GATE, allow_event_partition=True)
    assert plugins_commands == [
        [
            "--no-daemon",
            SHARD_PLUGINS_GATE,
            "--console=plain",
            "--init-script",
            "gradle/init-ci-cache.gradle.kts",
        ]
    ], "the plugins-and-gates shard must run devCheckPluginsGates"
    shard_commands = [command for command in ci_commands if set(command) & set(SHARD_GATES)]
    assert len(shard_commands) == 2 and all(
        len(set(command) & set(SHARD_GATES)) == 1 for command in shard_commands
    ), "each shard job must launch exactly one shard aggregate"
    for job in (runtime_job, plugins_job):
        env = _gradle_steps(job)[0].get("env") or {}
        sdk_base_ref = str(env.get("TURBOISM_SDK_API_BASE_REF", ""))
        assert "github.event.merge_group.base_sha" in sdk_base_ref, (
            "completed-commit shard steps must bind TURBOISM_SDK_API_BASE_REF to github.event.merge_group.base_sha"
        )
    gifsicle_steps = [
        (job_id, step)
        for job_id, job in jobs.items()
        if job.get("if") == COMPLETED_COMMIT_EVENT_CONDITION
        for step in job.get("steps", [])
        if "gifsicle" in step.get("run", "")
    ]
    assert len(gifsicle_steps) == 1 and gifsicle_steps[0][0] == CI_PLUGINS_JOB_ID, (
        "the plugins-and-gates shard must install gifsicle before running plugin tests"
    )
    plugins_env = _gradle_steps(plugins_job)[0].get("env") or {}
    assert plugins_env.get("TURBOISM_TEST_GIFSICLE") == "/usr/bin/gifsicle", (
        "the plugins-and-gates shard must pass TURBOISM_TEST_GIFSICLE to plugin tests"
    )
    guard_job_ids = {
        job_id
        for job_id, job in jobs.items()
        for step in job.get("steps", [])
        if step.get("run", "").strip() == "python3 scripts/test/test_ci_coverage.py"
    }
    assert guard_job_ids == set(CI_RUNNER_JOB_IDS), (
        "every CI runner job must execute its coverage guard"
    )
    for job_id in CI_RUNNER_JOB_IDS:
        guard_runs = [
            step
            for step in jobs[job_id].get("steps", [])
            if step.get("run", "").strip() == "python3 scripts/test/test_ci_coverage.py"
        ]
        assert guard_runs and all(
            not step.get("if") and not step.get("continue-on-error") for step in guard_runs
        ), "CI must execute its coverage guard unconditionally in each runner job"
        audit_runs = [
            step
            for step in jobs[job_id].get("steps", [])
            if step.get("run", "").strip() == "python3 scripts/check-workflows.py"
        ]
        assert audit_runs and all(
            not step.get("if") and not step.get("continue-on-error") for step in audit_runs
        ), "CI must audit workflow syntax and pins unconditionally in each runner job"
    artifact_names: list[str] = []
    for job_id, job in (
        (CI_PR_JOB_ID, pr_job),
        (CI_RUNTIME_JOB_ID, runtime_job),
        (CI_PLUGINS_JOB_ID, plugins_job),
    ):
        report_steps = [
            step
            for step in job.get("steps", [])
            if "python3 scripts/report_junit_failures.py" in step.get("run", "")
        ]
        assert len(report_steps) == 1 and report_steps[0].get("if") == "failure()", (
            f"{job_id} must publish JUnit failure annotations"
        )
        archive_steps = [
            step for step in job.get("steps", []) if "junit-reports.tar.gz" in step.get("run", "")
        ]
        assert len(archive_steps) == 1 and archive_steps[0].get("if") == "failure()", (
            f"{job_id} must archive JUnit reports on failure"
        )
        upload_steps = [
            step
            for step in job.get("steps", [])
            if step.get("uses", "").startswith("actions/upload-artifact@")
        ]
        assert len(upload_steps) == 1 and upload_steps[0].get("if") == "failure()", (
            f"{job_id} must upload JUnit reports on failure"
        )
        upload_with = upload_steps[0].get("with") or {}
        assert upload_with.get("path") == "${{ runner.temp }}/junit-reports"
        artifact_name = str(upload_with.get("name", ""))
        assert "${{ github.run_id }}-${{ github.run_attempt }}" in artifact_name, (
            f"{job_id} JUnit artifact name must rotate per run and attempt"
        )
        artifact_names.append(artifact_name)
    assert len(set(artifact_names)) == len(artifact_names), (
        "each CI runner job must upload JUnit reports under a distinct artifact name"
    )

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

    steps = pr_job["steps"]
    docs_scripts = {
        DOCS_CONDITION: ("test/check_markdown_links",),
        PLUGIN_DOCS_CONDITION: ("test/check_official_plugin_readmes", "sync_plugin_api"),
    }
    for condition, scripts in docs_scripts.items():
        (step,) = [item for item in steps if item.get("if") == condition]
        assert not step.get("continue-on-error")
        for script in scripts:
            assert f"scripts/{script}.py" in step["run"], condition
            assert f"scripts.test.test_{Path(script).name}" in step["run"], condition
        if condition == DOCS_CONDITION:
            assert WORKTREE_SCAN in step["run"]
    assert job_runs(pr_job).count(WORKTREE_SCAN) == 1
    for job_id in (CI_RUNTIME_JOB_ID, CI_PLUGINS_JOB_ID):
        assert WORKTREE_SCAN not in job_runs(jobs[job_id]), (
            f"{job_id} must not duplicate the PR documentation worktree scan"
        )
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
    for token in (
        "github.repository == 'turboism/Turboism'",
        "github.event_name == 'push'",
    ):
        assert token in ci_if, f"ci.yml {name} condition lost {token}"
    assert "pull_request" not in ci_if and "merge_group" not in ci_if, (
        "ci.yml host-table-jar-verification must stay off pull requests and merge_group to preserve tw-ci capacity"
    )
    assert ci_job.get("uses") == reusable_ref and ci_job.get("secrets") == "inherit"
    ci_with = ci_job.get("with") or {}
    assert (
        ci_with.get("source_sha") == "${{ github.sha }}" and ci_with.get("require_token") is False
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
    runs = job_runs(job)
    assert "scripts/check_remote_hygiene.py --all" in runs, (
        "the history gate must scan reachable history"
    )
    assert '--outgoing "${BASE_SHA}..HEAD"' in runs, (
        "pull request history hygiene must scan only outgoing PR commits when BASE_SHA is reachable"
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
