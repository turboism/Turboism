from __future__ import annotations

from model_import_3d_host_validation_tests.common import (
    BUILD,
    HAS_PRESERVED_BUILD,
    PRESERVED_BUILD,
    Path,
    ROOT,
    VERIFY,
    argparse,
    copy,
    fixture,
    hashlib,
    json,
    os,
    patch,
    shutil,
    subprocess,
    sys,
    tempfile,
    unittest,
    zipfile,
)


class ProtocolWrapperTest(unittest.TestCase):
    def test_catalog_is_only_5302(self):
        task = json.loads((ROOT / "scripts/preview/host-validation-tasks.json").read_text())[
            "tasks"
        ]["model-import-3d"]
        # The derived matrix is a build product; reviewed-releases.json is its
        # reviewed authority and needs neither generation nor a host.
        releases = json.loads((ROOT / "compatibility/cubism/reviewed-releases.json").read_text())[
            "releases"
        ]
        expected = [r["version"].replace(".", "") for r in releases]
        self.assertEqual(expected, task["versions"])
        self.assertEqual({"host-slot": 1}, task["resources"])
        self.assertEqual(["{version}", "{runLabel}"], task["arguments"])

    def test_wrapper_rejects_overrides_before_any_runner(self):
        wrapper = ROOT / "scripts/preview/run-model-import-3d-host-validation.sh"
        for args in (
            ["9999", "test"],
            ["5302", "../test"],
            ["5302", "test", "--version", "5303"],
            ["5302", "test", "--fixture-host", "/tmp/other"],
            ["5302", "test", "--prepare-dir"],
        ):
            result = subprocess.run(["bash", str(wrapper), *args], capture_output=True)
            self.assertEqual(2, result.returncode, result.stderr)

    def test_wrapper_exit_diagnostic_env_gate(self):
        wrapper = ROOT / "scripts/preview/run-model-import-3d-host-validation.sh"
        with tempfile.TemporaryDirectory() as temp:
            temp = Path(temp)
            fixture = temp / "fixture.cmo3"
            fixture.write_bytes(b"fixture")
            cmo3 = temp / "saved.cmo3"
            cmo3.write_bytes(b"cmo3")
            base_env = dict(
                os.environ,
                TURBOISM_ENV_FILE=str(temp / "missing.env"),
                TURBOISM_HOST_VALIDATION_FIXTURE_5302=str(fixture),
                TURBOISM_MI3D_BUILD_RUN=str(temp / "build-run"),
                TURBOISM_MI3D_REOPEN_CMO3=str(cmo3),
            )
            base_env.pop("TURBOISM_MI3D_EXIT_DIAGNOSTIC", None)
            for label, env_extra in (
                ("bad-value-yes", {"TURBOISM_MI3D_EXIT_DIAGNOSTIC": "yes"}),
                ("bad-value-0", {"TURBOISM_MI3D_EXIT_DIAGNOSTIC": "0"}),
                ("normal-mode", {"TURBOISM_MI3D_EXIT_DIAGNOSTIC": "1"}),
            ):
                env = dict(base_env, **env_extra)
                env.pop("TURBOISM_MI3D_MODE", None)
                result = subprocess.run(
                    ["bash", str(wrapper), "5302", "test", "--dry-run"],
                    env=env,
                    capture_output=True,
                    text=True,
                )
                self.assertEqual(2, result.returncode, f"{label}: {result.stderr}")
            for mode in (
                "persistence-save",
                "persistence-reopen",
                "cube-persistence-save",
                "cube-persistence-reopen",
            ):
                env = dict(base_env, TURBOISM_MI3D_MODE=mode, TURBOISM_MI3D_EXIT_DIAGNOSTIC="1")
                result = subprocess.run(
                    ["bash", str(wrapper), "5302", "test", "--dry-run"],
                    env=env,
                    capture_output=True,
                    text=True,
                )
                self.assertNotEqual(
                    2,
                    result.returncode,
                    f"{mode} accepted path must not be rejected: {result.stderr}",
                )
            env = dict(
                base_env, TURBOISM_MI3D_MODE="persistence-save", TURBOISM_MI3D_EXIT_DIAGNOSTIC="1"
            )
            env.pop("TURBOISM_MI3D_REOPEN_CMO3", None)
            result = subprocess.run(
                ["bash", str(wrapper), "5302", "test", "--dry-run"],
                env=env,
                capture_output=True,
                text=True,
            )
            self.assertNotEqual(2, result.returncode, result.stderr)

    @unittest.skipUnless(
        HAS_PRESERVED_BUILD, "set TURBOISM_MI3D_BUILD_RUN to an authorized preserved build run"
    )
    def test_wrapper_exit_diagnostic_forwarded_on_persistence_leg(self):
        run_dir = PRESERVED_BUILD
        wrapper = ROOT / "scripts/preview/run-model-import-3d-host-validation.sh"
        with tempfile.TemporaryDirectory() as temp:
            temp = Path(temp)
            fixture = temp / "fixture.cmo3"
            fixture.write_bytes(b"fixture")
            env = dict(
                os.environ,
                TURBOISM_ENV_FILE=str(temp / "missing.env"),
                TURBOISM_HOST_VALIDATION_FIXTURE_5302=str(fixture),
                TURBOISM_HOST_VALIDATION_GOLDEN_PREFIX=str(temp / "golden"),
                TURBOISM_HOST_VALIDATION_HOST_ROOT=str(temp / "host"),
                TURBOISM_HOST_VALIDATION_PROTON_RUNNER=str(temp / "proton"),
                TURBOISM_MI3D_BUILD_RUN=str(run_dir),
                TURBOISM_MI3D_MODE="persistence-save",
                TURBOISM_MI3D_EXIT_DIAGNOSTIC="1",
            )
            result = subprocess.run(
                ["bash", str(wrapper), "5302", "test", "--dry-run"],
                env=env,
                capture_output=True,
                text=True,
            )
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn("windowsEnvironmentCount=1\n", result.stdout)
            self.assertIn("windowsEnvironment.0=TURBOISM_MI3D_EXIT_DIAGNOSTIC=1\n", result.stdout)
            self.assertIn("jvmOption.", result.stdout)
            self.assertIn("-Dturboism.validation.mi3d.persistenceSave=true", result.stdout)

    def test_build_output_old_traversal_symlink_refused(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            out = root / "build/model-import-3d-host"
            out.mkdir(parents=True)
            (out / "old").mkdir()
            sentinel = out / "old/sentinel"
            sentinel.write_bytes(b"preserve")
            (out / "link").symlink_to(out / "old", target_is_directory=True)
            (out / "dangling").symlink_to(out / "absent", target_is_directory=True)
            with patch.object(BUILD, "ROOT", root):
                for name in ("old", "../old", "link", "dangling"):
                    with self.subTest(name=name), self.assertRaises(ValueError):
                        BUILD.build(
                            argparse.Namespace(
                                run=name, sdk="/no/sdk", agent="/no/agent", dry_run=False
                            )
                        )
            self.assertEqual(b"preserve", sentinel.read_bytes())

    def test_build_dry_run_no_writes(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            sdk = root / "build/sdk.jar"
            sdk.parent.mkdir()
            sdk.write_bytes(b"synthetic SDK")
            agent = root / "build/agent.jar"
            agent.write_bytes(b"synthetic agent")
            plugin = root / "build/plugin.jar"
            plugin.write_bytes(b"synthetic plugin")
            for name in BUILD.PLUGIN_ENGINE_SOURCES:
                p = root / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("synthetic")
            relative = Path("validation/model-import-3d-host-probe")
            for name in (
                "native-src/Test.java",
                "native-test/Test.java",
                "packaging-test/Test.java",
                "build-host.py",
                "verify-host.py",
                "verify-evaluation.py",
                "verify-order.py",
                "verify-morph.py",
                "verify-morph-order.py",
                "verify-image-binding.py",
                "verify-pixel-sampling.py",
                "verify-persistence-pair.py",
                "verify-atlas-persistence.py",
                "test-atlas-persistence.py",
                "verify-shape-import.py",
                "verify-joint-pose.py",
                "verify-warp-authoring.py",
                "verify-source-warp-candidate.py",
                "verify-cube-geometry.py",
                "verify-cube-render.py",
                "verify-whole-import.py",
                "README.md",
            ):
                p = root / relative / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("synthetic")
            for name in (
                "plugins/model-import-3d/src/test/java/dev/turboism/plugin/modelimport3d/PlanarImportTest.java",
                "plugins/model-import-3d/src/test/java/dev/turboism/plugin/modelimport3d/EmbeddedTextureTest.java",
                "scripts/preview/run-model-import-3d-host-validation.sh",
                "scripts/preview/host-validation-tasks.json",
                "scripts/test/test_model_import_3d_host_validation.py",
                "scripts/test/test_model_import_3d_evaluation.py",
                "scripts/test/test_model_import_3d_order.py",
                "scripts/test/test_model_import_3d_morph.py",
                "scripts/test/test_model_import_3d_morph_order.py",
                "scripts/test/test_model_import_3d_image_binding.py",
                "scripts/test/test_model_import_3d_pixel_sampling.py",
                "scripts/test/test_model_import_3d_persistence.py",
                "scripts/test/test_model_import_3d_shape_import.py",
                "scripts/test/test_model_import_3d_joint_pose.py",
                "scripts/test/test_model_import_3d_cube_geometry.py",
                "scripts/test/test_model_import_3d_cube_render.py",
                "scripts/test/test_model_import_3d_whole_import.py",
            ):
                p = root / name
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text("synthetic")
            before = sorted(str(p.relative_to(root)) for p in root.rglob("*"))
            with patch.object(BUILD, "ROOT", root), patch("builtins.print"):
                BUILD.build(
                    argparse.Namespace(
                        run="dry", sdk=str(sdk), agent=str(agent), plugin=str(plugin), dry_run=True
                    )
                )
            self.assertEqual(before, sorted(str(p.relative_to(root)) for p in root.rglob("*")))

    @unittest.skipUnless(
        HAS_PRESERVED_BUILD, "set TURBOISM_MI3D_BUILD_RUN to an authorized preserved build run"
    )
    def test_build_only_real_run_and_missing_t008_dependency(self):
        # Real build output, not dry-run/mock: verify_build must accept the
        # newest actual PASS run and must reject a copy missing a T008 file.
        host = PRESERVED_BUILD.parent
        real = PRESERVED_BUILD
        self.assertIsNotNone(VERIFY.verify_build(real))
        dropped = "validation/model-import-3d-host-probe/verify-pixel-sampling.py"
        pixel_class = "dev/turboism/plugin/modelimport3d/PixelSamplingProbe.class"

        def mutant_copy():
            # A copied run is a DIFFERENT run directory: b['run'] must be
            # rebound or the copy dies at the build-identity gate before the
            # inventory/T008 gates under test are even reached.
            m = Path(tempfile.mkdtemp(prefix="verify-regression-", dir=host))
            shutil.copytree(real, m, dirs_exist_ok=True)
            build_json_path = m / "provenance/build.json"
            b = json.loads(build_json_path.read_text())
            b["run"] = m.name
            build_json_path.write_text(json.dumps(b))
            return m

        # (a) provenance source file removed with manifest intact: strict
        # set/count gate (the controller's failing check) must reject.
        mutant = mutant_copy()
        try:
            (mutant / "provenance/source" / dropped).unlink()
            with self.assertRaisesRegex(ValueError, "source inventory incomplete"):
                VERIFY.verify_build(mutant)
        finally:
            shutil.rmtree(mutant, ignore_errors=True)

        # (b) T008 manifest entry swapped for a non-T008 file (count still 43,
        # set/hash consistent): explicit T008 source requirement must reject.
        mutant = mutant_copy()
        try:
            manifest_path = mutant / "provenance/source-manifest.json"
            manifest = json.loads(manifest_path.read_text())
            src = mutant / "provenance/source" / dropped
            dummy = "validation/model-import-3d-host-probe/dummy-non-t008.py"
            (mutant / "provenance/source" / dummy).write_bytes(src.read_bytes())
            manifest[dummy] = manifest.pop(dropped)
            src.unlink()
            manifest_path.write_text(json.dumps(manifest))
            build_json_path = mutant / "provenance/build.json"
            b = json.loads(build_json_path.read_text())
            b["sourceManifestSha256"] = hashlib.sha256(manifest_path.read_bytes()).hexdigest()
            build_json_path.write_text(json.dumps(b))
            # The exact Warp inventory rejects substituted sources before the legacy T008 gate.
            rejection = (
                "warp source inventory missing/extra"
                if b.get("sourceInventoryVersion")
                else "T008 source missing"
            )
            with self.assertRaisesRegex(ValueError, rejection):
                VERIFY.verify_build(mutant)
        finally:
            shutil.rmtree(mutant, ignore_errors=True)

        # (c) probe JAR without PixelSamplingProbe.class must be rejected at the
        # T008 class gate: the packaging hash/class-inventory precedents are
        # re-attested so the refusal is attributable, not an earlier hash miss.
        mutant = mutant_copy()
        try:
            jar = mutant / "bundle/plugins/model-import-3d-host-probe.jar"
            with zipfile.ZipFile(jar) as zin:
                keep = {
                    e.filename: zin.read(e.filename)
                    for e in zin.infolist()
                    if e.filename != pixel_class
                }
            self.assertNotIn(pixel_class, keep)
            jar.unlink()
            with zipfile.ZipFile(jar, "w") as out:
                for name, data in keep.items():
                    out.writestr(name, data)
            build_json_path = mutant / "provenance/build.json"
            b = json.loads(build_json_path.read_text())
            b["probeSha256"] = hashlib.sha256(jar.read_bytes()).hexdigest()
            b["classes"] = {
                n: hashlib.sha256(d).hexdigest() for n, d in keep.items() if n.endswith(".class")
            }
            build_json_path.write_text(json.dumps(b))
            terminal_path = mutant / "terminal.json"
            t = json.loads(terminal_path.read_text())
            t["probeSha256"] = b["probeSha256"]
            terminal_path.write_text(json.dumps(t))
            with self.assertRaisesRegex(ValueError, "T008 class missing"):
                VERIFY.verify_build(mutant)
        finally:
            shutil.rmtree(mutant, ignore_errors=True)

    def test_final_lifecycle_positive_and_mutations(self):
        identity = {
            "jobId": "job",
            "attemptId": "attempt",
            "runId": "synthetic",
            "preparedDigest": "digest",
        }
        binding = {
            "cgroupPath": "/synthetic.scope",
            "cgroupDevice": 1,
            "cgroupInode": 2,
            "bootId": "boot",
        }
        kernel = {
            **binding,
            "originalCgroupBound": True,
            "errors": [],
            "processTimedOut": False,
            "processReturncode": 0,
            "finalReading": {"kind": "same", "populated": 0},
        }
        artifacts = [{"sourceSha256": s, "stagedSha256": s} for s in ("agent-hash", "probe-hash")]
        checks = {
            "goldenJarSha256": VERIFY.JAR_SHA,
            "clonedJarSha256": VERIFY.JAR_SHA,
            "goldenBatSha256": "bat",
            "clonedBatSha256": "bat",
            "fixtureSourceSha256": "fixture",
            "fixtureCopySha256": "fixture",
            "stagedArtifacts": artifacts,
            "terminalResult": {"passed": True},
        }
        life = {
            "schemaVersion": 1,
            **identity,
            "finalizedBy": "contained-supervisor",
            "terminalState": "succeeded",
            "validationStatus": "PASS",
            "cleanup": "safe",
            "identityVerified": True,
            "fixtureUnchanged": True,
            "normalExit": True,
            "runnerExitCode": 0,
            "containment": {
                "schemaVersion": 1,
                **identity,
                **binding,
                "cleanup": "safe",
                "scopeUnit": "synthetic.scope",
                "kernelProof": kernel,
            },
            "details": {
                "taskOwnedCleanup": True,
                "validationComplete": True,
                "postContainmentChecks": checks,
                "goldenBatBeforeSha256": "bat",
                "clonedBatBeforeSha256": "bat",
                "sourceFixtureBeforeSha256": "fixture",
                "fixtureBeforeSha256": "fixture",
            },
        }
        build = {"agentSha256": "agent-hash", "probeSha256": "probe-hash"}
        VERIFY.verify_lifecycle(life, "synthetic", build)
        changes = [
            lambda doc: doc.__setitem__("finalizedBy", "runner"),
            lambda doc: doc.__setitem__("normalExit", False),
            lambda doc: doc["containment"].__setitem__("jobId", "other"),
            lambda doc: doc["containment"]["kernelProof"]["finalReading"].__setitem__(
                "populated", 1
            ),
            lambda doc: doc["details"]["postContainmentChecks"].__setitem__(
                "clonedJarSha256", "wrong"
            ),
            lambda doc: doc["details"]["postContainmentChecks"].__setitem__(
                "fixtureCopySha256", "changed"
            ),
            lambda doc: doc["details"]["postContainmentChecks"].__setitem__("stagedArtifacts", []),
        ]
        for mutation in changes:
            value = copy.deepcopy(life)
            mutation(value)
            with self.assertRaises(ValueError):
                VERIFY.verify_lifecycle(value, "synthetic", build)

    def test_prepared_inputs_freeze_probe_agent_and_provenance(self):
        sys.path.insert(0, str(ROOT / "scripts/preview"))
        import host_validation_queue as queue

        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            store = queue.Store(root / "queue")
            prepared = queue.PreparedStore(store)
            agent = root / "agent.jar"
            agent.write_bytes(b"synthetic agent, never executed")
            probe = root / "probe.jar"
            probe.write_bytes(b"synthetic probe, never executed")
            evidence = root / "provenance"
            evidence.mkdir()
            sdk = evidence / "sdk.jar"
            sdk.write_bytes(b"synthetic sdk")
            manifest = evidence / "source-manifest.json"
            manifest.write_text('{"source":"synthetic"}')
            request = {
                "schemaVersion": 1,
                "environment": {},
                "argv": [
                    "--name",
                    "model-import-3d-n2",
                    "--version",
                    "5302",
                    "--agent",
                    str(agent),
                    "--plugin",
                    str(probe) + ":model-import-3d-host-probe.jar",
                    "--home-dir",
                    str(evidence) + ":state/mi3d-n2-build",
                    "--require-fixture-unchanged",
                ],
            }
            descriptor = prepared.capture(request, ROOT, "model-import-3d:5302")
            self.assertEqual(3, len(descriptor["sourceInputs"]))
            command = prepared.command(descriptor["digest"], root / "evidence")
            fixed = Path(command[command.index("--home-dir") + 1].split(":", 1)[0])
            sdk.write_bytes(b"changed live SDK")
            probe.write_bytes(b"changed live probe")
            self.assertEqual(b"synthetic sdk", (fixed / "sdk.jar").read_bytes())
            self.assertEqual(descriptor, prepared.load(descriptor["digest"]))
            self.assertEqual([], store.jobs())
