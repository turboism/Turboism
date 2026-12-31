"""Host validation queue test cases."""

from __future__ import annotations

import fcntl
import json
import os
import subprocess
import sys
import uuid
from pathlib import Path
from unittest import mock

from host_validation_queue_tests.common import (
    disposition,
    queue,
)
from host_validation_queue_tests.orphan_disposition_base import _OrphanDispositionBase


class OrphanDispositionCoreTest(_OrphanDispositionBase):
    def test_inspection_never_creates_or_changes_shared_state(self) -> None:
        missing = Path(self.temp.name) / "absent-root"
        report = disposition.inspect(missing, str(uuid.uuid4()), busy=lambda: [])
        self.assertFalse(report["canConfirm"])
        self.assertFalse(missing.exists())
        job, directory, _ = self.orphan()
        before = queue.tree_inventory(self.root)
        report = self.inspect(job["job_id"])
        self.assertEqual(before, queue.tree_inventory(self.root))
        self.assertTrue(report["eligible"])
        self.assertTrue(report["canConfirm"])
        self.assertFalse(report["verificationAccepted"])
        self.assertEqual(self.OLD_BOOT, report["historicalBootId"])
        self.assertIn("approvalDigest", report)

    def test_approval_digest_is_stable_and_binds_evidence(self) -> None:
        job, directory, task = self.orphan()
        first = self.inspect(job["job_id"])
        second = self.inspect(job["job_id"])
        self.assertEqual(first["approvalDigest"], second["approvalDigest"])
        (directory / "runner.log").write_text("appended")
        changed = self.inspect(job["job_id"])
        self.assertEqual(first["approvalDigest"], changed["approvalDigest"])
        (directory / "evidence/final-hashes.properties").write_text("fixture=other\n")
        self.assertNotEqual(first["approvalDigest"], self.inspect(job["job_id"])["approvalDigest"])

    def test_negative_classification_never_offers_approval(self) -> None:
        current = queue.process_identity(os.getpid())["bootId"]
        cases = []
        job, _, _ = self.orphan(boot=current)
        cases.append((job["job_id"], "SAME_BOOT"))
        job, directory, _ = self.orphan()
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET identity_json=NULL WHERE job_id=?", (job["job_id"],))
        cases.append((job["job_id"], "IDENTITY_INVALID"))
        job, _, _ = self.orphan(state="starting")
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET identity_json=NULL WHERE job_id=?", (job["job_id"],))
        cases.append((job["job_id"], "IDENTITY_INVALID"))
        job, _, _ = self.orphan()
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET state='failed' WHERE job_id=?", (job["job_id"],))
        cases.append((job["job_id"], "FINAL_VERDICT_PRESENT"))
        job, directory, _ = self.orphan()
        original = json.loads((directory / "containment.json").read_text())
        queue.atomic_json(directory / "containment.json", {**original, "attemptId": "other"})
        cases.append((job["job_id"], "IDENTITY_INVALID"))
        job, _, _ = self.orphan()
        (self.root / "jobs" / job["job_id"] / "outcome.json").write_text(
            queue.canonical_json(
                {
                    "schemaVersion": 1,
                    "jobId": job["job_id"],
                    "attemptId": job["attempt_id"],
                    "runId": job["run_id"],
                    "preparedDigest": self.prepared,
                    "cleanup": "unknown",
                    "terminalState": "failed",
                }
            )
        )
        cases.append((job["job_id"], "FINAL_VERDICT_PRESENT"))
        for job_id, code in cases:
            report = self.inspect(job_id)
            self.assertFalse(report["canConfirm"], report)
            self.assertNotIn("approvalDigest", report)
            self.assertIn(code, {b["code"] for b in report["blockers"]}, report)

    def test_final_verdict_copy_on_task_side_is_rejected(self) -> None:
        job, _, task = self.orphan()
        final = json.loads((task / "evidence/lifecycle-result.json").read_text())
        final["finalizedBy"] = "contained-supervisor"
        queue.atomic_json(task / "evidence/lifecycle-result.json", final)
        report = self.inspect(job["job_id"])
        self.assertIn("FINAL_VERDICT_PRESENT", {b["code"] for b in report["blockers"]})

    def test_malformed_or_non_uuid_boot_is_rejected(self) -> None:
        for boot in ("not-a-boot-uuid", "", 12345, self.OLD_BOOT.upper() + "x"):
            job, _, _ = self.orphan(boot=boot)
            report = self.inspect(job["job_id"])
            self.assertFalse(report["canConfirm"], report)
            self.assertNotIn("approvalDigest", report)
            self.assertIn("IDENTITY_INVALID", {b["code"] for b in report["blockers"]}, report)

    def test_runner_identity_must_equal_bound_entry_projection(self) -> None:
        job, directory, _ = self.orphan()
        path = directory / "runner-identity.json"
        runner = json.loads(path.read_text())
        runner["pid"] -= 1
        queue.atomic_json(path, runner)
        report = self.inspect(job["job_id"])
        self.assertFalse(report["canConfirm"])
        self.assertIn("IDENTITY_INVALID", {b["code"] for b in report["blockers"]})

    def test_heartbeat_actors_must_match_recorded_identities(self) -> None:
        job, directory, _ = self.orphan()
        actor = json.loads(job["identity_json"])
        heartbeat = {
            "schemaVersion": 1,
            "jobId": job["job_id"],
            "attemptId": job["attempt_id"],
            "runId": job["run_id"],
            "preparedDigest": job["digest"],
            "observedAt": 1.0,
            "supervisor": actor,
            "runner": actor,
        }
        queue.atomic_json(directory / "heartbeat.json", heartbeat)
        report = self.inspect(job["job_id"])
        self.assertTrue(report["canConfirm"], report)
        for actor_name in ("supervisor", "runner"):
            tampered = dict(heartbeat)
            tampered[actor_name] = {**actor, "pid": actor["pid"] - 1}
            queue.atomic_json(directory / "heartbeat.json", tampered)
            report = self.inspect(job["job_id"])
            self.assertFalse(report["canConfirm"], actor_name)
            self.assertIn("IDENTITY_INVALID", {b["code"] for b in report["blockers"]})
            queue.atomic_json(directory / "heartbeat.json", heartbeat)

    def test_preliminary_lifecycle_copies_must_bind_this_attempt(self) -> None:
        job, directory, task = self.orphan()
        for path in (
            directory / "evidence/lifecycle-result.json",
            task / "evidence/lifecycle-result.json",
        ):
            original = json.loads(path.read_text())
            for mutation in (
                {**original, "attemptId": str(uuid.uuid4())},
                {**original, "runId": "queue-" + uuid.uuid4().hex},
                {**original, "preparedDigest": "e" * 64},
                {**original, "schemaVersion": 2},
                ["not", "an", "object"],
                {"schemaVersion": 1},
            ):
                queue.atomic_json(path, mutation)
                report = self.inspect(job["job_id"])
                self.assertFalse(report["canConfirm"], (path, mutation))
                self.assertNotIn("approvalDigest", report)
            queue.atomic_json(path, original)
            report = self.inspect(job["job_id"])
            self.assertTrue(report["canConfirm"], report)

    def test_job_digest_must_equal_prepared_descriptor(self) -> None:
        job, directory, task = self.orphan()
        wrong = "e" * 64
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET digest=? WHERE job_id=?", (wrong, job["job_id"]))
        for path in (
            directory / "containment.json",
            directory / "evidence/lifecycle-result.json",
            task / "evidence/lifecycle-result.json",
        ):
            value = json.loads(path.read_text())
            value["preparedDigest"] = wrong
            queue.atomic_json(path, value)
        report = self.inspect(job["job_id"])
        self.assertFalse(report["canConfirm"])
        self.assertIn("IDENTITY_INVALID", {b["code"] for b in report["blockers"]})

    def test_replay_rejects_tampered_audit_fields(self) -> None:
        job, approval = self.disposed_orphan()
        original = self.confirm(job["job_id"], approval)
        self.assertTrue(original["replayed"])
        corruptions = [
            {"operatorUid": os.getuid() + 1},
            {"operatorUid": str(os.getuid())},
            {"verificationAccepted": True},
            {"verificationAccepted": 1},
            {"toState": "cancelled"},
            {"disposition": "VERIFIED"},
            {"preservation": "temporary"},
            {"schemaVersion": 2},
            {"schemaVersion": "1"},
            {"runId": "queue-" + uuid.uuid4().hex},
            {"attemptId": str(uuid.uuid4())},
            {"preparedDigest": "f" * 64},
            {"jobId": str(uuid.uuid4())},
            {"fromState": "succeeded"},
            {"previousReason": 42},
            {"previousUpdatedAt": "soon"},
            {"recordedAt": "now"},
            {"recordedAt": True},
            {"previousUpdatedAt": False},
            {"historicalBootId": "not-a-boot-uuid"},
            {"currentBootId": self.OLD_BOOT},
            {"reason": "different reason"},
        ]
        event_id, payload = self.audit_payload(job["job_id"])
        for patch in corruptions:
            with self.subTest(patch=patch):
                self.rewrite_audit(event_id, {**payload, **patch})
                with self.assertRaises(disposition.Rejected):
                    self.confirm(job["job_id"], approval)
        self.rewrite_audit(event_id, payload)
        self.assertTrue(self.confirm(job["job_id"], approval)["replayed"])

    def test_replay_rejects_row_that_disagrees_with_audit(self) -> None:
        job, approval = self.disposed_orphan()
        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET run_id=?,digest=? WHERE job_id=?",
                ("queue-" + uuid.uuid4().hex, "f" * 64, job["job_id"]),
            )
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET run_id=?,digest=? WHERE job_id=?",
                (job["run_id"], job["digest"], job["job_id"]),
            )
        self.assertTrue(self.confirm(job["job_id"], approval)["replayed"])

    def test_identity_fields_use_exact_producer_types(self) -> None:
        for field, value in (
            ("pid", 999999999.75),
            ("pid", "999999999"),
            ("pid", True),
            ("startTicks", 1.75),
            ("startTicks", " 1"),
            ("uid", os.getuid() + 0.75),
            ("uid", str(os.getuid())),
            ("uid", True),
        ):
            job, _, _ = self.orphan()
            supervisor = json.loads(job["identity_json"])
            supervisor[field] = value
            with self.store.transaction() as db:
                db.execute(
                    "UPDATE jobs SET identity_json=? WHERE job_id=?",
                    (queue.canonical_json(supervisor), job["job_id"]),
                )
            report = self.inspect(job["job_id"])
            self.assertFalse(report["canConfirm"], (field, value))
            self.assertNotIn("approvalDigest", report)

    def test_containment_text_start_ticks_remain_valid(self) -> None:
        job, directory, _ = self.orphan()
        path = directory / "containment.json"
        containment = json.loads(path.read_text())
        containment["entryIdentity"]["startTicks"] = str(containment["entryIdentity"]["startTicks"])
        queue.atomic_json(path, containment)
        self.assertTrue(self.inspect(job["job_id"])["canConfirm"])

    def test_non_regular_lifecycle_member_is_rejected(self) -> None:
        job, _, task = self.orphan()
        for path in (
            task / "evidence/lifecycle-result.json",
            self.root / "jobs" / job["job_id"] / "evidence/lifecycle-result.json",
        ):
            original = path.read_bytes()
            path.unlink()
            path.mkdir()
            report = self.inspect(job["job_id"])
            self.assertFalse(report["canConfirm"], path)
            self.assertNotIn("approvalDigest", report)
            path.rmdir()
            path.write_bytes(original)
            self.assertTrue(self.inspect(job["job_id"])["canConfirm"], path)

    def test_replay_requires_exact_audit_key_set(self) -> None:
        job, approval = self.disposed_orphan()
        event_id, payload = self.audit_payload(job["job_id"])
        for missing in (
            "previousReason",
            "previousUpdatedAt",
            "fromState",
            "recordedAt",
            "operatorUid",
            "evidenceInventory",
        ):
            with self.subTest(missing=missing):
                broken = {k: v for k, v in payload.items() if k != missing}
                self.rewrite_audit(event_id, broken)
                with self.assertRaises(disposition.Rejected):
                    self.confirm(job["job_id"], approval)
        self.rewrite_audit(event_id, {**payload, "extra": "injected"})
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        self.rewrite_audit(event_id, payload)
        self.assertTrue(self.confirm(job["job_id"], approval)["replayed"])

    def test_replay_rebinds_preserved_evidence_and_approved_facts(self) -> None:
        job, directory, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        self.confirm(job["job_id"], approval)
        event_id, payload = self.audit_payload(job["job_id"])
        self.rewrite_audit(event_id, {**payload, "evidenceInventory": {}})
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        self.rewrite_audit(event_id, payload)
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET prepared_id=? WHERE job_id=?", ("e" * 64, job["job_id"]))
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET prepared_id=? WHERE job_id=?", (job["prepared_id"], job["job_id"])
            )
        self.assertTrue(self.confirm(job["job_id"], approval)["replayed"])
        (directory / "evidence/final-hashes.properties").write_text("changed=1\n")
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)

    def test_confirm_never_recreates_vanished_lock_or_database(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        target = self.root / "worker.lock"
        real_open, raced = os.open, []

        def race(path, flags, *args, **kwargs):
            if isinstance(path, (str, Path)) and Path(path) == target and not raced:
                raced.append(True)
                target.unlink()
            return real_open(path, flags, *args, **kwargs)

        with mock.patch.object(os, "open", side_effect=race):
            with self.assertRaises(OSError):
                self.confirm(job["job_id"], approval)
        self.assertTrue(raced)
        self.assertFalse(target.exists())
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])
        fd = os.open(target, os.O_CREAT | os.O_RDWR, 0o600)
        os.close(fd)
        database = self.root / "queue.sqlite3"
        real_connect, raced_db = disposition.sqlite3.connect, []

        def race_connect(value, *args, **kwargs):
            opened = str(value)
            if opened.startswith("file:"):
                from urllib.parse import unquote, urlsplit

                opened = unquote(urlsplit(opened).path)
            if opened == str(database) and not raced_db:
                raced_db.append(True)
                database.unlink()
            return real_connect(value, *args, **kwargs)

        with mock.patch.object(disposition.sqlite3, "connect", side_effect=race_connect):
            with self.assertRaises(queue.QueueError):
                self.confirm(job["job_id"], approval)
        self.assertTrue(raced_db)
        # The connect failure precedes BEGIN IMMEDIATE, so no commit can exist;
        # the vanished database file must stay absent rather than be recreated.
        self.assertFalse(database.exists())

    def test_replay_remains_read_only_while_new_work_runs(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        original = self.confirm(job["job_id"], approval)
        self.store.submit(self.prepared, self.prepared, "independent-work")
        claimed = self.store.claim()
        self.assertEqual("owned", self.store.host()["state"])
        queue.atomic_json(self.root / "worker.json", queue.process_identity(os.getpid()))
        before = queue.tree_inventory(self.root)
        with queue.FileLock(self.root / "worker.lock"):
            replayed = self.confirm(job["job_id"], approval)
        self.assertEqual({**original, "replayed": True}, replayed)
        self.assertEqual(before, queue.tree_inventory(self.root))
        self.assertIsNotNone(claimed)

    def test_approval_binds_recorded_supervisor_identity(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]

        def drift(identity_json):
            identity = json.loads(identity_json)
            identity["pid"] -= 1
            identity["startTicks"] += 1
            return queue.canonical_json(identity)

        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET identity_json=? WHERE job_id=?",
                (drift(job["identity_json"]), job["job_id"]),
            )
        self.assertNotEqual(approval, self.inspect(job["job_id"])["approvalDigest"])
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        job, approval = self.disposed_orphan()
        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET identity_json=? WHERE job_id=?",
                (drift(job["identity_json"]), job["job_id"]),
            )
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)

    def test_administrative_row_without_audit_is_not_an_admission_fact(self) -> None:
        first, _, _ = self.orphan()
        second, _, _ = self.orphan()
        self.confirm(first["job_id"], self.inspect(first["job_id"])["approvalDigest"])
        self.assertTrue(self.inspect(second["job_id"])["canConfirm"])
        with self.store.transaction() as db:
            db.execute(
                "DELETE FROM events WHERE job_id=? AND kind='operator-abandoned'",
                (first["job_id"],),
            )
        report = self.inspect(second["job_id"])
        self.assertFalse(report["canConfirm"])
        self.assertIn(
            "CURRENT_OR_UNKNOWN_ACTIVITY", {entry["code"] for entry in report["blockers"]}
        )

    def test_active_row_with_prior_audit_cannot_receive_a_second(self) -> None:
        job, approval = self.disposed_orphan()
        with self.store.transaction() as db:
            db.execute(
                "UPDATE jobs SET state=?,reason=?,updated_at=? WHERE job_id=?",
                (job["state"], job["reason"], job["updated_at"], job["job_id"]),
            )
        report = self.inspect(job["job_id"])
        self.assertFalse(report["canConfirm"])
        self.assertIn("UNVERIFIED_DISPOSITION", {entry["code"] for entry in report["blockers"]})
        audits = [row for row in self.store.events() if row["kind"] == "operator-abandoned"]
        self.assertEqual(1, len(audits))

    def test_replaced_lock_during_acquisition_never_commits(self) -> None:
        for name in ("worker.lock", "storage.lock", "admission.lock"):
            job, _, _ = self.orphan()
            approval = self.inspect(job["job_id"])["approvalDigest"]
            target = self.root / name
            original = target.stat().st_ino
            real_flock, raced, replacements = fcntl.flock, [], []

            def race(
                fd,
                operation,
                *,
                _target=target,
                _original=original,
                _raced=raced,
                _replacements=replacements,
                _real_flock=real_flock,
            ):
                if (
                    not _raced
                    and operation == fcntl.LOCK_EX | fcntl.LOCK_NB
                    and os.fstat(fd).st_ino == _original
                ):
                    _raced.append(True)
                    _target.unlink()
                    replacement = os.open(_target, os.O_CREAT | os.O_EXCL | os.O_RDWR, 0o600)
                    _replacements.append(replacement)
                    _real_flock(replacement, fcntl.LOCK_EX | fcntl.LOCK_NB)
                return _real_flock(fd, operation)

            try:
                with mock.patch.object(fcntl, "flock", side_effect=race):
                    with self.assertRaises(queue.QueueError):
                        self.confirm(job["job_id"], approval)
            finally:
                for fd in replacements:
                    os.close(fd)
                target.unlink()
                fd = os.open(target, os.O_CREAT | os.O_RDWR, 0o600)
                os.close(fd)
            self.assertTrue(raced)
            self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])

    def test_non_regular_member_is_refused_without_blocking(self) -> None:
        preview = Path(disposition.__file__).resolve().parent
        child = (
            "import sys,json\n"
            "from pathlib import Path\n"
            "sys.path.insert(0, sys.argv[1])\n"
            "import host_validation_disposition as d\n"
            "r = d.inspect(Path(sys.argv[2]), sys.argv[3], busy=lambda: [])\n"
            "print(json.dumps({'canConfirm': r['canConfirm'], 'blockers': r['blockers']}))\n"
        )
        job, directory, _ = self.orphan()
        member = directory / "evidence" / "final-hashes.properties"
        member.unlink()
        member.mkdir()
        for kind in ("dir", "fifo"):
            proc = subprocess.run(
                [sys.executable, "-B", "-c", child, str(preview), str(self.root), job["job_id"]],
                capture_output=True,
                text=True,
                timeout=15,
                check=False,
            )
            self.assertEqual(0, proc.returncode, proc.stderr)
            report = json.loads(proc.stdout)
            self.assertFalse(report["canConfirm"], kind)
            self.assertIn("IDENTITY_INVALID", {entry["code"] for entry in report["blockers"]}, kind)
            member.rmdir() if kind == "dir" else member.unlink()
            if kind == "dir":
                os.mkfifo(member, 0o600)

    def test_malformed_other_audit_produces_refusal_not_error(self) -> None:
        first, _, _ = self.orphan()
        second, _, _ = self.orphan()
        self.confirm(first["job_id"], self.inspect(first["job_id"])["approvalDigest"])
        self.assertTrue(self.inspect(second["job_id"])["canConfirm"])
        event_id, payload = self.audit_payload(first["job_id"])
        for field, value in (
            ("fromState", []),
            ("jobId", 123),
            ("toState", True),
            ("rootIdentity", {}),
            ("reason", "bad\x00reason"),
        ):
            self.rewrite_audit(event_id, {**payload, field: value})
            report = self.inspect(second["job_id"])
            self.assertFalse(report["canConfirm"], field)
            self.assertIn(
                "CURRENT_OR_UNKNOWN_ACTIVITY",
                {entry["code"] for entry in report["blockers"]},
                field,
            )
            self.rewrite_audit(event_id, payload)
        self.assertTrue(self.inspect(second["job_id"])["canConfirm"])

    def test_locked_assessment_detects_evidence_change(self) -> None:
        job, directory, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        containment = directory / "containment.json"
        hashes = directory / "evidence/final-hashes.properties"
        real_read, reads, changed = disposition._bounded_json, [], []

        def race(path):
            if path == containment:
                reads.append(path)
                if len(reads) == 2:
                    hashes.write_text("changed-after-inventory=1\n")
                    changed.append(True)
            return real_read(path)

        with mock.patch.object(disposition, "_bounded_json", side_effect=race):
            with self.assertRaises(disposition.Rejected):
                self.confirm(job["job_id"], approval)
        self.assertTrue(changed)
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])

    def test_execution_blockers_are_reported_without_approval(self) -> None:
        job, _, _ = self.orphan()
        with self.store.transaction() as db:
            db.execute("UPDATE host SET state='owned',job_id=?", (job["job_id"],))
        report = self.inspect(job["job_id"])
        self.assertIn("HOST_NOT_UNOWNED_IDLE", {b["code"] for b in report["blockers"]})
        self.assertNotIn("approvalDigest", report)
        with self.store.transaction() as db:
            db.execute("UPDATE host SET state='idle',job_id=NULL")
        self.job("queued-work")
        report = self.inspect(job["job_id"])
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in report["blockers"]})
        with self.store.transaction() as db:
            db.execute("DELETE FROM jobs WHERE state='queued'")
        queue.atomic_json(self.root / "worker.json", queue.process_identity(os.getpid()))
        report = self.inspect(job["job_id"])
        self.assertTrue(report["eligible"])
        self.assertIn("WORKER_ACTIVE_OR_LOCKED", {b["code"] for b in report["blockers"]})
        (self.root / "worker.json").unlink()
        report = self.inspect(job["job_id"], busy=lambda: [4321])
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in report["blockers"]})
        report = self.inspect(job["job_id"], busy=lambda: [])
        self.assertTrue(report["canConfirm"])
        (self.root / "admission.lock").unlink()
        report = self.inspect(job["job_id"])
        self.assertIn("WORKER_ACTIVE_OR_LOCKED", {b["code"] for b in report["blockers"]})
