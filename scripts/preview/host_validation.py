#!/usr/bin/env python3
"""Local durable FIFO queue for Turboism exact-host validation wrappers.

This scheduler owns admission only. Existing wrappers and
run-cubism-host-validation.sh remain responsible for project copies, Cubism
launch, result polling, evidence, and task-owned cleanup.
"""

from __future__ import annotations

import argparse
import dataclasses
import json
import os
import re
import shlex
import signal
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
import uuid
from pathlib import Path
from typing import Any

import host_validation_queue as queue
import reviewed_host_artifacts

FORMAT = "turboism.host-validation.tasks"
SCHEMA_VERSION = 1
SAFE_NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
WAIT_JOB_READ_RETRY_LIMIT = 3
WAIT_JOB_READ_BACKOFF_SECONDS = 0.05
WAIT_JOB_READ_BACKOFF_MAX_SECONDS = 0.2


class SchedulerError(RuntimeError):
    """Exception raised for scheduler error."""

    pass


def parse_local_env(path: Path) -> dict[str, str]:
    """Parse TURBOISM_* key/value data without executing the local file."""
    if not path.is_file():
        return {}
    values: dict[str, str] = {}
    assignment = re.compile(r"^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)=(.*)$")
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        match = assignment.fullmatch(line)
        if match is None:
            raise SchedulerError("invalid .env assignment (values are not printed)")
        name, value = match.groups()
        if not name.startswith("TURBOISM_"):
            raise SchedulerError(f".env key must start with TURBOISM_: {name}")
        value = value.strip()
        if not value.startswith(('"', "'")) and any(character.isspace() for character in value):
            raise SchedulerError(f"unquoted whitespace in .env key {name} (value is not printed)")
        if value.startswith(('"', "'")):
            if len(value) < 2 or value[-1] != value[0]:
                raise SchedulerError(f"unmatched quote in .env key {name} (value is not printed)")
            value = value[1:-1]
        values[name] = value
    return values


@dataclasses.dataclass(frozen=True)
class Resource:
    """Resource representation."""

    name: str
    capacity: int
    description: str


@dataclasses.dataclass(frozen=True)
class Task:
    """Task representation."""

    name: str
    description: str
    command: str
    versions: tuple[str, ...]
    resources: dict[str, int]
    arguments: tuple[str, ...] | None
    variants: dict[str, tuple[str, ...]]
    default_variant: str | None
    runnable: bool
    blocked_reason: str | None


@dataclasses.dataclass(frozen=True)
class Manifest:
    """Manifest representation."""

    path: Path
    root: Path
    scheduler_root: str
    resources: dict[str, Resource]
    tasks: dict[str, Task]


@dataclasses.dataclass(frozen=True)
class Request:
    """Request representation."""

    task: Task
    version: str
    variant: str | None
    run_label: str

    @property
    def spec(self) -> str:
        """Handle spec."""
        suffix = f"@{self.variant}" if self.variant else ""
        return f"{self.task.name}:{self.version}{suffix}"


def require_dict(value: Any, label: str) -> dict[str, Any]:
    """Require dict."""
    if not isinstance(value, dict):
        raise SchedulerError(f"{label} must be an object")
    return value


def require_string(value: Any, label: str) -> str:
    """Require string."""
    if not isinstance(value, str) or not value.strip():
        raise SchedulerError(f"{label} must be a non-empty string")
    return value


def require_string_list(value: Any, label: str) -> tuple[str, ...]:
    """Require string list."""
    if not isinstance(value, list) or not value:
        raise SchedulerError(f"{label} must be a non-empty array")
    result = tuple(require_string(item, f"{label} entry") for item in value)
    return result


def load_manifest(path: Path, environment: dict[str, str] | None = None) -> Manifest:
    """Load manifest."""
    manifest_path = path.resolve()
    try:
        raw = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as failure:
        raise SchedulerError(f"cannot read manifest {manifest_path}: {failure}") from failure
    data = require_dict(raw, "manifest")
    if data.get("format") != FORMAT:
        raise SchedulerError(f"manifest format must be {FORMAT}")
    if data.get("schemaVersion") != SCHEMA_VERSION:
        raise SchedulerError(f"manifest schemaVersion must be {SCHEMA_VERSION}")
    scheduler_root = str(queue.account_root())

    resource_values = require_dict(data.get("resources"), "resources")
    resources: dict[str, Resource] = {}
    for name, value in sorted(resource_values.items()):
        if not SAFE_NAME.fullmatch(name):
            raise SchedulerError(f"invalid resource name: {name}")
        fields = require_dict(value, f"resource {name}")
        capacity = fields.get("capacity")
        if not isinstance(capacity, int) or isinstance(capacity, bool) or capacity < 1:
            raise SchedulerError(f"resource {name} capacity must be a positive integer")
        resources[name] = Resource(
            name,
            capacity,
            require_string(fields.get("description"), f"resource {name} description"),
        )
    if not resources:
        raise SchedulerError("manifest must declare resources")

    root = Path(__file__).resolve().parents[2]
    task_values = require_dict(data.get("tasks"), "tasks")
    tasks: dict[str, Task] = {}
    for name, value in sorted(task_values.items()):
        if not SAFE_NAME.fullmatch(name):
            raise SchedulerError(f"invalid task name: {name}")
        fields = require_dict(value, f"task {name}")
        command = require_string(fields.get("command"), f"task {name} command")
        command_path = (root / command).resolve()
        scripts_root = (root / "scripts" / "preview").resolve()
        if not command_path.is_relative_to(scripts_root) or not command_path.is_file():
            raise SchedulerError(f"task {name} command must be an existing scripts/preview file")
        versions = require_string_list(fields.get("versions"), f"task {name} versions")
        if any(
            version
            not in {reviewed_host_artifacts.compact(v) for v in reviewed_host_artifacts.load()}
            for version in versions
        ):
            raise SchedulerError(f"task {name} contains an unsupported exact host version")

        request_values = require_dict(fields.get("resources"), f"task {name} resources")
        requests: dict[str, int] = {}
        for resource_name, quantity in sorted(request_values.items()):
            resource = resources.get(resource_name)
            if resource is None:
                raise SchedulerError(f"task {name} references unknown resource {resource_name}")
            if (
                not isinstance(quantity, int)
                or isinstance(quantity, bool)
                or not 1 <= quantity <= resource.capacity
            ):
                raise SchedulerError(
                    f"task {name} resource {resource_name} must be between 1 and {resource.capacity}"
                )
            requests[resource_name] = quantity
        if "host-slot" not in requests:
            raise SchedulerError(f"task {name} must reserve host-slot")

        arguments_value = fields.get("arguments")
        variants_value = fields.get("variants")
        if (arguments_value is None) == (variants_value is None):
            raise SchedulerError(f"task {name} must declare exactly one of arguments or variants")
        arguments = (
            None
            if arguments_value is None
            else require_string_list(arguments_value, f"task {name} arguments")
        )
        variants: dict[str, tuple[str, ...]] = {}
        if variants_value is not None:
            for variant_name, variant_args in sorted(
                require_dict(variants_value, f"task {name} variants").items()
            ):
                if not SAFE_NAME.fullmatch(variant_name):
                    raise SchedulerError(f"task {name} has invalid variant {variant_name}")
                variants[variant_name] = require_string_list(
                    variant_args, f"task {name} variant {variant_name}"
                )
            if not variants:
                raise SchedulerError(f"task {name} variants must not be empty")
        default_variant = fields.get("defaultVariant")
        if default_variant is not None:
            default_variant = require_string(default_variant, f"task {name} defaultVariant")
            if default_variant not in variants:
                raise SchedulerError(f"task {name} defaultVariant is not declared")
        elif variants:
            raise SchedulerError(f"task {name} with variants requires defaultVariant")

        for template in [arguments] if arguments is not None else variants.values():
            for argument in template:
                unresolved = re.findall(r"\{[^{}]+\}", argument)
                if any(item not in {"{version}", "{runLabel}"} for item in unresolved):
                    raise SchedulerError(f"task {name} has an unsupported argument placeholder")

        runnable = fields.get("runnable", True)
        if not isinstance(runnable, bool):
            raise SchedulerError(f"task {name} runnable must be boolean")
        blocked_reason = fields.get("blockedReason")
        if blocked_reason is not None:
            blocked_reason = require_string(blocked_reason, f"task {name} blockedReason")
        if not runnable and blocked_reason is None:
            raise SchedulerError(f"task {name} must explain why it is not runnable")

        tasks[name] = Task(
            name=name,
            description=require_string(fields.get("description"), f"task {name} description"),
            command=command,
            versions=versions,
            resources=requests,
            arguments=arguments,
            variants=variants,
            default_variant=default_variant,
            runnable=runnable,
            blocked_reason=blocked_reason,
        )
    if not tasks:
        raise SchedulerError("manifest must declare tasks")
    return Manifest(manifest_path, root, scheduler_root, resources, tasks)


def parse_request(spec: str, run_label: str, manifest: Manifest) -> Request:
    """Parse request."""
    if spec.count("@") > 1:
        raise SchedulerError(f"invalid task spec: {spec}")
    base, separator, requested_variant = spec.partition("@")
    if base.count(":") != 1:
        raise SchedulerError(f"task spec must be name:version[@variant]: {spec}")
    name, version = base.split(":", 1)
    task = manifest.tasks.get(name)
    if task is None:
        raise SchedulerError(f"unknown host-validation task: {name}")
    if version not in task.versions:
        raise SchedulerError(f"task {name} does not support version {version}")
    variant: str | None = None
    if task.variants:
        variant = requested_variant if separator else task.default_variant
        if variant not in task.variants:
            choices = ", ".join(task.variants)
            raise SchedulerError(f"task {name} variant must be one of: {choices}")
    elif separator:
        raise SchedulerError(f"task {name} does not define variants")
    return Request(task, version, variant, run_label)


def render_command(request: Request, manifest: Manifest) -> list[str]:
    """Render command."""
    templates = (
        request.task.variants[request.variant] if request.variant else request.task.arguments
    )
    if templates is None:
        raise SchedulerError(f"cannot run blocked task: {request.task.blocked_reason}")
    return [
        queue.shell(),
        str(manifest.root / request.task.command),
        *(value.format(version=request.version, runLabel=request.run_label) for value in templates),
    ]


def resource_text(resources: dict[str, int]) -> str:
    """Handle resource text for resources."""
    return ",".join(f"{name}={amount}" for name, amount in sorted(resources.items()))


def list_tasks(manifest: Manifest) -> int:
    """List tasks."""
    print("TASK\tVERSIONS\tVARIANTS\tRESOURCES\tRUNNABLE\tDESCRIPTION")
    for task in manifest.tasks.values():
        print(
            f"{task.name}\t{','.join(task.versions)}\t{','.join(task.variants) or '-'}\t"
            f"{resource_text(task.resources)}\t{'yes' if task.runnable else task.blocked_reason}\t{task.description}"
        )
    return 0


def prepare_request(
    request: Request, manifest: Manifest, store: queue.Store, environment: dict[str, str]
) -> dict[str, Any]:
    """Prepare request."""
    if not request.task.runnable:
        raise SchedulerError(f"cannot run blocked task: {request.task.blocked_reason}")
    with tempfile.TemporaryDirectory(dir=store.root / "staging") as directory:
        result = subprocess.run(
            [*render_command(request, manifest), "--prepare-dir", directory],
            cwd=manifest.root,
            env=environment,
            text=True,
            capture_output=True,
        )
        if result.returncode:
            raise SchedulerError(result.stderr.strip() or "wrapper preparation failed")
        path = Path(directory) / "runner-request.json"
        if not path.is_file():
            raise SchedulerError(
                "wrapper does not support preparation; update this checkout before submitting"
            )
        payload = json.loads(path.read_text())
        import host_validation_static_gates as static_gates

        for note in static_gates.check_bundle_linkage(payload.get("argv") or [], request.spec):
            print(f"host-validation: {request.spec}: {note}", file=sys.stderr)
        return queue.PreparedStore(store).capture(
            payload, manifest.root, request.spec, resources=sorted(request.task.resources)
        )


def emit(value: Any) -> None:
    """Handle emit for value."""
    print(json.dumps(value, ensure_ascii=False, sort_keys=True), flush=True)


def _wait_read_failure(reason: str, failure: sqlite3.Error, attempts: int) -> SchedulerError:
    code = getattr(failure, "sqlite_errorcode", None)
    code_detail = f" code={code}" if isinstance(code, int) else ""
    detail = str(failure).strip() or failure.__class__.__name__
    return SchedulerError(
        f"infrastructure wait failure: read-only job query {reason}; "
        f"attempts={attempts}; {failure.__class__.__name__}{code_detail}: {detail}"
    )


def wait_job(store: queue.Store | Path, job_id: str, timeout: int | None = None) -> int:
    """Wait job."""
    deadline = None if timeout is None else time.monotonic() + timeout
    database = getattr(store, "database", store)
    lock_failures = 0
    backoff = WAIT_JOB_READ_BACKOFF_SECONDS
    while True:
        try:
            job = queue.read_only_job(Path(database), job_id)
        except sqlite3.Error as failure:
            if not queue.is_retryable_read_error(failure):
                raise SchedulerError(f"queue wait failure: {failure}") from failure
            lock_failures += 1
            if lock_failures > WAIT_JOB_READ_RETRY_LIMIT:
                raise _wait_read_failure(
                    "retry limit exhausted", failure, lock_failures
                ) from failure
            if deadline is not None:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise _wait_read_failure(
                        "wait deadline exceeded", failure, lock_failures
                    ) from failure
                delay = min(backoff, remaining)
            else:
                delay = backoff
            time.sleep(delay)
            if deadline is not None and time.monotonic() >= deadline:
                raise _wait_read_failure(
                    "wait deadline exceeded", failure, lock_failures
                ) from failure
            backoff = min(WAIT_JOB_READ_BACKOFF_MAX_SECONDS, backoff * 2)
            continue
        backoff = WAIT_JOB_READ_BACKOFF_SECONDS
        # No native Windows worker exists: an unbounded wait would block forever
        # on a job the queue can never claim. Native Windows collects exact-host
        # evidence through the packaged PowerShell launchers, not the queue.
        if (
            timeout is None
            and os.name == "nt"
            and job["state"] not in queue.TERMINAL | queue.ADMINISTRATIVE
            and job["state"] != "quarantined"
            and not queue.worker_online(Path(database).parent)
        ):
            raise SchedulerError(
                "the durable validation queue has no native Windows worker; on Windows collect "
                "exact-host evidence through the packaged PowerShell launchers, and cancel this "
                "job with: python3 scripts/preview/host_validation.py cancel "
                f"{job_id} (scripts/preview/README-host-validation-scheduling.md#native-windows-evidence-path)"
            )
        if job["state"] in queue.TERMINAL | queue.ADMINISTRATIVE or job["state"] == "quarantined":
            emit({"schemaVersion": 1, "job": job})
            return 0 if job["state"] == "succeeded" else 75 if job["state"] == "quarantined" else 1
        if deadline is not None and time.monotonic() >= deadline:
            emit({"schemaVersion": 1, "job": job, "waitTimedOut": True})
            return 3
        delay = 0.2
        if deadline is not None:
            delay = min(delay, max(0.0, deadline - time.monotonic()))
        if delay <= 0:
            emit({"schemaVersion": 1, "job": job, "waitTimedOut": True})
            return 3
        time.sleep(delay)  # Only a client waiter; never controls scheduling or cancellation.
        if deadline is not None and time.monotonic() >= deadline:
            emit({"schemaVersion": 1, "job": job, "waitTimedOut": True})
            return 3


def build_parser(default_manifest: Path) -> argparse.ArgumentParser:
    """Build parser."""
    parser = argparse.ArgumentParser(description="Local-only durable host verification queue")
    parser.add_argument("--manifest", default=str(default_manifest))
    commands = parser.add_subparsers(dest="command", required=True)
    import host_validation_retention as retention

    retention.add_parser(commands)
    commands.add_parser("list")
    for name in ("plan", "prepare", "run"):
        command = commands.add_parser(name)
        command.add_argument("tasks", nargs="+")
        command.add_argument("--run-label", default="r1")
        command.add_argument(
            "--full-matrix",
            action="store_true",
            help="disable cluster-equivalence coverage annotations",
        )
        command.add_argument(
            "--no-startup-assistance",
            action="store_true",
            help="keep the requested variant instead of rerouting to the "
            "task's startup-assistance (audited prompt responder) variant",
        )
    submit = commands.add_parser("submit")
    submit.add_argument("--prepared", required=True)
    submit.add_argument("--request-id", required=True)
    submit.add_argument("--timeout-seconds", type=int, default=1800)
    submit.add_argument(
        "--full-matrix",
        action="store_true",
        help="disable cluster-equivalence coverage annotations",
    )
    submit.add_argument("--json", action="store_true")
    status = commands.add_parser("status")
    status.add_argument("job", nargs="?")
    status.add_argument("--json", action="store_true")
    wait = commands.add_parser("wait")
    wait.add_argument("job")
    wait.add_argument("--timeout-seconds", type=int)
    cancel = commands.add_parser("cancel")
    cancel.add_argument("job")
    events = commands.add_parser("events")
    events.add_argument("--job")
    events.add_argument("--after", type=int, default=0)
    events.add_argument("--follow", action="store_true")
    commands.add_parser("serve")
    recover = commands.add_parser("recover")
    mode = recover.add_mutually_exclusive_group(required=True)
    mode.add_argument("--inspect", dest="job")
    mode.add_argument("--confirm", dest="confirm")
    recover.add_argument("--reason")
    abandon = commands.add_parser(
        "abandon",
        help="inspect or register the administrative disposition of cross-boot orphan attempts",
        description="Administrative registration of verified cross-boot orphans only. "
        "Inspection is strictly read-only. Confirmation needs separate operator "
        "authorization and a stopped worker; it never starts or stops processes "
        "and is not a verification result. The single-job --confirm requires an "
        "already-idle host and never updates the host row. --confirm-all-cross-boot "
        "exists only for the reboot-orphan deadlock: when the quarantined host "
        "marker and every live queue record are verified cross-boot orphans, one "
        "transaction registers them all abandoned and returns the host row to "
        "idle. Approval of this tool is not approval to run it on a live queue.",
    )
    mode = abandon.add_mutually_exclusive_group(required=True)
    mode.add_argument("--inspect", dest="inspect_job", metavar="JOB_ID")
    mode.add_argument("--confirm", dest="confirm_job", metavar="JOB_ID")
    mode.add_argument("--confirm-all-cross-boot", dest="confirm_release_job", metavar="JOB_ID")
    abandon.add_argument("--approval", metavar="DIGEST")
    abandon.add_argument("--reason")
    abandon.add_argument("--json", action="store_true")
    commands.add_parser("_admit", help=argparse.SUPPRESS)
    enqueue = commands.add_parser("_enqueue-runner", help=argparse.SUPPRESS)
    enqueue.add_argument("--request", required=True)
    return parser


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for host_validation.py."""
    arguments = sys.argv[1:] if argv is None else argv
    if any(
        value.split("=", 1)[0]
        in {
            "--ssh-host",
            "--ssh-key",
            "--scheduler-root",
            "--keep-going",
            "--wait-seconds",
            "--poll-seconds",
            "release-stale",
        }
        for value in arguments
    ):
        print(
            "host-validation: old SSH/wave/lease options are retired; use the local queue and recover --inspect",
            file=sys.stderr,
        )
        return 2
    parser = build_parser(Path(__file__).with_name("host-validation-tasks.json"))
    args = parser.parse_args(arguments)
    try:
        if args.command == "gc":
            import host_validation_retention as retention

            return retention.main(args)
        if args.command == "_admit":
            emit(queue.validate_admission())
            return 0
        if args.command == "abandon":
            import host_validation_disposition as disposition

            return disposition.cli(args)
        root = Path(__file__).resolve().parents[2]
        if args.command in {"list", "plan", "prepare", "run"}:
            environment = dict(
                parse_local_env(Path(os.environ.get("TURBOISM_ENV_FILE", root / ".env")))
            )
            environment.update(os.environ)
            manifest = load_manifest(Path(args.manifest), environment)
            if args.command == "list":
                return list_tasks(manifest)
            if not SAFE_NAME.fullmatch(args.run_label):
                raise SchedulerError("run label must be a safe bounded label")
            import host_validation_static_gates as static_gates

            families = {} if args.full_matrix else static_gates.load_cluster_table()
            has_failure = False
            gated: list[tuple[Request, tuple[str, ...], str | None]] = []
            for spec in args.tasks:
                request = parse_request(spec, args.run_label, manifest)
                try:
                    request, outcome = static_gates.evaluate(
                        request,
                        Request,
                        manifest,
                        environment,
                        startup_assistance=not args.no_startup_assistance,
                    )
                except static_gates.StaticGateRefusal as refusal:
                    emit(
                        {
                            "schemaVersion": 1,
                            "spec": request.spec,
                            "skipped": refusal.skip,
                            "reason": refusal.reason,
                            "detail": refusal.detail,
                        }
                    )
                    if not refusal.skip.startswith("SKIP_"):
                        has_failure = True
                    continue
                if args.command != "plan":
                    for note in outcome.notes:
                        print(f"host-validation: {request.spec}: {note}", file=sys.stderr)
                covered = (
                    None
                    if args.full_matrix
                    else static_gates.covered_by_equivalent(
                        request.task.name, request.version, families
                    )
                )
                gated.append((request, outcome.notes, covered))
            if args.command == "plan":
                print("local-only FIFO; slot-managed host sessions, including cleanup; no SSH")
                for index, (request, notes, covered) in enumerate(gated, 1):
                    state = (
                        "runnable"
                        if request.task.runnable
                        else f"blocked: {request.task.blocked_reason}"
                    )
                    print(f"{index}. {request.spec} {state}")
                    for note in notes:
                        print("   " + note)
                    if request.task.runnable:
                        for note in static_gates.plan_bundle_notes(
                            render_command(request, manifest)[2:], manifest.root, environment
                        ):
                            print("   " + note)
                    if covered:
                        print(f"   covered-by-equivalent={covered}")
                    if request.task.runnable:
                        print("   " + shlex.join(render_command(request, manifest)))
                return (
                    0
                    if all(request.task.runnable for request, _, _ in gated)
                    and len(gated) == len(args.tasks)
                    else 1
                )
            if any(not request.task.runnable for request, _, _ in gated):
                raise SchedulerError("cannot run blocked tasks")
            if not gated:
                return (
                    1 if has_failure else 3
                )  # Every spec was refused by a static gate; nothing enqueued.
            store = queue.Store()
            prepared: list[dict[str, Any]] = []
            accepted: list[tuple[Request, tuple[str, ...], str | None]] = []
            for entry in gated:
                try:
                    prepared.append(prepare_request(entry[0], manifest, store, environment))
                except static_gates.StaticGateRefusal as refusal:
                    emit(
                        {
                            "schemaVersion": 1,
                            "spec": entry[0].spec,
                            "skipped": refusal.skip,
                            "reason": refusal.reason,
                            "detail": refusal.detail,
                        }
                    )
                    if not refusal.skip.startswith("SKIP_"):
                        has_failure = True
                    continue
                accepted.append(entry)
            if not prepared:
                return (
                    1 if has_failure else 3
                )  # Every spec was refused by a static gate; nothing enqueued.
            if args.command == "prepare":
                for item, entry in zip(prepared, accepted, strict=False):
                    emit(
                        {
                            "schemaVersion": 1,
                            "preparedId": item["digest"],
                            **({"coveredByEquivalent": entry[2]} if entry[2] else {}),
                        }
                    )
                return 1 if has_failure else 0
            jobs = [
                store.submit(item["digest"], item["digest"], str(uuid.uuid4())) for item in prepared
            ]
            for (_, _, covered), job in zip(accepted, jobs, strict=False):
                emit(
                    {
                        "schemaVersion": 1,
                        "job": job,
                        **({"coveredByEquivalent": covered} if covered else {}),
                    }
                )
            queue.wake(store)
            results = [wait_job(store, job["job_id"]) for job in jobs]
            if has_failure:
                return max([1] + results)
            return max(results, default=0)
        if args.command == "wait":
            if args.timeout_seconds is not None and args.timeout_seconds < 1:
                raise SchedulerError("wait timeout must be positive")
            return wait_job(queue.account_root() / "queue.sqlite3", args.job, args.timeout_seconds)
        if args.command == "status":
            # never touches live -shm/-wal: a private copied snapshot, like
            # abandon --inspect and gc plan.
            import host_validation_retention as retention

            root = queue.account_root()
            snapshot = retention.Snapshot(root)
            jobs = snapshot.jobs(args.job)
            if args.job is not None and not jobs:
                raise queue.QueueError("unknown job id")
            try:
                worker = json.loads((root / "worker.json").read_text())
            except (OSError, ValueError):
                worker = None
            emit(
                {
                    "schemaVersion": 1,
                    "host": dict(snapshot.host_row),
                    "jobs": jobs,
                    "slots": worker.get("slots") if isinstance(worker, dict) else None,
                    "workerOnline": queue.worker_online(root),
                }
            )
            return 0
        if args.command == "events":
            if args.after < 0:
                raise SchedulerError("event cursor must be nonnegative")
            # The same bounded read-only client query as `wait`; never a Store.
            database = queue.account_root() / "queue.sqlite3"
            while True:

                def read_events() -> list[dict[str, Any]]:
                    """Read events."""
                    with queue.read_only_connection(database) as db:
                        version = db.execute("SELECT version FROM metadata").fetchone()
                        if version is None or version[0] != queue.SCHEMA:
                            raise queue.QueueError("unsupported queue schema; migration required")
                        rows = db.execute(
                            """SELECT * FROM events WHERE event_id>?
                            AND (? IS NULL OR job_id=?) ORDER BY event_id LIMIT 1000""",
                            (args.after, args.job, args.job),
                        ).fetchall()
                        return [
                            {**dict(row), "payload": json.loads(row["payload"])} for row in rows
                        ]

                events = queue.retry_transient_lock(read_events)
                for event in events:
                    emit({"schemaVersion": 1, **event})
                    args.after = event["event_id"]
                if not args.follow and len(events) < 1000:
                    return 0
                if not events:
                    time.sleep(0.2)
        store = queue.Store()
        if args.command == "_enqueue-runner":
            request = json.loads(Path(args.request).read_text())
            import host_validation_static_gates as static_gates

            try:
                for note in static_gates.check_bundle_linkage(
                    request.get("argv") or [], "direct-runner"
                ):
                    print(f"host-validation: {note}", file=sys.stderr)
            except static_gates.StaticGateRefusal as refusal:
                emit(
                    {
                        "schemaVersion": 1,
                        "spec": "direct-runner",
                        "skipped": refusal.skip,
                        "reason": refusal.reason,
                        "detail": refusal.detail,
                    }
                )
                return 3
            cap = queue.PreparedStore(store).capture(request, root, "direct-runner")
            job = store.submit(cap["digest"], cap["digest"], str(uuid.uuid4()))
            emit({"schemaVersion": 1, "job": job})
            queue.wake(store)
            return wait_job(store, job["job_id"])
        if args.command == "submit":
            prior = [job for job in store.jobs() if job["request_key"] == args.request_id]
            prepared_entry: dict[str, Any] = (
                {"digest": args.prepared}
                if prior
                else queue.PreparedStore(store).load(args.prepared)
            )
            import host_validation_static_gates as static_gates

            descriptor = queue.PreparedStore(store).load(args.prepared)
            try:
                for note in static_gates.check_bundle_linkage(
                    descriptor.get("argv") or [],
                    descriptor.get("taskSpec") or args.prepared,
                    input_root=store.root / "prepared" / args.prepared,
                ):
                    print(f"host-validation: {note}", file=sys.stderr)
            except static_gates.StaticGateRefusal as refusal:
                emit(
                    {
                        "schemaVersion": 1,
                        "preparedId": args.prepared,
                        "skipped": refusal.skip,
                        "reason": refusal.reason,
                        "detail": refusal.detail,
                    }
                )
                return 3
            job = store.submit(
                args.prepared, prepared_entry["digest"], args.request_id, args.timeout_seconds
            )
            queue.wake(store)
            covered = None
            task_spec = prepared_entry.get("taskSpec") if isinstance(prepared_entry, dict) else None
            if task_spec and ":" in task_spec and not args.full_matrix:
                import host_validation_static_gates as static_gates

                covered = static_gates.covered_by_equivalent(
                    task_spec.split(":")[0].split("@")[0],
                    task_spec.split(":", 1)[1].split("@")[0],
                    static_gates.load_cluster_table(),
                )
            emit(
                {
                    "schemaVersion": 1,
                    "job": job,
                    "workerOnline": queue.worker_online(store),
                    **({"coveredByEquivalent": covered} if covered else {}),
                }
            )
            return 0
        if args.command == "cancel":
            emit({"schemaVersion": 1, "job": store.cancel(args.job)})
            queue.wake(store)
            return 0
        if args.command == "recover":
            if args.confirm and (args.reason is None or not args.reason.strip()):
                raise queue.QueueError("recover --confirm requires a nonempty --reason")
            if not args.confirm and args.reason is not None:
                raise queue.QueueError("--reason is only valid with recover --confirm")
            report = queue.recover(
                store, args.confirm or args.job, args.reason if args.confirm else None
            )
            emit({"schemaVersion": 1, **report})
            return 0 if report["safe"] else 75
        if args.command == "serve":
            # The worker needs a systemd user manager, delegated cgroup v2 scopes
            # and /proc; none exist on native Windows, so fail closed instead of
            # crashing inside the wake-socket setup.
            if os.name == "nt":
                raise SchedulerError(
                    "the validation worker requires Linux (systemd user scopes and cgroup v2); "
                    "on Windows collect exact-host evidence through the packaged PowerShell "
                    "launchers (scripts/preview/README-host-validation-scheduling.md"
                    "#native-windows-evidence-path)"
                )
            stop = threading.Event()
            # A host without SIGTERM still stops on the signals it does define.
            previous = {
                sig: signal.signal(sig, lambda *_: stop.set()) for sig in queue.interrupt_signals()
            }
            try:
                queue.Worker(store).serve(stop=stop)
            finally:
                for sig, handler in previous.items():
                    signal.signal(sig, handler)
            return 0
        raise SchedulerError("unknown command")
    except (SchedulerError, queue.QueueError, OSError, ValueError) as failure:
        print(f"host-validation: {failure}", file=sys.stderr)
        return 2
    except KeyboardInterrupt:
        return 130  # Client interruption is not job cancellation.


if __name__ == "__main__":
    raise SystemExit(main())
