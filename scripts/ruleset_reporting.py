"""Human-readable and GitHub Step Summary renderers for repository ruleset audits.

Stdlib only (zero external dependencies).
"""

from __future__ import annotations

from typing import Any


def extract_required_status_checks(desired: dict[str, Any]) -> list[dict[str, Any]]:
    """Return required_status_checks entries with a non-empty context from a ruleset payload."""
    for rule in desired.get("rules") or []:
        if isinstance(rule, dict) and rule.get("type") == "required_status_checks":
            checks = (rule.get("parameters") or {}).get("required_status_checks") or []
            return [c for c in checks if isinstance(c, dict) and c.get("context")]
    return []


def format_human_report(mode: str, results: list[dict[str, Any]], *, is_main: bool = False) -> str:
    """Render a concise human-readable audit or apply summary."""
    lines = [f"downstream-rulesets ({mode}):"]
    for item in results:
        repo = item["repository"]
        status = item["status"]
        if item["category"] == "managed":
            rs_id = item.get("ruleset_id")
            suffix = f" (ruleset_id={rs_id})" if rs_id is not None else ""
            lines.append(f"  [{status}] {repo}{suffix}")
            for diff in item.get("diffs") or []:
                lines.append(f"    - {diff}")
            direct_workflows = item.get("direct_main_push_workflows") or []
            if direct_workflows:
                lines.append(
                    "    ! note: direct-to-main workflows present: " + ", ".join(direct_workflows)
                )
        else:
            lines.append(f"  [{status}] {repo} (reason={item['reason']})")
            if item.get("summary"):
                lines.append(f"    - {item['summary']}")
            if item.get("ready_to_onboard"):
                lines.append(
                    "    ! Rulesets API returned HTTP 200; plan appears upgraded and ready "
                    "to move into managed_repositories."
                )
            lines.append("    - Alternative local governance:")
            for step in item.get("alternative_governance") or []:
                lines.append(f"      * {step}")
            lines.append("    - Upgrade & onboarding steps:")
            for step in item.get("upgrade_onboarding_steps") or []:
                lines.append(f"      * {step}")
    if mode == "apply" and any(
        item["category"] == "managed" and item["status"] in ("CREATED", "UPDATED")
        for item in results
    ):
        main_flag = "--main " if is_main else ""
        lines.append(
            f"  Next step: verify sync with "
            f"`python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit`"
        )
    return "\n".join(lines)


def render_remediation_summary(
    config: dict[str, Any],
    *,
    is_main: bool,
    drifted_results: list[dict[str, Any]] | None = None,
) -> str:
    """Render Markdown remediation summary for GITHUB_STEP_SUMMARY."""
    baseline = config.get("baseline") or {}
    ruleset_name = baseline.get("ruleset_name", "protect-main")
    config_rel = (
        "tooling/rulesets/main-ruleset.json"
        if is_main
        else "tooling/rulesets/downstream-rulesets.json"
    )
    managed = config.get("managed_repositories") or []
    if not managed:
        return (
            f"## Repository Ruleset Remediation Summary (`{ruleset_name}`)\n\n"
            f"No managed repositories are configured in `{config_rel}`; nothing to reconcile.\n"
        )
    primary_entry = managed[0]
    primary_repo = primary_entry["repository"]
    ruleset_id = primary_entry.get("expected_ruleset_id") or (
        baseline.get("source_ruleset_id") if is_main else None
    )
    required_checks = [
        f"`{c['context']}`" for c in extract_required_status_checks(baseline) if c.get("context")
    ]
    checks_text = " and ".join(required_checks) if required_checks else "all required status checks"
    main_flag = "--main " if is_main else ""
    id_label = f" (ID `{ruleset_id}`)" if ruleset_id is not None else ""
    sync_label = (
        f"[IN_SYNC] {primary_repo} (ruleset_id={ruleset_id})"
        if ruleset_id is not None
        else f"[IN_SYNC] {primary_repo}"
    )
    has_merge_queue = any(
        isinstance(rule, dict) and rule.get("type") == "merge_queue"
        for rule in (baseline.get("rules") or [])
    )

    lines: list[str] = []
    if drifted_results is not None:
        lines.append(f"## Repository Ruleset Drift Detected (`{ruleset_name}`)")
        lines.append("")
        lines.append(
            f"Live ruleset configuration drifted from declarative baseline `{config_rel}`:"
        )
        lines.append("")
        for item in drifted_results:
            rs_id = item.get("ruleset_id")
            suffix = f" (ruleset_id=`{rs_id}`)" if rs_id is not None else ""
            lines.append(f"- **`{item['repository']}`**{suffix}")
            for diff in item.get("diffs") or []:
                lines.append(f"  - `{diff}`")
            direct_workflows = item.get("direct_main_push_workflows") or []
            if direct_workflows:
                lines.append(
                    "  - Direct-to-main workflows present: "
                    + ", ".join(f"`{wf}`" for wf in direct_workflows)
                )
    else:
        lines.append(f"## Manual Admin Sync Reminder (`{config_rel}` modified)")
        lines.append("")
        lines.append(
            f"This pull request modifies `{config_rel}`. Because CI enforces a "
            "zero-standing-admin-credentials policy and runs read-only audits only, "
            f"a repository administrator must reconcile live `{ruleset_name}`{id_label} "
            "after this PR merges."
        )

    step1_text = (
        f"1. Confirm `main` is green ({checks_text}) before enabling or updating "
        "`merge_queue`, so queued PRs are not evicted due to a pre-existing failure on `main`."
        if has_merge_queue
        else f"1. Confirm `main` is green ({checks_text}) before enabling or updating "
        "`required_status_checks`."
    )
    checklist_doc = (
        "docs/architecture/ARCHITECTURE_GOVERNANCE.md"
        if is_main
        else "docs/architecture/DOWNSTREAM_RULESETS.md"
    )
    lines.extend(
        [
            "",
            f"### Admin Reconciliation Checklist (`{checklist_doc}`)",
            "",
            step1_text,
            f"2. Run `python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit` "
            f"locally to inspect the reported diff against `{config_rel}`.",
            f"3. Reconcile `{ruleset_name}`{id_label} idempotently with an explicit temporary "
            "repository-admin token:",
            "   ```sh",
            f'   GITHUB_TOKEN="<admin-token>" python3 scripts/sync_downstream_rulesets.py '
            f"{main_flag}--mode apply",
            "   ```",
            f"4. Re-run `python3 scripts/sync_downstream_rulesets.py {main_flag}--mode audit` "
            "(and optionally trigger `.github/workflows/audit-rulesets.yml` via "
            f"`workflow_dispatch`) to verify `{sync_label}` with exit code `0`.",
            "",
        ]
    )
    return "\n".join(lines)


def render_exception_summary(exception_results: list[dict[str, Any]]) -> str:
    """Render Markdown governance status for known exception repositories."""
    lines = ["## Known Exception Repositories", ""]
    for item in exception_results:
        repo = item["repository"]
        status = item["status"]
        reason = item.get("reason", "unknown")
        http_status = item.get("observed_http_status")
        http_label = f"HTTP `{http_status}`" if http_status is not None else "unprobed"
        lines.append(
            f"- **`{repo}`** (`{status}`, reason: `{reason}`, rulesets probe: {http_label})"
        )
        if item.get("summary"):
            lines.append(f"  - {item['summary']}")
        if item.get("ready_to_onboard"):
            lines.append(
                "  - **Plan upgrade detected**: Rulesets API returned HTTP `200`; ready to move "
                "into `managed_repositories` in `tooling/rulesets/downstream-rulesets.json`."
            )
        else:
            lines.append(
                "  - Plan upgrade probe: `ready_to_onboard=false` (remains under local hook governance)."
            )
    lines.append("")
    return "\n".join(lines)
