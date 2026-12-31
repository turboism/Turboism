"""Host validation queue test cases."""

from __future__ import annotations

import json
import sys
from pathlib import Path
from unittest import mock

from host_validation_queue_tests.common import (
    REPO_ROOT,
    queue,
)
from host_validation_queue_tests.prepared_store_base import _PreparedStoreBase


class PreparedStoreCoreTest(_PreparedStoreBase):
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

    def test_edit_protocol_client_accepts_every_manifest_variant(self):
        """Every declared edit-protocol variant must pass dependency admission:
        the queue froze rep-r1 specs because the reviewer only knew the bare spec."""
        manifest_path = REPO_ROOT / "scripts/preview/host-validation-tasks.json"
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
