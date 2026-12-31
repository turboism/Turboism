"""All-cross-boot host release disposition workflow.

Extracted from ``host_validation_disposition.py`` so single-job disposition
and host-wide quarantined marker release remain cohesive and bounded.
"""

from __future__ import annotations

import json
import time
from pathlib import Path
from typing import Any

import host_validation_disposition as _disp
import host_validation_queue as queue
import host_validation_retention as retention
from hvq.hostos import HostOs


def _evaluate_release(
    view: Any, current_boot: str, *, busy: Any, worker: str, missing: list[str]
) -> dict[str, Any]:
    """Host-scoped classification for the cross-boot release: the quarantined
    marker may be lifted only when it names a verified cross-boot orphan, every
    other live queue record is itself a verified cross-boot orphan or an
    audited administrative/terminal row, and nothing else can still be active.
    """
    host = view.host_row
    blockers: list[dict[str, str]] = []
    orphans: list[dict[str, Any]] = []
    audited = {row["job_id"] for row in view.event_rows if row["kind"] == _disp.EVENT_KIND}
    unverifiable: list[str] = []
    for row in view.job_rows:
        if row["state"] in queue.ADMINISTRATIVE:
            try:
                _disp._bound_audit(view, row)
            except _disp.Rejected:
                unverifiable.append(row["job_id"])
            continue
        if row["state"] in queue.TERMINAL:
            if row["job_id"] in audited:
                unverifiable.append(row["job_id"])
            continue
        if row["state"] == "queued":
            unverifiable.append(row["job_id"])
            continue
        assessment = _disp._assess(view, row, current_boot)
        if assessment["blockers"]:
            unverifiable.append(row["job_id"])
        else:
            orphans.append({"job": row, "assessment": assessment})
    if unverifiable:
        blockers.append(
            _disp._block(
                "CURRENT_OR_UNKNOWN_ACTIVITY",
                "queued or unverifiable active records: " + ",".join(sorted(unverifiable)),
            )
        )
    if host["state"] != "quarantined" or not host["job_id"]:
        blockers.append(
            _disp._block(
                "HOST_QUARANTINE_NOT_ORPHAN",
                f"host is {host['state']} with job_id={host['job_id']}",
            )
        )
    elif host["job_id"] not in {orphan["job"]["job_id"] for orphan in orphans}:
        blockers.append(
            _disp._block(
                "HOST_QUARANTINE_NOT_ORPHAN",
                f"host marker job {host['job_id']} is not a verified cross-boot orphan",
            )
        )
    if worker != "offline":
        blockers.append(_disp._block("WORKER_ACTIVE_OR_LOCKED", f"worker is {worker}"))
    if missing:
        blockers.append(
            _disp._block(
                "WORKER_ACTIVE_OR_LOCKED",
                "coordination locks are missing or unsafe: " + ",".join(missing),
            )
        )
    try:
        externals = busy()
    except (queue.QueueError, OSError) as failure:
        externals = []
        blockers.append(
            _disp._block("CURRENT_OR_UNKNOWN_ACTIVITY", f"cannot inspect host processes: {failure}")
        )
    if externals:
        blockers.append(
            _disp._block(
                "CURRENT_OR_UNKNOWN_ACTIVITY",
                "external host session(s): " + ",".join(map(str, externals)),
            )
        )
    report = {
        "operation": _disp.RELEASE_KIND,
        "canConfirm": False,
        "blockers": blockers,
        "jobs": [orphan["job"]["job_id"] for orphan in orphans],
        "host": {"state": host["state"], "jobId": host["job_id"], "reason": host["reason"]},
        "worker": worker,
        "externalSessions": externals,
        "verificationAccepted": False,
    }
    if not blockers:
        report["canConfirm"] = True
        report["approvalDigest"] = queue.digest_json(_release_facts(view, orphans, current_boot))
    return {"report": report, "orphans": orphans}


def _release_facts(view: Any, orphans: list[dict[str, Any]], current_boot: str) -> dict[str, Any]:
    """Stable approval inputs for one all-cross-boot release; the quarantined
    host row and every orphan's single-disposition facts are bound together."""
    host = view.host_row
    return {
        "schemaVersion": _disp.SCHEMA_VERSION,
        "operation": _disp.RELEASE_KIND,
        "rootIdentity": view.identity,
        "currentBootId": current_boot,
        "host": {"state": host["state"], "jobId": host["job_id"], "reason": host["reason"]},
        "orphans": [
            _disp._approval_facts(
                view,
                orphan["job"],
                current_boot,
                orphan["assessment"]["historicalBootId"],
                orphan["assessment"]["closure"],
            )
            for orphan in orphans
        ],
    }


def _refusal_release(
    job_id: str, code: str, detail: str, host_release: dict[str, Any] | None = None
) -> _disp.Rejected:
    report = {
        "schemaVersion": _disp.SCHEMA_VERSION,
        "jobId": job_id,
        "operation": _disp.RELEASE_KIND,
        "blockers": [_disp._block(code, detail)],
        "verificationAccepted": False,
    }
    if host_release is not None:
        report["hostRelease"] = host_release
    return _disp.Rejected(report)


def _replay_release(view: Any, job: dict[str, Any], approval: str, reason: str) -> dict[str, Any]:
    """Read-only replay of an identical committed all-cross-boot release; the
    stored release event plus the still-bound job audits are the receipt."""
    candidates = []
    for row in view.event_rows:
        if row["kind"] != _disp.RELEASE_KIND:
            continue
        try:
            payload = json.loads(row["payload"])
        except (ValueError, TypeError):
            continue
        if isinstance(payload, dict) and payload.get("approvalDigest") == approval:
            candidates.append(payload)
    if len(candidates) != 1:
        raise _refusal_release(
            job["job_id"],
            "IDENTITY_INVALID",
            "administrative row lacks a unique matching release audit",
        )
    payload = candidates[0]
    valid = (
        set(payload) == _disp.RELEASE_AUDIT_KEYS
        and type(payload["schemaVersion"]) is int
        and payload["schemaVersion"] == _disp.SCHEMA_VERSION
        and payload["operation"] == _disp.RELEASE_KIND
        and payload["previousState"] == "quarantined"
        and type(payload["previousJobId"]) is str
        and _disp.JOB_ID.fullmatch(payload["previousJobId"]) is not None
        and type(payload["previousReason"]) is str
        and payload["toState"] == "idle"
        and type(payload["operatorUid"]) is int
        and payload["operatorUid"] == HostOs.current_uid()
        and _disp._number(payload["recordedAt"])
        and _disp._valid_reason(payload["reason"])
        and _disp.APPROVAL.fullmatch(payload["approvalDigest"]) is not None
        and type(payload["currentBootId"]) is str
        and _disp.JOB_ID.fullmatch(payload["currentBootId"]) is not None
        and type(payload["rootIdentity"]) is list
        and len(payload["rootIdentity"]) == 2
        and all(type(part) is int for part in payload["rootIdentity"])
        and payload["rootIdentity"][1] == view.identity[1]
        and payload["verificationAccepted"] is False
        and type(payload["jobIds"]) is list
        and payload["jobIds"]
        and len(payload["jobIds"]) == len(set(payload["jobIds"]))
        and all(
            type(member) is str and _disp.JOB_ID.fullmatch(member) is not None
            for member in payload["jobIds"]
        )
    )
    if not valid:
        raise _refusal_release(
            job["job_id"], "IDENTITY_INVALID", "release audit fails protocol validation"
        )
    if job["job_id"] not in payload["jobIds"]:
        raise _refusal_release(
            job["job_id"],
            "CONFLICTING_CONFIRMATION",
            "request conflicts with the committed release",
        )
    if payload["reason"] != reason:
        raise _refusal_release(
            job["job_id"],
            "CONFLICTING_CONFIRMATION",
            "request conflicts with the committed release",
        )
    if view.host_row["state"] != "idle" or view.host_row["job_id"] is not None:
        raise _refusal_release(
            job["job_id"], "IDENTITY_INVALID", "release audit disagrees with the live host row"
        )
    rows = {row["job_id"]: row for row in view.job_rows}
    receipts = []
    for member in payload["jobIds"]:
        row = rows.get(member)
        if row is None or row["state"] not in queue.ADMINISTRATIVE:
            raise _refusal_release(
                job["job_id"],
                "IDENTITY_INVALID",
                f"released job {member} is not administratively closed",
            )
        audit = _disp._bound_audit(view, row)[0]
        if audit["approvalDigest"] != approval:
            raise _refusal_release(
                job["job_id"],
                "IDENTITY_INVALID",
                f"released job {member} carries a different approval",
            )
        receipts.append(audit)
    return {**payload, "receipts": receipts, "replayed": True}


def confirm_release(
    root: Path, job_id: str, approval: str, reason: Any, *, busy: Any = None
) -> dict[str, Any]:
    """Atomically register every verified cross-boot orphan as abandoned and
    release the host quarantine their markers caused, in one transaction."""
    busy = queue.external_sessions if busy is None else busy
    normalized = _disp._normalize_reason(reason)
    if not isinstance(approval, str) or not _disp.APPROVAL.fullmatch(approval):
        raise queue.QueueError("approval must be the exact digest from the reviewed report")
    snapshot = retention.Snapshot(root)
    rows = snapshot.jobs(job_id)
    if not rows:
        raise queue.QueueError("unknown job id")
    job = rows[0]
    if job["state"] in queue.ADMINISTRATIVE:
        return _replay_release(snapshot, job, approval, normalized)
    preview = _disp.inspect(root, job_id, busy=busy)
    release = preview.get("hostRelease")
    if release is None:
        preview.setdefault("blockers", []).append(
            _disp._block(
                "HOST_QUARANTINE_NOT_ORPHAN", "host is not quarantined by a cross-boot orphan"
            )
        )
        preview["canConfirm"] = False
        raise _disp.Rejected(preview)
    if not release["canConfirm"]:
        preview["canConfirm"] = False
        raise _disp.Rejected(preview)
    if release["approvalDigest"] != approval:
        raise _refusal_release(
            job_id, "SNAPSHOT_CHANGED", "approval does not match current facts", release
        )
    if _disp._locks_missing(root):
        raise _refusal_release(
            job_id, "WORKER_ACTIVE_OR_LOCKED", "coordination locks are missing", release
        )
    # Lock order: worker -> storage(exclusive) -> admission -> transaction.
    # Disposition never recreates a vanished coordination file.
    with (
        _disp._existing_lock(root / "worker.lock") as worker_fd,
        _disp._existing_lock(root / "storage.lock") as storage_fd,
        _disp._existing_lock(root / "admission.lock") as admission_fd,
    ):
        held = (
            (root / "worker.lock", worker_fd),
            (root / "storage.lock", storage_fd),
            (root / "admission.lock", admission_fd),
        )
        db = _disp._open_existing(root)
        try:
            db.execute("BEGIN IMMEDIATE")
            try:
                live = _disp._LiveView(root, db)
                row = live.jobs(job_id)[0]
                if row["state"] in queue.ADMINISTRATIVE:
                    db.execute("ROLLBACK")
                    return _replay_release(live, row, approval, normalized)
                _disp._verify_held(held)
                current_boot = _disp._current_boot()
                outcome = _evaluate_release(
                    live,
                    current_boot,
                    busy=busy,
                    worker=_disp._worker_status(root),
                    missing=_disp._locks_missing(root),
                )
                release = outcome["report"]
                if not release["canConfirm"]:
                    raise _refusal_release(
                        job_id,
                        "CURRENT_OR_UNKNOWN_ACTIVITY",
                        "release conditions changed before commit",
                        release,
                    )
                if release["approvalDigest"] != approval:
                    raise _refusal_release(
                        job_id, "SNAPSHOT_CHANGED", "approved facts changed before commit", release
                    )
                if job_id not in release["jobs"]:
                    raise _refusal_release(
                        job_id,
                        "IDENTITY_INVALID",
                        "job is not one of the verified cross-boot orphans",
                        release,
                    )
                recorded_at = time.time()
                receipts = []
                for orphan in outcome["orphans"]:
                    target, assessment = orphan["job"], orphan["assessment"]
                    payload = {
                        "schemaVersion": _disp.SCHEMA_VERSION,
                        "disposition": _disp.DISPOSITION,
                        "jobId": target["job_id"],
                        "attemptId": target["attempt_id"],
                        "runId": target["run_id"],
                        "preparedDigest": target["digest"],
                        "fromState": target["state"],
                        "previousReason": target["reason"],
                        "previousUpdatedAt": target["updated_at"],
                        "toState": queue.ADMINISTRATIVE_STATE,
                        "operatorUid": HostOs.current_uid(),
                        "recordedAt": recorded_at,
                        "reason": normalized,
                        "approvalDigest": approval,
                        "historicalBootId": assessment["historicalBootId"],
                        "currentBootId": current_boot,
                        "rootIdentity": live.identity,
                        "evidenceInventory": assessment["closure"],
                        "preservation": _disp.PRESERVATION,
                        "verificationAccepted": False,
                    }
                    updated = db.execute(
                        "UPDATE jobs SET state=?,reason=?,updated_at=? WHERE job_id=? AND state=?",
                        (
                            queue.ADMINISTRATIVE_STATE,
                            normalized,
                            recorded_at,
                            target["job_id"],
                            target["state"],
                        ),
                    )
                    if updated.rowcount != 1:
                        raise queue.QueueError("target changed during disposition")
                    db.execute(
                        "INSERT INTO events(job_id,kind,payload,created_at) VALUES(?,?,?,?)",
                        (
                            target["job_id"],
                            _disp.EVENT_KIND,
                            queue.canonical_json(payload),
                            recorded_at,
                        ),
                    )
                    receipts.append(payload)
                host = live.host_row
                released = db.execute(
                    "UPDATE host SET state='idle',job_id=NULL,reason='' WHERE singleton=1 "
                    "AND state='quarantined' AND job_id=?",
                    (host["job_id"],),
                )
                if released.rowcount != 1:
                    raise queue.QueueError("host marker changed during release")
                release_payload = {
                    "schemaVersion": _disp.SCHEMA_VERSION,
                    "operation": _disp.RELEASE_KIND,
                    "jobIds": [receipt["jobId"] for receipt in receipts],
                    "previousState": host["state"],
                    "previousJobId": host["job_id"],
                    "previousReason": host["reason"],
                    "toState": "idle",
                    "operatorUid": HostOs.current_uid(),
                    "recordedAt": recorded_at,
                    "reason": normalized,
                    "approvalDigest": approval,
                    "currentBootId": current_boot,
                    "rootIdentity": live.identity,
                    "verificationAccepted": False,
                }
                db.execute(
                    "INSERT INTO events(job_id,kind,payload,created_at) VALUES(?,?,?,?)",
                    (
                        host["job_id"],
                        _disp.RELEASE_KIND,
                        queue.canonical_json(release_payload),
                        recorded_at,
                    ),
                )
                _disp._verify_held(held)
                db.execute("COMMIT")
            except BaseException:
                if db.in_transaction:
                    db.execute("ROLLBACK")
                raise
        finally:
            db.close()
        return {**release_payload, "receipts": receipts, "replayed": False}
