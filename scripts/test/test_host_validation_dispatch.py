#!/usr/bin/env python3
"""Unit tests for the declarative host validation dispatcher."""

from __future__ import annotations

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

import host_validation_dispatch as dispatch  # noqa: E402


class TestHostValidationDispatch(unittest.TestCase):
    def setUp(self) -> None:
        self.manifest = json.loads(
            (PREVIEW / "host-validation-tasks.json").read_text(encoding="utf-8")
        )
        self.temp = tempfile.TemporaryDirectory()
        self.repo = Path(self.temp.name)

    def tearDown(self) -> None:
        self.temp.cleanup()

    def _base_env(self, version: str = "5303") -> dict[str, str]:
        return {
            "TURBOISM_WORKTREE_ID": "wt1",
            f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}": "/tmp/fixture.cmo3",
            f"TURBOISM_HOST_VALIDATION_FIXTURE_{version}_SHA256": "a" * 64,
        }

    def test_unknown_task_fails_closed(self) -> None:
        with self.assertRaises(dispatch.DispatchError) as ctx:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "does-not-exist",
                ["5303"],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(2, ctx.exception.exit_code)

    def test_missing_version_reports_usage_with_exit_2(self) -> None:
        with self.assertRaises(dispatch.DispatchError) as ctx:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "theme",
                [],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(2, ctx.exception.exit_code)
        self.assertIn("usage:", str(ctx.exception))

    def test_unadmitted_version_fails_closed(self) -> None:
        with self.assertRaises(dispatch.DispatchError) as ctx:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "theme",
                ["9999"],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(2, ctx.exception.exit_code)
        self.assertIn("unsupported version", str(ctx.exception))

    def test_required_file_missing_exits_with_configured_code(self) -> None:
        with self.assertRaises(dispatch.DispatchError) as ctx:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "backup",
                ["5303"],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(1, ctx.exception.exit_code)
        self.assertIn("previewBundle", str(ctx.exception))

        with self.assertRaises(dispatch.DispatchError) as ctx2:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "startup-suppression",
                ["5303"],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(2, ctx2.exception.exit_code)

    def test_edit_mode_and_run_label_interchangeable(self) -> None:
        argv1 = dispatch.resolve_dispatch_argv(
            self.manifest,
            "edit",
            ["5303", "lock", "r7", "--dry-run"],
            repo_root=self.repo,
            worktree_id="wt1",
            preview_dir=PREVIEW,
            env=self._base_env(),
        )
        argv2 = dispatch.resolve_dispatch_argv(
            self.manifest,
            "edit",
            ["5303", "r7", "lock", "--dry-run"],
            repo_root=self.repo,
            worktree_id="wt1",
            preview_dir=PREVIEW,
            env=self._base_env(),
        )
        self.assertEqual(argv1, argv2)
        self.assertEqual("r7-lock", argv1[argv1.index("--run-label") + 1])
        self.assertIn("-Dturboism.edit.validation.mode=lock", argv1)
        self.assertEqual("--dry-run", argv1[-1])

    def test_plugin_glob_resolution_and_missing_glob_error(self) -> None:
        probe = self.repo / "build/deformer-rename-validation-exerciser.jar"
        probe.parent.mkdir(parents=True, exist_ok=True)
        probe.write_bytes(b"stub")
        with self.assertRaises(dispatch.DispatchError) as ctx:
            dispatch.resolve_dispatch_argv(
                self.manifest,
                "deformer-rename",
                ["5303"],
                repo_root=self.repo,
                worktree_id="wt1",
                preview_dir=PREVIEW,
                env=self._base_env(),
            )
        self.assertEqual(1, ctx.exception.exit_code)

        plugin_dir = self.repo / "build/worktree/wt1/deformer-batch-rename/libs"
        plugin_dir.mkdir(parents=True, exist_ok=True)
        plugin_jar = plugin_dir / "deformer-batch-rename-0.2.0.jar"
        plugin_jar.write_bytes(b"stub")
        argv = dispatch.resolve_dispatch_argv(
            self.manifest,
            "deformer-rename",
            ["5303", "r2"],
            repo_root=self.repo,
            worktree_id="wt1",
            preview_dir=PREVIEW,
            env=self._base_env(),
        )
        self.assertIn(f"{plugin_jar}:deformer-batch-rename.jar", argv)

    def test_clipmask_fixture_override_and_fallback(self) -> None:
        env = self._base_env("5303")
        env["TURBOISM_HOST_VALIDATION_FIXTURE_CLIPMASK"] = "/tmp/clip.cmo3"
        env["TURBOISM_HOST_VALIDATION_FIXTURE_CLIPMASK_SHA256"] = "b" * 64
        argv = dispatch.resolve_dispatch_argv(
            self.manifest,
            "clipmask-viewer",
            ["5303"],
            repo_root=self.repo,
            worktree_id="wt1",
            preview_dir=PREVIEW,
            env=env,
        )
        self.assertEqual("/tmp/clip.cmo3", argv[argv.index("--fixture-remote") + 1])
        self.assertEqual("b" * 64, argv[argv.index("--fixture-sha256") + 1])

    def test_all_declarative_tasks_have_4_line_shim_and_consistent_required_files(self) -> None:
        dispatch_tasks = [
            (tid, task)
            for tid, task in self.manifest["tasks"].items()
            if isinstance(task.get("dispatch"), dict)
        ]
        self.assertGreaterEqual(len(dispatch_tasks), 34)
        for tid, task in dispatch_tasks:
            with self.subTest(task=tid):
                cmd_path = ROOT / task["command"]
                self.assertTrue(cmd_path.is_file(), f"Missing shim {cmd_path}")
                text = cmd_path.read_text(encoding="utf-8")
                self.assertIn("run-host-validation-task.sh", text)
                self.assertIn(f'"{tid}"', text)
                self.assertLessEqual(len(text.splitlines()), 4)

    def test_shell_dispatcher_preserves_exit_code_on_error(self) -> None:
        preview = self.repo / "scripts/preview"
        preview.mkdir(parents=True)
        for name in (
            "host-validation-env.sh",
            "host-validation-tasks.json",
            "run-host-validation-task.sh",
            "host_validation_dispatch.py",
        ):
            shutil.copy(PREVIEW / name, preview / name)
        dev = self.repo / "scripts/dev"
        dev.mkdir(parents=True)
        for name in ("worktree-id.sh", "worktree-id-lib.sh"):
            shutil.copy(ROOT / "scripts/dev" / name, dev / name)
        env = {k: v for k, v in os.environ.items() if not k.startswith("TURBOISM_")}
        env["TURBOISM_WORKTREE_ID"] = "wt1"
        proc = subprocess.run(
            ["bash", str(preview / "run-host-validation-task.sh"), "theme"],
            env=env,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(2, proc.returncode)
        self.assertIn("usage:", proc.stderr)


if __name__ == "__main__":
    unittest.main()
