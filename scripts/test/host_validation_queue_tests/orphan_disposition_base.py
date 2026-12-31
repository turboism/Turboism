"""Host validation queue test cases."""

from __future__ import annotations

import os
import time
import unittest
import uuid
from pathlib import Path

from host_validation_queue_tests.common import (
    StoreFixture,
    disposition,
    queue,
)


class _OrphanDispositionBase(StoreFixture, unittest.TestCase):
    """Cross-boot orphan disposition; synthetic identities on temporary roots only."""

    OLD_BOOT = "11111111-2222-3333-4444-555555555555"

    def setUp(self) -> None:
        super().setUp()
        self.host = Path(self.temp.name) / "host"
        self.host.mkdir()
        self.sources = Path(self.temp.name) / "sources"
        self.sources.mkdir()
        (self.sources / "model.cmo3").write_bytes(b"synthetic model")
        self.prepared = self.make_prepared()
        for name in ("worker.lock", "storage.lock", "admission.lock"):
            fd = os.open(self.root / name, os.O_CREAT | os.O_RDWR, 0o600)
            os.close(fd)

    def make_prepared(self) -> str:
        stage = self.root / "staging" / "synthetic"
        stage.mkdir()
        (stage / "fixture.cmo3").write_bytes(b"source")
        (stage / "agent.jar").write_bytes(b"synthetic-not-executable")
        descriptor = {
            "schemaVersion": 1,
            "taskSpec": "test",
            "source": {"worktree": str(self.sources)},
            "sourceInputs": [{"source": str(self.sources / "model.cmo3")}],
            "hostDependencies": [],
            "argv": [
                "--name",
                "test",
                "--version",
                "5302",
                "--run-label",
                "one",
                "--host-root",
                str(self.host),
                "--golden-prefix",
                str(Path(self.temp.name) / "golden"),
                "--fixture-host",
                "@INPUT@/fixture.cmo3",
                "--agent",
                "@INPUT@/agent.jar",
            ],
            "inventory": queue.tree_inventory(stage),
        }
        digest = queue.digest_json(descriptor)
        queue.atomic_json(stage / "prepared.json", {**descriptor, "digest": digest})
        stage.rename(self.root / "prepared" / digest)
        info = (self.root / "prepared" / digest).stat()
        with self.store.transaction() as db:
            db.execute(
                "INSERT INTO retention_objects(kind,object_id,created_at,metadata) VALUES('prepared',?,?,?)",
                (
                    digest,
                    time.time(),
                    queue.canonical_json({"device": info.st_dev, "inode": info.st_ino}),
                ),
            )
        return digest

    def disposed_orphan(self):
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        self.confirm(job["job_id"], approval)
        return job, approval

    def orphan(
        self, *, boot=None, state="running", reason="lost supervisor", updated=1000.5, evidence=True
    ) -> tuple:
        """A started attempt whose recorded identities all belong to an old boot."""
        boot = self.OLD_BOOT if boot is None else boot
        job = self.store.submit(self.prepared, self.prepared, "orphan-" + uuid.uuid4().hex)
        attempt, run = str(uuid.uuid4()), "queue-" + uuid.uuid4().hex
        identity = {"pid": 999999999, "startTicks": 1, "bootId": boot, "uid": os.getuid()}
        entry = {**identity, "gid": os.getgid()}
        with self.store.transaction() as db:
            db.execute(
                """UPDATE jobs SET state=?,attempt_id=?,run_id=?,identity_json=?,
                          reason=?,updated_at=? WHERE job_id=?""",
                (
                    state,
                    attempt,
                    run,
                    queue.canonical_json(identity),
                    reason,
                    updated,
                    job["job_id"],
                ),
            )
        directory = self.root / "jobs" / job["job_id"]
        (directory / "evidence").mkdir(parents=True)
        containment = {
            "schemaVersion": 1,
            "jobId": job["job_id"],
            "attemptId": attempt,
            "runId": run,
            "preparedDigest": self.prepared,
            "state": "BOUND",
            "cleanup": "unknown",
            "bootId": boot,
            "scopeUnit": "synthetic.scope",
            "cgroupPath": "/synthetic/scope",
            "cgroupDevice": 1,
            "cgroupInode": 2,
            "entryIdentity": entry,
        }
        queue.atomic_json(directory / "containment.json", containment)
        queue.atomic_json(directory / "runner-identity.json", queue.scope_identity(entry))
        preliminary = {
            "schemaVersion": 1,
            "jobId": job["job_id"],
            "attemptId": attempt,
            "runId": run,
            "preparedDigest": self.prepared,
            "cleanup": "unknown",
            "validationStatus": "UNKNOWN",
            "details": {},
        }
        queue.atomic_json(directory / "evidence/lifecycle-result.json", preliminary)
        (directory / "evidence/final-hashes.properties").write_text("fixture=abc\n")
        (directory / "runner.log").write_text("partial log")
        task = self.host / "test" / "5302-one" / run
        (task / "evidence").mkdir(parents=True)
        queue.atomic_json(task / "evidence/lifecycle-result.json", preliminary)
        if not evidence:
            (directory / "evidence/lifecycle-result.json").unlink()
        return self.store.jobs(job["job_id"])[0], directory, task

    def inspect(self, job_id, busy=None):
        return disposition.inspect(self.root, job_id, busy=busy or (lambda: []))

    def confirm(self, job_id, approval, reason="reviewed cross-boot orphan", busy=None):
        return disposition.confirm(self.root, job_id, approval, reason, busy=busy or (lambda: []))

    def audit_payload(self, job_id):
        rows = [e for e in self.store.events(job_id=job_id) if e["kind"] == "operator-abandoned"]
        self.assertEqual(1, len(rows))
        return rows[0]["event_id"], dict(rows[0]["payload"])

    def rewrite_audit(self, event_id, payload):
        with self.store.transaction() as db:
            db.execute(
                "UPDATE events SET payload=? WHERE event_id=?",
                (queue.canonical_json(payload), event_id),
            )

    def quarantined_orphans(self, count, boot=None):
        """Cross-boot orphans that a fresh worker reconciled to quarantined;
        the last one's marker owns the host row, exactly like a reboot."""
        orphans = [self.orphan(boot=boot) for _ in range(count)]
        for job, _, _ in orphans:
            self.store.quarantine(job["job_id"], "no durable final supervisor verdict")
        return orphans

    def confirm_release(self, job_id, approval, reason="reviewed cross-boot orphans", busy=None):
        return disposition.confirm_release(
            self.root, job_id, approval, reason, busy=busy or (lambda: [])
        )

    def release_report(self, job_id, busy=None):
        report = self.inspect(job_id, busy=busy)
        self.assertIn("hostRelease", report)
        return report["hostRelease"]
