"""Administrative disposition of cross-boot orphan validation attempts.

Inspection never constructs the writable Store, never creates shared queue
state and keeps its only copy inside a private temporary directory.
Confirmation revalidates every eligibility and execution condition inside the
existing worker -> storage -> admission coordination and commits the target
row plus one audit event in a single transaction. The single-job mode never
updates the host row. The all-cross-boot mode exists for the deadlock where a
machine reboot orphaned every active attempt and the host marker itself is
quarantined: only when the marker and every live queue record are verified
cross-boot orphans does one transaction register them all abandoned and return
the host row to idle. Neither mode writes evidence files or marks verification
accepted.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import sqlite3
import stat
import sys
import time
from pathlib import Path
from typing import Any

import host_validation_queue as queue
import host_validation_retention as retention
from host_validation_evidence import checked_path, layout
from hvq.hostos import HostOs

SCHEMA_VERSION = 1
EVENT_KIND = "operator-abandoned"
RELEASE_KIND = "operator-host-released"
DISPOSITION = "ABANDONED_UNVERIFIED"
PRESERVATION = "unverified-indefinite"
MAX_REASON = 2048


def _owned_by_operator(info: os.stat_result) -> bool:
    """POSIX hosts carry a numeric owner; Windows reports none, so the check is inapplicable."""
    if not hasattr(os, "getuid"):
        return True
    return info.st_uid == HostOs.current_uid()


def _owner_only_mode(info: os.stat_result) -> bool:
    """POSIX hosts carry permission bits; Windows controls access through ACLs instead."""
    if not hasattr(os, "getuid"):
        return True
    return not info.st_mode & 0o077


MAX_METADATA_BYTES = 4 * 1024 * 1024

JOB_ID = re.compile(r"[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
RUN_ID = re.compile(r"queue-[a-f0-9]{32}")
APPROVAL = re.compile(r"[a-f0-9]{64}")
COORDINATION = ("worker.lock", "storage.lock", "admission.lock")
JOB_METADATA = (
    "outcome.json",
    "supervisor-error.json",
    "runner-identity.json",
    "containment.json",
    "heartbeat.json",
    "evidence/lifecycle-result.json",
    "evidence/final-hashes.properties",
    "evidence/identity-before.properties",
    "evidence/cloned-identity.properties",
    "evidence/fixture-before.properties",
    "evidence/fixture-after.properties",
    "evidence/identity-after.properties",
)


class Rejected(queue.QueueError):
    """A refused disposition; carries the diagnostic report for the caller."""

    def __init__(self, report: dict[str, Any]):
        super().__init__("administrative disposition refused")
        self.report = report


class _FinalVerdictPresent(Exception):
    """A fixed-closure copy already carries a consumable final verdict."""


def _block(code: str, detail: str) -> dict[str, str]:
    return {"code": code, "detail": detail}


def _current_boot() -> str:
    boot = Path("/proc/sys/kernel/random/boot_id").read_text().strip()
    if not JOB_ID.fullmatch(boot):
        raise queue.QueueError("cannot determine the current boot identity")
    return boot


def _identity(raw: Any, source: str) -> dict[str, Any]:
    """Exact producer types only: pid/uid ints, startTicks int or the containment
    text form; bool/float/padded strings are never coerced into an identity."""
    if not isinstance(raw, dict):
        raise queue.QueueError(f"{source} identity is not an object")
    pid, ticks, uid = raw.get("pid"), raw.get("startTicks"), raw.get("uid")
    if type(pid) is not int or type(uid) is not int:
        raise queue.QueueError(f"{source} identity has invalid field types")
    if type(ticks) is int:
        parsed_ticks = ticks
    elif isinstance(ticks, str) and re.fullmatch(r"[0-9]+", ticks):
        parsed_ticks = int(ticks)
    else:
        raise queue.QueueError(f"{source} identity has invalid field types")
    identity = {"pid": pid, "startTicks": parsed_ticks, "bootId": raw.get("bootId"), "uid": uid}
    if (
        pid <= 0
        or parsed_ticks < 0
        or not isinstance(identity["bootId"], str)
        or not JOB_ID.fullmatch(identity["bootId"])
        or uid != HostOs.current_uid()
    ):
        raise queue.QueueError(f"{source} identity is invalid")
    return identity


def _member(path: Path) -> tuple[dict[str, Any], bytes | None]:
    """One bounded read of one fixed member: the identity/hash record and the
    bytes it describes come from the same opened file, never two snapshots.
    O_NONBLOCK keeps a FIFO/device from suspending the open; a present
    non-regular member is refused, never inventoried as evidence."""
    checked_path(path)
    try:
        fd = os.open(path, os.O_RDONLY | HostOs.NO_FOLLOW | os.O_NONBLOCK)
    except FileNotFoundError:
        return {"exists": False}, None
    try:
        info = os.fstat(fd)
        if not stat.S_ISREG(info.st_mode):
            raise queue.QueueError(f"non-regular metadata member: {path}")
        if not _owned_by_operator(info) or info.st_size > MAX_METADATA_BYTES:
            raise queue.QueueError(f"unsafe or oversized metadata: {path}")
        with os.fdopen(fd, "rb", closefd=False) as source:
            data = source.read(MAX_METADATA_BYTES + 1)
        if len(data) > MAX_METADATA_BYTES:
            raise queue.QueueError(f"unsafe or oversized metadata: {path}")
        current = path.lstat()
        if (current.st_dev, current.st_ino) != (info.st_dev, info.st_ino):
            raise queue.QueueError(f"metadata was replaced during read: {path}")
        return (
            {
                "exists": True,
                "type": stat.S_IFREG,
                "device": info.st_dev,
                "inode": info.st_ino,
                "size": info.st_size,
                "sha256": hashlib.sha256(data).hexdigest(),
            },
            data,
        )
    finally:
        os.close(fd)


def _parse(data: bytes | None, path: Path) -> Any:
    if data is None:
        raise queue.QueueError(f"missing or non-regular metadata: {path}")
    try:
        return json.loads(data)
    except (ValueError, UnicodeDecodeError) as failure:
        raise queue.QueueError(f"corrupt metadata: {path}") from failure


def _bounded_json(path: Path) -> Any:
    return _parse(_member(path)[1], path)


def _metadata_record(path: Path) -> dict[str, Any]:
    return _member(path)[0]


def _listing(directory: Path) -> list[list[Any]]:
    checked_path(directory)
    try:
        entries = sorted(directory.iterdir())
    except FileNotFoundError:
        return []
    return [[entry.name, stat.S_IFMT(entry.lstat().st_mode)] for entry in entries]


def _expected(job: dict[str, Any]) -> dict[str, Any]:
    return {
        "jobId": job["job_id"],
        "attemptId": job["attempt_id"],
        "runId": job["run_id"],
        "preparedDigest": job["digest"],
    }


class _SnapshotDrift(Exception):
    """A fixed member changed between the inventory and its bounded re-read."""


def _lifecycle_copy(path: Path, expected: dict[str, Any]) -> tuple[dict[str, Any], Any]:
    """A present lifecycle record must be a schema-bound object for this attempt;
    a finalized copy is a durable verdict, not an orphan candidate."""
    record = _metadata_record(path)
    if not record.get("exists"):
        return record, None
    if record.get("type") != stat.S_IFREG:
        raise queue.QueueError(f"lifecycle record is not a regular file: {path}")
    parsed = _bounded_json(path)
    if (
        not isinstance(parsed, dict)
        or type(parsed.get("schemaVersion")) is not int
        or parsed["schemaVersion"] != SCHEMA_VERSION
        or any(parsed.get(key) != value for key, value in expected.items())
    ):
        raise queue.QueueError(f"lifecycle record is malformed or foreign: {path}")
    if parsed.get("finalizedBy") == "contained-supervisor":
        raise _FinalVerdictPresent()
    return record, parsed


def _closure(
    view: Any,
    job: dict[str, Any],
    historical_boot: str,
    supervisor: dict[str, Any],
    descriptor: dict[str, Any],
) -> dict[str, Any]:
    """Fixed evidence closure as one consistent snapshot: every member read is
    bounded and link-free, and the whole inventory is re-read once before the
    closure is trusted so a torn or replaced assessment refuses."""
    expected = _expected(job)
    directory = checked_path(view.root / "jobs" / job["job_id"])
    files = {name: _metadata_record(directory / name) for name in JOB_METADATA}
    for required in ("containment.json", "runner-identity.json"):
        if files[required].get("type") != stat.S_IFREG:
            raise queue.QueueError(f"required attempt identity is missing: {required}")
    containment = _bounded_json(directory / "containment.json")
    if (
        not isinstance(containment, dict)
        or type(containment.get("schemaVersion")) is not int
        or containment["schemaVersion"] != SCHEMA_VERSION
        or any(containment.get(key) != value for key, value in expected.items())
        or containment.get("bootId") != historical_boot
    ):
        raise queue.QueueError("containment identity does not match this attempt")
    entry = _identity(containment.get("entryIdentity"), "containment entry")
    if entry["bootId"] != historical_boot:
        raise queue.QueueError("containment entry belongs to another boot")
    runner = _identity(_bounded_json(directory / "runner-identity.json"), "runner")
    if runner != queue.scope_identity(entry):
        raise queue.QueueError("runner identity is not the bound entry projection")
    for actor in (entry, runner):
        if queue.identity_alive(actor):
            raise queue.QueueError("a recorded attempt process is still active")
    if files["heartbeat.json"].get("exists"):
        heartbeat = _bounded_json(directory / "heartbeat.json")
        if (
            not isinstance(heartbeat, dict)
            or type(heartbeat.get("schemaVersion")) is not int
            or heartbeat["schemaVersion"] != SCHEMA_VERSION
            or any(heartbeat.get(key) != value for key, value in expected.items())
        ):
            raise queue.QueueError("heartbeat does not identify this attempt")
        if _identity(heartbeat.get("supervisor"), "heartbeat supervisor") != supervisor:
            raise queue.QueueError("heartbeat supervisor is not the recorded supervisor")
        if _identity(heartbeat.get("runner"), "heartbeat runner") != queue.scope_identity(entry):
            raise queue.QueueError("heartbeat runner is not the bound entry projection")
    prepared_root = view.root / "prepared" / job["prepared_id"]
    task = layout(descriptor, prepared_root, job)["task"]
    job_record, job_copy = _lifecycle_copy(
        directory / "evidence" / "lifecycle-result.json", expected
    )
    task_record, task_copy = _lifecycle_copy(task / "evidence" / "lifecycle-result.json", expected)
    if job_copy is not None and task_copy is not None and job_copy != task_copy:
        raise queue.QueueError("job and task lifecycle copies conflict")
    job_listing = _listing(directory)
    evidence_listing = _listing(directory / "evidence")
    # Stability pass: re-read every fixed member; missing->present, replaced
    # and same-inode content changes all refuse a torn assessment.
    for name, record in files.items():
        if _metadata_record(directory / name) != record:
            raise _SnapshotDrift(name)
    if _listing(directory) != job_listing or _listing(directory / "evidence") != evidence_listing:
        raise _SnapshotDrift("job directory listing")
    if _metadata_record(task / "evidence" / "lifecycle-result.json") != task_record:
        raise _SnapshotDrift("task lifecycle")
    files["evidence/lifecycle-result.json"] = job_record
    return {
        "files": files,
        "jobListing": job_listing,
        "evidenceListing": evidence_listing,
        "task": {"path": str(task), "lifecycleResult": task_record},
    }


def _assess(view: Any, job: dict[str, Any], current_boot: str) -> dict[str, Any]:
    """Target-scoped eligibility; every failure is a stable blocker, never a pass."""
    blockers: list[dict[str, str]] = []
    result: dict[str, Any] = {"blockers": blockers, "closure": None, "historicalBootId": None}
    state = job["state"]
    if state in queue.ADMINISTRATIVE:
        blockers.append(
            _block("UNVERIFIED_DISPOSITION", "attempt is already administratively closed")
        )
        return result
    if any(row["job_id"] == job["job_id"] and row["kind"] == EVENT_KIND for row in view.event_rows):
        blockers.append(
            _block(
                "UNVERIFIED_DISPOSITION",
                "a prior administrative audit contradicts the current state",
            )
        )
        return result
    if state in queue.TERMINAL:
        blockers.append(_block("FINAL_VERDICT_PRESENT", f"attempt already reached {state}"))
        return result
    if state == "queued" or state not in queue.ACTIVE:
        blockers.append(_block("IDENTITY_INVALID", f"not a started active attempt: {state}"))
        return result
    if (
        not JOB_ID.fullmatch(job["job_id"] or "")
        or not JOB_ID.fullmatch(job["attempt_id"] or "")
        or not RUN_ID.fullmatch(job["run_id"] or "")
        or not APPROVAL.fullmatch(job["prepared_id"] or "")
        or not APPROVAL.fullmatch(job["digest"] or "")
        or job["digest"] != job["prepared_id"]
        or not isinstance(job["request_key"], str)
        or not job["request_key"]
    ):
        blockers.append(_block("IDENTITY_INVALID", "incomplete attempt identity"))
        return result
    try:
        supervisor = _identity(json.loads(job["identity_json"] or "null"), "supervisor")
    except (queue.QueueError, ValueError) as failure:
        blockers.append(_block("IDENTITY_INVALID", f"supervisor identity: {failure}"))
        return result
    historical = supervisor["bootId"]
    result["historicalBootId"] = historical
    if historical == current_boot:
        blockers.append(_block("SAME_BOOT", "attempt belongs to the current boot"))
        return result
    if queue.identity_alive(supervisor):
        blockers.append(
            _block("CURRENT_OR_UNKNOWN_ACTIVITY", "recorded supervisor is still active")
        )
        return result
    try:
        descriptor = retention.describe(view, job["prepared_id"])
        result["closure"] = _closure(view, job, historical, supervisor, descriptor)
    except _FinalVerdictPresent:
        blockers.append(
            _block("FINAL_VERDICT_PRESENT", "a finalized lifecycle copy already exists")
        )
        return result
    except _SnapshotDrift as failure:
        blockers.append(
            _block("SNAPSHOT_CHANGED", f"fixed evidence moved during assessment: {failure}")
        )
        return result
    except (queue.QueueError, OSError, ValueError, KeyError, TypeError) as failure:
        blockers.append(_block("IDENTITY_INVALID", str(failure)))
        return result
    try:
        verdict = queue.durable_outcome(view, job)
    except queue.QueueError as failure:
        if "no durable final supervisor verdict" not in str(failure):
            blockers.append(_block("FINAL_VERDICT_PRESENT", str(failure)))
            return result
    except (OSError, ValueError, KeyError, TypeError) as failure:
        blockers.append(_block("IDENTITY_INVALID", f"cannot evaluate evidence: {failure}"))
        return result
    else:
        if verdict is not None:
            blockers.append(_block("FINAL_VERDICT_PRESENT", "a consumable final verdict exists"))
            return result
    return result


APPROVED_HOST = {"state": "idle", "job_id": None}


def _disposition_digests(view: Any, job_id: str, exclude: frozenset = frozenset()) -> list[str]:
    return sorted(
        queue.digest_json(row["payload"])
        for row in view.event_rows
        if row["job_id"] == job_id and row["kind"] == EVENT_KIND and row["event_id"] not in exclude
    )


def _approval_facts(
    view: Any,
    job: dict[str, Any],
    current_boot: str,
    historical_boot: str,
    closure: dict[str, Any],
    exclude: frozenset = frozenset(),
    host: dict[str, Any] | None = None,
    root_identity: Any = None,
) -> dict[str, Any]:
    """Stable approval inputs only; volatile observation times are excluded.
    `host` is the host fact bound at approval time, not the live row.
    `root_identity` re-derives a stored audit's digest with the identity the
    approval saw; kernel device numbers are reassigned at every boot, so the
    live value would never match a prior boot's audit."""
    host_row = view.host_row if host is None else host
    return {
        "schemaVersion": SCHEMA_VERSION,
        "operation": EVENT_KIND,
        "rootIdentity": view.identity if root_identity is None else root_identity,
        "target": {
            "jobId": job["job_id"],
            "attemptId": job["attempt_id"],
            "runId": job["run_id"],
            "requestKey": job["request_key"],
            "preparedId": job["prepared_id"],
            "digest": job["digest"],
            "state": job["state"],
            "reason": job["reason"],
            "updatedAt": job["updated_at"],
            "cancelRequested": job["cancel_requested"],
            "supervisorIdentity": queue.digest_json(job["identity_json"]),
            "evidenceSha256": queue.digest_json(job["evidence_json"]),
        },
        "historicalBootId": historical_boot,
        "currentBootId": current_boot,
        "host": {"state": host_row["state"], "jobId": host_row["job_id"]},
        "evidence": closure,
        "dispositions": _disposition_digests(view, job["job_id"], exclude),
    }


def _worker_status(root: Path) -> str:
    path = root / "worker.json"
    try:
        checked_path(path)
        if not path.exists():
            return "offline"
        identity = _bounded_json(path)
        return "online" if queue.identity_alive(_identity(identity, "worker")) else "offline"
    except FileNotFoundError:
        return "offline"
    except (OSError, ValueError, queue.QueueError):
        return "unknown"


def _locks_missing(root: Path) -> list[str]:
    missing = []
    for name in COORDINATION:
        try:
            checked_path(root / name)
            info = (root / name).lstat()
            if (
                not stat.S_ISREG(info.st_mode)
                or not _owned_by_operator(info)
                or not _owner_only_mode(info)
            ):
                missing.append(name)
        except (FileNotFoundError, queue.QueueError):
            missing.append(name)
    return missing


def _evaluate(view: Any, job: dict[str, Any], current_boot: str, *, busy: Any) -> dict[str, Any]:
    """Full eligibility + queue-side execution classification for one target."""
    assessment = _assess(view, job, current_boot)
    execution: list[dict[str, str]] = []
    observation: dict[str, Any] = {"otherOrphans": []}
    host = view.host_row
    observation["host"] = {"state": host["state"], "jobId": host["job_id"]}
    if host["state"] != "idle" or host["job_id"] is not None:
        execution.append(
            _block("HOST_NOT_UNOWNED_IDLE", f"host is {host['state']} with job_id={host['job_id']}")
        )
    unverifiable = []
    for row in view.job_rows:
        if row["job_id"] == job["job_id"]:
            continue
        if row["state"] in queue.ADMINISTRATIVE:
            # A row bound to its unique disposition audit is administrative,
            # never activity; evidence re-derivation is the stricter replay
            # bar, and cannot outlive evidence retention or boot boundaries.
            try:
                _bound_audit(view, row)
            except Rejected:
                unverifiable.append(row["job_id"])
            continue
        if row["state"] in queue.TERMINAL:
            if any(
                event["job_id"] == row["job_id"] and event["kind"] == EVENT_KIND
                for event in view.event_rows
            ):
                unverifiable.append(row["job_id"])
            continue
        if row["state"] == "queued":
            unverifiable.append(row["job_id"])
            continue
        other = _assess(view, row, current_boot)
        if other["blockers"]:
            unverifiable.append(row["job_id"])
        else:
            observation["otherOrphans"].append(row["job_id"])
    if unverifiable:
        execution.append(
            _block(
                "CURRENT_OR_UNKNOWN_ACTIVITY",
                "queued or unverifiable active records: " + ",".join(sorted(unverifiable)),
            )
        )
    try:
        externals = busy()
    except (queue.QueueError, OSError) as failure:
        externals = []
        execution.append(
            _block("CURRENT_OR_UNKNOWN_ACTIVITY", f"cannot inspect host processes: {failure}")
        )
    observation["externalSessions"] = externals
    if externals:
        execution.append(
            _block(
                "CURRENT_OR_UNKNOWN_ACTIVITY",
                "external host session(s): " + ",".join(map(str, externals)),
            )
        )
    return {"assessment": assessment, "execution": execution, "observation": observation}


def _report(
    view: Any,
    job: dict[str, Any],
    current_boot: str,
    evaluation: dict[str, Any],
    extra: list[dict[str, str]],
    observation: dict[str, Any],
) -> dict[str, Any]:
    assessment = evaluation["assessment"]
    blockers = assessment["blockers"] + evaluation["execution"] + extra
    eligible = not assessment["blockers"]
    report = {
        "schemaVersion": SCHEMA_VERSION,
        "jobId": job["job_id"],
        "attemptId": job["attempt_id"],
        "runId": job["run_id"],
        "preparedDigest": job["digest"],
        "eligible": eligible,
        "canConfirm": False,
        "blockers": blockers,
        "historicalBootId": assessment["historicalBootId"],
        "currentBootId": current_boot,
        "evidenceInventory": assessment["closure"],
        "observation": observation,
        "disposition": DISPOSITION,
        "verificationAccepted": False,
    }
    if not blockers:
        report["canConfirm"] = True
        report["approvalDigest"] = queue.digest_json(
            _approval_facts(
                view, job, current_boot, assessment["historicalBootId"], assessment["closure"]
            )
        )
    return report


def inspect(root: Path, job_id: str, *, busy: Any = None) -> dict[str, Any]:
    """Read-only classification; creates nothing under the queue root."""
    busy = queue.external_sessions if busy is None else busy
    try:
        current_boot = _current_boot()
        snapshot = retention.Snapshot(root)
    except (queue.QueueError, OSError, ValueError, KeyError, TypeError) as failure:
        return {
            "schemaVersion": SCHEMA_VERSION,
            "jobId": job_id,
            "eligible": False,
            "canConfirm": False,
            "blockers": [_block("IDENTITY_INVALID", f"cannot read queue safely: {failure}")],
            "disposition": DISPOSITION,
            "verificationAccepted": False,
        }
    report = {
        "schemaVersion": SCHEMA_VERSION,
        "jobId": job_id,
        "eligible": False,
        "canConfirm": False,
        "currentBootId": current_boot,
        "blockers": [],
        "observation": {},
        "evidenceInventory": None,
        "historicalBootId": None,
        "disposition": DISPOSITION,
        "verificationAccepted": False,
    }
    rows = snapshot.jobs(job_id)
    if not rows:
        report["blockers"] = [_block("IDENTITY_INVALID", "unknown job id")]
        return report
    job = rows[0]
    extra = []
    observation: dict[str, Any] = {}
    worker = _worker_status(root)
    observation["worker"] = worker
    if worker != "offline":
        extra.append(_block("WORKER_ACTIVE_OR_LOCKED", f"worker is {worker}"))
    missing = _locks_missing(root)
    if missing:
        extra.append(
            _block(
                "WORKER_ACTIVE_OR_LOCKED",
                "coordination locks are missing or unsafe: " + ",".join(missing),
            )
        )
    evaluation = _evaluate(snapshot, job, current_boot, busy=busy)
    observation.update(evaluation["observation"])
    report = _report(snapshot, job, current_boot, evaluation, extra, observation)
    if snapshot.host_row["state"] == "quarantined":
        # A quarantined host marker can deadlock single-job disposition when
        # the marker itself names a cross-boot orphan; surface the audited
        # all-cross-boot release as a separately digested candidate.
        report["hostRelease"] = _evaluate_release(
            snapshot, current_boot, busy=busy, worker=worker, missing=missing
        )["report"]
    return report


def _evaluate_release(
    view: Any, current_boot: str, *, busy: Any, worker: str, missing: list[str]
) -> dict[str, Any]:
    """Delegate host-wide cross-boot release evaluation to the release submodule."""
    import host_validation_disposition_release as _release

    return _release._evaluate_release(view, current_boot, busy=busy, worker=worker, missing=missing)


def _release_facts(view: Any, current_boot: str, entries: list[dict[str, Any]]) -> dict[str, Any]:
    """Delegate release approval-fact assembly to the release submodule."""
    import host_validation_disposition_release as _release

    return _release._release_facts(view, current_boot, entries)


AUDIT_KEYS = frozenset(
    {
        "schemaVersion",
        "disposition",
        "jobId",
        "attemptId",
        "runId",
        "preparedDigest",
        "fromState",
        "previousReason",
        "previousUpdatedAt",
        "toState",
        "operatorUid",
        "recordedAt",
        "reason",
        "approvalDigest",
        "historicalBootId",
        "currentBootId",
        "rootIdentity",
        "evidenceInventory",
        "preservation",
        "verificationAccepted",
    }
)

RELEASE_AUDIT_KEYS = frozenset(
    {
        "schemaVersion",
        "operation",
        "jobIds",
        "previousState",
        "previousJobId",
        "previousReason",
        "toState",
        "operatorUid",
        "recordedAt",
        "reason",
        "approvalDigest",
        "currentBootId",
        "rootIdentity",
        "verificationAccepted",
    }
)


def _number(value: Any) -> bool:
    import host_validation_disposition_audit as _audit

    return _audit._number(value)


def _valid_reason(value: Any) -> bool:
    import host_validation_disposition_audit as _audit

    return _audit._valid_reason(value)


def _refusal(job_id: str, code: str, detail: str) -> Rejected:
    import host_validation_disposition_audit as _audit

    return _audit._refusal(job_id, code, detail)


def _stable_inventory(value: Any) -> Any:
    import host_validation_disposition_audit as _audit

    return _audit._stable_inventory(value)


def _bound_audit(view: Any, job: dict[str, Any]) -> tuple[dict[str, Any], dict[str, Any]]:
    import host_validation_disposition_audit as _audit

    return _audit._bound_audit(view, job)


def _verify_audit(view: Any, job: dict[str, Any]) -> dict[str, Any]:
    import host_validation_disposition_audit as _audit

    return _audit._verify_audit(view, job)


def _replay(view: Any, job: dict[str, Any], approval: str, reason: str) -> dict[str, Any]:
    import host_validation_disposition_audit as _audit

    return _audit._replay(view, job, approval, reason)


def _normalize_reason(reason: Any) -> str:
    import host_validation_disposition_audit as _audit

    return _audit._normalize_reason(reason)


def _existing_lock(path: Path) -> Any:
    import host_validation_disposition_audit as _audit

    return _audit._existing_lock(path)


def _verify_held(locks: tuple[tuple[Path, int], ...]) -> None:
    import host_validation_disposition_audit as _audit

    _audit._verify_held(locks)


def _open_existing(root: Path) -> sqlite3.Connection:
    import host_validation_disposition_audit as _audit

    return _audit._open_existing(root)


def _LiveView(root: Path, db: sqlite3.Connection) -> Any:
    import host_validation_disposition_audit as _audit

    return _audit._LiveView(root, db)


def confirm(
    root: Path, job_id: str, approval: str, reason: Any, *, busy: Any = None
) -> dict[str, Any]:
    """Atomically register one approved administrative disposition."""
    busy = queue.external_sessions if busy is None else busy
    normalized = _normalize_reason(reason)
    if not isinstance(approval, str) or not APPROVAL.fullmatch(approval):
        raise queue.QueueError("approval must be the exact digest from the reviewed report")
    snapshot = retention.Snapshot(root)
    rows = snapshot.jobs(job_id)
    if not rows:
        raise queue.QueueError("unknown job id")
    job = rows[0]
    if job["state"] in queue.ADMINISTRATIVE:
        return _replay(snapshot, job, approval, normalized)
    report = inspect(root, job_id, busy=busy)
    if not report["canConfirm"]:
        raise Rejected(report)
    if report["approvalDigest"] != approval:
        report["canConfirm"] = False
        report["blockers"].append(
            _block("SNAPSHOT_CHANGED", "approval does not match current facts")
        )
        raise Rejected(report)
    if _locks_missing(root):
        report["canConfirm"] = False
        report["blockers"].append(
            _block("WORKER_ACTIVE_OR_LOCKED", "coordination locks are missing")
        )
        raise Rejected(report)
    # Lock order: worker -> storage(exclusive) -> admission -> transaction.
    # Disposition never recreates a vanished coordination file.
    with (
        _existing_lock(root / "worker.lock") as worker_fd,
        _existing_lock(root / "storage.lock") as storage_fd,
        _existing_lock(root / "admission.lock") as admission_fd,
    ):
        held = (
            (root / "worker.lock", worker_fd),
            (root / "storage.lock", storage_fd),
            (root / "admission.lock", admission_fd),
        )
        db = _open_existing(root)
        try:
            db.execute("BEGIN IMMEDIATE")
            try:
                live = _LiveView(root, db)
                row = live.jobs(job_id)[0]
                if row["state"] in queue.ADMINISTRATIVE:
                    db.execute("ROLLBACK")
                    return _replay(live, row, approval, normalized)
                _verify_held(held)
                current_boot = _current_boot()
                evaluation = _evaluate(live, row, current_boot, busy=busy)
                if _worker_status(root) != "offline":
                    evaluation["execution"].append(
                        _block("WORKER_ACTIVE_OR_LOCKED", "worker came online")
                    )
                outcome = _report(live, row, current_boot, evaluation, [], {})
                if not outcome["canConfirm"]:
                    raise Rejected(outcome)
                if outcome["approvalDigest"] != approval:
                    outcome["canConfirm"] = False
                    outcome["blockers"].append(
                        _block("SNAPSHOT_CHANGED", "approved facts changed before commit")
                    )
                    raise Rejected(outcome)
                recorded_at = time.time()
                payload = {
                    "schemaVersion": SCHEMA_VERSION,
                    "disposition": DISPOSITION,
                    "jobId": row["job_id"],
                    "attemptId": row["attempt_id"],
                    "runId": row["run_id"],
                    "preparedDigest": row["digest"],
                    "fromState": row["state"],
                    "previousReason": row["reason"],
                    "previousUpdatedAt": row["updated_at"],
                    "toState": queue.ADMINISTRATIVE_STATE,
                    "operatorUid": HostOs.current_uid(),
                    "recordedAt": recorded_at,
                    "reason": normalized,
                    "approvalDigest": approval,
                    "historicalBootId": evaluation["assessment"]["historicalBootId"],
                    "currentBootId": current_boot,
                    "rootIdentity": live.identity,
                    "evidenceInventory": evaluation["assessment"]["closure"],
                    "preservation": PRESERVATION,
                    "verificationAccepted": False,
                }
                updated = db.execute(
                    "UPDATE jobs SET state=?,reason=?,updated_at=? WHERE job_id=? AND state=?",
                    (
                        queue.ADMINISTRATIVE_STATE,
                        normalized,
                        recorded_at,
                        row["job_id"],
                        row["state"],
                    ),
                )
                if updated.rowcount != 1:
                    raise queue.QueueError("target changed during disposition")
                db.execute(
                    "INSERT INTO events(job_id,kind,payload,created_at) VALUES(?,?,?,?)",
                    (row["job_id"], EVENT_KIND, queue.canonical_json(payload), recorded_at),
                )
                _verify_held(held)
                db.execute("COMMIT")
            except BaseException:
                if db.in_transaction:
                    db.execute("ROLLBACK")
                raise
        finally:
            db.close()
        return {**payload, "replayed": False}


def _refusal_release(job_id: str, code: str, detail: str) -> Rejected:
    """Delegate release refusal construction to the release submodule."""
    import host_validation_disposition_release as _release

    return _release._refusal_release(job_id, code, detail)


def _replay_release(view: Any, job: dict[str, Any], approval: str, reason: str) -> dict[str, Any]:
    """Delegate release replay verification to the release submodule."""
    import host_validation_disposition_release as _release

    return _release._replay_release(view, job, approval, reason)


def confirm_release(
    root: Path, job_id: str, approval: str, reason: Any, *, busy: Any = None
) -> dict[str, Any]:
    """Atomically register every verified cross-boot orphan as abandoned and release host quarantine."""
    import host_validation_disposition_release as _release

    return _release.confirm_release(root, job_id, approval, reason, busy=busy)


def cli(args: Any, *, root: Path | None = None) -> int:
    """Handle cli for args."""
    root = queue.account_root() if root is None else root
    release_job = getattr(args, "confirm_release_job", None)
    job_id = args.inspect_job or args.confirm_job or release_job
    if job_id is None or not JOB_ID.fullmatch(job_id):
        print("host-validation: abandon requires one exact job id", file=sys.stderr)
        return 2
    if args.inspect_job is not None:
        if args.approval is not None or args.reason is not None:
            print(
                "host-validation: --approval/--reason are only valid with a --confirm mode",
                file=sys.stderr,
            )
            return 2
        report = inspect(root, job_id)
        print(json.dumps(report, ensure_ascii=False, sort_keys=True), flush=True)
        release = report.get("hostRelease") or {}
        return 0 if report["canConfirm"] or release.get("canConfirm") else 75
    if release_job is not None:
        if (
            not isinstance(args.approval, str)
            or not APPROVAL.fullmatch(args.approval)
            or args.reason is None
        ):
            print(
                "host-validation: --confirm-all-cross-boot requires --approval DIGEST and --reason",
                file=sys.stderr,
            )
            return 2
        try:
            receipt = confirm_release(root, job_id, args.approval, args.reason)
        except Rejected as refusal:
            print(json.dumps(refusal.report, ensure_ascii=False, sort_keys=True), flush=True)
            return 75
        except (
            queue.QueueError,
            sqlite3.Error,
            OSError,
            ValueError,
            KeyError,
            TypeError,
        ) as failure:
            print(f"host-validation: {failure}", file=sys.stderr)
            return 75
        print(json.dumps(receipt, ensure_ascii=False, sort_keys=True), flush=True)
        return 0
    if (
        not isinstance(args.approval, str)
        or not APPROVAL.fullmatch(args.approval)
        or args.reason is None
    ):
        print("host-validation: --confirm requires --approval DIGEST and --reason", file=sys.stderr)
        return 2
    try:
        receipt = confirm(root, job_id, args.approval, args.reason)
    except Rejected as refusal:
        print(json.dumps(refusal.report, ensure_ascii=False, sort_keys=True), flush=True)
        return 75
    except (queue.QueueError, sqlite3.Error, OSError, ValueError, KeyError, TypeError) as failure:
        print(f"host-validation: {failure}", file=sys.stderr)
        return 75
    print(json.dumps(receipt, ensure_ascii=False, sort_keys=True), flush=True)
    return 0
