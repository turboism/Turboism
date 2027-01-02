"""Declarative main-ruleset and audit-workflow contract checks."""

from __future__ import annotations

import json
from pathlib import Path

import yaml

from ci_coverage_tests.manifest_and_parser import (
    MAIN_RULESET_CONFIG,
    PR_CONCURRENCY_CANCEL,
    workflow_document,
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
    assert mq_params.get("grouping_strategy") in {"ALLGREEN", "HEADGREEN"}, (
        f"protect-main merge_queue must use grouping_strategy in {{'ALLGREEN', 'HEADGREEN'}}, "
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
        "scripts/ruleset_reporting.py",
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
