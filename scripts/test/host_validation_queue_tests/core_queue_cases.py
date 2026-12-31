"""Host validation queue test cases."""

from __future__ import annotations

import concurrent.futures
import contextlib
import io
import json
import multiprocessing
import os
import signal
import sqlite3
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest import mock

from host_validation_queue_tests.common import (
    IsolatedBackend,
    StoreFixture,
    cli,
    hvq,
    queue,
    submit_process,
    worker_process,
)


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
