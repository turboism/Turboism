#!/usr/bin/env python3
"""Unit tests for scripts/dev/cubism_validation_inventory.py reconciliation."""

from __future__ import annotations

import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts" / "dev"))
import cubism_validation_inventory as inventory  # noqa: E402


class CubismValidationInventoryTest(unittest.TestCase):
    def test_reconcile_excludes_shared_runner_and_classifies_remaining_scripts(self) -> None:
        reconciliation = inventory.reconcile_unregistered_scripts(ROOT)
        self.assertEqual(
            ["scripts/preview/run-cubism-host-validation.sh"],
            reconciliation["excludedSharedRunners"],
        )
        classified_paths = [entry["path"] for entry in reconciliation["classified"]]
        self.assertEqual(
            [
                "scripts/preview/run-atlas-image-shadow-host-validation.sh",
                "scripts/preview/run-incremental-undo-host-validation.sh",
            ],
            classified_paths,
        )
        self.assertEqual([], reconciliation["unclassified"])

    def test_verification_table_matches_generated_reconciliation(self) -> None:
        exit_code = inventory.main(["--check-table", "--root", str(ROOT)])
        self.assertEqual(0, exit_code)

        table_text = (
            ROOT / "validation" / "cubism-version-matrix" / "verification-table.md"
        ).read_text(encoding="utf-8")
        self.assertNotIn("7d7de1de4", table_text)
        self.assertNotIn("run-fx-host-validation.sh", table_text)
        self.assertIn("| 5.3.05 |", table_text)
        self.assertIn("scripts/preview/run-cubism-host-validation.sh", table_text)
        self.assertIn("scripts/preview/run-atlas-image-shadow-host-validation.sh", table_text)
        self.assertIn("scripts/preview/run-incremental-undo-host-validation.sh", table_text)

    def test_reconcile_flags_new_unclassified_script(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            temp_root = Path(tmp)
            preview = temp_root / "scripts" / "preview"
            preview.mkdir(parents=True)
            shutil.copy(
                ROOT / "scripts" / "preview" / "host-validation-tasks.json",
                preview / "host-validation-tasks.json",
            )
            (preview / "run-cubism-host-validation.sh").write_text(
                "#!/usr/bin/env bash\n", encoding="utf-8"
            )
            (preview / "run-atlas-image-shadow-host-validation.sh").write_text(
                "#!/usr/bin/env bash\n", encoding="utf-8"
            )
            (preview / "run-incremental-undo-host-validation.sh").write_text(
                "#!/usr/bin/env bash\n", encoding="utf-8"
            )
            (preview / "run-brand-new-untracked-host-validation.sh").write_text(
                "#!/usr/bin/env bash\n", encoding="utf-8"
            )

            reconciliation = inventory.reconcile_unregistered_scripts(temp_root)
            self.assertEqual(
                ["scripts/preview/run-brand-new-untracked-host-validation.sh"],
                reconciliation["unclassified"],
            )

            # Verify --check-table fails when an unclassified script exists.
            (temp_root / "compatibility" / "cubism").mkdir(parents=True)
            shutil.copy(
                ROOT / "compatibility" / "cubism" / "reviewed-releases.json",
                temp_root / "compatibility" / "cubism" / "reviewed-releases.json",
            )
            (temp_root / "build" / "generated" / "verification").mkdir(parents=True)
            service_path = (
                temp_root / "sdk/src/main/java/dev/turboism/sdk/plugin/PluginService.java"
            )
            service_path.parent.mkdir(parents=True)
            service_path.write_text("public enum PluginService {}\n", encoding="utf-8")
            (temp_root / "plugins").mkdir()
            out_dir = temp_root / "validation" / "cubism-version-matrix"
            out_dir.mkdir(parents=True)
            (out_dir / "verification-table.md").write_text("stale\n", encoding="utf-8")

            exit_code = inventory.main(
                ["--check-table", "--root", str(temp_root), "--output", str(out_dir)]
            )
            self.assertEqual(1, exit_code)

    def test_build_repository_ledger_tracks_all_reviewed_releases(self) -> None:
        ledger = inventory.build_repository_ledger(ROOT, baseline_revision="testrev00")
        reviewed = json.loads(
            (ROOT / "compatibility" / "cubism" / "reviewed-releases.json").read_text(
                encoding="utf-8"
            )
        )["releases"]
        self.assertEqual(
            [entry["version"] for entry in reviewed],
            [entry["version"] for entry in ledger["versions"]],
        )
        self.assertEqual("testrev00", ledger["baselineRevision"])

    def test_plugin_catalog_parity_passes_for_repo(self) -> None:
        findings = inventory.check_plugin_catalog_parity(ROOT)
        self.assertEqual([], findings)

    def test_plugin_catalog_parity_fails_on_unmapped_and_stale_plugins(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            temp_root = Path(tmp)
            plugin_manifest = (
                temp_root
                / "plugins"
                / "alpha"
                / "src"
                / "main"
                / "resources"
                / "META-INF"
                / "turboism"
                / "plugin.json"
            )
            plugin_manifest.parent.mkdir(parents=True)
            plugin_manifest.write_text('{"id": "dev.turboism.plugin.alpha"}\n', encoding="utf-8")

            preview = temp_root / "scripts" / "preview"
            preview.mkdir(parents=True)
            (preview / "host-validation-tasks.json").write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "tasks": {
                            "stale-task": {
                                "plugin": "deleted-plugin",
                                "command": "scripts/preview/run-stale.sh",
                            },
                        },
                    }
                ),
                encoding="utf-8",
            )
            constants_dir = temp_root / "scripts" / "compat_matrix"
            constants_dir.mkdir(parents=True)
            (constants_dir / "constants.py").write_text(
                'TASK_PLUGIN_ALIASES = {"stale-task": "deleted-plugin"}\n',
                encoding="utf-8",
            )

            findings = inventory.check_plugin_catalog_parity(temp_root)
            self.assertTrue(
                any("plugins/alpha" in msg for msg in findings),
                findings,
            )
            self.assertTrue(
                any("deleted-plugin" in msg for msg in findings),
                findings,
            )
            self.assertGreaterEqual(len(findings), 2)


if __name__ == "__main__":
    unittest.main()
