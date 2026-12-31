"""Host validation queue test cases."""

from __future__ import annotations

import json
import multiprocessing
import os
import subprocess
import sys
from pathlib import Path
from unittest import mock

from host_validation_queue_tests.common import (
    PREVIEW_DIR,
    queue,
    worker_process,
)
from host_validation_queue_tests.prepared_store_base import _PreparedStoreBase


class PreparedStoreSnapshotTest(_PreparedStoreBase):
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
        tools = PREVIEW_DIR
        for name in (
            "run-cubism-host-validation.sh",
            "host-validation-env.sh",
            "host-validation-transport.sh",
            "archive-cubism-host-evidence.sh",
            "fps-resize-driver.sh",
            "host_validation.py",
            "host_validation_queue.py",
            "host_validation_retention.py",
            "host_validation_retention_archive.py",
            "host_validation_static_gates.py",
            "host_validation_fixtures.py",
            "reviewed_host_artifacts.py",
            "host_validation_containment.py",
            "host_validation_containment_windows.py",
            "host_validation_evidence.py",
        ):
            queue.copy_verified(tools / name, self.preview / name)
        reviewed_relative = "compatibility/cubism/reviewed-releases.json"
        queue.copy_verified(tools.parents[1] / reviewed_relative, self.source / reviewed_relative)
        hvq_preview = self.preview / "hvq"
        hvq_preview.mkdir(parents=True, exist_ok=True)
        for py_file in sorted((tools / "hvq").glob("*.py")):
            queue.copy_verified(py_file, hvq_preview / py_file.name)
        lib_preview = self.preview / "lib"
        lib_preview.mkdir(parents=True, exist_ok=True)
        for sh_file in sorted((tools / "lib").glob("*.sh")):
            queue.copy_verified(sh_file, lib_preview / sh_file.name)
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
