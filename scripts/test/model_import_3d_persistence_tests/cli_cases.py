from __future__ import annotations

from model_import_3d_persistence_tests.common import (
    CMO3,
    PROBE,
    Path,
    ROOT,
    copy,
    hashlib,
    io,
    json,
    load,
    os,
    reopen_report,
    save_report,
    subprocess,
    sys,
    tarfile,
    unittest,
)


# --- Real-queue-layout CLI regression (F1): drives verify-persistence-pair.py
# as a subprocess against on-disk evidence directories with the actual
# lifecycle/containment/tar schema — the same admission the real Job A/B run
# will go through. The build run is the preserved implementation build.
JAR_SHA = "988ef6a8b5fede84bd43c6dc3a9a045d9a6a974986c3f49fb6f567ccf8c84f21"


# Real build provenance is opt-in; synthetic archive loader controls need no build artifacts.
PRESERVED_BUILD = Path(os.environ.get("TURBOISM_MI3D_BUILD_RUN", ""))
HAS_PRESERVED_BUILD = bool(os.environ.get("TURBOISM_MI3D_BUILD_RUN")) and PRESERVED_BUILD.is_dir()


def _lifecycle(run_id, fixture_sha, agent_sha, probe_sha):
    containment = {
        "schemaVersion": 1,
        "cleanup": "safe",
        "jobId": "job-x",
        "attemptId": "attempt-x",
        "runId": run_id,
        "preparedDigest": "prepared-x",
        "scopeUnit": "mi3d.scope",
        "cgroupPath": "/sys/fs/cgroup/mi3d",
        "cgroupDevice": "dev0",
        "cgroupInode": "ino0",
        "bootId": "boot-x",
        "kernelProof": {
            "originalCgroupBound": True,
            "errors": [],
            "processTimedOut": False,
            "processReturncode": 0,
            "finalReading": {"kind": "destroyed"},
            "cgroupPath": "/sys/fs/cgroup/mi3d",
            "cgroupDevice": "dev0",
            "cgroupInode": "ino0",
            "bootId": "boot-x",
        },
    }
    return {
        "schemaVersion": 1,
        "runId": run_id,
        "finalizedBy": "contained-supervisor",
        "terminalState": "succeeded",
        "validationStatus": "PASS",
        "cleanup": "safe",
        "identityVerified": True,
        "fixtureUnchanged": True,
        "normalExit": True,
        "runnerExitCode": 0,
        "jobId": "job-x",
        "attemptId": "attempt-x",
        "preparedDigest": "prepared-x",
        "containment": containment,
        "details": {
            "taskOwnedCleanup": True,
            "validationComplete": True,
            "goldenBatBeforeSha256": "bat0",
            "clonedBatBeforeSha256": "bat0",
            "sourceFixtureBeforeSha256": fixture_sha,
            "fixtureBeforeSha256": fixture_sha,
            "postContainmentChecks": {
                "goldenJarSha256": JAR_SHA,
                "clonedJarSha256": JAR_SHA,
                "goldenBatSha256": "bat0",
                "clonedBatSha256": "bat0",
                "fixtureSourceSha256": fixture_sha,
                "fixtureCopySha256": fixture_sha,
                "stagedArtifacts": [
                    {"sourceSha256": agent_sha, "stagedSha256": agent_sha},
                    {"sourceSha256": probe_sha, "stagedSha256": probe_sha},
                ],
                "terminalResult": {"passed": True},
            },
        },
    }


def _evidence_dir(
    root, run_id, report, members, fixture_sha, agent_sha, probe_sha, extra_members=None
):
    """Lay out a real evidence directory: <job>/evidence/{lifecycle-result.json,
    final-task/{turboism-home-logs-state.tar,cubism-console.txt}} and
    <job>/containment.json."""
    evidence = root / "evidence"
    final = evidence / "final-task"
    final.mkdir(parents=True)
    life = _lifecycle(run_id, fixture_sha, agent_sha, probe_sha)
    (evidence / "lifecycle-result.json").write_text(json.dumps(life))
    bound = {
        k: life["containment"][k]
        for k in (
            "jobId",
            "attemptId",
            "runId",
            "preparedDigest",
            "scopeUnit",
            "cgroupPath",
            "cgroupDevice",
            "cgroupInode",
            "bootId",
        )
    }
    (root / "containment.json").write_text(json.dumps(bound))
    (final / "cubism-console.txt").write_text("synthetic console\n")
    with tarfile.open(
        final / "turboism-home-logs-state.tar", "w", format=tarfile.USTAR_FORMAT
    ) as tar:
        entries = dict(members)
        entries["state/dev.turboism.validation.model-import-3d/report.json"] = json.dumps(
            report
        ).encode()
        entries["logs/launcher.log"] = b"launch log\n"
        if extra_members:
            entries.update(extra_members)
        for name, data in entries.items():
            info = tarfile.TarInfo(name)
            info.size = len(data)
            tar.addfile(info, io.BytesIO(data))
    return evidence


def _save_report_full(cmo3):
    """A save-mode report satisfying the COMPLETE native contract (all host
    sections plus the persistence section) — built on the shared host fixture."""
    from scripts.test import test_model_import_3d_host_validation as hv

    save_r, save_frames = save_report(cmo3)
    r = hv.ordinary_fixture()
    r["mi3dMode"] = "persistence-save"
    r["runId"] = "run-a-cli"
    r["pixelSampling"] = save_r["pixelSampling"]
    r["persistenceSave"] = save_r["persistenceSave"]
    return r, save_frames


class PersistencePairCliTest(unittest.TestCase):
    """CLI-level regression through the real evidence directory layout."""

    def setUp(self):
        self.pair = load("verify-persistence-pair")
        self.script = PROBE / "verify-persistence-pair.py"
        self.build = PRESERVED_BUILD
        self.a_report, self.a_frames = save_report(CMO3)
        self.b_frames = {p: self.a_frames[p] for p in ("bound-p0", "bound-p1", "bound-m1")}
        self.b_report = reopen_report(self.b_frames)
        self.seed_sha = hashlib.sha256(CMO3).hexdigest()

    def test_load_result_real_schema(self):
        # Raw loader on a minimal real-schema directory: the actual
        # details.postContainmentChecks path, never life['checks'].
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            job = Path(tmp) / "job-b"
            members = {
                "state/dev.turboism.validation.model-import-3d/"
                f"pixel-sampling/{p}.png": self.b_frames[p]
                for p in ("bound-p0", "bound-p1", "bound-m1")
            }
            evidence = _evidence_dir(
                job, "run-b", self.b_report, members, self.seed_sha, "agent0", "probe0"
            )
            out = self.pair.load_result(evidence)
            self.assertEqual(out["fixtureSha256"], self.seed_sha)
            self.assertEqual(out["report"]["runId"], "run-b")
            self.assertIsNone(out["cmo3"])

    def test_load_result_rejects_extra_persistence_member(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            job = Path(tmp) / "job-b"
            members = {
                "state/dev.turboism.validation.model-import-3d/"
                f"pixel-sampling/{p}.png": self.b_frames[p]
                for p in ("bound-p0", "bound-p1", "bound-m1")
            }
            extra = {"state/dev.turboism.validation.model-import-3d/persistence/stowaway.bin": b"x"}
            evidence = _evidence_dir(
                job,
                "run-b",
                self.b_report,
                members,
                self.seed_sha,
                "agent0",
                "probe0",
                extra_members=extra,
            )
            with self.assertRaises((ValueError, KeyError, TypeError)):
                self.pair.load_result(evidence)

    def test_load_result_rejects_link_member(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            job = Path(tmp) / "job-b"
            evidence = _evidence_dir(
                job, "run-b", self.b_report, {}, self.seed_sha, "agent0", "probe0"
            )
            archive = evidence / "final-task/turboism-home-logs-state.tar"
            with tarfile.open(archive, "a") as tar:  # append a symlink member
                info = tarfile.TarInfo("state/evil-link")
                info.type = tarfile.SYMTYPE
                info.linkname = "/etc/passwd"
                tar.addfile(info)
            with self.assertRaises((ValueError, KeyError, TypeError)):
                self.pair.load_result(evidence)

    @unittest.skipUnless(
        HAS_PRESERVED_BUILD, "set TURBOISM_MI3D_BUILD_RUN to an authorized preserved build run"
    )
    def test_cli_runs_and_rejects_wrong_modes(self):
        # The pair CLI must fail closed: two reopen-mode jobs are not a pair.
        import tempfile

        build = json.loads((self.build / "provenance/build.json").read_text())
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            members_b = {
                "state/dev.turboism.validation.model-import-3d/"
                f"pixel-sampling/{p}.png": self.b_frames[p]
                for p in ("bound-p0", "bound-p1", "bound-m1")
            }
            ra = copy.deepcopy(self.b_report)
            ra["runId"] = "run-a"
            rb = copy.deepcopy(self.b_report)
            rb["runId"] = "run-b"
            ja = _evidence_dir(
                root / "job-a",
                "run-a",
                ra,
                members_b,
                self.seed_sha,
                build["agentSha256"],
                build["probeSha256"],
            )
            jb = _evidence_dir(
                root / "job-b",
                "run-b",
                rb,
                members_b,
                self.seed_sha,
                build["agentSha256"],
                build["probeSha256"],
            )
            result = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(self.script),
                    "--build-run",
                    str(self.build),
                    "--job-a",
                    str(ja),
                    "--job-b",
                    str(jb),
                ],
                capture_output=True,
                text=True,
                cwd=ROOT,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("FAIL", result.stderr)

    @unittest.skipUnless(
        HAS_PRESERVED_BUILD, "set TURBOISM_MI3D_BUILD_RUN to an authorized preserved build run"
    )
    def test_cli_accepts_valid_pair_on_real_layout(self):
        # Positive CLI regression: Job A save + Job B reopen evidence dirs,
        # full lifecycle/containment/build/archive admission, then the pair
        # invariants — all through the real CLI subprocess.
        import tempfile

        build = json.loads((self.build / "provenance/build.json").read_text())
        a_full, a_frames = _save_report_full(CMO3)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            prefix = "state/dev.turboism.validation.model-import-3d/"
            members_a = {
                prefix + f"pixel-sampling/{p}.png": a_frames[p]
                for p in (
                    "baseline",
                    "bound-p0",
                    "bound-p1",
                    "bound-m1",
                    "unbound",
                    "rebound",
                    "blank",
                )
            }
            members_a[prefix + "persistence/mi3d-t014-model.cmo3"] = CMO3
            members_a[prefix + "persistence/post-save-p0.png"] = a_frames["post-save-p0"]
            ja = _evidence_dir(
                root / "job-a",
                "run-a-cli",
                a_full,
                members_a,
                hashlib.sha256(b"job-a-seed").hexdigest(),
                build["agentSha256"],
                build["probeSha256"],
            )
            members_b = {
                prefix + f"pixel-sampling/{p}.png": self.b_frames[p]
                for p in ("bound-p0", "bound-p1", "bound-m1")
            }
            rb = copy.deepcopy(self.b_report)
            rb["runId"] = "run-b-cli"
            jb = _evidence_dir(
                root / "job-b",
                "run-b-cli",
                rb,
                members_b,
                self.seed_sha,
                build["agentSha256"],
                build["probeSha256"],
            )
            result = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(self.script),
                    "--build-run",
                    str(self.build),
                    "--job-a",
                    str(ja),
                    "--job-b",
                    str(jb),
                ],
                capture_output=True,
                text=True,
                cwd=ROOT,
            )
            self.assertEqual(result.returncode, 0, "expected PASS, got: " + result.stderr)
            self.assertIn("T014 PERSISTENCE PAIR PASS", result.stdout)

    @unittest.skipUnless(
        HAS_PRESERVED_BUILD, "set TURBOISM_MI3D_BUILD_RUN to an authorized preserved build run"
    )
    def test_cli_rejects_lifecycle_mutation(self):
        # Negative CLI regression: Job B lifecycle claims a different seed than
        # the CMO3 Job A actually produced → four-way sha agreement fails.
        import tempfile

        build = json.loads((self.build / "provenance/build.json").read_text())
        a_full, a_frames = _save_report_full(CMO3)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            prefix = "state/dev.turboism.validation.model-import-3d/"
            members_a = {
                prefix + f"pixel-sampling/{p}.png": a_frames[p]
                for p in (
                    "baseline",
                    "bound-p0",
                    "bound-p1",
                    "bound-m1",
                    "unbound",
                    "rebound",
                    "blank",
                )
            }
            members_a[prefix + "persistence/mi3d-t014-model.cmo3"] = CMO3
            members_a[prefix + "persistence/post-save-p0.png"] = a_frames["post-save-p0"]
            ja = _evidence_dir(
                root / "job-a",
                "run-a-cli",
                a_full,
                members_a,
                hashlib.sha256(b"job-a-seed").hexdigest(),
                build["agentSha256"],
                build["probeSha256"],
            )
            members_b = {
                prefix + f"pixel-sampling/{p}.png": self.b_frames[p]
                for p in ("bound-p0", "bound-p1", "bound-m1")
            }
            wrong_sha = hashlib.sha256(b"not-the-saved-cmo3").hexdigest()
            rb = copy.deepcopy(self.b_report)
            rb["runId"] = "run-b-cli"
            jb = _evidence_dir(
                root / "job-b",
                "run-b-cli",
                rb,
                members_b,
                wrong_sha,
                build["agentSha256"],
                build["probeSha256"],
            )
            result = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(self.script),
                    "--build-run",
                    str(self.build),
                    "--job-a",
                    str(ja),
                    "--job-b",
                    str(jb),
                ],
                capture_output=True,
                text=True,
                cwd=ROOT,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("FAIL", result.stderr)
