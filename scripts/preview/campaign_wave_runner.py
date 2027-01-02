#!/usr/bin/env python3
"""Assisted campaign wave planner, runner, and coverage sync CLI.

Compares scripts/preview/host-validation-tasks.json and
compatibility/cubism/reviewed-releases.json against
validation/cubism-version-matrix/campaign-jobs.json to emit missing or
unconfirmed (task, version) specs, then drives execution strictly through
scripts/preview/host_validation.py (prepare, submit, wait) and synchronizes
results through scripts/preview/sync_campaign_ledger.py and
scripts/generate_compatibility_matrix.py.

This CLI never bypasses the local FIFO queue, never launches Cubism directly,
and never runs automatically in headless CI.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shlex
import subprocess
import sys
from datetime import UTC, datetime
from pathlib import Path
from typing import Any


def _repo_root(anchor: Path | str = __file__) -> Path:
    """Resolve the Turboism repository root by searching upward from ``anchor``."""
    path = Path(anchor).resolve()
    root = next(
        (
            p
            for p in (path, *path.parents)
            if (p / "gradle/common-java.gradle.kts").is_file()
            or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
        ),
        None,
    )
    if root is None:
        raise ValueError(f"no Turboism repository root above {path}")
    return root


ROOT = _repo_root()
_PREVIEW_DIR = str(Path(__file__).resolve().parent)
_SCRIPTS_DIR = str(ROOT / "scripts")
_DEV_DIR = str(ROOT / "scripts" / "dev")
for _entry in (_PREVIEW_DIR, _SCRIPTS_DIR, _DEV_DIR):
    if _entry not in sys.path:
        sys.path.insert(0, _entry)

import cubism_validation_inventory as inventory  # noqa: E402
import host_validation as scheduler  # noqa: E402
import host_validation_static_gates as static_gates  # noqa: E402
from compat_matrix.constants import BOUNDARY_TRIAGE, TASK_PLUGIN_ALIASES  # noqa: E402

DEFAULT_MANIFEST = ROOT / "scripts" / "preview" / "host-validation-tasks.json"
DEFAULT_REVIEWED = ROOT / "compatibility" / "cubism" / "reviewed-releases.json"
DEFAULT_LEDGER = ROOT / "validation" / "cubism-version-matrix" / "campaign-jobs.json"
PLUGIN_SMOKE_COMMAND = "scripts/preview/run-plugin-smoke-host-validation.sh"

# For plugins with multiple registered tasks, prefer the canonical automated
# task in unverified-plugin backfill waves. semantic-history-native-ui remains
# non-runnable for unattended queues and history-panel relies on
# semantic-history-primary.
PREFERRED_PLUGIN_TASKS: dict[str, tuple[str, ...]] = {
    "history-panel": ("semantic-history-primary",),
}


class WaveError(RuntimeError):
    """Exception raised for wave error."""

    pass


def compact_version(version: str) -> str:
    """Handle compact version for version."""
    return re.sub(r"\D", "", str(version))


def load_reviewed_versions(path: Path) -> tuple[list[str], dict[str, str]]:
    """Return (ordered compact codes, compact -> dotted version map)."""
    data = json.loads(path.read_text(encoding="utf-8"))
    releases = data.get("releases")
    if not isinstance(releases, list) or not releases:
        raise WaveError(f"reviewed releases file has no releases: {path}")
    codes: list[str] = []
    by_code: dict[str, str] = {}
    for entry in releases:
        dotted_ver = entry.get("version")
        if not isinstance(dotted_ver, str) or not dotted_ver:
            continue
        code = compact_version(dotted_ver)
        codes.append(code)
        by_code[code] = dotted_ver
    return codes, by_code


def load_ledger_states(
    ledger_path: Path,
    reviewed_by_code: dict[str, str],
) -> dict[str, dict[str, dict[str, Any]]]:
    """Return task -> compact_version -> latest FINAL classification.

    Mirrors compat_matrix.extract.load_campaign and render_markdown._host_cell:
    - verified: validationStatus == "PASS" (or terminalState == "succeeded")
    - boundary: triage.category in BOUNDARY_TRIAGE
    - unconfirmed: any other FINAL job carrying a status or triage category (?)
    """
    if not ledger_path.is_file():
        return {}
    doc = json.loads(ledger_path.read_text(encoding="utf-8"))
    latest: dict[str, dict[str, dict[str, Any]]] = {}
    for job in doc.get("jobs", []):
        if job.get("status") != "FINAL":
            continue
        task = job.get("task")
        raw_version = job.get("version")
        if not isinstance(task, str) or not task or not raw_version:
            continue
        code = compact_version(raw_version)
        if code not in reviewed_by_code:
            continue
        result = job.get("result") or job
        validation = result.get("validationStatus")
        terminal = result.get("terminalState")
        if validation is None:
            validation = {"succeeded": "PASS", "failed": "FAIL"}.get(terminal)
        triage = job.get("triage") or {}
        category = triage.get("category") or ""
        if validation == "PASS":
            state = "verified"
        elif category in BOUNDARY_TRIAGE:
            state = "boundary"
        elif validation or category:
            state = "unconfirmed"
        else:
            continue
        latest.setdefault(task, {})[code] = {
            "state": state,
            "validationStatus": validation,
            "terminalState": terminal,
            "triageCategory": category or None,
            "jobId": job.get("jobId"),
        }
    return latest


def load_manifest_raw_plugins(manifest_path: Path) -> dict[str, str | None]:
    """Return task_name -> canonical plugin directory name."""
    raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    mapping: dict[str, str | None] = {}
    for name, fields in (raw.get("tasks") or {}).items():
        alias = TASK_PLUGIN_ALIASES.get(name)
        declared = fields.get("plugin") if isinstance(fields, dict) else None
        mapping[name] = alias or declared
    return mapping


def discover_first_party_plugins(root: Path) -> list[str]:
    """Discover first party plugins."""
    plugins_dir = root / "plugins"
    if not plugins_dir.is_dir():
        return []
    return sorted(
        path.relative_to(plugins_dir).parts[0]
        for path in plugins_dir.glob("*/src/main/resources/META-INF/turboism/plugin.json")
    )


def find_unverified_plugins(
    root: Path,
    ledger_states: dict[str, dict[str, dict[str, Any]]],
) -> list[str]:
    """First-party plugins with zero host-verified (PASS) results in campaign-jobs.json."""
    verified_plugins: set[str] = set()
    for task_name, version_map in ledger_states.items():
        plugin = TASK_PLUGIN_ALIASES.get(task_name)
        if not plugin:
            continue
        if any(entry["state"] == "verified" for entry in version_map.values()):
            verified_plugins.add(plugin)
    return [
        plugin for plugin in discover_first_party_plugins(root) if plugin not in verified_plugins
    ]


def probe_kind_for(task: scheduler.Task) -> str:
    """Handle probe kind for for task."""
    if task.command == PLUGIN_SMOKE_COMMAND:
        return "lifecycle-smoke"
    return "dedicated"


def _parse_version_filter(
    raw_versions: str | None,
    reviewed_codes: list[str],
) -> list[str] | None:
    if raw_versions is None:
        return None
    if raw_versions.strip().lower() == "all":
        return list(reviewed_codes)
    codes: list[str] = []
    valid = set(reviewed_codes)
    for token in raw_versions.split(","):
        cleaned = compact_version(token.strip())
        if not cleaned:
            continue
        if cleaned not in valid:
            raise WaveError(f"unsupported Cubism version in --versions: {token.strip()}")
        if cleaned not in codes:
            codes.append(cleaned)
    if not codes:
        raise WaveError("--versions must list at least one reviewed Cubism version")
    return codes


def plan_wave(
    profile: str,
    *,
    manifest: scheduler.Manifest,
    manifest_plugins: dict[str, str | None],
    reviewed_codes: list[str],
    reviewed_by_code: dict[str, str],
    ledger_states: dict[str, dict[str, dict[str, Any]]],
    root: Path = ROOT,
    versions: list[str] | None = None,
    include_unconfirmed: bool = True,
    startup_assistance: bool = True,
    run_label: str = "wave",
    environment: dict[str, str] | None = None,
) -> dict[str, Any]:
    """Deterministically plan missing or unconfirmed (task, version) specs."""
    if profile not in {"unverified-plugins", "new-release", "unconfirmed"}:
        raise WaveError(f"unknown wave profile: {profile}")

    env = dict(environment or {})
    latest_code = reviewed_codes[-1]
    skipped_non_runnable: list[dict[str, Any]] = []
    skipped_static: list[dict[str, Any]] = []
    unmapped_unverified_plugins: list[str] = []
    unverified_plugins: list[str] = []
    items: list[dict[str, Any]] = []

    def add_candidate(task: scheduler.Task, version_code: str, reason: str) -> None:
        """Handle add candidate for task, version_code, reason."""
        if version_code not in task.versions:
            return
        if not task.runnable:
            skipped_non_runnable.append(
                {
                    "task": task.name,
                    "version": version_code,
                    "dottedVersion": reviewed_by_code[version_code],
                    "reason": reason,
                    "blockedReason": task.blocked_reason,
                }
            )
            return
        base_request = scheduler.parse_request(f"{task.name}:{version_code}", run_label, manifest)
        try:
            routed_request, outcome = static_gates.evaluate(
                base_request,
                scheduler.Request,
                manifest,
                env,
                startup_assistance=startup_assistance,
            )
        except static_gates.StaticGateRefusal as refusal:
            skipped_static.append(
                {
                    "task": task.name,
                    "version": version_code,
                    "dottedVersion": reviewed_by_code[version_code],
                    "skip": refusal.skip,
                    "reason": refusal.reason,
                    "detail": refusal.detail,
                }
            )
            return
        items.append(
            {
                "task": routed_request.task.name,
                "version": routed_request.version,
                "dottedVersion": reviewed_by_code[routed_request.version],
                "variant": routed_request.variant,
                "spec": routed_request.spec,
                "reason": reason,
                "probeKind": probe_kind_for(routed_request.task),
                "plugin": manifest_plugins.get(routed_request.task.name),
                "routedToAssisted": outcome.routed,
                "notes": list(outcome.notes),
            }
        )

    if profile == "unverified-plugins":
        unverified_plugins = find_unverified_plugins(root, ledger_states)
        plugin_to_tasks: dict[str, list[scheduler.Task]] = {}
        for task in manifest.tasks.values():
            plugin = manifest_plugins.get(task.name)
            if plugin:
                plugin_to_tasks.setdefault(plugin, []).append(task)

        selected_tasks: list[scheduler.Task] = []
        seen_task_names: set[str] = set()
        for plugin in unverified_plugins:
            candidates = sorted(plugin_to_tasks.get(plugin, []), key=lambda item: item.name)
            if not candidates:
                unmapped_unverified_plugins.append(plugin)
                continue
            preferred = PREFERRED_PLUGIN_TASKS.get(plugin)
            if preferred:
                chosen = [manifest.tasks[name] for name in preferred if name in manifest.tasks]
                for task in candidates:
                    if not task.runnable and task.name not in seen_task_names:
                        skipped_non_runnable.append(
                            {
                                "task": task.name,
                                "version": latest_code,
                                "dottedVersion": reviewed_by_code[latest_code],
                                "reason": "unverified-plugin",
                                "blockedReason": task.blocked_reason,
                            }
                        )
                        seen_task_names.add(task.name)
            else:
                chosen = candidates
            for task in chosen:
                if task.name not in seen_task_names:
                    selected_tasks.append(task)
                    seen_task_names.add(task.name)

        selected_tasks.sort(key=lambda item: item.name)
        for task in selected_tasks:
            task_ledger = ledger_states.get(task.name, {})
            if versions is not None:
                target_versions = [v for v in versions if v in task.versions]
            else:
                target_set: list[str] = []
                if include_unconfirmed:
                    for code in reviewed_codes:
                        if (
                            code in task.versions
                            and (task_ledger.get(code) or {}).get("state") == "unconfirmed"
                        ):
                            target_set.append(code)
                if latest_code in task.versions and latest_code not in target_set:
                    target_set.append(latest_code)
                target_versions = target_set
            for code in target_versions:
                ledger_state = (task_ledger.get(code) or {}).get("state", "missing")
                if ledger_state == "missing" or (
                    include_unconfirmed and ledger_state == "unconfirmed"
                ):
                    add_candidate(task, code, ledger_state)

    elif profile == "new-release":
        target_versions = versions if versions is not None else [latest_code]
        for task in sorted(manifest.tasks.values(), key=lambda item: item.name):
            task_ledger = ledger_states.get(task.name, {})
            for code in target_versions:
                if code not in task.versions:
                    continue
                ledger_state = (task_ledger.get(code) or {}).get("state", "missing")
                if ledger_state == "missing" or (
                    include_unconfirmed and ledger_state == "unconfirmed"
                ):
                    add_candidate(task, code, ledger_state)

    elif profile == "unconfirmed":
        allowed_versions = set(versions) if versions is not None else None
        for task in sorted(manifest.tasks.values(), key=lambda item: item.name):
            task_ledger = ledger_states.get(task.name, {})
            for code in reviewed_codes:
                if allowed_versions is not None and code not in allowed_versions:
                    continue
                if code not in task.versions:
                    continue
                if (task_ledger.get(code) or {}).get("state") == "unconfirmed":
                    add_candidate(task, code, "unconfirmed")

    smoke_count = sum(1 for item in items if item["probeKind"] == "lifecycle-smoke")
    dedicated_count = len(items) - smoke_count
    return {
        "schemaVersion": 1,
        "profile": profile,
        "latestReviewedVersion": reviewed_by_code[latest_code],
        "latestReviewedCode": latest_code,
        "startupAssistance": startup_assistance,
        "count": len(items),
        "probeKindCounts": {
            "lifecycle-smoke": smoke_count,
            "dedicated": dedicated_count,
        },
        "unverifiedPlugins": unverified_plugins,
        "unmappedUnverifiedPlugins": unmapped_unverified_plugins,
        "specs": [item["spec"] for item in items],
        "items": items,
        "skippedNonRunnable": skipped_non_runnable,
        "skippedStatic": skipped_static,
    }


def _parse_json_lines(output: str) -> list[dict[str, Any]]:
    records: list[dict[str, Any]] = []
    for line in output.splitlines():
        stripped = line.strip()
        if not stripped or not stripped.startswith("{"):
            continue
        try:
            parsed = json.loads(stripped)
        except json.JSONDecodeError:
            continue
        if isinstance(parsed, dict):
            records.append(parsed)
    return records


def _run_subprocess(
    command: list[str],
    *,
    cwd: Path,
    dry_run: bool,
) -> subprocess.CompletedProcess[str] | None:
    if dry_run:
        print("DRY-RUN:", shlex.join(command))
        return None
    return subprocess.run(
        command,
        cwd=cwd,
        text=True,
        capture_output=True,
        check=False,
    )


def run_sync(
    *,
    root: Path,
    ledger_path: Path,
    queue_db: Path | None = None,
    request_key_prefix: str | None = None,
    job_ids: list[str] | None = None,
    dry_run: bool = False,
) -> int:
    """Invoke sync_campaign_ledger.py followed by generate_compatibility_matrix.py."""
    sync_cmd = [
        sys.executable,
        str(root / "scripts" / "preview" / "sync_campaign_ledger.py"),
        "--ledger",
        str(ledger_path),
    ]
    if queue_db is not None:
        sync_cmd += ["--queue-db", str(queue_db)]
    if job_ids:
        for job_id in job_ids:
            sync_cmd += ["--job", job_id]
    elif request_key_prefix:
        sync_cmd += ["--request-key-prefix", request_key_prefix]
    else:
        sync_cmd += ["--all-terminal"]

    matrix_cmd = [
        sys.executable,
        str(root / "scripts" / "generate_compatibility_matrix.py"),
        "--root",
        str(root),
    ]

    sync_proc = _run_subprocess(sync_cmd, cwd=root, dry_run=dry_run)
    if sync_proc is not None and sync_proc.returncode != 0:
        if sync_proc.stdout:
            sys.stdout.write(sync_proc.stdout)
        if sync_proc.stderr:
            sys.stderr.write(sync_proc.stderr)
        return sync_proc.returncode
    if sync_proc is not None and sync_proc.stdout:
        sys.stdout.write(sync_proc.stdout)

    matrix_proc = _run_subprocess(matrix_cmd, cwd=root, dry_run=dry_run)
    if matrix_proc is not None and matrix_proc.returncode != 0:
        if matrix_proc.stdout:
            sys.stdout.write(matrix_proc.stdout)
        if matrix_proc.stderr:
            sys.stderr.write(matrix_proc.stderr)
        return matrix_proc.returncode
    if matrix_proc is not None and matrix_proc.stderr:
        sys.stderr.write(matrix_proc.stderr)
    return 0


def execute_wave(
    plan: dict[str, Any],
    *,
    root: Path,
    manifest_path: Path,
    ledger_path: Path,
    wave_id: str,
    run_label: str,
    timeout_seconds: int = 1800,
    wait: bool = True,
    sync: bool = True,
    dry_run: bool = False,
    queue_db: Path | None = None,
) -> int:
    """Drive wave execution strictly through host_validation.py (prepare, submit, wait)."""
    items = plan["items"]
    if not items:
        print(f"wave {wave_id}: nothing to run (0 planned specs)")
        return 0

    hv = str(root / "scripts" / "preview" / "host_validation.py")
    submitted_jobs: list[dict[str, str]] = []
    failed_specs: list[str] = []

    for index, item in enumerate(items, 1):
        spec = item["spec"]
        prepare_cmd = [
            sys.executable,
            hv,
            "--manifest",
            str(manifest_path),
            "prepare",
            spec,
            "--run-label",
            run_label,
        ]
        if not plan.get("startupAssistance", True):
            prepare_cmd.append("--no-startup-assistance")

        request_id = f"{wave_id}:{index:03d}:{spec}"
        if dry_run:
            _run_subprocess(prepare_cmd, cwd=root, dry_run=True)
            _run_subprocess(
                [
                    sys.executable,
                    hv,
                    "--manifest",
                    str(manifest_path),
                    "submit",
                    "--prepared",
                    "<preparedId>",
                    "--request-id",
                    request_id,
                    "--timeout-seconds",
                    str(timeout_seconds),
                    "--json",
                ],
                cwd=root,
                dry_run=True,
            )
            if wait:
                _run_subprocess(
                    [
                        sys.executable,
                        hv,
                        "--manifest",
                        str(manifest_path),
                        "wait",
                        "<jobId>",
                    ],
                    cwd=root,
                    dry_run=True,
                )
            continue

        prep_proc = _run_subprocess(prepare_cmd, cwd=root, dry_run=False)
        assert prep_proc is not None
        if prep_proc.returncode == 3:
            # Static gate refusal during prepare; skip cleanly.
            if prep_proc.stdout:
                sys.stdout.write(prep_proc.stdout)
            continue
        if prep_proc.returncode != 0:
            sys.stderr.write(
                f"wave {wave_id}: prepare failed for {spec}: {prep_proc.stderr.strip()}\n"
            )
            failed_specs.append(spec)
            continue
        prep_records = _parse_json_lines(prep_proc.stdout)
        prepared_id = next(
            (rec["preparedId"] for rec in prep_records if rec.get("preparedId")),
            None,
        )
        if not prepared_id:
            sys.stderr.write(f"wave {wave_id}: prepare returned no preparedId for {spec}\n")
            failed_specs.append(spec)
            continue

        submit_cmd = [
            sys.executable,
            hv,
            "--manifest",
            str(manifest_path),
            "submit",
            "--prepared",
            prepared_id,
            "--request-id",
            request_id,
            "--timeout-seconds",
            str(timeout_seconds),
            "--json",
        ]
        sub_proc = _run_subprocess(submit_cmd, cwd=root, dry_run=False)
        assert sub_proc is not None
        if sub_proc.returncode != 0:
            sys.stderr.write(
                f"wave {wave_id}: submit failed for {spec}: {sub_proc.stderr.strip()}\n"
            )
            failed_specs.append(spec)
            continue
        sub_records = _parse_json_lines(sub_proc.stdout)
        job_id = next(
            (
                (rec.get("job") or {}).get("job_id")
                for rec in sub_records
                if isinstance(rec.get("job"), dict) and rec["job"].get("job_id")
            ),
            None,
        )
        if not job_id:
            sys.stderr.write(f"wave {wave_id}: submit returned no job_id for {spec}\n")
            failed_specs.append(spec)
            continue
        submitted_jobs.append({"spec": spec, "jobId": job_id, "requestId": request_id})

    if dry_run:
        if sync and wait:
            run_sync(
                root=root,
                ledger_path=ledger_path,
                queue_db=queue_db,
                request_key_prefix=f"{wave_id}:",
                dry_run=True,
            )
        return 0

    wait_failures = 0
    if wait:
        for entry in submitted_jobs:
            wait_cmd = [
                sys.executable,
                hv,
                "--manifest",
                str(manifest_path),
                "wait",
                entry["jobId"],
            ]
            wait_proc = _run_subprocess(wait_cmd, cwd=root, dry_run=False)
            assert wait_proc is not None
            if wait_proc.stdout:
                sys.stdout.write(wait_proc.stdout)
            if wait_proc.returncode != 0:
                wait_failures += 1

    sync_exit = 0
    if sync and wait and submitted_jobs:
        sync_exit = run_sync(
            root=root,
            ledger_path=ledger_path,
            queue_db=queue_db,
            job_ids=[entry["jobId"] for entry in submitted_jobs],
            dry_run=False,
        )

    if failed_specs or wait_failures or sync_exit:
        return 1
    return 0


def _print_plan_table(plan: dict[str, Any]) -> None:
    print(
        f"profile={plan['profile']} count={plan['count']} "
        f"(dedicated={plan['probeKindCounts']['dedicated']}, "
        f"lifecycle-smoke={plan['probeKindCounts']['lifecycle-smoke']}) "
        f"latest={plan['latestReviewedVersion']}"
    )
    if plan["items"]:
        print("SPEC\tREASON\tPROBE_KIND\tPLUGIN")
        for item in plan["items"]:
            print(f"{item['spec']}\t{item['reason']}\t{item['probeKind']}\t{item['plugin'] or '-'}")
    if plan["skippedNonRunnable"]:
        print(f"skipped-non-runnable: {len(plan['skippedNonRunnable'])}")
    if plan["skippedStatic"]:
        print(f"skipped-static: {len(plan['skippedStatic'])}")
    if plan["unmappedUnverifiedPlugins"]:
        print("unmapped-unverified-plugins: " + ", ".join(plan["unmappedUnverifiedPlugins"]))


def build_parser() -> argparse.ArgumentParser:
    """Build parser."""
    parser = argparse.ArgumentParser(
        description="Plan and execute assisted real-host validation waves and sync coverage docs"
    )
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--reviewed-releases", type=Path, default=DEFAULT_REVIEWED)
    parser.add_argument("--ledger", type=Path, default=DEFAULT_LEDGER)

    sub = parser.add_subparsers(dest="command", required=True)

    for name in ("plan", "run"):
        cmd = sub.add_parser(name)
        cmd.add_argument(
            "--profile",
            choices=("unverified-plugins", "new-release", "unconfirmed"),
            default="unverified-plugins",
        )
        cmd.add_argument(
            "--versions",
            default=None,
            help="Comma-separated Cubism versions (compact or dotted, or 'all')",
        )
        cmd.add_argument(
            "--run-label",
            default="wave",
            help="Run label passed to host_validation.py prepare",
        )
        cmd.add_argument(
            "--no-startup-assistance",
            action="store_true",
            help="Disable automatic assisted-variant routing",
        )
        cmd.add_argument(
            "--missing-only",
            action="store_true",
            help="Emit only missing cells (skip unconfirmed '?' reruns)",
        )
        if name == "plan":
            cmd.add_argument("--json", action="store_true")
        else:
            cmd.add_argument(
                "--wave-id",
                default=None,
                help="Deterministic request-id prefix for this wave",
            )
            cmd.add_argument("--timeout-seconds", type=int, default=1800)
            cmd.add_argument("--no-wait", action="store_true")
            cmd.add_argument("--no-sync", action="store_true")
            cmd.add_argument("--dry-run", action="store_true")
            cmd.add_argument("--queue-db", type=Path, default=None)

    sync_cmd = sub.add_parser("sync")
    sync_cmd.add_argument("--queue-db", type=Path, default=None)
    sync_cmd.add_argument("--request-key-prefix", default=None)
    sync_cmd.add_argument("--job", action="append", dest="jobs", default=None)
    sync_cmd.add_argument("--dry-run", action="store_true")

    audit_cmd = sub.add_parser("audit")
    audit_cmd.add_argument("--json", action="store_true")

    return parser


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for campaign_wave_runner.py."""
    args = build_parser().parse_args(argv)
    root = args.root.resolve()
    manifest_path = args.manifest.resolve()
    reviewed_path = args.reviewed_releases.resolve()
    ledger_path = args.ledger.resolve()

    try:
        if args.command == "sync":
            return run_sync(
                root=root,
                ledger_path=ledger_path,
                queue_db=args.queue_db,
                request_key_prefix=args.request_key_prefix,
                job_ids=args.jobs,
                dry_run=args.dry_run,
            )

        reviewed_codes, reviewed_by_code = load_reviewed_versions(reviewed_path)
        ledger_states = load_ledger_states(ledger_path, reviewed_by_code)
        env = dict(
            scheduler.parse_local_env(Path(os.environ.get("TURBOISM_ENV_FILE", root / ".env")))
        )
        env.update(os.environ)
        manifest = scheduler.load_manifest(manifest_path, env)
        manifest_plugins = load_manifest_raw_plugins(manifest_path)

        if args.command == "audit":
            reconciliation = inventory.reconcile_unregistered_scripts(root)
            unconfirmed_plan = plan_wave(
                "unconfirmed",
                manifest=manifest,
                manifest_plugins=manifest_plugins,
                reviewed_codes=reviewed_codes,
                reviewed_by_code=reviewed_by_code,
                ledger_states=ledger_states,
                root=root,
                environment=env,
            )
            payload = {
                "schemaVersion": 1,
                "scriptReconciliation": reconciliation,
                "unconfirmedRunnable": unconfirmed_plan["items"],
                "unconfirmedNonRunnable": unconfirmed_plan["skippedNonRunnable"],
            }
            if args.json:
                print(json.dumps(payload, indent=2, ensure_ascii=False))
            else:
                print(f"excluded-shared-runners: {len(reconciliation['excludedSharedRunners'])}")
                print(f"classified-unregistered: {len(reconciliation['classified'])}")
                print(f"unclassified-unregistered: {len(reconciliation['unclassified'])}")
                print(f"unconfirmed-runnable: {len(unconfirmed_plan['items'])}")
                for item in unconfirmed_plan["items"]:
                    print(f"  {item['spec']} ({item['dottedVersion']})")
            return 1 if reconciliation["unclassified"] else 0

        versions = _parse_version_filter(args.versions, reviewed_codes)
        plan = plan_wave(
            args.profile,
            manifest=manifest,
            manifest_plugins=manifest_plugins,
            reviewed_codes=reviewed_codes,
            reviewed_by_code=reviewed_by_code,
            ledger_states=ledger_states,
            root=root,
            versions=versions,
            include_unconfirmed=not args.missing_only,
            startup_assistance=not args.no_startup_assistance,
            run_label=args.run_label,
            environment=env,
        )
        if args.command == "plan":
            if args.json:
                print(json.dumps(plan, indent=2, ensure_ascii=False))
            else:
                _print_plan_table(plan)
            return 0

        wave_id = args.wave_id or (
            f"wave-{args.profile}-{datetime.now(UTC).strftime('%Y%m%dT%H%M%SZ')}"
        )
        return execute_wave(
            plan,
            root=root,
            manifest_path=manifest_path,
            ledger_path=ledger_path,
            wave_id=wave_id,
            run_label=args.run_label,
            timeout_seconds=args.timeout_seconds,
            wait=not args.no_wait,
            sync=not args.no_sync,
            dry_run=args.dry_run,
            queue_db=args.queue_db,
        )
    except (WaveError, scheduler.SchedulerError, OSError, ValueError) as failure:
        print(f"campaign-wave-runner: {failure}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
