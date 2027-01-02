#!/usr/bin/env python3
"""Offline contract tests for scripts/preview/campaign_wave_runner.py."""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
PREVIEW = ROOT / "scripts" / "preview"
SCRIPTS = ROOT / "scripts"
for _entry in (str(PREVIEW), str(SCRIPTS)):
    if _entry not in sys.path:
        sys.path.insert(0, _entry)

import campaign_wave_runner as wave
import compat_matrix
import host_validation as scheduler
import sync_campaign_ledger as ledger_sync

PR883_SMOKE_TASKS = frozenset(
    {
        "animation-curve-tools",
        "artmesh-mirror",
        "canvas-breadcrumb-bar",
        "command-palette",
        "cubism-tab-filter",
        "demo",
        "frame-animation-import",
        "geometric-mesh-layout",
        "main-view-ime-lock",
        "model-template-workbench",
        "palette-flyout",
        "palette-label-style",
        "project-inspector",
        "project-work-time",
        "recent-project-board",
        "rotation-chain-ik-fk",
        "shape-paste-workbench",
        "skinning-weight-tools",
        "texture-atlas-stats",
        "viewport-solo-bar",
        "viewport-temp-snapshot-bar",
        "virtual-bone-deformer",
        "warp-row-column-deform",
    }
)

DEDICATED_UNVERIFIED_TASKS = frozenset(
    {
        "atlas-nesting",
        "atlas-folders",
        "deformer-rename",
        "paste-in-place",
        "mirror-relation",
        "physics-editor-group-batch",
        "physics-gif-recorder",
        "physics-runtime-parameter-monitor",
        "physics-step-response-diagnostics",
        "parameter-sync",
        "parameter-lock",
        "scene-palette-enhancer",
        "modeling-guide",
    }
)


class CampaignWaveRunnerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.manifest_path = PREVIEW / "host-validation-tasks.json"
        cls.reviewed_path = ROOT / "compatibility" / "cubism" / "reviewed-releases.json"
        cls.ledger_path = ROOT / "validation" / "cubism-version-matrix" / "campaign-jobs.json"
        cls.manifest = scheduler.load_manifest(cls.manifest_path, {})
        cls.manifest_plugins = wave.load_manifest_raw_plugins(cls.manifest_path)
        cls.reviewed_codes, cls.reviewed_by_code = wave.load_reviewed_versions(cls.reviewed_path)
        cls.ledger_states = wave.load_ledger_states(cls.ledger_path, cls.reviewed_by_code)

    def test_unverified_plugins_profile_covers_all_26_tasks_with_assisted_variants(self) -> None:
        plan = wave.plan_wave(
            "unverified-plugins",
            manifest=self.manifest,
            manifest_plugins=self.manifest_plugins,
            reviewed_codes=self.reviewed_codes,
            reviewed_by_code=self.reviewed_by_code,
            ledger_states=self.ledger_states,
            root=ROOT,
        )
        planned_tasks = {item["task"] for item in plan["items"]}
        expected_tasks = (
            PR883_SMOKE_TASKS
            | DEDICATED_UNVERIFIED_TASKS
            | {"mesh-edit", "semantic-history-primary"}
        )
        self.assertEqual(expected_tasks, planned_tasks)
        self.assertEqual([], plan["unmappedUnverifiedPlugins"])

        # semantic-history-native-ui must remain non-runnable and excluded.
        self.assertNotIn("semantic-history-native-ui", planned_tasks)
        skipped_names = {entry["task"] for entry in plan["skippedNonRunnable"]}
        self.assertIn("semantic-history-native-ui", skipped_names)

        # Every planned task must route to an assisted variant and tag probeKind accurately.
        for item in plan["items"]:
            with self.subTest(spec=item["spec"]):
                self.assertIn("assisted", item["variant"] or "")
                expected_kind = (
                    "lifecycle-smoke" if item["task"] in PR883_SMOKE_TASKS else "dedicated"
                )
                self.assertEqual(expected_kind, item["probeKind"])

        # mesh-edit and semantic-history-primary must flag unconfirmed '?' versions + 5305.
        mesh_versions = {item["version"] for item in plan["items"] if item["task"] == "mesh-edit"}
        history_versions = {
            item["version"] for item in plan["items"] if item["task"] == "semantic-history-primary"
        }
        self.assertEqual({"5203", "5302", "5303", "5305"}, mesh_versions)
        self.assertEqual({"5203", "5302", "5303", "5305"}, history_versions)

    def test_new_release_profile_covers_all_runnable_5305_tasks(self) -> None:
        plan = wave.plan_wave(
            "new-release",
            manifest=self.manifest,
            manifest_plugins=self.manifest_plugins,
            reviewed_codes=self.reviewed_codes,
            reviewed_by_code=self.reviewed_by_code,
            ledger_states=self.ledger_states,
            root=ROOT,
        )
        self.assertEqual("5305", plan["latestReviewedCode"])
        self.assertTrue(all(item["version"] == "5305" for item in plan["items"]))

        runnable_5305 = {
            name
            for name, task in self.manifest.tasks.items()
            if task.runnable and "5305" in task.versions
        }
        planned_5305 = {item["task"] for item in plan["items"]}
        skipped_static_5305 = {entry["task"] for entry in plan["skippedStatic"]}
        self.assertEqual(runnable_5305, planned_5305 | skipped_static_5305)
        self.assertEqual(23, plan["probeKindCounts"]["lifecycle-smoke"])

        # Non-runnable tasks are never submitted.
        non_runnable = {name for name, task in self.manifest.tasks.items() if not task.runnable}
        self.assertTrue(planned_5305.isdisjoint(non_runnable))

    def test_unconfirmed_profile_flags_mesh_edit_and_semantic_history_primary(self) -> None:
        plan = wave.plan_wave(
            "unconfirmed",
            manifest=self.manifest,
            manifest_plugins=self.manifest_plugins,
            reviewed_codes=self.reviewed_codes,
            reviewed_by_code=self.reviewed_by_code,
            ledger_states=self.ledger_states,
            root=ROOT,
        )
        pairs = {(item["task"], item["version"]) for item in plan["items"]}
        for task_name in ("mesh-edit", "semantic-history-primary"):
            for version in ("5203", "5302", "5303"):
                self.assertIn((task_name, version), pairs)
        self.assertNotIn(("semantic-history-native-ui", "5302"), pairs)

    def test_execute_wave_drives_host_validation_then_sync_and_matrix(self) -> None:
        plan = wave.plan_wave(
            "unverified-plugins",
            manifest=self.manifest,
            manifest_plugins=self.manifest_plugins,
            reviewed_codes=self.reviewed_codes,
            reviewed_by_code=self.reviewed_by_code,
            ledger_states=self.ledger_states,
            root=ROOT,
            versions=["5305"],
        )
        # Keep only two items for fast mocked orchestration check.
        subset_plan = dict(plan, items=plan["items"][:2], count=2)
        calls: list[list[str]] = []

        def fake_run(cmd, cwd=None, text=None, capture_output=None, check=None):
            calls.append(list(cmd))
            if "prepare" in cmd:
                idx = sum(1 for c in calls if "prepare" in c)
                return subprocess.CompletedProcess(
                    cmd, 0, stdout=json.dumps({"preparedId": f"prep-{idx}"}) + "\n", stderr=""
                )
            if "submit" in cmd:
                idx = sum(1 for c in calls if "submit" in c)
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout=json.dumps({"job": {"job_id": f"job-{idx}"}}) + "\n",
                    stderr="",
                )
            if "wait" in cmd:
                return subprocess.CompletedProcess(
                    cmd,
                    0,
                    stdout=json.dumps({"job": {"state": "succeeded"}}) + "\n",
                    stderr="",
                )
            return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

        with mock.patch("subprocess.run", side_effect=fake_run):
            rc = wave.execute_wave(
                subset_plan,
                root=ROOT,
                manifest_path=self.manifest_path,
                ledger_path=self.ledger_path,
                wave_id="wave-test",
                run_label="wave1",
                timeout_seconds=900,
                wait=True,
                sync=True,
                dry_run=False,
            )
        self.assertEqual(0, rc)
        # Expected order: prepare1, submit1, prepare2, submit2, wait1, wait2, sync, generate
        self.assertEqual(8, len(calls))
        self.assertIn("host_validation.py", calls[0][1])
        self.assertIn("prepare", calls[0])
        self.assertIn("submit", calls[1])
        self.assertIn("prepare", calls[2])
        self.assertIn("submit", calls[3])
        self.assertIn("wait", calls[4])
        self.assertEqual("job-1", calls[4][-1])
        self.assertIn("wait", calls[5])
        self.assertEqual("job-2", calls[5][-1])
        self.assertTrue(calls[6][1].endswith("sync_campaign_ledger.py"))
        self.assertIn("--job", calls[6])
        self.assertTrue(calls[7][1].endswith("generate_compatibility_matrix.py"))

    def test_synthetic_sync_and_matrix_populates_plugins_and_5305_column(self) -> None:
        plan = wave.plan_wave(
            "unverified-plugins",
            manifest=self.manifest,
            manifest_plugins=self.manifest_plugins,
            reviewed_codes=self.reviewed_codes,
            reviewed_by_code=self.reviewed_by_code,
            ledger_states=self.ledger_states,
            root=ROOT,
            versions=["5305"],
        )
        ledger_copy = json.loads(self.ledger_path.read_text(encoding="utf-8"))
        rows = []
        records = {}
        for idx, item in enumerate(plan["items"], 1):
            job_id = f"synthetic-wave-job-{idx}"
            rows.append(
                {
                    "job_id": job_id,
                    "request_key": f"synthetic-wave:{idx:03d}:{item['spec']}",
                    "state": "succeeded",
                    "run_id": f"run-{idx}",
                    "outcome": {
                        "runId": f"run-{idx}",
                        "terminalState": "succeeded",
                        "validationStatus": "PASS",
                        "runnerExitCode": 0,
                        "cleanup": "clean",
                        "details": {},
                    },
                }
            )
            records[job_id] = {
                "task": item["task"],
                "version": item["dottedVersion"],
                "variant": item["variant"],
                "category": "PASS",
                "ruleId": None,
                "signature": None,
            }

        stats = ledger_sync.sync(ledger_copy, rows, records)
        self.assertEqual(len(plan["items"]), stats["added"])

        with tempfile.TemporaryDirectory() as tmp:
            temp_ledger = Path(tmp) / "campaign-jobs.json"
            temp_ledger.write_text(json.dumps(ledger_copy), encoding="utf-8")
            with mock.patch.object(compat_matrix.extract, "CAMPAIGN_JOBS", temp_ledger):
                matrix = compat_matrix.build_matrix(ROOT)
            plugins_md = compat_matrix.render_plugins_doc(matrix, "en")
            capabilities_md = compat_matrix.render_capabilities_doc(matrix, "en")

        for item in plan["items"]:
            plugin_name = item["plugin"]
            if not plugin_name:
                continue
            row_prefix = f"| `{plugin_name}` |"
            matching_rows = [
                line for line in plugins_md.splitlines() if line.startswith(row_prefix)
            ]
            self.assertEqual(1, len(matching_rows), f"missing row for {plugin_name}")
            self.assertIn("host-verified", matching_rows[0])
            self.assertIn("5.3.05", matching_rows[0])

        # Verify 5.3.05 column in capabilities.md has PASS checkmarks.
        cap_rows = [
            line
            for line in capabilities_md.splitlines()
            if line.startswith("| `mesh-edit` |")
            or line.startswith("| `semantic-history-primary` |")
            or line.startswith("| `artmesh-mirror` |")
        ]
        self.assertEqual(3, len(cap_rows))
        for line in cap_rows:
            last_cell = line.split("|")[-2].strip()
            self.assertEqual("✓", last_cell, line)

    def test_repo_root_missing_markers_raises_value_error(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            orphan = Path(directory) / "campaign_wave_runner.py"
            orphan.write_text("# orphan\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "no Turboism repository root"):
                wave._repo_root(orphan)


if __name__ == "__main__":
    unittest.main()
