#!/usr/bin/env python3
"""Queue contracts use private temporary roots and never launch Cubism."""

from __future__ import annotations

import concurrent.futures
import contextlib
import fcntl
import io
import json
import multiprocessing
import os
import signal
import sqlite3
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import uuid
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "preview"))
import host_validation as cli
import host_validation_disposition as disposition
import host_validation_queue as queue
import host_validation_retention as retention
import hvq.worker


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


class FinalVerdictRecoveryTest(StoreFixture, unittest.TestCase):
    def final_fixture(self):
        self.job()
        job = self.store.claim()
        identity = {
            "jobId": job["job_id"],
            "attemptId": job["attempt_id"],
            "runId": job["run_id"],
            "preparedDigest": job["digest"],
        }
        entry = {
            "pid": 999999999,
            "startTicks": "1",
            "bootId": "synthetic-boot",
            "uid": os.getuid(),
            "gid": os.getgid(),
        }
        kernel = {
            "originalCgroupBound": True,
            "errors": [],
            "bootId": "synthetic-boot",
            "cgroupPath": "/test-only/scope",
            "cgroupDevice": 1,
            "cgroupInode": 2,
            "finalReading": {"kind": "destroyed"},
        }
        proof = {
            "schemaVersion": 1,
            **identity,
            "cleanup": "safe",
            "bootId": "synthetic-boot",
            "scopeUnit": "test-only.scope",
            "cgroupPath": "/test-only/scope",
            "cgroupDevice": 1,
            "cgroupInode": 2,
            "entryIdentity": entry,
            "kernelProof": kernel,
        }
        final = {
            **self.evidence(job),
            "finalizedBy": "contained-supervisor",
            "terminalState": "succeeded",
            "containment": proof,
            "details": {
                "taskOwnedCleanup": True,
                "postContainmentChecks": {"terminalResult": {"passed": True}},
            },
        }
        directory = self.root / "jobs" / job["job_id"]
        (directory / "evidence").mkdir(parents=True)
        queue.atomic_json(directory / "evidence/lifecycle-result.json", final)
        queue.atomic_json(directory / "containment.json", {**proof, "state": "FINISHED"})
        queue.atomic_json(directory / "runner-identity.json", queue.scope_identity(entry))
        return job, directory, final

    def test_reconcile_consumes_final_verdict_after_outcome_write_window_crash(self):
        job, directory, final = self.final_fixture()
        queue.Worker(self.store, IsolatedBackend()).reconcile()
        self.assertEqual("succeeded", self.store.jobs(job["job_id"])[0]["state"])
        self.assertEqual("idle", self.store.host()["state"])
        self.assertFalse((directory / "outcome.json").exists())  # Consumed, not fabricated.
        self.assertEqual(final, json.loads(self.store.jobs(job["job_id"])[0]["evidence_json"]))

    def test_operator_recovery_uses_same_complete_final_verdict(self):
        job, directory, _ = self.final_fixture()
        self.store.quarantine(job["job_id"], "simulated outcome write failure")
        with (
            mock.patch.object(hvq.worker, "external_sessions", return_value=[]),
            mock.patch.object(queue, "external_sessions", return_value=[]),
        ):
            self.assertTrue(queue.recover(self.store, job["job_id"])["safe"])
            self.assertTrue(
                queue.recover(self.store, job["job_id"], "Reviewed durable final proof")["safe"]
            )
        self.assertEqual("idle", self.store.host()["state"])
        self.assertFalse((directory / "outcome.json").exists())

    def test_operator_recovery_from_proven_containment_after_verdict_write_crash(self):
        job, directory, final = self.final_fixture()
        (directory / "evidence/lifecycle-result.json").unlink()
        self.store.quarantine(job["job_id"], "simulated supervisor crash after cleanup")
        with self.assertRaises(queue.QueueError):
            queue.durable_outcome(self.store, job)  # Auto path stays fail-closed.
        queue.Worker(self.store, IsolatedBackend()).reconcile()
        self.assertEqual("quarantined", self.store.jobs(job["job_id"])[0]["state"])
        with (
            mock.patch.object(hvq.worker, "external_sessions", return_value=[]),
            mock.patch.object(queue, "external_sessions", return_value=[]),
        ):
            self.assertTrue(queue.recover(self.store, job["job_id"])["safe"])
            report = queue.recover(
                self.store, job["job_id"], "Kernel containment proven; verdict lost"
            )
        self.assertTrue(report["safe"])
        self.assertEqual("failed", report["evidence"]["terminalState"])
        self.assertEqual("UNKNOWN", report["evidence"]["validationStatus"])
        self.assertEqual("failed", self.store.jobs(job["job_id"])[0]["state"])
        self.assertEqual("idle", self.store.host()["state"])

    def test_containment_recovery_rejects_tampered_or_incomplete_records(self):
        job, directory, _ = self.final_fixture()
        (directory / "evidence/lifecycle-result.json").unlink()
        self.store.quarantine(job["job_id"], "simulated supervisor crash after cleanup")
        original = json.loads((directory / "containment.json").read_text())
        for change in (
            {"state": "BOUND"},
            {"cleanup": "unknown"},
            {"attemptId": "other"},
            {"kernelProof": {**original["kernelProof"], "errors": ["x"]}},
            {
                "kernelProof": {
                    **original["kernelProof"],
                    "finalReading": {"kind": "same", "populated": 3},
                }
            },
        ):
            queue.atomic_json(directory / "containment.json", {**original, **change})
            with self.assertRaises(queue.QueueError):
                queue.durable_outcome(self.store, job, allow_containment_recovery=True)
            self.assertIsNone(queue.containment_failure_outcome(self.store, job, directory))
        queue.atomic_json(directory / "containment.json", original)
        queue.atomic_json(directory / "runner-identity.json", queue.process_identity(os.getpid()))
        with self.assertRaises(queue.QueueError):
            queue.durable_outcome(self.store, job, allow_containment_recovery=True)
        self.assertEqual("quarantined", self.store.host()["state"])

    def test_preliminary_or_incomplete_kernel_proof_cannot_recover(self):
        job, directory, final = self.final_fixture()
        original = json.loads((directory / "containment.json").read_text())
        for replacement in (
            {**final, "finalizedBy": "runner"},
            {**final, "details": {"taskOwnedCleanup": True}},
            {**final, "attemptId": "other"},
        ):
            queue.atomic_json(directory / "evidence/lifecycle-result.json", replacement)
            with self.assertRaises(queue.QueueError):
                queue.durable_outcome(self.store, job)
        queue.atomic_json(directory / "evidence/lifecycle-result.json", final)
        for change in ({"state": "BOUND"}, {"cleanup": "unknown"}, {"kernelProof": {}}):
            queue.atomic_json(directory / "containment.json", {**original, **change})
            with self.assertRaises(queue.QueueError):
                queue.durable_outcome(self.store, job)
        self.assertEqual("owned", self.store.host()["state"])

    def test_existing_null_or_non_object_outcome_never_falls_back(self):
        job, directory, _ = self.final_fixture()
        for raw in ("null", "[]", "false", "42", '"text"'):
            (directory / "outcome.json").write_text(raw)
            with self.assertRaises(queue.QueueError):
                queue.durable_outcome(self.store, job)
        self.assertEqual("owned", self.store.host()["state"])

    def test_conflicting_outcome_and_live_runner_do_not_release(self):
        job, directory, final = self.final_fixture()
        queue.atomic_json(directory / "outcome.json", {**final, "validationStatus": "FAIL"})
        with self.assertRaises(queue.QueueError):
            queue.durable_outcome(self.store, job)
        (directory / "outcome.json").unlink()
        queue.atomic_json(directory / "runner-identity.json", queue.process_identity(os.getpid()))
        with self.assertRaises(queue.QueueError):
            queue.durable_outcome(self.store, job)
        self.assertEqual("owned", self.store.host()["state"])


class QueueStoreTest(StoreFixture, unittest.TestCase):
    def test_20_independent_submitters_persist_without_worker(self) -> None:
        with concurrent.futures.ProcessPoolExecutor(
            max_workers=20, mp_context=multiprocessing.get_context("spawn")
        ) as pool:
            ids = list(pool.map(submit_process, [str(self.root)] * 20, range(20)))
        self.assertEqual(20, len(set(ids)))
        reopened = queue.Store(self.root)
        self.assertEqual(20, len(reopened.jobs()))
        self.assertEqual(list(range(1, 21)), [j["sequence"] for j in reopened.jobs()])
        self.assertTrue(all(j["state"] == "queued" for j in reopened.jobs()))

    def test_idempotency_conflict_and_client_exit(self) -> None:
        one = self.job()
        self.assertEqual(one, queue.Store(self.root).submit("prepared", "digest", "request"))
        for arguments in (("other", "digest", "request"), ("prepared", "changed", "request")):
            with self.assertRaisesRegex(queue.QueueError, "conflicts"):
                self.store.submit(*arguments)
        with self.assertRaisesRegex(queue.QueueError, "conflicts"):
            self.store.submit("prepared", "digest", "request", 20)
        self.assertEqual(1, len(self.store.events()))

    def test_fifo_exclusive_claim_and_cleanup_evidence(self) -> None:
        first = self.job("first")
        self.job("second")
        owned = self.store.claim()
        self.assertEqual(first["job_id"], owned["job_id"])
        self.assertIsNone(queue.Store(self.root).claim())
        evidence = self.evidence(owned)
        for key, bad in (
            ("cleanup", "unknown"),
            ("attemptId", "other"),
            ("normalExit", False),
            ("fixtureUnchanged", False),
        ):
            with self.subTest(key=key), self.assertRaises(queue.QueueError):
                self.store.complete(owned["job_id"], "succeeded", {**evidence, key: bad})
            self.assertIsNone(self.store.claim())
        self.store.complete(owned["job_id"], "succeeded", evidence)
        self.assertEqual("second", self.store.claim()["request_key"])
        with self.assertRaises(queue.QueueError):
            self.store.complete(owned["job_id"], "succeeded", evidence)

    def test_unknown_cleanup_quarantines_even_after_restart(self) -> None:
        self.job("first")
        self.job("second")
        owned = self.store.claim()
        self.store.quarantine(owned["job_id"], "unconfirmed cleanup")
        self.assertIsNone(queue.Store(self.root).claim())
        self.assertEqual("quarantined", self.store.host()["state"])
        self.assertEqual("unconfirmed cleanup", self.store.jobs(owned["job_id"])[0]["reason"])

    def test_cancel_queued_is_terminal_running_requires_cleanup(self) -> None:
        cancelled = self.job("cancel")
        self.store.cancel(cancelled["job_id"])
        self.store.cancel(cancelled["job_id"])
        owned = self.job("running")
        owned = self.store.claim()
        self.store.cancel(owned["job_id"])
        self.assertEqual("starting", self.store.jobs(owned["job_id"])[0]["state"])
        self.assertIsNone(self.store.claim())
        self.store.complete(owned["job_id"], "cancelled", self.evidence(owned))
        self.assertEqual("idle", self.store.host()["state"])

    def test_transaction_failure_rolls_back_job_and_event(self) -> None:
        with mock.patch.object(self.store, "event", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                self.job()
        self.assertEqual([], self.store.jobs())
        self.assertEqual([], self.store.events())

    def test_events_replay_and_filter(self) -> None:
        first, second = self.job("one"), self.job("two")
        self.store.cancel(first["job_id"])
        all_events = self.store.events()
        self.assertEqual(3, len(all_events))
        self.assertEqual(all_events[1:], self.store.events(after=all_events[0]["event_id"]))
        self.assertEqual(1, len(self.store.events(job_id=second["job_id"])))

    def test_process_identity_fences_pid_reuse_and_boot_changes(self) -> None:
        current = queue.process_identity(os.getpid())
        self.assertTrue(queue.identity_alive(current))
        self.assertFalse(queue.identity_alive({**current, "startTicks": current["startTicks"] + 1}))
        self.assertFalse(queue.identity_alive({**current, "bootId": "other-boot"}))
        self.job()
        job = self.store.claim()
        with self.assertRaises(queue.QueueError):
            self.store.acknowledge(job["job_id"], job["attempt_id"], {**current, "bootId": "wrong"})
        self.store.acknowledge(job["job_id"], job["attempt_id"], current)
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])

    def test_lock_owner_scope_and_no_symlink_directory(self) -> None:
        path = self.root / "admission.lock"
        with queue.FileLock(path):
            with self.assertRaises(queue.QueueError):
                queue.FileLock(path).acquire()
        with queue.FileLock(path):
            pass
        link = Path(self.temp.name) / "link"
        link.symlink_to(self.root, target_is_directory=True)
        with self.assertRaises(queue.QueueError):
            queue.Store(link)

    def test_home_override_cannot_split_production_admission(self) -> None:
        original = queue.account_root()
        with mock.patch.dict(
            os.environ, {"HOME": self.temp.name, "XDG_STATE_HOME": self.temp.name}
        ):
            self.assertEqual(original, queue.account_root())

    def test_malformed_or_unknown_evidence_schema_never_releases_host(self) -> None:
        self.job()
        job = self.store.claim()
        for evidence in (
            None,
            [],
            {},
            {**self.evidence(job), "schemaVersion": 2},
            {**self.evidence(job), "schemaVersion": True},
        ):
            with self.subTest(evidence=evidence), self.assertRaises(queue.QueueError):
                self.store.complete(job["job_id"], "failed", evidence)
        self.assertEqual("owned", self.store.host()["state"])

    def test_recovery_inspection_and_confirmation_share_pass_rules(self) -> None:
        self.job()
        job = self.store.claim()
        self.store.quarantine(job["job_id"], "worker interrupted")
        directory = self.root / "jobs" / job["job_id"]
        directory.mkdir()
        evidence = {**self.evidence(job), "terminalState": "succeeded", "normalExit": False}
        queue.atomic_json(directory / "outcome.json", evidence)
        with (
            mock.patch.object(hvq.worker, "external_sessions", return_value=[]),
            mock.patch.object(queue, "external_sessions", return_value=[]),
        ):
            self.assertFalse(queue.recover(self.store, job["job_id"])["safe"])
            self.assertFalse(queue.recover(self.store, job["job_id"], "reviewed")["safe"])
            self.assertEqual("quarantined", self.store.host()["state"])
            evidence["normalExit"] = True
            queue.atomic_json(directory / "outcome.json", evidence)
            self.assertTrue(queue.recover(self.store, job["job_id"])["safe"])
            self.assertEqual("quarantined", self.store.host()["state"])
            self.assertTrue(queue.recover(self.store, job["job_id"], "reviewed")["safe"])
        self.assertEqual("idle", self.store.host()["state"])
        self.assertEqual(
            1, len([e for e in self.store.events() if e["kind"] == "operator-recovery"])
        )

    def test_recovery_audit_failure_does_not_release_host(self) -> None:
        self.job()
        job = self.store.claim()
        with mock.patch.object(self.store, "event", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                self.store.complete(
                    job["job_id"], "succeeded", self.evidence(job), recovery_reason="reviewed"
                )
        self.assertEqual("owned", self.store.host()["state"])
        self.assertEqual("starting", self.store.jobs(job["job_id"])[0]["state"])

    def test_external_busy_blocks_claim_and_is_visible_until_gone(self) -> None:
        self.job()
        self.store.external_busy([123])
        self.assertIsNone(self.store.claim())
        self.assertEqual("external-busy", self.store.host()["state"])
        self.assertIn("123", self.store.host()["reason"])
        self.store.external_busy([])
        self.assertIsNotNone(self.store.claim())


class TransientLockTest(StoreFixture, unittest.TestCase):
    """Transient SQLite lock outcomes (BUSY/LOCKED/PROTOCOL) must not kill a
    supervisor, quarantine a proven attempt, or strand a durable verdict."""

    def durable_job(self):
        self.job("request")
        job = self.store.claim()
        directory = self.root / "jobs" / job["job_id"]
        directory.mkdir(parents=True)
        queue.atomic_json(
            directory / "outcome.json", {**self.evidence(job), "terminalState": "succeeded"}
        )
        return job, directory

    def test_supervisor_read_retry_tolerates_locking_protocol(self) -> None:
        job = self.job("request")
        original = self.store.jobs
        calls = 0

        def flaky(job_id=None):
            nonlocal calls
            calls += 1
            if calls <= 2:
                raise sqlite3.OperationalError("locking protocol")
            return original(job_id)

        with (
            mock.patch.object(self.store, "jobs", side_effect=flaky),
            mock.patch.object(queue.time, "sleep"),
        ):
            rows = self.store.jobs_retry(job["job_id"])
        self.assertEqual(3, calls)
        self.assertEqual(job["job_id"], rows[0]["job_id"])

    def test_verdict_write_retries_transient_protocol_error(self) -> None:
        job, directory = self.durable_job()
        evidence = json.loads((directory / "outcome.json").read_text())
        original = self.store.complete
        calls = 0

        def flaky(*args, **kwargs):
            nonlocal calls
            calls += 1
            if calls <= 2:
                raise sqlite3.OperationalError("locking protocol")
            return original(*args, **kwargs)

        with mock.patch.object(self.store, "complete", side_effect=flaky):
            queue.Worker(self.store, IsolatedBackend()).finish(job)
        self.assertEqual(3, calls)
        row = self.store.jobs(job["job_id"])[0]
        self.assertEqual("succeeded", row["state"])
        self.assertEqual(evidence, json.loads(row["evidence_json"]))
        self.assertEqual("idle", self.store.host()["state"])

    def test_lock_outage_defers_durable_verdict_instead_of_quarantining(self) -> None:
        job, directory = self.durable_job()
        worker = queue.Worker(self.store, IsolatedBackend())
        with mock.patch.object(
            self.store, "complete", side_effect=sqlite3.OperationalError("locking protocol")
        ):
            worker.reconcile()
        # The attempt keeps its durable verdict and stays schedulable; it is
        # neither quarantined nor fabricated into a terminal outcome.
        row = self.store.jobs(job["job_id"])[0]
        self.assertEqual("starting", row["state"])
        self.assertEqual("owned", self.store.host()["state"])
        worker.reconcile()  # Lock cleared: the same durable verdict is committed.
        row = self.store.jobs(job["job_id"])[0]
        self.assertEqual("succeeded", row["state"])
        self.assertEqual("idle", self.store.host()["state"])

    def test_status_reads_a_private_snapshot_without_writable_store(self) -> None:
        job = self.job("status-check")
        with (
            mock.patch.object(queue, "account_root", return_value=self.root),
            mock.patch.object(
                queue, "Store", side_effect=AssertionError("Store must not be built")
            ),
            contextlib.redirect_stdout(io.StringIO()) as output,
            contextlib.redirect_stderr(io.StringIO()),
        ):
            self.assertEqual(0, cli.main(["status", "--json"]))
            report = json.loads(output.getvalue().strip().splitlines()[-1])
            self.assertEqual("idle", report["host"]["state"])
            self.assertEqual(job["job_id"], report["jobs"][0]["job_id"])
            self.assertFalse(report["workerOnline"])
            output.truncate(0)
            output.seek(0)
            self.assertEqual(0, cli.main(["status", job["job_id"], "--json"]))
            report = json.loads(output.getvalue().strip().splitlines()[-1])
            self.assertEqual(job["job_id"], report["jobs"][0]["job_id"])
            self.assertEqual(2, cli.main(["status", "missing-job", "--json"]))


class PreparedStoreTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.store = queue.Store(self.base / "queue")
        self.prepared = queue.PreparedStore(self.store)
        self.source = self.base / "source"
        self.preview = self.source / "scripts/preview"
        self.preview.mkdir(parents=True)
        for name in (
            "run-cubism-host-validation.sh",
            "host-validation-env.sh",
            "host-validation-transport.sh",
            "archive-cubism-host-evidence.sh",
            "host_validation.py",
            "host_validation_queue.py",
            "host_validation_containment.py",
            "host_validation_evidence.py",
        ):
            (self.preview / name).write_text("# test fixture, never executed\n")
        (self.preview / "hvq").mkdir()
        (self.preview / "hvq/__init__.py").write_text("# test fixture, never executed\n")
        subprocess.run(["git", "init", "-q", str(self.source)], check=True)
        subprocess.run(["git", "add", "."], cwd=self.source, check=True)
        subprocess.run(
            [
                "git",
                "-c",
                "user.name=Queue Test",
                "-c",
                "user.email=test@example.invalid",
                "-c",
                "core.hooksPath=/dev/null",
                "-c",
                "commit.gpgsign=false",
                "commit",
                "-qm",
                "fixture",
            ],
            cwd=self.source,
            check=True,
        )
        self.input = self.base / "input with spaces.jar"
        self.input.write_bytes(b"original artifact")
        self.request = {
            "schemaVersion": 1,
            "environment": {},
            "argv": ["--name", "test", "--agent", str(self.input), "--version", "5302"],
        }

    def test_snapshot_survives_source_changes_and_removal(self) -> None:
        prepared = self.prepared.capture(self.request, self.source, "test:5302")
        command = self.prepared.command(prepared["digest"], self.base / "evidence")
        copied = Path(command[command.index("--agent") + 1])
        self.input.write_bytes(b"changed artifact")
        self.input.unlink()
        import shutil

        shutil.rmtree(self.source)
        self.assertEqual(b"original artifact", copied.read_bytes())
        self.assertEqual(prepared, self.prepared.load(prepared["digest"]))
        self.assertNotIn(str(self.input), command)
        self.assertIn("input with spaces.jar", str(copied))

    def test_missing_fixed_helper_rejected_before_submission(self) -> None:
        (self.preview / "archive-cubism-host-evidence.sh").unlink()
        with self.assertRaisesRegex(queue.QueueError, "missing canonical runner/helper"):
            self.prepared.capture(self.request, self.source, "test:5302")
        self.assertEqual([], self.store.jobs())

    def test_missing_hvq_package_rejected_before_submission(self) -> None:
        import shutil

        shutil.rmtree(self.preview / "hvq")
        with self.assertRaisesRegex(queue.QueueError, "missing canonical runner/helper: hvq"):
            self.prepared.capture(self.request, self.source, "test:5302")
        self.assertEqual([], self.store.jobs())

    def test_snapshot_includes_hvq_package(self) -> None:
        (self.preview / "hvq/submodule.py").write_text("# submodule fixture\n")
        prepared = self.prepared.capture(self.request, self.source, "test:5302")
        snapshot_hvq = (
            self.store.root / "prepared" / prepared["digest"] / "tool/scripts/preview/hvq"
        )
        self.assertTrue((snapshot_hvq / "__init__.py").is_file())
        self.assertTrue((snapshot_hvq / "submodule.py").is_file())

    def test_repeated_capture_is_idempotent(self) -> None:
        first = self.prepared.capture(self.request, self.source, "test:5302")
        second = self.prepared.capture(self.request, self.source, "test:5302")
        self.assertEqual(first["digest"], second["digest"])
        self.assertEqual(1, len(list((self.store.root / "prepared").iterdir())))

    def test_graphics_device_is_snapshotted_and_changes_the_prepared_digest(self) -> None:
        digests = []
        for device in ("inherit", "nvidia"):
            request = {**self.request, "argv": [*self.request["argv"], "--graphics-device", device]}
            prepared = self.prepared.capture(request, self.source, "test:5302")
            command = self.prepared.command(prepared["digest"], self.base / "evidence")
            self.assertEqual(device, command[command.index("--graphics-device") + 1])
            digests.append(prepared["digest"])
        self.assertNotEqual(*digests)

    def test_unknown_graphics_device_cannot_enter_a_prepared_job(self) -> None:
        for device in ("", "auto", "NVIDIA", "nvidia; false", "nvidia\nfalse"):
            request = {**self.request, "argv": [*self.request["argv"], "--graphics-device", device]}
            with self.assertRaises(queue.QueueError):
                self.prepared.capture(request, self.source, "test:5302")
        self.assertEqual([], self.store.jobs())

    def test_linux_env_is_snapshotted_and_replayed_verbatim(self) -> None:
        request = {
            **self.request,
            "argv": [
                *self.request["argv"],
                "--linux-env",
                "mesa_glthread=true",
                "--linux-env",
                "GALLIUM_HUD_PERIOD=0.5",
            ],
        }
        prepared = self.prepared.capture(request, self.source, "test:5302")
        command = self.prepared.command(prepared["digest"], self.base / "evidence")
        values = [
            command[index + 1]
            for index, argument in enumerate(command)
            if argument == "--linux-env"
        ]
        self.assertEqual(["mesa_glthread=true", "GALLIUM_HUD_PERIOD=0.5"], values)
        reloaded = self.prepared.capture(request, self.source, "test:5302")
        self.assertEqual(prepared["digest"], reloaded["digest"])

    def test_linux_env_whitelist_rejects_unreviewed_names_and_values(self) -> None:
        for assignment in (
            "LD_PRELOAD=/tmp/pwned.so",
            "PATH=/tmp",
            "WINEPREFIX=/other",
            "Mesa_Debug=1",
            "MESA_debug=1",
            "mesa_glthread_driver=1",
            "mesa_glthread",
            "mesa_glthread=",
            "mesa_glthread=true;touch-x",
            "mesa_glthread=$(touch-x)",
            "mesa_glthread=true false",
        ):
            with self.subTest(assignment=assignment):
                request = {
                    **self.request,
                    "argv": [*self.request["argv"], "--linux-env", assignment],
                }
                with self.assertRaises(queue.QueueError):
                    self.prepared.capture(request, self.source, "test:5302")
        self.assertEqual([], self.store.jobs())

    def test_prepared_tampering_rejected(self) -> None:
        prepared = self.prepared.capture(self.request, self.source, "test:5302")
        command = self.prepared.command(prepared["digest"], self.base / "evidence")
        captured = Path(command[command.index("--agent") + 1])
        self.assertEqual(0, captured.stat().st_mode & 0o222)
        captured.chmod(0o600)  # Simulate explicit same-UID tampering, not ordinary writes.
        captured.write_bytes(b"tampered")
        with self.assertRaisesRegex(queue.QueueError, "digest mismatch"):
            self.prepared.load(prepared["digest"])

    def test_symlink_and_custom_hook_rejected(self) -> None:
        self.input.unlink()
        self.input.symlink_to(self.preview / "run-cubism-host-validation.sh")
        with self.assertRaisesRegex(queue.QueueError, "symlink"):
            self.prepared.capture(self.request, self.source, "test:5302")
        self.input.unlink()
        self.input.write_text("# custom")
        self.request["argv"] = ["--remote-post-launch", str(self.input)]
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(self.request, self.source, "test:5302")

    def test_copy_race_fails_closed(self) -> None:
        original = queue.shutil.copyfile

        def changing(source, destination):
            result = original(source, destination)
            if source == self.input:
                self.input.write_bytes(b"raced")
            return result

        with mock.patch.object(queue.shutil, "copyfile", side_effect=changing):
            with self.assertRaisesRegex(queue.QueueError, "changed while"):
                self.prepared.capture(self.request, self.source, "test:5302")
        self.assertEqual([], list((self.store.root / "prepared").iterdir()))

    def test_unknown_arguments_and_environment_are_not_executed(self) -> None:
        for request in (
            {**self.request, "argv": ["--command", "touch /never"]},
            {**self.request, "environment": {"TURBOISM_SECRET": "secret"}},
        ):
            with self.assertRaises(queue.QueueError):
                self.prepared.capture(request, self.source, "test:5302")
        with self.assertRaises(queue.QueueError):
            self.prepared.load("../../outside")

    def test_proton_directory_inventory_and_internal_symlink_drift(self):
        runtime = Path(self.temp.name) / "proton"
        runtime.mkdir()
        (runtime / "proton").write_bytes(b"entrypoint")
        (runtime / "wine").symlink_to("proton")
        request = {**self.request, "argv": [*self.request["argv"], "--proton-runner", str(runtime)]}
        prepared = self.prepared.capture(request, self.source, "test:5302")
        self.prepared.command(prepared["digest"], self.store.root / "evidence")
        (runtime / "proton").write_bytes(b"changed entrypoint")
        with self.assertRaises(queue.QueueError):
            self.prepared.command(prepared["digest"], self.store.root / "evidence")

    def test_proton_directory_rejects_external_and_dangling_links(self):
        runtime = Path(self.temp.name) / "proton"
        runtime.mkdir()
        link = runtime / "link"
        for target in (self.input, runtime / "missing"):
            link.symlink_to(target)
            with self.assertRaises(queue.QueueError):
                queue.runtime_digest(runtime)
            link.unlink()

    def test_proton_directory_scan_errors_are_not_partial_inventory(self):
        runtime = Path(self.temp.name) / "proton"
        runtime.mkdir()

        def failing_walk(*args, **kwargs):
            kwargs["onerror"](PermissionError("unreadable subtree"))
            return iter(())

        with mock.patch.object(queue.os, "walk", side_effect=failing_walk):
            with self.assertRaises(queue.QueueError):
                queue.runtime_digest(runtime)

    def test_host_runtime_dependency_drift_blocks_execution(self) -> None:
        request = {
            **self.request,
            "argv": [*self.request["argv"], "--proton-runner", str(self.input)],
        }
        prepared = self.prepared.capture(request, self.source, "test:5302")
        self.input.write_bytes(b"different installed runtime")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(prepared["digest"], self.base / "evidence")

    def test_window_helper_and_installed_dependencies_are_snapshotted_and_rechecked(self):
        helper = self.preview / "focus-cubism-validation-window.py"
        helper.write_text("# task-owned window helper fixture\n")
        niri = self.base / "niri"
        niri.write_text("# installed niri fixture\n")
        alias = self.base / "niri-alias"
        alias.symlink_to(niri)
        argv = [
            *self.request["argv"],
            "--focus-editor-window",
            "--editor-window-niri",
            str(alias),
            "--editor-window-python",
            sys.executable,
        ]
        with mock.patch.object(queue.shutil, "which", return_value=str(niri)):
            prepared = self.prepared.capture(
                {**self.request, "argv": argv}, self.source, "test:5302"
            )
        snapshot = (
            self.store.root / "prepared" / prepared["digest"] / "tool/scripts/preview" / helper.name
        )
        self.assertEqual(helper.read_bytes(), snapshot.read_bytes())
        self.assertEqual(
            {"--editor-window-niri", "--editor-window-python"},
            {item["option"] for item in prepared["hostDependencies"]},
        )
        helper.unlink()
        alias.unlink()
        alias.symlink_to(self.input)
        command = self.prepared.command(prepared["digest"], self.base / "evidence")
        self.assertEqual(str(niri.resolve()), command[command.index("--editor-window-niri") + 1])
        niri.write_text("# changed installed binary\n")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(prepared["digest"], self.base / "evidence")

    def test_window_helper_rejects_missing_or_substituted_dependencies(self):
        (self.preview / "focus-cubism-validation-window.py").write_text("# helper fixture\n")
        niri = self.base / "niri"
        niri.write_text("# niri fixture\n")
        valid = [
            "--focus-editor-window",
            "--editor-window-niri",
            str(niri),
            "--editor-window-python",
            sys.executable,
        ]
        for flags in (
            ["--focus-editor-window"],
            valid[:-1],
            [*valid[:-1], str(self.input)],
            ["--editor-window-niri", str(niri)],
        ):
            with (
                self.subTest(flags=flags),
                mock.patch.object(queue.shutil, "which", return_value=str(niri)),
            ):
                with self.assertRaises(queue.QueueError):
                    self.prepared.capture(
                        {**self.request, "argv": [*self.request["argv"], *flags]},
                        self.source,
                        "test:5302",
                    )

    def test_only_enumerated_fps_hook_is_allowed(self) -> None:
        for flag, name in (
            ("--remote-pre-launch", "agent-validation-remote-pre-launch.sh"),
            ("--remote-post-launch", "fps-resize-driver.sh"),
            ("--client-script", "mcp-host-validation-client.py"),
        ):
            source = self.preview / name
            source.write_text("# unreviewed test fixture\n")
            with (
                self.subTest(flag=flag),
                self.assertRaisesRegex(queue.QueueError, "dependency inventory"),
            ):
                self.prepared.capture(
                    {**self.request, "argv": [flag, str(source)]}, self.source, "test:5302"
                )
        fps = self.preview / "fps-resize-driver.sh"
        with self.assertRaisesRegex(queue.QueueError, "background/args-only"):
            self.prepared.capture(
                {**self.request, "argv": ["--remote-pre-launch", str(fps)]}, self.source, "fps:5302"
            )

    def mcp_request(self):
        client = self.preview / "mcp-host-validation-client.py"
        client.write_text("# reviewed stdlib-client fixture, never executed\n")
        return {
            "schemaVersion": 1,
            "environment": {},
            "argv": [
                "--name",
                "mcp",
                "--version",
                "5302",
                "--agent",
                str(self.input),
                "--client-script",
                str(client) + ":mcp-host-validation-client.py",
                "--client-python",
                str(Path(sys.executable).resolve()),
                "--result-file",
                "state/mcp-host-validation.properties",
                "--require-fixture-unchanged",
            ],
        }

    def test_mcp_client_snapshot_and_pinned_interpreter(self):
        request = self.mcp_request()
        descriptor = self.prepared.capture(request, self.source, "mcp:5302")
        dependency = next(
            item for item in descriptor["hostDependencies"] if item["option"] == "mcp-client-python"
        )
        self.assertEqual(str(Path(sys.executable).resolve()), dependency["path"])
        command = self.prepared.command(descriptor["digest"], self.base / "evidence")
        frozen = Path(command[command.index("--client-script") + 1].split(":", 1)[0])
        (self.preview / "mcp-host-validation-client.py").unlink()
        self.assertTrue(frozen.read_text().startswith("# reviewed stdlib-client"))
        self.assertEqual(descriptor, self.prepared.load(descriptor["digest"]))
        self.assertEqual([], self.store.jobs())

    def test_claude_observer_pins_exact_runtime_and_closed_manifest(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        bundle = self.base / "claude-bundle"
        helper = bundle / "native-observe"
        helper.mkdir(parents=True)
        (helper / "probe.jar").write_bytes(b"never executed")
        release = self.base / ".local/lib/node_modules/@anthropic-ai/claude-code"
        entry = release / "bin/claude.exe"
        entry.parent.mkdir(parents=True)
        entry.write_bytes(b"isolated fake installed runtime")
        entry.chmod(0o700)
        java = self.base / "java-fixture"
        java.write_bytes(b"isolated fake java")
        java.chmod(0o700)
        manifest = {
            "schemaVersion": 2,
            "harness": "claude",
            "javaExecutable": str(java),
            "claudeReleaseRoot": str(release),
            "claudeExecutable": str(entry),
            "claudeVersion": "2.1.284",
        }
        (helper / "runtime.json").write_text(json.dumps(manifest))
        argv += [
            "--bundle-root",
            str(bundle),
            "--jvm-option",
            "-Dturboism.validation.readOnlyInspection=true",
            "--jvm-option",
            "-Dturboism.validation.nativeObservation=true",
        ]
        for name in ("probe.jar", "runtime.json"):
            argv += ["--home-file", str(helper / name) + ":native-observe/" + name]
        with (
            mock.patch("hvq.snapshot.Path.home", return_value=self.base),
            mock.patch(
                "hvq.snapshot.shutil.which",
                side_effect=lambda name: str(java if name == "java" else entry),
            ),
        ):
            descriptor = self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            for field, value in [
                ("harness", "other"),
                ("claudeVersion", "unknown"),
                ("claudeExecutable", str(java)),
                ("claudeReleaseRoot", str(self.base)),
                ("extra", True),
            ]:
                (helper / "runtime.json").write_text(json.dumps({**manifest, field: value}))
                with self.subTest(field=field), self.assertRaises(queue.QueueError):
                    self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            (helper / "runtime.json").write_text(json.dumps(manifest))
        self.assertEqual(
            3,
            len(
                [
                    d
                    for d in descriptor["hostDependencies"]
                    if d["option"].startswith("native-observer-")
                ]
            ),
        )
        entry.write_bytes(b"changed installed runtime")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")

    def test_codex_observer_pins_model_and_runtime(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        bundle = self.base / "codex-bundle"
        helper = bundle / "native-observe"
        helper.mkdir(parents=True)
        (helper / "probe.jar").write_bytes(b"never executed")
        release = self.base / ".local/lib/node_modules/@openai/codex"
        entry = release / "bin/codex.js"
        entry.parent.mkdir(parents=True)
        entry.write_bytes(b"fake pinned codex entry")
        java, node = self.base / "java-fixture", self.base / "node-fixture"
        for path in (java, node):
            path.write_bytes(b"fake runtime")
            path.chmod(0o700)
        manifest = {
            "schemaVersion": 3,
            "harness": "codex",
            "javaExecutable": str(java),
            "nodeExecutable": str(node),
            "codexReleaseRoot": str(release),
            "codexEntrypoint": str(entry),
            "codexVersion": "0.159.2",
            "model": "gpt-6.1-sol",
        }
        (helper / "runtime.json").write_text(json.dumps(manifest))
        argv += [
            "--bundle-root",
            str(bundle),
            "--jvm-option",
            "-Dturboism.validation.readOnlyInspection=true",
            "--jvm-option",
            "-Dturboism.validation.nativeObservation=true",
        ]
        for name in ("probe.jar", "runtime.json"):
            argv += ["--home-file", str(helper / name) + ":native-observe/" + name]
        with (
            mock.patch("hvq.snapshot.Path.home", return_value=self.base),
            mock.patch(
                "hvq.snapshot.shutil.which",
                side_effect=lambda name: str({"java": java, "node": node, "codex": entry}[name]),
            ),
        ):
            descriptor = self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            edit_manifest = {**manifest, "schemaVersion": 4, "workflow": "keyform-edit"}
            (helper / "runtime.json").write_text(json.dumps(edit_manifest))
            with self.assertRaises(queue.QueueError):
                self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            argv[argv.index("-Dturboism.validation.nativeObservation=true")] = (
                "-Dturboism.validation.nativeEditing=true"
            )
            edit_descriptor = self.prepared.capture(request, self.source, "mcp:5303@native-edit")
            self.assertNotEqual(descriptor["digest"], edit_descriptor["digest"])
            (helper / "runtime.json").write_text(json.dumps(manifest))
            with self.assertRaises(queue.QueueError):
                self.prepared.capture(request, self.source, "mcp:5303@native-edit")
            argv[argv.index("-Dturboism.validation.nativeEditing=true")] = (
                "-Dturboism.validation.nativeObservation=true"
            )
            for field, value in [
                ("model", "other"),
                ("codexVersion", "unknown"),
                ("codexEntrypoint", str(java)),
                ("codexReleaseRoot", str(self.base)),
                ("extra", True),
            ]:
                (helper / "runtime.json").write_text(json.dumps({**manifest, field: value}))
                with self.subTest(field=field), self.assertRaises(queue.QueueError):
                    self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            (helper / "runtime.json").write_text(json.dumps(manifest))
        self.assertEqual(
            4,
            len(
                [
                    d
                    for d in descriptor["hostDependencies"]
                    if d["option"].startswith("native-observer-")
                ]
            ),
        )
        entry.write_bytes(b"changed installed runtime")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")

    def test_native_observer_pins_installed_runtime_and_requires_exact_lane(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        bundle = self.base / "native-bundle"
        helper = bundle / "native-observe"
        helper.mkdir(parents=True)
        (helper / "probe.jar").write_bytes(b"isolated-never-executed-jar")
        release = self.base / ".pi/agent/install/releases/1.2.0"
        entry = release / "node_modules/@earendil-works/pi-coding-agent/dist/bundle/cli.js"
        entry.parent.mkdir(parents=True)
        entry.write_text("// isolated never-executed Pi")
        executable = self.base / "runtime-executable"
        executable.write_text("# isolated runtime fixture")
        executable.chmod(0o700)
        manifest = {
            "schemaVersion": 1,
            "javaExecutable": str(executable),
            "nodeExecutable": str(executable),
            "piReleaseRoot": str(release),
            "piEntrypoint": str(entry),
            "piVersion": "1.2.0",
            "excludedVisionProviders": [],
        }
        (helper / "runtime.json").write_text(json.dumps(manifest))
        argv += [
            "--bundle-root",
            str(bundle),
            "--jvm-option",
            "-Dturboism.validation.readOnlyInspection=true",
            "--jvm-option",
            "-Dturboism.validation.nativeObservation=true",
        ]
        for name in ("probe.jar", "runtime.json"):
            argv += ["--home-file", str(helper / name) + ":native-observe/" + name]
        with (
            mock.patch("hvq.snapshot.Path.home", return_value=self.base),
            mock.patch("hvq.snapshot.shutil.which", return_value=str(executable)),
        ):
            descriptor = self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            for field, value in [
                ("excludedVisionProviders", ["p", "p"]),
                ("excludedVisionProviders", ["../other"]),
                ("nodeExecutable", str(entry)),
                ("piReleaseRoot", str(self.base)),
            ]:
                (helper / "runtime.json").write_text(json.dumps({**manifest, field: value}))
                with self.subTest(field=field, value=value), self.assertRaises(queue.QueueError):
                    self.prepared.capture(request, self.source, "mcp:5303@native-observe")
            (helper / "runtime.json").write_text(json.dumps(manifest))
        self.assertEqual(
            3,
            len(
                [
                    d
                    for d in descriptor["hostDependencies"]
                    if d["option"].startswith("native-observer-")
                ]
            ),
        )
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5303")
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(
                {
                    **request,
                    "argv": argv + ["--jvm-option", "-Dturboism.validation.headEditing=true"],
                },
                self.source,
                "mcp:5303@native-observe",
            )
        entry.write_text("// installed code changed")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")

    def test_mcp_client_accepts_exact_catalogued_versions_only(self):
        from host_validation_evidence import HOSTS

        for version in HOSTS:
            request = self.mcp_request()
            argv = request["argv"]
            argv[argv.index("--version") + 1] = version
            with self.subTest(version=version):
                self.prepared.capture(request, self.source, "mcp:" + version)
        for version in ("5306", "5400", "5.3", ""):
            request = self.mcp_request()
            argv = request["argv"]
            argv[argv.index("--version") + 1] = version
            with self.subTest(version=version), self.assertRaises(queue.QueueError):
                self.prepared.capture(request, self.source, "mcp:" + version)

    def test_mcp_inspection_requires_exact_read_only_mode_without_other_workloads(self):
        request = self.mcp_request()
        with self.assertRaisesRegex(queue.QueueError, "read-only mode"):
            self.prepared.capture(request, self.source, "mcp:5302@inspect")
        request["argv"].extend(["--jvm-option", "-Dturboism.validation.readOnlyInspection=true"])
        self.prepared.capture(request, self.source, "mcp:5302@inspect")
        for extra in [
            "-Dturboism.validation.readOnlyInspection=false",
            "-Dturboism.validation.readOnlyInspection=true",
            "-Dturboism.validation.freeFixture=true",
            "-Dturboism.validation.ownedMoc=true",
        ]:
            with self.subTest(extra=extra), self.assertRaises(queue.QueueError):
                changed = {**request, "argv": request["argv"] + ["--jvm-option", extra]}
                self.prepared.capture(changed, self.source, "mcp:5302@inspect")

    def test_head_edit_requires_exact_5303_and_unshadowed_closed_workload(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        with self.assertRaisesRegex(queue.QueueError, "head editing mode"):
            self.prepared.capture(request, self.source, "mcp:5303@head-edit")
        argv.extend(["--jvm-option", "-Dturboism.validation.headEditing=true"])
        self.prepared.capture(request, self.source, "mcp:5303@head-edit")
        for extra in (
            "-Dturboism.validation.headEditing=false",
            "-Dturboism.validation.headEditing=true",
            "-Dturboism.validation.readOnlyInspection=true",
            "-Dturboism.validation.freeFixture=true",
        ):
            with self.subTest(extra=extra), self.assertRaises(queue.QueueError):
                changed = {**request, "argv": argv + ["--jvm-option", extra]}
                self.prepared.capture(changed, self.source, "mcp:5303@head-edit")
        argv[argv.index("--version") + 1] = "5302"
        with self.assertRaisesRegex(queue.QueueError, "exact reviewed 5303"):
            self.prepared.capture(request, self.source, "mcp:5302@head-edit")

    def test_head_save_requires_exact_mode_and_rejects_other_workloads(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5303@head-save")
        argv.extend(["--jvm-option", "-Dturboism.validation.headPersistence=true"])
        self.prepared.capture(request, self.source, "mcp:5303@head-save")
        for extra in (
            "-Dturboism.validation.headPersistence=false",
            "-Dturboism.validation.headPersistence=true",
            "-Dturboism.validation.headEditing=true",
            "-Dturboism.validation.readOnlyInspection=true",
        ):
            with self.subTest(extra=extra), self.assertRaises(queue.QueueError):
                self.prepared.capture(
                    {**request, "argv": argv + ["--jvm-option", extra]},
                    self.source,
                    "mcp:5303@head-save",
                )
        argv[argv.index("--version") + 1] = "5302"
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5302@head-save")

    def test_head_qa_requires_exact_bounded_workload(self):
        request = self.mcp_request()
        argv = request["argv"]
        argv[argv.index("--version") + 1] = "5303"
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5303@head-qa")
        argv.extend(["--jvm-option", "-Dturboism.validation.headPoseQA=true"])
        self.prepared.capture(request, self.source, "mcp:5303@head-qa")
        for extra in (
            "-Dturboism.validation.headPoseQA=false",
            "-Dturboism.validation.headPoseQA=true",
            "-Dturboism.validation.headEditing=true",
            "-Dturboism.validation.headPersistence=true",
        ):
            with self.subTest(extra=extra), self.assertRaises(queue.QueueError):
                self.prepared.capture(
                    {**request, "argv": argv + ["--jvm-option", extra]},
                    self.source,
                    "mcp:5303@head-qa",
                )
        argv[argv.index("--version") + 1] = "5302"
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5302@head-qa")

    def test_mcp_free_fixture_requires_reviewed_variant_and_preparation(self):
        request = self.mcp_request()
        self.prepared.capture(request, self.source, "mcp:5302@standard")
        required = [
            "--jvm-option",
            "-Dturboism.validation.startFree=true",
            "--jvm-option",
            "-Dturboism.validation.freeFixture=true",
            "--jvm-option",
            "-Dturboism.optimization.mesaGlThread=false",
            "--linux-env",
            "mesa_glthread=false",
        ]
        request["argv"] += required
        self.prepared.capture(request, self.source, "mcp:5302@free-fixture")
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(request, self.source, "mcp:5302@unknown")
        for index in range(0, len(required), 2):
            broken = self.mcp_request()
            broken["argv"] += required[:index] + required[index + 2 :]
            with (
                self.subTest(index=index),
                self.assertRaisesRegex(queue.QueueError, "requires exact SDK"),
            ):
                self.prepared.capture(broken, self.source, "mcp:5302@free-fixture")
        wrong = self.mcp_request()
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(wrong, self.source, "mcp:5304@free-fixture")
        for value in (
            "-Dturboism.validation.freeFixture=false",
            "-Dturboism.validation.startFree=true",
        ):
            shadowed = self.mcp_request()
            shadowed["argv"] += required + ["--jvm-option", value]
            with (
                self.subTest(value=value),
                self.assertRaisesRegex(queue.QueueError, "requires exact SDK"),
            ):
                self.prepared.capture(shadowed, self.source, "mcp:5302@free-fixture")

    def edit_protocol_request(self, version="5304"):
        client = (
            self.source
            / "validation/protocol-edit-compat-host-probe/client/protocol_edit_host_probe.py"
        )
        client.parent.mkdir(parents=True, exist_ok=True)
        client.write_text("# reviewed stdlib client fixture, never executed\n")
        return {
            "schemaVersion": 1,
            "environment": {},
            "argv": [
                "--name",
                "edit-protocol",
                "--version",
                version,
                "--agent",
                str(self.input),
                "--client-script",
                str(client) + ":protocol-edit-host-probe.py",
                "--client-python",
                str(Path(sys.executable).resolve()),
                "--result-file",
                "state/edit-protocol-host-validation-result.properties",
                "--require-fixture-unchanged",
            ],
        }

    def edit_protocol_assisted_options(self):
        agent = self.base / "native-startup-assistance-agent.jar"
        agent.write_bytes(b"aux agent fixture")
        return [
            "--aux-agent",
            str(agent) + ":native-startup-assistance-agent.jar",
            "--jvm-option",
            "-Dturboism.validation.startupAssistance=true",
            "--jvm-option",
            "-Dturboism.optimization.mesaGlThread=false",
            "--linux-env",
            "mesa_glthread=false",
        ]

    def test_edit_protocol_client_accepts_every_manifest_variant(self):
        """Every declared edit-protocol variant must pass dependency admission:
        the queue froze rep-r1 specs because the reviewer only knew the bare spec."""
        manifest_path = (
            Path(__file__).resolve().parents[2] / "scripts/preview/host-validation-tasks.json"
        )
        tasks = json.loads(manifest_path.read_text())["tasks"]
        variants = sorted(tasks["edit-protocol"]["variants"])
        self.assertEqual({"assisted", "standard"}, set(variants))
        for version in ("5203", "5300", "5304"):
            request = self.edit_protocol_request(version)
            self.prepared.capture(request, self.source, "edit-protocol:" + version)
            for variant in variants:
                request = self.edit_protocol_request(version)
                if variant == "assisted":
                    request["argv"] += self.edit_protocol_assisted_options()
                with self.subTest(version=version, variant=variant):
                    self.prepared.capture(
                        request, self.source, "edit-protocol:" + version + "@" + variant
                    )
        with self.assertRaises(queue.QueueError):
            self.prepared.capture(
                self.edit_protocol_request(), self.source, "edit-protocol:5304@unknown"
            )

    def test_edit_protocol_assisted_requires_exact_aux_inventory(self):
        request = self.edit_protocol_request()
        with self.assertRaisesRegex(queue.QueueError, "assisted variant"):
            self.prepared.capture(request, self.source, "edit-protocol:5304@assisted")
        broken = self.edit_protocol_request()
        broken["argv"] += self.edit_protocol_assisted_options()
        broken["argv"][broken["argv"].index("--jvm-option") + 1] = (
            "-Dturboism.validation.startupAssistance=false"
        )
        with self.assertRaisesRegex(queue.QueueError, "assisted variant"):
            self.prepared.capture(broken, self.source, "edit-protocol:5304@assisted")
        wrong_aux = self.edit_protocol_request()
        wrong_aux["argv"] += self.edit_protocol_assisted_options()
        index = wrong_aux["argv"].index("--aux-agent")
        wrong_aux["argv"][index + 1] = str(self.input) + ":other-agent.jar"
        with self.assertRaisesRegex(queue.QueueError, "assisted variant"):
            self.prepared.capture(wrong_aux, self.source, "edit-protocol:5304@assisted")

    def test_mcp_missing_duplicate_substituted_or_cross_task_inputs_are_rejected(self):
        original = self.mcp_request()["argv"]
        cases = []
        for flag in ("--client-python", "--client-script", "--result-file"):
            index = original.index(flag)
            cases.append(original[:index] + original[index + 2 :])
            cases.append(original + original[index : index + 2])
        cases.extend(
            [
                original + ["--remote-post-launch", str(self.input)],
                original + ["--focus-editor-window"],
                original + ["--version", "5203"],
                [item for item in original if item != "--require-fixture-unchanged"],
            ]
        )
        for flag, value in (
            ("--client-python", str(self.input)),
            ("--client-script", str(self.input) + ":mcp-host-validation-client.py"),
            ("--client-script", str(self.preview / "mcp-host-validation-client.py") + ":other.py"),
        ):
            changed = original.copy()
            changed[changed.index(flag) + 1] = value
            cases.append(changed)
        for argv in cases:
            with self.subTest(argv=argv), self.assertRaises(queue.QueueError):
                self.prepared.capture({"schemaVersion": 1, "argv": argv}, self.source, "mcp:5302")
        with self.assertRaises(queue.QueueError):
            self.prepared.capture({"schemaVersion": 1, "argv": original}, self.source, "other:5302")
        self.assertEqual([], list((self.store.root / "prepared").iterdir()))

    def test_mcp_interpreter_drift_blocks_before_execution(self):
        request = self.mcp_request()
        interpreter = self.base / "test-python"
        interpreter.write_bytes(b"synthetic interpreter, never executed")
        interpreter.chmod(0o700)
        request["argv"][request["argv"].index("--client-python") + 1] = str(interpreter)
        with mock.patch.object(sys, "executable", str(interpreter)):
            descriptor = self.prepared.capture(request, self.source, "mcp:5302")
        interpreter.write_bytes(b"changed interpreter")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")

    def memory_request(self):
        directory = self.source / "scripts/test"
        directory.mkdir(exist_ok=True)
        names = ("measure-task-memory.py", "host_memory_identity.py", "host_resource_counters.py")
        for name in (*names, "start-task-memory-observer.sh"):
            (directory / name).write_text("# isolated inventory fixture, never executed\n")
        argv = [
            "--name",
            "native-resource",
            "--version",
            "5302",
            "--agent",
            str(self.input),
            "--remote-pre-launch",
            str(directory / "start-task-memory-observer.sh"),
            "--remote-pre-launch-background",
            "--remote-pre-launch-arg",
            str(Path(sys.executable).resolve()),
        ]
        for name in names:
            argv.extend(["--home-file", str(directory / name) + ":validation/" + name])
        reviewed = (
            self.source / "scripts/preview/reviewed_host_artifacts.py",
            self.source / "compatibility/cubism/reviewed-releases.json",
        )
        for path in reviewed:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("# isolated inventory fixture, never executed\n")
            argv.extend(["--home-file", f"{path}:validation/{path.name}"])
        return {"schemaVersion": 1, "argv": argv, "environment": {}}

    def test_memory_closure_frozen_and_interpreter_recorded(self):
        request = self.memory_request()
        descriptor = self.prepared.capture(request, self.source, "native-resource:5302")
        dependency = next(
            item
            for item in descriptor["hostDependencies"]
            if item["option"] == "memory-observer-python"
        )
        self.assertEqual(str(Path(sys.executable).resolve()), dependency["path"])
        command = self.prepared.command(descriptor["digest"], self.base / "evidence")
        frozen = [
            Path(command[i + 1].split(":", 1)[0])
            for i, value in enumerate(command)
            if value == "--home-file"
        ]
        self.assertEqual(5, len(frozen))
        for path in (self.source / "scripts/test").iterdir():
            path.unlink()
        self.assertTrue(all(path.read_text().startswith("# isolated inventory") for path in frozen))
        self.assertEqual(descriptor, self.prepared.load(descriptor["digest"]))
        frozen[0].chmod(0o600)
        frozen[0].write_text("tampered")
        with self.assertRaisesRegex(queue.QueueError, "digest mismatch"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")
        self.assertEqual([], self.store.jobs())

    def test_memory_missing_shadowed_substituted_or_wrong_protocol_rejected(self):
        original = self.memory_request()["argv"]
        helper = original.index("--home-file")
        cases = [
            original[:helper] + original[helper + 2 :],
            original + original[helper : helper + 2],
            original + ["--home-dir", str(self.source) + ":validation"],
            original + ["--remote-pre-launch-args-only"],
            original
            + [
                "--remote-pre-launch",
                str(self.source / "scripts/test/start-task-memory-observer.sh"),
            ],
            original + ["--remote-pre-launch-arg", "extra"],
            original + ["--version", "5203"],
            original + ["--remote-post-launch", str(self.input)],
            [item for item in original if item != "--remote-pre-launch-background"],
        ]
        substitute = original.copy()
        substitute[helper + 1] = str(self.input) + ":validation/measure-task-memory.py"
        cases.append(substitute)
        alternate = original.copy()
        alternate[alternate.index("--remote-pre-launch-arg") + 1] = str(self.input)
        cases.append(alternate)
        for argv in cases:
            with self.subTest(argv=argv), self.assertRaises(queue.QueueError):
                self.prepared.capture(
                    {"schemaVersion": 1, "argv": argv}, self.source, "native-resource:5302"
                )
        with self.assertRaises(queue.QueueError):
            self.prepared.capture({"schemaVersion": 1, "argv": original}, self.source, "other:5302")
        self.assertEqual([], list((self.store.root / "prepared").iterdir()))

    def test_memory_interpreter_drift_rejected_without_touching_system_python(self):
        request = self.memory_request()
        interpreter = self.base / "test-python"
        interpreter.write_bytes(b"synthetic interpreter, never executed")
        interpreter.chmod(0o700)
        request["argv"][request["argv"].index("--remote-pre-launch-arg") + 1] = str(interpreter)
        with mock.patch.object(sys, "executable", str(interpreter)):
            descriptor = self.prepared.capture(request, self.source, "native-resource:5302")
        interpreter.write_bytes(b"changed interpreter")
        with self.assertRaisesRegex(queue.QueueError, "runtime dependency changed"):
            self.prepared.command(descriptor["digest"], self.base / "evidence")

    def test_reviewed_environment_language_hook_is_admitted(self) -> None:
        hook = self.preview / "host-locale-environment-language-hook.sh"
        hook.write_text("# reviewed hook fixture, never executed\n")
        # The reviewed protocol is the hook plus its language argument: the
        # queue re-executes the runner with no ambient environment, so an
        # exported variable would never reach the hook.
        with self.assertRaisesRegex(queue.QueueError, "language argument"):
            self.prepared.capture(
                {**self.request, "argv": [*self.request["argv"], "--remote-pre-launch", str(hook)]},
                self.source,
                "host-locale:5302",
            )
        prepared = self.prepared.capture(
            {
                **self.request,
                "argv": [
                    *self.request["argv"],
                    "--remote-pre-launch",
                    str(hook),
                    "--remote-pre-launch-arg",
                    "ja",
                ],
            },
            self.source,
            "host-locale:5302",
        )
        names = sorted(Path(entry["source"]).name for entry in prepared["sourceInputs"])
        self.assertEqual(
            ["host-locale-environment-language-hook.sh", "input with spaces.jar"], names
        )
        # The same file name is not an approval outside scripts/preview.
        outside = self.base / hook.name
        outside.write_text("# unreviewed copy\n")
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(
                {
                    **self.request,
                    "argv": [*self.request["argv"], "--remote-pre-launch", str(outside)],
                },
                self.source,
                "host-locale:5302",
            )
        # A pre-cleanup or post-launch hook is still rejected: the inventory lists
        # pre-launch hooks only.
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(
                {
                    **self.request,
                    "argv": [*self.request["argv"], "--remote-post-launch", str(hook)],
                },
                self.source,
                "host-locale:5302",
            )

    def test_direct_nmt_hook_requires_exact_diagnostic_context(self) -> None:
        hook = self.preview / "stage-direct-nmt-launcher.py"
        hook.write_text("# stdlib-only reviewed fixture, never executed\n")
        base_argv = list(self.request["argv"])
        base_argv[base_argv.index("--name") + 1] = "atlas-image-shadow"
        base_argv[base_argv.index("--version") + 1] = "5303"
        argv = [
            *base_argv,
            "--remote-pre-launch",
            str(hook),
            "--require-fixture-unchanged",
            "--plugin",
            str(self.input) + ":probe.jar",
            "--jvm-option",
            "-XX:+DisableAttachMechanism",
            "--jvm-option",
            "-Dturboism.validation.atlasImageShadow.resourceObservation=true",
            "--jvm-option",
            "-Dturboism.validation.observerFree.optIn=T099_NMT_HEAP_PAGES_DIAGNOSTIC_V1",
        ]
        prepared = self.prepared.capture(
            {**self.request, "argv": argv}, self.source, "atlas-image-shadow:5303"
        )
        captured = next(
            item for item in prepared["sourceInputs"] if Path(item["source"]).name == hook.name
        )
        self.assertEqual(queue.file_digest(hook), prepared["inventory"][captured["path"]])
        # A captured hook remains usable when the source changes; it is a frozen input.
        hook.write_text("changed source\n")
        command = self.prepared.command(prepared["digest"], self.base / "nmt-evidence")
        self.assertIn(
            "reviewed fixture", Path(command[command.index("--remote-pre-launch") + 1]).read_text()
        )
        invalid = [
            argv + ["--remote-pre-launch-background"],
            argv + ["--remote-pre-launch-args-only"],
            argv + ["--remote-pre-launch-arg", "extra"],
            argv + ["--remote-post-launch", str(hook)],
            [
                item.replace("resourceObservation=true", "resourceObservation=false")
                for item in argv
            ],
            [item.replace("T099_NMT_HEAP_PAGES_DIAGNOSTIC_V1", "other-token") for item in argv],
        ]
        version = list(argv)
        version[version.index("--version") + 1] = "5302"
        invalid.append(version)
        outside = self.base / hook.name
        outside.write_text("unreviewed copy\n")
        outside_argv = list(argv)
        outside_argv[outside_argv.index("--remote-pre-launch") + 1] = str(outside)
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(
                {**self.request, "argv": outside_argv}, self.source, "atlas-image-shadow:5303"
            )
        for request in invalid:
            with self.subTest(argv=request), self.assertRaises(queue.QueueError):
                self.prepared.capture(
                    {**self.request, "argv": request}, self.source, "atlas-image-shadow:5303"
                )
        with self.assertRaises(queue.QueueError):
            self.prepared.capture({**self.request, "argv": argv}, self.source, "other:5303")
        final_hook = self.preview / "capture-direct-nmt-launcher.py"
        final_hook.write_text("# stdlib-only final capture fixture, never executed\n")
        final_argv = [*argv, "--remote-pre-cleanup", str(final_hook)]
        captured_final = self.prepared.capture(
            {**self.request, "argv": final_argv}, self.source, "atlas-image-shadow:5303"
        )
        final_hook.write_text("changed final hook\n")
        command = self.prepared.command(captured_final["digest"], self.base / "final-nmt-evidence")
        self.assertIn(
            "final capture fixture",
            Path(command[command.index("--remote-pre-cleanup") + 1]).read_text(),
        )
        invalid_final = [
            final_argv + ["--remote-pre-launch-background"],
            [x.replace("T099_NMT_HEAP_PAGES_DIAGNOSTIC_V1", "wrong") for x in final_argv],
        ]
        without_launch = list(final_argv)
        index = without_launch.index("--remote-pre-launch")
        del without_launch[index : index + 2]
        invalid_final.append(without_launch)
        wrong_stage = list(final_argv)
        wrong_stage[wrong_stage.index("--remote-pre-cleanup")] = "--remote-post-launch"
        invalid_final.append(wrong_stage)
        outside_final = self.base / final_hook.name
        outside_final.write_text("unreviewed\n")
        wrong_path = list(final_argv)
        wrong_path[wrong_path.index("--remote-pre-cleanup") + 1] = str(outside_final)
        invalid_final.append(wrong_path)
        for request in invalid_final:
            with self.subTest(argv=request), self.assertRaises(queue.QueueError):
                self.prepared.capture(
                    {**self.request, "argv": request}, self.source, "atlas-image-shadow:5303"
                )
        self.assertEqual([], self.store.jobs())

    def test_external_psd_rss_hook_protocol_and_dependency_snapshot(self) -> None:
        hook = self.source / queue.EXTERNAL_PSD_RSS_HOOK
        hook.parent.mkdir(parents=True)
        hook.write_text("# self-contained reviewed RSS test fixture; never executed\n")
        argv = [
            "--name",
            "external-psd-edit-pipeline",
            "--version",
            "5302",
            "--agent",
            str(self.input),
            "--remote-post-launch",
            str(hook),
            "--result-file",
            "state/dev.turboism.validation.externalpsd/external-psd-edit-result.properties",
        ]
        for key, value in (
            ("phase", "pipeline"),
            ("contentProfile", "f1"),
            ("cycles", "10"),
            ("performance", "1"),
        ):
            argv += ["--jvm-option", f"-Dturboism.validation.externalpsd.{key}={value}"]
        prepared = self.prepared.capture(
            {**self.request, "argv": argv}, self.source, "external-psd:5302"
        )
        command = self.prepared.command(prepared["digest"], self.base / "evidence")
        frozen = Path(command[command.index("--remote-post-launch") + 1])
        self.assertEqual(hook.read_bytes(), frozen.read_bytes())
        hook.write_text("# later source change\n")
        self.assertNotEqual(hook.read_bytes(), frozen.read_bytes())
        self.prepared.load(prepared["digest"])
        for suffix in (
            ["--jvm-option", "-Dturboism.validation.externalpsd.phase=gui"],
            ["--jvm-option", "-Dturboism.validation.externalpsd.contentProfile=control7"],
            ["--jvm-option", "-Dturboism.validation.externalpsd.cycles=1"],
            ["--jvm-option", "-Dturboism.validation.externalpsd.performance=0"],
            ["--trigger", "gui-ready.flag"],
            ["--version", "5303"],
            ["--remote-pre-launch-arg", "extra"],
            ["--remote-pre-launch-background"],
        ):
            with (
                self.subTest(suffix=suffix),
                self.assertRaisesRegex(queue.QueueError, "RSS hook requires"),
            ):
                self.prepared.capture(
                    {**self.request, "argv": [*argv, *suffix]}, self.source, "external-psd:5302"
                )
        for flag in ("--remote-pre-launch", "--remote-pre-cleanup"):
            changed = list(argv)
            changed[changed.index("--remote-post-launch")] = flag
            with (
                self.subTest(flag=flag),
                self.assertRaisesRegex(queue.QueueError, "dependency inventory"),
            ):
                self.prepared.capture(
                    {**self.request, "argv": changed}, self.source, "external-psd:5302"
                )
        outside = self.preview / "rss.py"
        outside.write_text("# unreviewed location\n")
        changed = list(argv)
        changed[changed.index(str(hook))] = str(outside)
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(
                {**self.request, "argv": changed}, self.source, "external-psd:5302"
            )

    def test_reviewed_plugin_management_restart_hook_is_admitted(self) -> None:
        hook = self.preview / "plugin-management-restart-remote-pre-launch.sh"
        hook.write_text("# reviewed hook fixture, never executed\n")
        # The reviewed protocol is the hook plus its staged state input: without
        # --home-dir the hook has no pending journal to rebind and fails closed.
        with self.assertRaisesRegex(queue.QueueError, "staged state"):
            self.prepared.capture(
                {**self.request, "argv": [*self.request["argv"], "--remote-pre-launch", str(hook)]},
                self.source,
                "plugin-management-direct-jar-restart:5302",
            )
        state = self.base / "restart-state-source"
        state.mkdir()
        prepared = self.prepared.capture(
            {
                **self.request,
                "argv": [
                    *self.request["argv"],
                    "--remote-pre-launch",
                    str(hook),
                    "--home-dir",
                    str(state) + ":restart-state",
                ],
            },
            self.source,
            "plugin-management-direct-jar-restart:5302",
        )
        names = sorted(Path(entry["source"]).name for entry in prepared["sourceInputs"])
        self.assertEqual(
            [
                "input with spaces.jar",
                "plugin-management-restart-remote-pre-launch.sh",
                "restart-state-source",
            ],
            names,
        )
        # The same file name is not an approval outside scripts/preview.
        outside = self.base / hook.name
        outside.write_text("# unreviewed copy\n")
        with self.assertRaisesRegex(queue.QueueError, "dependency inventory"):
            self.prepared.capture(
                {
                    **self.request,
                    "argv": [
                        *self.request["argv"],
                        "--remote-pre-launch",
                        str(outside),
                        "--home-dir",
                        str(state) + ":restart-state",
                    ],
                },
                self.source,
                "plugin-management-direct-jar-restart:5302",
            )

    def test_reviewed_pointer_observer_hook_is_admitted_with_full_protocol(self) -> None:
        observer = self.preview / "history-pointer-observer.py"
        observer.write_text("# reviewed read-only pointer collector fixture\n")
        argv = [
            "--remote-pre-launch",
            str(observer),
            "--remote-pre-launch-background",
            "--remote-pre-launch-args-only",
            "--remote-pre-launch-arg",
            "--task-id",
            "--remote-pre-launch-arg",
            "{TASK_ID}",
        ]
        prepared = self.prepared.capture({**self.request, "argv": argv}, self.source, "test:5302")
        staged = [entry["path"] for entry in prepared["sourceInputs"]]
        self.assertTrue(any(path.endswith("history-pointer-observer.py") for path in staged))

    def test_pointer_observer_hook_requires_task_id_protocol(self) -> None:
        observer = self.preview / "history-pointer-observer.py"
        observer.write_text("# reviewed read-only pointer collector fixture\n")
        with self.assertRaisesRegex(queue.QueueError, "task-id protocol"):
            self.prepared.capture(
                {
                    **self.request,
                    "argv": [
                        "--remote-pre-launch",
                        str(observer),
                        "--remote-pre-launch-background",
                        "--remote-pre-launch-args-only",
                    ],
                },
                self.source,
                "test:5302",
            )
        with self.assertRaisesRegex(queue.QueueError, "task-id protocol"):
            self.prepared.capture(
                {
                    **self.request,
                    "argv": [
                        "--remote-pre-launch",
                        str(observer),
                        "--remote-pre-launch-background",
                        "--remote-pre-launch-args-only",
                        "--remote-pre-launch-arg",
                        "{TASK_ID}",
                    ],
                },
                self.source,
                "test:5302",
            )

    def test_real_runner_prepare_snapshot_and_replay_are_host_side_effect_free(self) -> None:
        tools = Path(__file__).resolve().parents[1] / "preview"
        for name in (
            "run-cubism-host-validation.sh",
            "host-validation-env.sh",
            "host-validation-transport.sh",
            "archive-cubism-host-evidence.sh",
            "fps-resize-driver.sh",
            "host_validation.py",
            "host_validation_queue.py",
            "host_validation_retention.py",
            "host_validation_static_gates.py",
            "host_validation_fixtures.py",
            "reviewed_host_artifacts.py",
            "host_validation_containment.py",
            "host_validation_evidence.py",
        ):
            queue.copy_verified(tools / name, self.preview / name)
        reviewed_relative = "compatibility/cubism/reviewed-releases.json"
        queue.copy_verified(tools.parents[1] / reviewed_relative, self.source / reviewed_relative)
        hvq_preview = self.preview / "hvq"
        hvq_preview.mkdir(parents=True, exist_ok=True)
        for py_file in sorted((tools / "hvq").glob("*.py")):
            queue.copy_verified(py_file, hvq_preview / py_file.name)
        turboism_dev_dir = self.source / "scripts/turboism_dev"
        turboism_dev_dir.mkdir(parents=True, exist_ok=True)
        for py_file in sorted((tools.parent / "turboism_dev").glob("*.py")):
            queue.copy_verified(py_file, turboism_dev_dir / py_file.name)
        # The enqueue path now runs the bundle-linkage gate, which parses the
        # declared jars; the synthetic agent/aux input must be a real zip.
        import zipfile

        with zipfile.ZipFile(self.input, "w"):
            pass
        fixture = self.base / "fixture.cmo3"
        fixture.write_bytes(b"test fixture, never opened by a host")
        prepared_dir = self.base / "request"
        host = self.base / "must-not-exist-host"
        env = {key: value for key, value in os.environ.items() if not key.startswith("TURBOISM_")}
        env.update(TURBOISM_ENV_FILE="/dev/null", TURBOISM_QUEUE_RUN_ID="queue-test-replay")
        (self.base / "proton").write_text("# test runtime, never executed\n")
        # The Runner admits the wrapper only when it is executable, so the fixture
        # models a real host-local wrapper even though nothing runs it here.
        (self.base / "proton-wrapper").write_text("#!/bin/sh\nexit 0\n")
        (self.base / "proton-wrapper").chmod(0o700)
        command = [
            "bash",
            str(self.preview / "run-cubism-host-validation.sh"),
            "--name",
            "test",
            "--version",
            "5302",
            "--bundle-root",
            str(self.base),
            "--agent",
            str(self.input),
            "--aux-agent",
            str(self.input) + ":probe.jar",
            "--fixture-host",
            str(fixture),
            "--host-root",
            str(host),
            "--golden-prefix",
            str(self.base / "golden"),
            "--proton-runner",
            str(self.base / "proton"),
            "--proton-wrapper",
            str(self.base / "proton-wrapper"),
            "--result-file",
            "state/result.txt",
        ]
        # The bundle may not contain the queue itself: use a dedicated input directory.
        bundle = self.base / "bundle"
        bundle.mkdir()
        command[command.index("--bundle-root") + 1] = str(bundle)
        preparation = subprocess.run(
            [*command, "--prepare-dir", str(prepared_dir)], env=env, capture_output=True, text=True
        )
        self.assertEqual(0, preparation.returncode, preparation.stderr)
        request = json.loads((prepared_dir / "runner-request.json").read_text())
        descriptor = self.prepared.capture(request, self.source, "test:5302")
        frozen = self.prepared.command(descriptor["digest"], self.base / "evidence")
        # Exercise the ordinary shell -> actual CLI -> shared Store boundary.
        # Only this temporary interpreter gets a test root; no production flag
        # or real Runner backend is enabled, and the worker is explicitly fake.
        injection = self.base / "test-interpreter"
        injection.mkdir()
        (injection / "sitecustomize.py").write_text(
            "from pathlib import Path\nimport host_validation_queue as q\n"
            "import hvq.common\nimport hvq.store\n"
            f"hvq.common.account_root = hvq.store.account_root = q.account_root = lambda: Path({str(self.store.root)!r})\n"
        )
        client_env = {
            key: value for key, value in env.items() if not key.startswith("TURBOISM_QUEUE_")
        }
        client_env["PYTHONPATH"] = os.pathsep.join((str(injection), str(self.preview)))
        # This isolated interpreter resolves the account root to its tiny test queue;
        # use a test-sized storage reserve, never alter the production policy.
        queue.atomic_json(self.store.root / "retention-policy.json", {"minFreeGiB": 0.001})
        context = multiprocessing.get_context("spawn")
        stop = context.Event()
        worker = context.Process(target=worker_process, args=(str(self.store.root), stop, 1))
        worker.start()
        try:
            direct = subprocess.run(
                command, env=client_env, capture_output=True, text=True, timeout=15
            )
            self.assertEqual(1, direct.returncode, direct.stderr + direct.stdout)
            worker.join(5)
            self.assertEqual(0, worker.exitcode)
            jobs = self.store.jobs()
            self.assertEqual(1, len(jobs))
            self.assertEqual("failed", jobs[0]["state"])
            self.assertIn(jobs[0]["job_id"], direct.stdout)
        finally:
            stop.set()
            queue.wake(self.store)
            worker.join(5)
            if worker.is_alive():
                worker.terminate()  # Explicit isolated test process only.
                worker.join(5)
        fixture.unlink()
        self.input.unlink()
        queue.shutil.rmtree(self.source)
        result = subprocess.run([*frozen, "--dry-run"], env=env, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("fixtureName=queue-test-replay.cmo3", result.stdout)
        self.assertIn("runId=queue-test-replay", result.stdout)
        self.assertFalse(host.exists())
        self.assertFalse((self.base / "evidence").exists())
        self.assertEqual("idle", self.store.host()["state"])


class WorkerTest(StoreFixture, unittest.TestCase):
    def test_missing_ack_cannot_execute_backend_and_quarantines(self):
        self.job()
        job = self.store.claim()
        parent, child = queue.socket.socketpair()
        with (
            queue.FileLock(self.store.root / "worker.lock") as worker_lock,
            queue.FileLock(self.store.root / "admission.lock") as admission,
        ):
            process = multiprocessing.get_context("fork").Process(
                target=queue.supervised_attempt,
                args=(
                    self.store.root,
                    job,
                    IsolatedBackend(),
                    admission.fd,
                    worker_lock.fd,
                    child,
                    parent,
                ),
            )
            process.start()
            child.close()
            try:
                parent.settimeout(5)
                identity = json.loads(parent.recv(4096))
                self.store.acknowledge(job["job_id"], job["attempt_id"], identity)
                parent.close()  # Simulate death after identity persistence, before launch ACK.
                process.join(5)
                self.assertFalse(process.is_alive())
                self.assertFalse((self.store.root / "test-host-active").exists())
                queue.Worker(self.store, IsolatedBackend()).reconcile()
                self.assertEqual("quarantined", self.store.host()["state"])
            finally:
                parent.close()
                if process.is_alive():
                    process.terminate()
                    process.join(5)

    def test_supervisor_crash_windows_never_release_without_durable_proof(self):
        for key in ("crash-after-launch", "crash-after-cleanup"):
            with self.subTest(window=key), tempfile.TemporaryDirectory() as raw:
                store = queue.Store(Path(raw))
                first = store.submit("prepared", "digest", key)
                second = store.submit("prepared", "digest", "next")
                stop = multiprocessing.get_context("spawn").Event()
                process = multiprocessing.get_context("spawn").Process(
                    target=worker_process, args=(str(store.root), stop, 1)
                )
                process.start()
                try:
                    process.join(8)
                    self.assertFalse(process.is_alive())
                    self.assertEqual("quarantined", store.jobs(first["job_id"])[0]["state"])
                    self.assertEqual("queued", store.jobs(second["job_id"])[0]["state"])
                    queue.Worker(store, IsolatedBackend()).reconcile()
                    self.assertEqual("quarantined", store.host()["state"])
                    self.assertFalse(
                        (store.root / "jobs" / first["job_id"] / "outcome.json").exists()
                    )
                finally:
                    stop.set()
                    if process.is_alive():
                        process.terminate()
                        process.join(5)

    def start_worker(self, maximum=1):
        context = multiprocessing.get_context("spawn")
        stop = context.Event()
        process = context.Process(target=worker_process, args=(str(self.root), stop, maximum))
        process.start()

        def cleanup():
            stop.set()
            queue.wake(self.store)
            process.join(5)
            if process.is_alive():
                process.terminate()  # Only the explicit test process, never Cubism.
                process.join(5)

        self.addCleanup(cleanup)
        return process, stop

    def await_state(self, job_id, state):
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline:
            if self.store.jobs(job_id)[0]["state"] == state:
                return
            time.sleep(0.01)
        self.fail(f"did not reach {state}: {self.store.jobs(job_id)}")

    def test_twenty_safe_failures_continue_without_overlap_or_batch_barrier(self):
        jobs = [self.job(str(i)) for i in range(21)]  # 21 jobs yield 20 handoffs.
        process, _ = self.start_worker(21)
        process.join(12)
        self.assertEqual(0, process.exitcode)
        intervals = [
            json.loads(line) for line in (self.root / "intervals.jsonl").read_text().splitlines()
        ]
        self.assertEqual([job["job_id"] for job in jobs], [row["jobId"] for row in intervals])
        self.assertEqual(20, len(intervals) - 1)
        for before, after in zip(intervals, intervals[1:], strict=False):
            self.assertGreaterEqual(after["start"], before["end"])
            self.assertLessEqual(after["start"] - before["end"], 5)
        self.assertTrue(all(job["state"] == "failed" for job in self.store.jobs()))

    def test_duplicate_worker_cannot_steal_and_cancel_is_safe(self):
        job = self.job("slow")
        process, _ = self.start_worker()
        self.await_state(job["job_id"], "running")
        with self.assertRaisesRegex(queue.QueueError, "already owned"):
            queue.Worker(self.store, IsolatedBackend()).serve(max_jobs=0)
        self.store.cancel(job["job_id"])
        queue.wake(self.store)
        process.join(5)
        self.assertEqual(0, process.exitcode)
        self.assertEqual("cancelled", self.store.jobs(job["job_id"])[0]["state"])
        self.assertFalse((self.root / "test-host-active").exists())

    def test_cleanup_failure_blocks_next_job(self):
        job = self.job("cleanup-failure")
        second = self.job("second")
        process, _ = self.start_worker()
        process.join(5)
        self.assertEqual(0, process.exitcode)
        self.assertEqual("quarantined", self.store.jobs(job["job_id"])[0]["state"])
        self.assertEqual("queued", self.store.jobs(second["job_id"])[0]["state"])
        self.assertIsNone(self.store.claim())

    def test_crash_after_claim_never_requeues_attempt(self):
        self.job("first")
        self.job("second")
        first = self.store.claim()
        queue.Worker(self.store, IsolatedBackend()).reconcile()
        restored = self.store.jobs(first["job_id"])[0]
        self.assertEqual(first["attempt_id"], restored["attempt_id"])
        self.assertEqual("quarantined", restored["state"])
        self.assertIsNone(self.store.claim())

    def test_proven_read_only_preflight_failure_does_not_block_next_job(self):
        first = self.job("preflight-failure")
        second = self.job("next")
        process, _ = self.start_worker(2)
        process.join(8)
        self.assertEqual(0, process.exitcode)
        first_result = self.store.jobs(first["job_id"])[0]
        self.assertEqual("failed", first_result["state"])
        self.assertTrue(json.loads(first_result["evidence_json"])["noHostSideEffects"])
        self.assertEqual("failed", self.store.jobs(second["job_id"])[0]["state"])
        self.assertEqual("idle", self.store.host()["state"])

    def test_restarted_worker_observes_live_supervisor_and_continues_fifo(self):
        first = self.job("slow")
        second = self.job("next")
        old, _ = self.start_worker(1)
        deadline = time.monotonic() + 5
        while not (self.root / "test-host-active").exists() and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertTrue((self.root / "test-host-active").exists())
        os.kill(old.pid, signal.SIGKILL)  # Only this test's known worker, not its supervisor.
        old.join(5)
        restarted, _ = self.start_worker(1)
        restarted.join(8)
        self.assertEqual(0, restarted.exitcode)
        self.assertEqual("failed", self.store.jobs(first["job_id"])[0]["state"])
        self.assertEqual("failed", self.store.jobs(second["job_id"])[0]["state"])
        self.assertEqual("idle", self.store.host()["state"])
        intervals = [
            json.loads(row) for row in (self.root / "intervals.jsonl").read_text().splitlines()
        ]
        self.assertEqual([first["job_id"], second["job_id"]], [row["jobId"] for row in intervals])
        self.assertLessEqual(intervals[1]["start"] - intervals[0]["end"], 5)

    def test_supervisor_outcome_survives_worker_death_and_reconciles(self):
        job = self.job("slow")
        process, _ = self.start_worker()
        self.await_state(job["job_id"], "running")
        os.kill(process.pid, signal.SIGKILL)  # Known test worker, never a host process.
        process.join(5)
        outcome = self.root / "jobs" / job["job_id"] / "outcome.json"
        deadline = time.monotonic() + 5
        while not outcome.exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertTrue(outcome.exists())
        # Child exit follows the atomic outcome; wait for its recorded identity to disappear.
        identity = json.loads(self.store.jobs(job["job_id"])[0]["identity_json"])
        while queue.identity_alive(identity) and time.monotonic() < deadline:
            time.sleep(0.02)
        queue.Worker(self.store, IsolatedBackend()).reconcile()
        self.assertEqual("failed", self.store.jobs(job["job_id"])[0]["state"])
        self.assertEqual("idle", self.store.host()["state"])


class AdmissionTest(StoreFixture, unittest.TestCase):
    def helper(self, job, fd, *, inherit=True, scope_verified=True):
        environment = dict(os.environ)
        environment.update(
            {
                "TURBOISM_QUEUE_JOB_ID": job["job_id"],
                "TURBOISM_QUEUE_ATTEMPT_ID": job["attempt_id"],
                "TURBOISM_QUEUE_RUN_ID": job["run_id"],
                "TURBOISM_QUEUE_ADMISSION_FD": str(fd),
                "TURBOISM_QUEUE_SUPERVISOR_PID": str(os.getpid()),
            }
        )
        code = (
            "import sys; from pathlib import Path; sys.path.insert(0,sys.argv[1]); "
            "import host_validation_queue as q, hvq.common as c, hvq.runner as r; "
            "c.account_root = r.account_root = q.account_root = lambda: Path(sys.argv[2]); "
        )
        if scope_verified:
            # Isolate queue/FD/ancestry rules. Kernel containment has its own tests.
            code += "r.verify_containment_membership = q.verify_containment_membership = lambda store,job: {'testOnly':True}; "
        code += "print(q.canonical_json(q.validate_admission()))"
        return subprocess.run(
            [sys.executable, "-c", code, str(Path(queue.__file__).parent), str(self.root)],
            pass_fds=(fd,) if inherit else (),
            env=environment,
            text=True,
            capture_output=True,
        )

    def test_inherited_locked_fd_and_live_ancestor_are_required(self):
        self.job()
        job = self.store.claim()
        self.store.acknowledge(
            job["job_id"], job["attempt_id"], queue.process_identity(os.getpid())
        )
        with queue.FileLock(self.root / "admission.lock") as lock:
            result = self.helper(job, lock.fd)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual(job["attempt_id"], json.loads(result.stdout)["attemptId"])
            self.assertNotEqual(0, self.helper(job, lock.fd, inherit=False).returncode)
            self.assertNotEqual(0, self.helper(job, lock.fd, scope_verified=False).returncode)
            self.assertNotEqual(0, self.helper({**job, "attempt_id": "wrong"}, lock.fd).returncode)
        fd = os.open(self.root / "admission.lock", os.O_RDWR)
        try:
            self.assertNotEqual(0, self.helper(job, fd).returncode)
        finally:
            os.close(fd)

    def test_bare_environment_and_quarantined_attempt_cannot_launch(self):
        self.job()
        job = self.store.claim()
        with queue.FileLock(self.root / "admission.lock") as lock:
            self.assertNotEqual(0, self.helper(job, lock.fd).returncode)  # no ACK
            self.store.acknowledge(
                job["job_id"], job["attempt_id"], queue.process_identity(os.getpid())
            )
            self.store.quarantine(job["job_id"], "lost cleanup")
            self.assertNotEqual(0, self.helper(job, lock.fd).returncode)


class OrphanDispositionTest(StoreFixture, unittest.TestCase):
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

    def test_other_orphan_coexists_but_unverifiable_activity_blocks(self) -> None:
        job, _, _ = self.orphan()
        second, _, _ = self.orphan()
        report = self.inspect(job["job_id"])
        self.assertTrue(report["canConfirm"])
        self.assertIn(second["job_id"], report["observation"]["otherOrphans"])
        current = queue.process_identity(os.getpid())["bootId"]
        self.orphan(boot=current)
        report = self.inspect(job["job_id"])
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in report["blockers"]})

    # CLI unit contracts use an isolated process view, just like the injected
    # inspect/confirm helpers; unrelated host/Gradle processes are not fixtures.
    @mock.patch.object(queue, "external_sessions", new=lambda: [])
    def test_cli_dispatch_never_constructs_store_or_accepts_overrides(self) -> None:
        job, _, _ = self.orphan()
        with (
            mock.patch.object(queue, "Store", side_effect=AssertionError("Store built")),
            mock.patch.object(queue, "account_root", return_value=self.root),
            contextlib.redirect_stdout(io.StringIO()),
        ):
            self.assertEqual(0, cli.main(["abandon", "--inspect", job["job_id"], "--json"]))
            self.assertEqual(2, cli.main(["abandon", "--inspect", "not-a-uuid"]))
        parser = cli.build_parser(Path("unused"))
        for argv in (
            ["abandon"],
            ["abandon", "--inspect", "x", "--confirm", "y"],
            ["abandon", "--inspect", "x", "--force"],
            ["abandon", "--inspect", "x", "--boot-id", "b"],
            ["abandon", "--inspect", "x", "--queue-root", "/tmp"],
            ["abandon", "--inspect", "x", "--fake"],
        ):
            with self.subTest(argv=argv), self.assertRaises(SystemExit):
                parser.parse_args(argv)

    def test_safety_checks_survive_optimized_interpreter(self) -> None:
        job, _, _ = self.orphan(boot=queue.process_identity(os.getpid())["bootId"])
        code = (
            "import sys, json; sys.path.insert(0, sys.argv[1]); "
            "import host_validation_disposition as d; "
            "print(json.dumps(d.inspect(__import__('pathlib').Path(sys.argv[2]), sys.argv[3], busy=lambda: [])))"
        )
        result = subprocess.run(
            [
                sys.executable,
                "-B",
                "-O",
                "-c",
                code,
                str(Path(queue.__file__).parent),
                str(self.root),
                job["job_id"],
            ],
            text=True,
            capture_output=True,
        )
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertIn("SAME_BOOT", {b["code"] for b in report["blockers"]})
        self.assertNotIn("approvalDigest", report)

    def test_confirm_atomically_updates_only_target_and_audit(self) -> None:
        job, directory, task = self.orphan()
        other = self.orphan()[0]
        report = self.inspect(job["job_id"])
        before_root = queue.tree_inventory(self.root)
        before_other = self.store.jobs(other["job_id"])[0]
        receipt = self.confirm(job["job_id"], report["approvalDigest"])
        self.assertFalse(receipt["replayed"])
        self.assertEqual("ABANDONED_UNVERIFIED", receipt["disposition"])
        self.assertFalse(receipt["verificationAccepted"])
        self.assertEqual("unverified-indefinite", receipt["preservation"])
        self.assertEqual("running", receipt["fromState"])
        self.assertEqual("lost supervisor", receipt["previousReason"])
        self.assertEqual(1000.5, receipt["previousUpdatedAt"])
        row = self.store.jobs(job["job_id"])[0]
        self.assertEqual("abandoned", row["state"])
        self.assertEqual("reviewed cross-boot orphan", row["reason"])
        self.assertEqual(job["attempt_id"], row["attempt_id"])
        self.assertEqual(job["run_id"], row["run_id"])
        self.assertIsNone(row["evidence_json"])
        self.assertEqual(0, row["cancel_requested"])
        self.assertEqual(
            {"state": "idle", "job_id": None},
            {k: self.store.host()[k] for k in ("state", "job_id")},
        )
        self.assertEqual(before_other, self.store.jobs(other["job_id"])[0])
        events = [e for e in self.store.events() if e["kind"] == "operator-abandoned"]
        self.assertEqual(1, len(events))
        self.assertEqual(receipt["approvalDigest"], events[0]["payload"]["approvalDigest"])
        self.assertEqual("lost supervisor", events[0]["payload"]["previousReason"])
        changed = {k for k, v in queue.tree_inventory(self.root).items() if before_root.get(k) != v}
        self.assertLessEqual(
            set(changed), {"queue.sqlite3", "queue.sqlite3-wal", "queue.sqlite3-shm"}
        )

    def test_confirm_rejections_and_stale_approval(self) -> None:
        job, directory, _ = self.orphan()
        report = self.inspect(job["job_id"])
        approval = report["approvalDigest"]
        for reason in ("", "   ", "x" * 2049, "bad\nreason", "bad\x00reason"):
            with self.subTest(reason=reason), self.assertRaises(queue.QueueError):
                self.confirm(job["job_id"], approval, reason)
        for bad in ("", "f" * 63, "g" * 64):
            with self.subTest(approval=bad), self.assertRaises(queue.QueueError):
                self.confirm(job["job_id"], bad)
        (directory / "evidence/final-hashes.properties").write_text("changed=1\n")
        with self.assertRaises(disposition.Rejected) as caught:
            self.confirm(job["job_id"], approval)
        self.assertIn("SNAPSHOT_CHANGED", {b["code"] for b in caught.exception.report["blockers"]})
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])
        with self.store.transaction() as db:
            db.execute("UPDATE host SET state='owned',job_id=?", (job["job_id"],))
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], self.inspect(job["job_id"]).get("approvalDigest", "0" * 64))
        with self.store.transaction() as db:
            db.execute("UPDATE host SET state='idle',job_id=NULL")
        queue.atomic_json(self.root / "worker.json", queue.process_identity(os.getpid()))
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        (self.root / "worker.json").unlink()
        self.job("queued")
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])
        self.assertEqual([], [e for e in self.store.events() if e["kind"] == "operator-abandoned"])

    def test_confirm_lock_contention_never_writes(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        for name in ("worker.lock", "admission.lock"):
            with queue.FileLock(self.root / name):
                with self.assertRaises(queue.QueueBusy):
                    self.confirm(job["job_id"], approval)
        with queue.storage_lock(self.root):
            with self.assertRaises(queue.QueueBusy):
                self.confirm(job["job_id"], approval)
        self.assertEqual("running", self.store.jobs(job["job_id"])[0]["state"])

    def test_confirm_rolls_back_audit_or_state_on_failure(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        original = queue.canonical_json

        def fail_audit(value):
            if isinstance(value, dict) and value.get("disposition") == "ABANDONED_UNVERIFIED":
                raise OSError("disk full")
            return original(value)

        with mock.patch.object(queue, "canonical_json", side_effect=fail_audit):
            with self.assertRaises(OSError):
                self.confirm(job["job_id"], approval)
        row = self.store.jobs(job["job_id"])[0]
        self.assertEqual("running", row["state"])
        self.assertEqual("lost supervisor", row["reason"])
        self.assertEqual([], [e for e in self.store.events() if e["kind"] == "operator-abandoned"])

    def test_concurrent_confirmations_commit_exactly_once(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        results = []

        def attempt():
            try:
                results.append(self.confirm(job["job_id"], approval))
            except queue.QueueError as failure:
                results.append(failure)

        threads = [threading.Thread(target=attempt) for _ in range(4)]
        for thread in threads:
            thread.start()
        for thread in threads:
            thread.join()
        self.assertEqual(
            1, len([e for e in self.store.events() if e["kind"] == "operator-abandoned"])
        )
        self.assertEqual("abandoned", self.store.jobs(job["job_id"])[0]["state"])
        replay = self.confirm(job["job_id"], approval)
        self.assertTrue(replay["replayed"])

    def test_exact_replay_is_read_only_and_conflict_is_rejected(self) -> None:
        job, _, _ = self.orphan()
        approval = self.inspect(job["job_id"])["approvalDigest"]
        receipt = self.confirm(job["job_id"], approval)
        with queue.FileLock(self.root / "worker.lock"):
            replayed = self.confirm(job["job_id"], approval)
        self.assertTrue(replayed["replayed"])
        self.assertEqual(receipt["previousReason"], replayed["previousReason"])
        self.assertEqual(receipt["recordedAt"], replayed["recordedAt"])
        self.assertEqual(
            1, len([e for e in self.store.events() if e["kind"] == "operator-abandoned"])
        )
        with self.assertRaises(disposition.Rejected) as caught:
            self.confirm(job["job_id"], approval, "different reason")
        self.assertIn(
            "CONFLICTING_CONFIRMATION", {b["code"] for b in caught.exception.report["blockers"]}
        )
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], "0" * 64)
        with self.store.transaction() as db:
            db.execute("DELETE FROM events WHERE kind='operator-abandoned'")
        with self.assertRaises(disposition.Rejected):
            self.confirm(job["job_id"], approval)

    @mock.patch.object(queue, "external_sessions", new=lambda: [])
    def test_cli_confirm_contract_and_exit_codes(self) -> None:
        job, _, _ = self.orphan()
        args = cli.build_parser(Path("unused")).parse_args(
            ["abandon", "--inspect", job["job_id"], "--json"]
        )
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(args, root=self.root))
        report = json.loads(output.getvalue())
        self.assertIn("approvalDigest", report)
        parser = cli.build_parser(Path("unused"))
        args = parser.parse_args(["abandon", "--confirm", job["job_id"], "--reason", "x"])
        self.assertEqual(2, disposition.cli(args, root=self.root))
        args = parser.parse_args(
            [
                "abandon",
                "--confirm",
                job["job_id"],
                "--approval",
                report["approvalDigest"],
                "--reason",
                "reviewed",
            ]
        )
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(args, root=self.root))
        receipt = json.loads(output.getvalue())
        self.assertEqual("ABANDONED_UNVERIFIED", receipt["disposition"])
        self.assertFalse(receipt["verificationAccepted"])
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(args, root=self.root))
        self.assertTrue(json.loads(output.getvalue())["replayed"])
        conflict = parser.parse_args(
            [
                "abandon",
                "--confirm",
                job["job_id"],
                "--approval",
                report["approvalDigest"],
                "--reason",
                "conflicting operator note",
            ]
        )
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(75, disposition.cli(conflict, root=self.root))
        refusal = json.loads(output.getvalue())
        self.assertIn("CONFLICTING_CONFIRMATION", {b["code"] for b in refusal["blockers"]})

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

    def test_disposed_row_whose_evidence_drifted_still_counts_as_administrative(self) -> None:
        # A bound audit remains an administrative fact even when its preserved
        # evidence can no longer re-verify (collection, boot-changed device
        # numbers); only the stricter replay path keeps the old bar.
        first, directory, _ = self.orphan()
        self.confirm(first["job_id"], self.inspect(first["job_id"])["approvalDigest"])
        (directory / "evidence/final-hashes.properties").write_text("drifted=1\n")
        snapshot = retention.Snapshot(self.root)
        row = snapshot.jobs(first["job_id"])[0]
        self.assertIsNotNone(disposition._bound_audit(snapshot, row))
        with self.assertRaises(disposition.Rejected):
            disposition._verify_audit(snapshot, row)
        second, _, _ = self.orphan()
        report = self.inspect(second["job_id"])
        self.assertTrue(report["canConfirm"], report)

    def test_release_recovers_reboot_quarantine_deadlock(self) -> None:
        # The real incident: two earlier dispositions (one whose preserved
        # evidence has since drifted beyond replay verification) plus three
        # quarantined cross-boot orphans, the last owning the host marker.
        earlier_rows = []
        for _ in range(2):
            earlier, earlier_dir, _ = self.orphan()
            self.confirm(earlier["job_id"], self.inspect(earlier["job_id"])["approvalDigest"])
            earlier_rows.append((earlier, earlier_dir))
        (earlier_rows[0][1] / "evidence/final-hashes.properties").write_text("drifted=1\n")
        orphans = self.quarantined_orphans(3)
        host = self.store.host()
        self.assertEqual("quarantined", host["state"])
        self.assertEqual(orphans[2][0]["job_id"], host["job_id"])
        report = self.inspect(orphans[0][0]["job_id"])
        # The single-job path keeps its contract: it never touches the host row.
        self.assertFalse(report["canConfirm"])
        self.assertIn("HOST_NOT_UNOWNED_IDLE", {b["code"] for b in report["blockers"]})
        release = report["hostRelease"]
        self.assertTrue(release["canConfirm"], release)
        self.assertEqual({o[0]["job_id"] for o in orphans}, set(release["jobs"]))
        approval = release["approvalDigest"]
        before = queue.tree_inventory(self.root)
        receipt = self.confirm_release(orphans[0][0]["job_id"], approval)
        self.assertFalse(receipt["replayed"])
        self.assertEqual("operator-host-released", receipt["operation"])
        self.assertEqual("idle", receipt["toState"])
        self.assertEqual("quarantined", receipt["previousState"])
        self.assertEqual(orphans[2][0]["job_id"], receipt["previousJobId"])
        self.assertEqual(3, len(receipt["receipts"]))
        self.assertFalse(receipt["verificationAccepted"])
        self.assertEqual(
            {"state": "idle", "job_id": None},
            {k: self.store.host()[k] for k in ("state", "job_id")},
        )
        for job, _, _ in orphans:
            row = self.store.jobs(job["job_id"])[0]
            self.assertEqual("abandoned", row["state"])
            self.assertEqual("reviewed cross-boot orphans", row["reason"])
        audits = [e for e in self.store.events() if e["kind"] == "operator-abandoned"]
        self.assertEqual(5, len(audits))
        released = [e for e in self.store.events() if e["kind"] == "operator-host-released"]
        self.assertEqual(1, len(released))
        self.assertEqual(approval, released[0]["payload"]["approvalDigest"])
        changed = {k for k, v in queue.tree_inventory(self.root).items() if before.get(k) != v}
        self.assertLessEqual(
            set(changed), {"queue.sqlite3", "queue.sqlite3-wal", "queue.sqlite3-shm"}
        )
        # The released host admits new work again.
        submitted = self.job("after-release")
        self.assertEqual(submitted["job_id"], self.store.claim()["job_id"])

    def test_release_replay_is_read_only_and_conflicts_refuse(self) -> None:
        orphans = self.quarantined_orphans(2)
        approval = self.release_report(orphans[0][0]["job_id"])["approvalDigest"]
        receipt = self.confirm_release(orphans[0][0]["job_id"], approval)
        before = queue.tree_inventory(self.root)
        replayed = self.confirm_release(orphans[1][0]["job_id"], approval)
        self.assertTrue(replayed["replayed"])
        self.assertEqual(receipt["recordedAt"], replayed["recordedAt"])
        self.assertEqual(2, len(replayed["receipts"]))
        self.assertEqual(before, queue.tree_inventory(self.root))
        with self.assertRaises(disposition.Rejected) as caught:
            self.confirm_release(orphans[0][0]["job_id"], approval, "a different reason")
        self.assertIn(
            "CONFLICTING_CONFIRMATION", {b["code"] for b in caught.exception.report["blockers"]}
        )
        with self.assertRaises(disposition.Rejected):
            self.confirm_release(orphans[0][0]["job_id"], "0" * 64)
        events = [e for e in self.store.events() if e["kind"] == "operator-host-released"]
        self.assertEqual(1, len(events))

    def test_release_refuses_same_boot_member(self) -> None:
        orphans = self.quarantined_orphans(2)
        self.orphan(boot=queue.process_identity(os.getpid())["bootId"])
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertFalse(release["canConfirm"])
        self.assertNotIn("approvalDigest", release)
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in release["blockers"]})
        with self.assertRaises(disposition.Rejected):
            self.confirm_release(orphans[0][0]["job_id"], "0" * 64)
        self.assertEqual("quarantined", self.store.host()["state"])

    def test_release_refuses_when_host_marker_is_not_an_orphan(self) -> None:
        orphans = self.quarantined_orphans(1)
        marker, _, _ = self.orphan(boot=queue.process_identity(os.getpid())["bootId"])
        with self.store.transaction() as db:
            db.execute("UPDATE host SET job_id=? WHERE singleton=1", (marker["job_id"],))
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertFalse(release["canConfirm"])
        self.assertIn("HOST_QUARANTINE_NOT_ORPHAN", {b["code"] for b in release["blockers"]})
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in release["blockers"]})

    def test_release_refuses_queued_work_worker_and_external_sessions(self) -> None:
        orphans = self.quarantined_orphans(2)
        queued = self.job("queued-work")
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertFalse(release["canConfirm"])
        self.assertIn(
            queued["job_id"],
            next(
                b["detail"]
                for b in release["blockers"]
                if b["code"] == "CURRENT_OR_UNKNOWN_ACTIVITY"
            ),
        )
        with self.store.transaction() as db:
            db.execute("DELETE FROM jobs WHERE job_id=?", (queued["job_id"],))
        queue.atomic_json(self.root / "worker.json", queue.process_identity(os.getpid()))
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertIn("WORKER_ACTIVE_OR_LOCKED", {b["code"] for b in release["blockers"]})
        (self.root / "worker.json").unlink()
        release = self.release_report(orphans[0][0]["job_id"], busy=lambda: [4321])
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in release["blockers"]})
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertTrue(release["canConfirm"], release)

    def test_release_refuses_member_with_consumable_final_verdict(self) -> None:
        # A quarantined job that still carries a consumable verdict belongs to
        # recover's evidence path, never to administrative release.
        orphans = self.quarantined_orphans(2)
        job, directory, _ = orphans[1]
        (directory / "outcome.json").write_text(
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
        release = self.release_report(orphans[0][0]["job_id"])
        self.assertFalse(release["canConfirm"])
        self.assertIn("CURRENT_OR_UNKNOWN_ACTIVITY", {b["code"] for b in release["blockers"]})

    def test_release_confirm_needs_exact_digest_and_member_anchor(self) -> None:
        orphans = self.quarantined_orphans(2)
        terminal, _, _ = self.orphan()
        with self.store.transaction() as db:
            db.execute("UPDATE jobs SET state='failed' WHERE job_id=?", (terminal["job_id"],))
        approval = self.release_report(orphans[0][0]["job_id"])["approvalDigest"]
        with self.assertRaises(queue.QueueError):
            self.confirm_release(orphans[0][0]["job_id"], "f" * 63)
        with self.assertRaises(disposition.Rejected) as caught:
            self.confirm_release(orphans[0][0]["job_id"], "0" * 64)
        self.assertIn("SNAPSHOT_CHANGED", {b["code"] for b in caught.exception.report["blockers"]})
        with self.assertRaises(disposition.Rejected) as caught:
            self.confirm_release(terminal["job_id"], approval)
        self.assertIn("IDENTITY_INVALID", {b["code"] for b in caught.exception.report["blockers"]})
        self.assertEqual("quarantined", self.store.host()["state"])
        self.assertEqual(
            [], [e for e in self.store.events() if e["kind"] == "operator-host-released"]
        )
        self.assertEqual("quarantined", self.store.jobs(orphans[0][0]["job_id"])[0]["state"])

    def test_release_confirm_lock_contention_never_writes(self) -> None:
        orphans = self.quarantined_orphans(2)
        approval = self.release_report(orphans[0][0]["job_id"])["approvalDigest"]
        for name in ("worker.lock", "admission.lock"):
            with queue.FileLock(self.root / name):
                with self.assertRaises(queue.QueueBusy):
                    self.confirm_release(orphans[0][0]["job_id"], approval)
        with queue.storage_lock(self.root):
            with self.assertRaises(queue.QueueBusy):
                self.confirm_release(orphans[0][0]["job_id"], approval)
        self.assertEqual("quarantined", self.store.host()["state"])
        self.assertEqual("quarantined", self.store.jobs(orphans[0][0]["job_id"])[0]["state"])

    def test_release_never_offered_while_host_is_not_quarantined(self) -> None:
        job, _, _ = self.orphan()
        report = self.inspect(job["job_id"])
        self.assertNotIn("hostRelease", report)

    @mock.patch.object(queue, "external_sessions", new=lambda: [])
    def test_cli_release_confirm_contract_and_exit_codes(self) -> None:
        orphans = self.quarantined_orphans(2)
        parser = cli.build_parser(Path("unused"))
        inspect_args = parser.parse_args(
            ["abandon", "--inspect", orphans[0][0]["job_id"], "--json"]
        )
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(inspect_args, root=self.root))
        report = json.loads(output.getvalue())
        self.assertFalse(report["canConfirm"])
        approval = report["hostRelease"]["approvalDigest"]
        args = parser.parse_args(
            ["abandon", "--confirm-all-cross-boot", orphans[0][0]["job_id"], "--reason", "x"]
        )
        self.assertEqual(2, disposition.cli(args, root=self.root))
        args = parser.parse_args(
            [
                "abandon",
                "--confirm-all-cross-boot",
                orphans[0][0]["job_id"],
                "--approval",
                approval,
                "--reason",
                "reviewed reboot orphans",
            ]
        )
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(args, root=self.root))
        receipt = json.loads(output.getvalue())
        self.assertEqual("operator-host-released", receipt["operation"])
        with contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, disposition.cli(args, root=self.root))
        self.assertTrue(json.loads(output.getvalue())["replayed"])
        for argv in (
            ["abandon", "--confirm", "x", "--confirm-all-cross-boot", "y"],
            ["abandon", "--inspect", "x", "--confirm-all-cross-boot", "y"],
        ):
            with self.subTest(argv=argv), self.assertRaises(SystemExit):
                parser.parse_args(argv)
        single = parser.parse_args(
            [
                "abandon",
                "--confirm",
                orphans[1][0]["job_id"],
                "--approval",
                approval,
                "--reason",
                "reviewed",
            ]
        )
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(75, disposition.cli(single, root=self.root))

    def test_consumers_treat_abandoned_as_unverified_terminal(self) -> None:
        job, approval = self.disposed_orphan()
        job_id = job["job_id"]
        self.assertEqual(1, cli.wait_job(self.store, job_id, timeout=1))
        cancelled = self.store.cancel(job_id)
        self.assertEqual("abandoned", cancelled["state"])
        self.assertEqual(0, cancelled["cancel_requested"])
        report = queue.recover(self.store, job_id)
        self.assertFalse(report["safe"])
        self.assertEqual("ABANDONED_UNVERIFIED", report["disposition"])
        with self.assertRaises(queue.QueueError):
            self.store.complete(job_id, "failed", self.evidence(job))
        with self.assertRaises(queue.QueueError):
            self.store.quarantine(job_id, "x")
        with self.assertRaises(queue.QueueError):
            self.store.validate_completion(
                self.store.jobs(job_id)[0], "abandoned", self.evidence(job)
            )
        again = self.store.submit(self.prepared, self.prepared, job["request_key"])
        self.assertEqual(job_id, again["job_id"])
        self.assertEqual("abandoned", again["state"])
        second = self.job("next")
        self.assertEqual(second["job_id"], self.store.claim()["job_id"])


if __name__ == "__main__":
    unittest.main()
