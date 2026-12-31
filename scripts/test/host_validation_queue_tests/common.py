#!/usr/bin/env python3
"""Queue contracts use private temporary roots and never launch Cubism."""

from __future__ import annotations

import json
import os
import sys
import tempfile
import time
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
PREVIEW_DIR = REPO_ROOT / "scripts/preview"
if str(PREVIEW_DIR) not in sys.path:
    sys.path.insert(0, str(PREVIEW_DIR))
import host_validation as cli
import host_validation_disposition as disposition
import host_validation_queue as queue
import host_validation_retention as retention
import hvq.worker

__all__ = [
    "PREVIEW_DIR",
    "REPO_ROOT",
    "IsolatedBackend",
    "StoreFixture",
    "cli",
    "disposition",
    "hvq",
    "queue",
    "retention",
    "submit_process",
    "worker_process",
]


class IsolatedBackend:
    """Only runs in test temporary directories; never invokes a host executable."""

    def busy(self, owned_markers=frozenset()):
        return []

    def run(self, store, job, admission_fd):
        if store.root == queue.account_root():
            raise AssertionError("test backend reached production state")
        if job["request_key"] == "preflight-failure":
            raise queue.NoHostSideEffects("synthetic read-only input verification failure")
        sentinel = store.root / "test-host-active"
        fd = os.open(sentinel, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        os.close(fd)
        if job["request_key"] == "crash-after-launch":
            os._exit(91)  # Only this isolated test supervisor; no host executable exists.
        started = time.monotonic()
        duration = 0.02 if job["request_key"] != "slow" else 0.4
        time.sleep(duration)
        if job["request_key"] == "cleanup-failure":
            return {"cleanup": "unknown", "terminalState": "failed"}
        sentinel.unlink()
        if job["request_key"] == "crash-after-cleanup":
            os._exit(92)  # No durable proof: even an actually empty fake host must quarantine.
        finished = time.monotonic()
        with (store.root / "intervals.jsonl").open("a") as stream:
            stream.write(
                json.dumps({"jobId": job["job_id"], "start": started, "end": finished}) + "\n"
            )
        cancelled = store.jobs(job["job_id"])[0]["cancel_requested"]
        return {
            "schemaVersion": 1,
            "jobId": job["job_id"],
            "attemptId": job["attempt_id"],
            "runId": job["run_id"],
            "preparedDigest": job["digest"],
            "cleanup": "safe",
            "validationStatus": "FAIL",
            "terminalState": "cancelled" if cancelled else "failed",
        }


def worker_process(root, stop, maximum):
    queue.Worker(queue.Store(Path(root)), IsolatedBackend()).serve(stop=stop, max_jobs=maximum)


def submit_process(root: str, number: int) -> str:
    return queue.Store(Path(root)).submit("prepared", "digest", f"request-{number}")["job_id"]


class StoreFixture:
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "queue"
        self.store = queue.Store(self.root)

    def job(self, name: str = "request") -> dict:
        return self.store.submit("prepared", "digest", name)

    @staticmethod
    def evidence(job: dict) -> dict:
        return {
            "schemaVersion": 1,
            "jobId": job["job_id"],
            "attemptId": job["attempt_id"],
            "runId": job["run_id"],
            "preparedDigest": job["digest"],
            "cleanup": "safe",
            "validationStatus": "PASS",
            "identityVerified": True,
            "fixtureUnchanged": True,
            "normalExit": True,
        }
