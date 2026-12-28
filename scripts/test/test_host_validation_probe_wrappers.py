#!/usr/bin/env python3
"""Pin the argv the four shared-recorder probe wrappers hand to the generic Runner.

A wrapper that drops --require-assertions or a failure line re-opens the path where an
empty, blocked or skipped probe run passes the Runner's first screen. The wrappers run
here against a stub Runner that prints its argv, so no host, SDK jar or network is used.
"""

import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
PREVIEW = ROOT / "scripts/preview"
sys.path.insert(0, str(PREVIEW))
from hvq.snapshot import BOOLEAN_FLAGS

# task -> (result file the probe writes, terminal key).
CONTRACT = {
    "animation-timeline": ("state/animation-timeline-validation-result.properties", "terminal"),
    "atlas-polygon": ("state/atlas-polygon-validation-result.properties", "status"),
    "clipmask-viewer": ("state/clipmask-viewer-validation-result.properties", "status"),
    "cubism5-art-path": (
        "state/dev.turboism.validation.cubism5-art-path/result.properties",
        "status",
    ),
    "cubism5-deform-path": (
        "state/dev.turboism.validation.cubism5-deform-path/result.properties",
        "status",
    ),
    "cubism5-moc-metadata-export": (
        "state/dev.turboism.validation.cubism5-moc-metadata-export/result.properties",
        "status",
    ),
    "cubism5-modeling-extensions": (
        "state/dev.turboism.validation.cubism5-modeling-extensions/result.properties",
        "status",
    ),
    "mirror-relation": (
        "state/dev.turboism.validation.mirror-relation/result.properties",
        "status",
    ),
    "modeling-guide": ("state/dev.turboism.validation.modeling-guide/result.properties", "status"),
    "parameter-batch-transfer": (
        "state/parameter-batch-transfer-validation-result.properties",
        "status",
    ),
    "parameter-lock": ("state/dev.turboism.validation.parameter-lock/result.properties", "status"),
    "parameter-sync": ("state/dev.turboism.validation.parameter-sync/result.properties", "status"),
    "paste-in-place": ("state/dev.turboism.validation.paste-in-place/result.properties", "status"),
    "scene-palette-enhancer": (
        "state/dev.turboism.validation.scene-palette-enhancer/result.properties",
        "status",
    ),
}
LEGACY_CONTRACT = {
    "acp": "state/acp-host-validation.properties",
    "edit-protocol": "state/edit-protocol-host-validation-result.properties",
    "fps": "state/dev.turboism.validation.fps/result.txt",
}
BLOCKING = ("FAIL", "BLOCKED", "SKIPPED")


def admitted_version(task: str) -> str:
    manifest = json.loads((PREVIEW / "host-validation-tasks.json").read_text(encoding="utf-8"))
    return manifest["tasks"][task]["versions"][-1]


class WrapperArgvTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.repo = Path(cls.temp.name)
        preview = cls.repo / "scripts/preview"
        preview.mkdir(parents=True)
        for name in (
            "host-validation-env.sh",
            "host-validation-tasks.json",
            "run-host-validation-task.sh",
            "host_validation_dispatch.py",
        ):
            shutil.copy(PREVIEW / name, preview / name)
        for task in (*CONTRACT, *LEGACY_CONTRACT):
            shutil.copy(PREVIEW / f"run-{task}-host-validation.sh", preview)
        shutil.copy(PREVIEW / "run-plugin-smoke-host-validation.sh", preview)
        shutil.copy(PREVIEW / "run-physics-editor-host-validation.sh", preview)
        for plugin_dir in (
            "artmesh-mirror",
            "palette-flyout",
            "project-inspector",
            "physics-editor-group-batch",
            "physics-gif-recorder",
            "physics-runtime-parameter-monitor",
        ):
            descriptor_rel = (
                Path("plugins") / plugin_dir / "src/main/resources/META-INF/turboism/plugin.json"
            )
            dest = cls.repo / descriptor_rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(ROOT / descriptor_rel, dest)
        dev = cls.repo / "scripts/dev"
        dev.mkdir(parents=True)
        for name in ("worktree-id.sh", "worktree-id-lib.sh"):
            shutil.copy(ROOT / "scripts/dev" / name, dev / name)
        stub = preview / "run-cubism-host-validation.sh"
        stub.write_text('#!/usr/bin/env bash\nprintf "%s\\n" "$@"\n', encoding="utf-8")
        # Only the stub Runner runs; these dependencies satisfy wrapper preflight checks.
        shutil.copy(PREVIEW / "fps-resize-driver.sh", preview)
        seed = (
            cls.repo / f"testing/host-validation/acp/settings-{admitted_version('acp')}.properties"
        )
        seed.parent.mkdir(parents=True)
        seed.write_text("# synthetic seed\n", encoding="utf-8")
        build = cls.repo / "build"
        for path in (
            build / "preview/wrap/turboism-agent.jar",
            build / "worktree/wrap/atlas-dalsoo-polygon/libs/atlas-dalsoo-polygon-1.jar",
            build / "atlas-polygon-validation-exerciser.jar",
            build / "fps-host-validation-exerciser.jar",
            build / "worktree/wrap/paste-in-place/libs/paste-in-place-1.jar",
            build / "paste-in-place-host-validation-probe.jar",
            build / "worktree/wrap/mirror-relation/libs/mirror-relation-1.jar",
            build / "mirror-relation-host-validation-probe.jar",
            build / "worktree/wrap/modeling-guide/libs/modeling-guide-1.jar",
            build / "modeling-guide-validation-exerciser.jar",
            build / "worktree/wrap/parameter-lock/libs/parameter-lock-1.jar",
            build / "parameter-lock-validation-exerciser.jar",
            build
            / "worktree/wrap/physics-editor-group-batch/libs/physics-editor-group-batch-1.jar",
            build / "worktree/wrap/physics-gif-recorder/libs/physics-gif-recorder-1.jar",
            build
            / "worktree/wrap/physics-runtime-parameter-monitor/libs/physics-runtime-parameter-monitor-1.jar",
            build / "physics-editor-host-validation-probe.jar",
            build / "cubism5-art-path-host-validation-probe.jar",
            build / "cubism5-deform-path-host-validation-probe.jar",
            build / "cubism5-moc-metadata-export-host-validation-probe.jar",
            build / "cubism5-modeling-extensions-host-validation-probe.jar",
            build / "worktree/wrap/parameter-sync/libs/parameter-sync-1.jar",
            build / "parameter-sync-host-validation-probe.jar",
            build / "worktree/wrap/scene-palette-enhancer/libs/scene-palette-enhancer-1.jar",
            build / "scene-palette-enhancer-validation-exerciser.jar",
            build / "worktree/wrap/artmesh-mirror/libs/artmesh-mirror-1.jar",
            build / "worktree/wrap/palette-flyout/libs/palette-flyout-1.jar",
            build / "worktree/wrap/project-inspector/libs/project-inspector-1.jar",
            build / "plugin-smoke-host-validation-probe.jar",
        ):
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"stub")

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def argv(self, task: str) -> list[str]:
        version = admitted_version(task)
        env = {key: value for key, value in os.environ.items() if not key.startswith("TURBOISM_")}
        env.update(
            {
                "TURBOISM_WORKTREE_ID": "wrap",
                f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}": str(self.repo / "fixture.cmo3"),
                f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}_SHA256": "0" * 64,
            }
        )
        result = subprocess.run(
            [
                "bash",
                str(self.repo / f"scripts/preview/run-{task}-host-validation.sh"),
                version,
                "r1",
            ],
            env=env,
            text=True,
            capture_output=True,
            check=False,
        )
        self.assertEqual(0, result.returncode, result.stderr)
        return result.stdout.splitlines()

    @staticmethod
    def values(argv: list[str], flag: str) -> list[str]:
        return [argv[index + 1] for index, token in enumerate(argv[:-1]) if token == flag]

    def test_require_assertions_is_a_boolean_flag_the_gate_can_read(self):
        # layout() in the evidence gate treats flags outside BOOLEAN_FLAGS as taking a value
        # and would swallow the next argument.
        self.assertIn("--require-assertions", BOOLEAN_FLAGS)

    def test_every_wrapper_requires_assertions_and_fails_closed(self):
        for task, (result_file, key) in CONTRACT.items():
            with self.subTest(task=task):
                argv = self.argv(task)
                self.assertEqual(1, argv.count("--require-assertions"))
                self.assertEqual([result_file], self.values(argv, "--result-file"))
                self.assertEqual([f"{key}=PASS"], self.values(argv, "--result-pass-line"))
                self.assertEqual(
                    sorted(f"{key}={status}" for status in BLOCKING),
                    sorted(self.values(argv, "--result-fail-line")),
                )

    def test_legacy_wrappers_keep_the_count_free_result_contract(self):
        for task, result_file in LEGACY_CONTRACT.items():
            with self.subTest(task=task):
                argv = self.argv(task)
                self.assertNotIn("--require-assertions", argv)
                self.assertEqual([result_file], self.values(argv, "--result-file"))
                self.assertEqual(["status=PASS"], self.values(argv, "--result-pass-line"))
                self.assertEqual(["status=FAIL"], self.values(argv, "--result-fail-line"))

    def test_require_assertions_never_swallows_the_next_option(self):
        # The Runner reads --require-assertions as a bare flag; a value after it would shift
        # every later option.
        for task in CONTRACT:
            with self.subTest(task=task):
                argv = self.argv(task)
                self.assertIn("--require-assertions", argv)
                following = argv[argv.index("--require-assertions") + 1]
                self.assertTrue(following.startswith("--"), following)

    def test_failure_markers_cover_blocked_and_skipped_runs(self):
        for task in CONTRACT:
            with self.subTest(task=task):
                markers = self.values(self.argv(task), "--failure-marker")
                for status in BLOCKING:
                    self.assertTrue(
                        any(marker.endswith(f"status={status}") for marker in markers),
                        f"{task}: no failure marker for status={status}",
                    )

    def test_plugin_smoke_wrapper_resolves_plugin_descriptor_and_fails_closed(self):
        cases = (
            ("artmesh-mirror", "dev.turboism.plugin.artmesh-mirror", "none"),
            ("palette-flyout", "dev.turboism.plugin.paletteflyout", "embedded"),
            ("project-inspector", "dev.turboism.plugin.project-inspector", "swing"),
        )
        for plugin_dir, expected_id, expected_ui in cases:
            with self.subTest(plugin=plugin_dir):
                version = admitted_version(plugin_dir)
                env = {
                    key: value
                    for key, value in os.environ.items()
                    if not key.startswith("TURBOISM_")
                }
                env.update(
                    {
                        "TURBOISM_WORKTREE_ID": "wrap",
                        f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}": str(
                            self.repo / "fixture.cmo3"
                        ),
                        f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}_SHA256": "0" * 64,
                    }
                )
                result = subprocess.run(
                    [
                        "bash",
                        str(self.repo / "scripts/preview/run-plugin-smoke-host-validation.sh"),
                        plugin_dir,
                        version,
                        "r1",
                    ],
                    env=env,
                    text=True,
                    capture_output=True,
                    check=False,
                )
                self.assertEqual(0, result.returncode, result.stderr)
                argv = result.stdout.splitlines()
                self.assertEqual(1, argv.count("--require-assertions"))
                self.assertEqual(
                    ["state/dev.turboism.validation.plugin-smoke/result.properties"],
                    self.values(argv, "--result-file"),
                )
                self.assertEqual(["status=PASS"], self.values(argv, "--result-pass-line"))
                self.assertEqual(
                    sorted(f"status={status}" for status in BLOCKING),
                    sorted(self.values(argv, "--result-fail-line")),
                )
                jvm_opts = self.values(argv, "--jvm-option")
                self.assertIn(f"-Dturboism.validation.smoke.pluginId={expected_id}", jvm_opts)
                self.assertIn(f"-Dturboism.validation.smoke.pluginDir={plugin_dir}", jvm_opts)
                self.assertIn(f"-Dturboism.validation.smoke.uiMode={expected_ui}", jvm_opts)
                ready_markers = self.values(argv, "--ready-marker")
                self.assertIn("PLUGIN_SMOKE_PROBE_READY", ready_markers)
                self.assertIn(f"[{expected_id}] Plugin lifecycle: load succeeded", ready_markers)
                self.assertIn("Plugin load complete", ready_markers)
                markers = self.values(argv, "--failure-marker")
                for status in BLOCKING:
                    self.assertTrue(any(marker.endswith(f"status={status}") for marker in markers))

    def test_physics_editor_wrapper_resolves_split_physics_plugins_and_fails_closed(self):
        cases = (
            ("physics-editor-group-batch", "dev.turboism.plugin.physics-editor-group-batch"),
            ("physics-gif-recorder", "dev.turboism.plugin.physics-gif-recorder"),
            (
                "physics-runtime-parameter-monitor",
                "dev.turboism.plugin.physics-runtime-parameter-monitor",
            ),
        )
        for plugin_dir, expected_id in cases:
            with self.subTest(plugin=plugin_dir):
                version = admitted_version(plugin_dir)
                env = {
                    key: value
                    for key, value in os.environ.items()
                    if not key.startswith("TURBOISM_")
                }
                env.update(
                    {
                        "TURBOISM_WORKTREE_ID": "wrap",
                        f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}": str(
                            self.repo / "fixture.cmo3"
                        ),
                        f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}_SHA256": "0" * 64,
                    }
                )
                result = subprocess.run(
                    [
                        "bash",
                        str(self.repo / "scripts/preview/run-physics-editor-host-validation.sh"),
                        plugin_dir,
                        version,
                        "r1",
                    ],
                    env=env,
                    text=True,
                    capture_output=True,
                    check=False,
                )
                self.assertEqual(0, result.returncode, result.stderr)
                argv = result.stdout.splitlines()
                self.assertEqual(1, argv.count("--require-assertions"))
                self.assertEqual(
                    ["state/dev.turboism.validation.physics-editor/result.properties"],
                    self.values(argv, "--result-file"),
                )
                self.assertEqual(["status=PASS"], self.values(argv, "--result-pass-line"))
                self.assertEqual(
                    sorted(f"status={status}" for status in BLOCKING),
                    sorted(self.values(argv, "--result-fail-line")),
                )
                jvm_opts = self.values(argv, "--jvm-option")
                self.assertIn(f"-Dturboism.validation.physics.pluginId={expected_id}", jvm_opts)
                self.assertIn(f"-Dturboism.validation.physics.pluginDir={plugin_dir}", jvm_opts)
                ready_markers = self.values(argv, "--ready-marker")
                self.assertIn("PHYSICS_EDITOR_PROBE_READY", ready_markers)
                self.assertIn(f"[{expected_id}] Plugin lifecycle: load succeeded", ready_markers)
                self.assertIn("Plugin load complete", ready_markers)
                markers = self.values(argv, "--failure-marker")
                for status in BLOCKING:
                    self.assertTrue(any(marker.endswith(f"status={status}") for marker in markers))

    def test_manifest_plugin_entries_exist_under_plugins_directory(self):
        manifest = json.loads((PREVIEW / "host-validation-tasks.json").read_text(encoding="utf-8"))
        checked = 0
        for task, config in manifest["tasks"].items():
            plugin = config.get("plugin")
            if plugin is None:
                continue
            checked += 1
            plugin_dir = ROOT / "plugins" / plugin
            self.assertTrue(
                plugin_dir.is_dir(),
                f"host-validation-tasks.json task '{task}' references missing plugin directory: {plugin_dir}",
            )
        self.assertGreater(checked, 0)


if __name__ == "__main__":
    unittest.main()
