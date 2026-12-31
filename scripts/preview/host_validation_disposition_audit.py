"""Audit verification, replay checks, and live lock-view helpers for host validation disposition."""

from __future__ import annotations

import contextlib
import json
import math
import os
import stat
import unicodedata
from collections.abc import Iterator
from pathlib import Path
from typing import Any
from urllib.parse import quote

import host_validation_disposition as _disp
import host_validation_queue as queue
import host_validation_retention as retention
from host_validation_evidence import checked_path
from hvq.hostos import HostOs


def _number(value: Any) -> bool:
    return type(value) in (int, float) and math.isfinite(value)


def _valid_reason(value: Any) -> bool:
    """The stored operator reason must still satisfy the normal form applied at
    confirmation time; no coercion, no lossy re-normalization."""
    return (
        type(value) is str
        and value == value.strip()
        and 0 < len(value) <= _disp.MAX_REASON
        and not any(unicodedata.category(character) == "Cc" for character in value)
    )


def _refusal(job_id: str, code: str, detail: str) -> _disp.Rejected:
    return _disp.Rejected(
        {
            "schemaVersion": _disp.SCHEMA_VERSION,
            "jobId": job_id,
            "blockers": [_disp._block(code, detail)],
            "disposition": _disp.DISPOSITION,
            "verificationAccepted": False,
        }
    )


def _stable_inventory(value: Any) -> Any:
    """Drop the volatile `device` member of metadata records. st_dev is a
    kernel-assigned mount identifier that is reassigned across reboots and can
    differ between mounts of one filesystem; the durable binding is the
    (inode, type, size, sha256) tuple."""
    if isinstance(value, dict):
        return {key: _stable_inventory(item) for key, item in value.items() if key != "device"}
    if isinstance(value, list):
        return [_stable_inventory(item) for item in value]
    return value


def _bound_audit(view: Any, job: dict[str, Any]) -> tuple[dict[str, Any], dict[str, Any]]:
    """Structural validation of the unique audit bound to an administrative
    row: the fixed protocol payload must still agree with the live row and
    with this queue root's durable inode. This is the scan-level bar for
    treating an `abandoned` row as administrative rather than activity; a row
    without a bound audit is never admitted as a disposition fact.

    st_dev is reassigned at every boot, so root identity binds the directory
    inode only; evidence re-derivation remains the stricter replay bar in
    _verify_audit.
    """

    def refuse(code: str, detail: str) -> _disp.Rejected:
        """Handle refuse for code, detail."""
        return _refusal(job["job_id"], code, detail)

    audits = [
        row
        for row in view.event_rows
        if row["job_id"] == job["job_id"] and row["kind"] == _disp.EVENT_KIND
    ]
    if len(audits) != 1:
        raise refuse("IDENTITY_INVALID", "administrative state lacks a unique audit")
    try:
        payload = json.loads(audits[0]["payload"])
    except (ValueError, TypeError) as failure:
        raise refuse(
            "IDENTITY_INVALID", f"administrative audit is unreadable: {failure}"
        ) from failure
    valid = (
        isinstance(payload, dict)
        and set(payload) == _disp.AUDIT_KEYS
        and type(payload["schemaVersion"]) is int
        and payload["schemaVersion"] == _disp.SCHEMA_VERSION
        and type(payload["disposition"]) is str
        and payload["disposition"] == _disp.DISPOSITION
        and type(payload["toState"]) is str
        and payload["toState"] == queue.ADMINISTRATIVE_STATE
        and type(payload["fromState"]) is str
        and payload["fromState"] in queue.ACTIVE
        and type(payload["preservation"]) is str
        and payload["preservation"] == _disp.PRESERVATION
        and payload["verificationAccepted"] is False
        and type(payload["operatorUid"]) is int
        and payload["operatorUid"] == HostOs.current_uid()
        and type(payload["jobId"]) is str
        and _disp.JOB_ID.fullmatch(payload["jobId"]) is not None
        and type(payload["attemptId"]) is str
        and _disp.JOB_ID.fullmatch(payload["attemptId"]) is not None
        and type(payload["runId"]) is str
        and _disp.RUN_ID.fullmatch(payload["runId"]) is not None
        and type(payload["preparedDigest"]) is str
        and _disp.APPROVAL.fullmatch(payload["preparedDigest"]) is not None
        and type(payload["approvalDigest"]) is str
        and _disp.APPROVAL.fullmatch(payload["approvalDigest"]) is not None
        and type(payload["historicalBootId"]) is str
        and _disp.JOB_ID.fullmatch(payload["historicalBootId"]) is not None
        and type(payload["currentBootId"]) is str
        and _disp.JOB_ID.fullmatch(payload["currentBootId"]) is not None
        and payload["historicalBootId"] != payload["currentBootId"]
        and _number(payload["recordedAt"])
        and (payload["previousReason"] is None or type(payload["previousReason"]) is str)
        and (payload["previousUpdatedAt"] is None or _number(payload["previousUpdatedAt"]))
        and _valid_reason(payload["reason"])
        and isinstance(payload["evidenceInventory"], dict)
        and type(payload["rootIdentity"]) is list
        and len(payload["rootIdentity"]) == 2
        and all(type(part) is int for part in payload["rootIdentity"])
        and payload["rootIdentity"][1] == view.identity[1]
    )
    if not valid:
        raise refuse("IDENTITY_INVALID", "administrative audit fails protocol validation")
    bound = (
        payload["jobId"] == job["job_id"]
        and payload["attemptId"] == job["attempt_id"]
        and payload["runId"] == job["run_id"]
        and payload["preparedDigest"] == job["digest"]
        and job["digest"] == job["prepared_id"]
        and job["state"] == queue.ADMINISTRATIVE_STATE
        and job["reason"] == payload["reason"]
        and job["updated_at"] == payload["recordedAt"]
    )
    if not bound:
        raise refuse("IDENTITY_INVALID", "administrative row disagrees with its audit")
    return payload, audits[0]


def _verify_audit(view: Any, job: dict[str, Any]) -> dict[str, Any]:
    """Strict read-only validation of the unique audit bound to an
    administrative row.

    Beyond _bound_audit's structural binding, the preserved evidence must
    still recompute to the inventory recorded at confirmation (modulo volatile
    kernel device numbers) and the digest must re-derive from the approved
    facts (host already idle and unowned, this audit excluded). Used for
    identical-request replay.
    """

    def refuse(code: str, detail: str) -> _disp.Rejected:
        """Handle refuse for code, detail."""
        return _refusal(job["job_id"], code, detail)

    payload, audit = _bound_audit(view, job)
    try:
        supervisor = _disp._identity(json.loads(job["identity_json"] or "null"), "supervisor")
        descriptor = retention.describe(view, job["prepared_id"])
        closure = _disp._closure(view, job, payload["historicalBootId"], supervisor, descriptor)
    except (
        queue.QueueError,
        OSError,
        ValueError,
        KeyError,
        TypeError,
        _disp._FinalVerdictPresent,
        _disp._SnapshotDrift,
    ) as failure:
        raise refuse(
            "IDENTITY_INVALID", f"preserved evidence can no longer be verified: {failure}"
        ) from failure
    if _stable_inventory(closure) != _stable_inventory(payload["evidenceInventory"]):
        raise refuse("IDENTITY_INVALID", "audit inventory no longer matches preserved evidence")
    as_approved = {
        **job,
        "state": payload["fromState"],
        "reason": payload["previousReason"],
        "updated_at": payload["previousUpdatedAt"],
    }
    # The approved digest covered the stored inventory verbatim; the live
    # closure was just proven equal to it modulo volatile device numbers.
    facts = _disp._approval_facts(
        view,
        as_approved,
        payload["currentBootId"],
        payload["historicalBootId"],
        payload["evidenceInventory"],
        exclude=frozenset({audit["event_id"]}),
        host=_disp.APPROVED_HOST,
        root_identity=payload["rootIdentity"],
    )
    if queue.digest_json(facts) != payload["approvalDigest"]:
        raise refuse("IDENTITY_INVALID", "audit digest no longer re-derives from stable facts")
    return payload


def _replay(view: Any, job: dict[str, Any], approval: str, reason: str) -> dict[str, Any]:
    """Read-only replay of an identical committed confirmation; a receipt can
    never be upgraded into a verification result."""
    payload = _verify_audit(view, job)
    if payload["approvalDigest"] != approval or payload["reason"] != reason:
        raise _refusal(
            job["job_id"],
            "CONFLICTING_CONFIRMATION",
            "request conflicts with the committed disposition",
        )
    return {**payload, "replayed": True}


def _normalize_reason(reason: Any) -> str:
    if not isinstance(reason, str):
        raise queue.QueueError("an operator reason is required")
    normalized = reason.strip()
    if not normalized or len(normalized) > _disp.MAX_REASON:
        raise queue.QueueError("reason must be nonempty and at most 2048 characters")
    if any(unicodedata.category(character) == "Cc" for character in normalized):
        raise queue.QueueError("reason must not contain control characters")
    return normalized


@contextlib.contextmanager
def _existing_lock(path: Path) -> Iterator[int]:
    """Acquire an already-created coordination lock; never recreates or
    silently adopts a replacement."""
    checked_path(path)
    fd = os.open(path, os.O_RDWR | HostOs.NO_FOLLOW | os.O_NONBLOCK)
    try:
        info = os.fstat(fd)
        current = path.lstat()
        if (
            not stat.S_ISREG(info.st_mode)
            or not _disp._owned_by_operator(info)
            or not _disp._owner_only_mode(info)
            or (info.st_dev, info.st_ino) != (current.st_dev, current.st_ino)
        ):
            raise queue.QueueError(f"coordination lock is missing or replaced: {path.name}")
        try:
            HostOs.try_lock(fd, exclusive=True)
        except BlockingIOError as failure:
            raise queue.QueueBusy(f"already owned: {path.name}") from failure
        current = path.lstat()
        if (current.st_dev, current.st_ino) != (info.st_dev, info.st_ino):
            raise queue.QueueError(
                f"coordination lock was replaced during acquisition: {path.name}"
            )
        yield fd
    finally:
        os.close(fd)


def _verify_held(locks: tuple[tuple[Path, int], ...]) -> None:
    """The descriptors actually held must still be the live coordination
    files at the decision and commit boundaries."""
    for path, fd in locks:
        info = os.fstat(fd)
        try:
            current = path.lstat()
        except FileNotFoundError as failure:
            raise queue.QueueError(f"held coordination lock vanished: {path.name}") from failure
        if (current.st_dev, current.st_ino) != (info.st_dev, info.st_ino):
            raise queue.QueueError(f"held coordination lock was replaced: {path.name}")


def _open_existing(root: Path) -> _disp.sqlite3.Connection:
    """Attach to the pinned existing database file; mode=rw can never create."""
    database = checked_path(root / "queue.sqlite3")
    pin = os.open(database, os.O_RDWR | HostOs.NO_FOLLOW | os.O_NONBLOCK)
    try:
        pinned = os.fstat(pin)
        if not stat.S_ISREG(pinned.st_mode) or not _disp._owned_by_operator(pinned):
            raise queue.QueueError("unsafe queue database")
        try:
            db = _disp.sqlite3.connect(
                f"file:{quote(str(database))}?mode=rw", uri=True, timeout=30, isolation_level=None
            )
        except _disp.sqlite3.Error as failure:
            raise queue.QueueError(f"queue database cannot be opened: {failure}") from failure
        try:
            current = database.stat()
            if (current.st_dev, current.st_ino) != (pinned.st_dev, pinned.st_ino):
                raise queue.QueueError("queue database was replaced")
            db.row_factory = _disp.sqlite3.Row
            db.execute("PRAGMA synchronous=FULL")
            mode = db.execute("PRAGMA journal_mode").fetchone()
            if mode is None or mode[0] != "wal":
                raise queue.QueueError("queue is not in its managed WAL mode")
            version = db.execute("SELECT version FROM metadata").fetchone()
            if version is None or version[0] != queue.SCHEMA:
                raise queue.QueueError("unsupported queue schema; migration required")
            tables = {
                row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table'")
            }
            if not {"jobs", "host", "events", "retention_objects", "metadata"} <= tables:
                raise queue.QueueError("queue schema is incomplete")
        except BaseException:
            db.close()
            raise
        return db
    finally:
        os.close(pin)


class _LiveView:
    """Thin read adapter over an existing locked connection; never writes."""

    validate_completion = staticmethod(queue.Store.validate_completion)

    def __init__(self, root: Path, db: _disp.sqlite3.Connection):
        self.root = root
        self.identity = retention.root_identity(root)
        self.job_rows = [dict(row) for row in db.execute("SELECT * FROM jobs ORDER BY sequence")]
        self.host_row = dict(db.execute("SELECT * FROM host WHERE singleton=1").fetchone())
        self.event_rows = [
            dict(row) for row in db.execute("SELECT * FROM events ORDER BY event_id")
        ]
        self.objects = {
            (row["kind"], row["object_id"]): dict(row)
            for row in db.execute("SELECT * FROM retention_objects")
        }

    def jobs(self, job_id: str | None = None) -> list[dict[str, Any]]:
        """Handle jobs for job_id."""
        return [row for row in self.job_rows if job_id is None or row["job_id"] == job_id]
