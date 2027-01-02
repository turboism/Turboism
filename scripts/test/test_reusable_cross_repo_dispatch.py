"""Stdlib unit tests for .github/workflows/reusable-cross-repo-dispatch.yml and its callers."""

from __future__ import annotations

import json
import os
import re
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS_DIR = ROOT / ".github" / "workflows"
REUSABLE_WF = WORKFLOWS_DIR / "reusable-cross-repo-dispatch.yml"
PREFLIGHT_WF = WORKFLOWS_DIR / "preflight-cross-repo-dispatch.yml"


def _extract_step_run_script(workflow_text: str, step_name: str) -> str:
    """Extract the indented `run: |` script for a named workflow step."""
    marker = f"- name: {step_name}"
    step_idx = workflow_text.find(marker)
    if step_idx == -1:
        raise AssertionError(f"Step {step_name!r} not found")
    run_marker = "        run: |\n"
    run_idx = workflow_text.find(run_marker, step_idx)
    if run_idx == -1:
        raise AssertionError(f"run block not found for step {step_name!r}")
    lines = workflow_text[run_idx + len(run_marker) :].splitlines()
    script_lines: list[str] = []
    for line in lines:
        if line == "":
            script_lines.append("")
            continue
        if not line.startswith("          "):
            break
        script_lines.append(line[10:])
    return "\n".join(script_lines)


def _write_mock_gh(bin_dir: Path) -> Path:
    """Write a mock `gh` executable that logs calls and honors MOCK_GH_MODE."""
    mock_gh = bin_dir / "gh"
    mock_gh.write_text(
        """#!/usr/bin/env python3
import json
import os
import sys

args = sys.argv[1:]
calls_path = os.environ["MOCK_GH_CALLS"]
with open(calls_path, "a", encoding="utf-8") as handle:
    handle.write(json.dumps(args) + "\\n")

mode = os.environ.get("MOCK_GH_MODE", "ok")
if mode == "403":
    sys.stderr.write("gh: Resource not accessible by integration (HTTP 403)\\n")
    sys.exit(1)
if mode == "500":
    sys.stderr.write("gh: Internal Server Error (HTTP 500)\\n")
    sys.exit(1)
if any(arg.startswith("repos/") and not arg.endswith("/dispatches") for arg in args):
    target = next(arg for arg in args if arg.startswith("repos/")).removeprefix("repos/")
    sys.stdout.write(target + "\\n")
sys.exit(0)
""",
        encoding="utf-8",
    )
    mock_gh.chmod(mock_gh.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)
    return mock_gh


class ReusableCrossRepoDispatchTest(unittest.TestCase):
    """Tests for reusable-cross-repo-dispatch.yml and its Turboism caller workflows."""

    def test_dispatch_script_strict_failure_and_payload_modes(self) -> None:
        """Verify missing creds, token failure, 403, upstream_ref/source_ref, and dry_run."""
        wf_text = REUSABLE_WF.read_text(encoding="utf-8")
        dispatch_script = _extract_step_run_script(wf_text, "Send repository_dispatch event")

        with tempfile.TemporaryDirectory(prefix="turboism-dispatch-test-") as tmp:
            tmp_path = Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            _write_mock_gh(bin_dir)
            calls_log = tmp_path / "gh-calls.log"
            summary_file = tmp_path / "summary.md"

            base_env = {
                **os.environ,
                "PATH": f"{bin_dir}:{os.environ.get('PATH', '')}",
                "MOCK_GH_CALLS": str(calls_log),
                "GITHUB_STEP_SUMMARY": str(summary_file),
                "TARGET_OWNER": "turboism",
                "TARGET_REPO": "turboism-plugin-directory",
                "EVENT_TYPE": "upstream-publish-contract-updated",
                "SOURCE_REF": "main",
                "SOURCE_SHA": "0123456789abcdef0123456789abcdef01234567",
                "SOURCE_REPO": "turboism/Turboism",
                "PAYLOAD_REF_KEY": "upstream_ref",
                "DRY_RUN": "false",
            }

            # 1. Missing credentials -> exit 1 + ::error:: + summary
            missing_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "",
                    "APP_CONFIGURED": "false",
                    "MISSING_ID": "true",
                    "MISSING_KEY": "true",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(missing_res.returncode, 0)
            self.assertIn("::error::", missing_res.stdout)
            self.assertIn("PERMISSION_SYNC_APP_ID", missing_res.stdout)
            self.assertIn("PERMISSION_SYNC_APP_PRIVATE_KEY", missing_res.stdout)
            self.assertIn("Missing Credentials", summary_file.read_text(encoding="utf-8"))
            self.assertFalse(
                calls_log.exists(), "gh must not be called when credentials are missing"
            )

            # 2. App configured but token minting returned empty -> exit 1 + ::error::
            summary_file.write_text("", encoding="utf-8")
            empty_token_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(empty_token_res.returncode, 0)
            self.assertIn("GitHub App installation token", empty_token_res.stdout)

            # 3. Valid dispatch with upstream_ref payload keys
            summary_file.write_text("", encoding="utf-8")
            ok_upstream = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "fake-token",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(ok_upstream.returncode, 0, ok_upstream.stdout + ok_upstream.stderr)
            calls = [
                json.loads(line) for line in calls_log.read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(len(calls), 1)
            self.assertIn("repos/turboism/turboism-plugin-directory/dispatches", calls[0])
            self.assertIn("event_type=upstream-publish-contract-updated", calls[0])
            self.assertIn("client_payload[upstream_ref]=main", calls[0])
            self.assertIn(
                "client_payload[upstream_sha]=0123456789abcdef0123456789abcdef01234567", calls[0]
            )
            self.assertIn("client_payload[source_repo]=turboism/Turboism", calls[0])

            # 4. Valid dispatch with source_ref payload keys (turboism-docs)
            calls_log.unlink()
            summary_file.write_text("", encoding="utf-8")
            ok_source = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "fake-token",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                    "TARGET_REPO": "turboism-docs",
                    "EVENT_TYPE": "directory-permissions-updated",
                    "SOURCE_REPO": "turboism/turboism-plugin-directory",
                    "PAYLOAD_REF_KEY": "source_ref",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(ok_source.returncode, 0, ok_source.stdout + ok_source.stderr)
            calls = [
                json.loads(line) for line in calls_log.read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(len(calls), 1)
            self.assertIn("repos/turboism/turboism-docs/dispatches", calls[0])
            self.assertIn("client_payload[source_ref]=main", calls[0])
            self.assertIn(
                "client_payload[source_sha]=0123456789abcdef0123456789abcdef01234567", calls[0]
            )

            # 5. Dry-run preflight -> read-only GET, never POST /dispatches
            calls_log.unlink()
            summary_file.write_text("", encoding="utf-8")
            dry_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "fake-token",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                    "DRY_RUN": "true",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(dry_res.returncode, 0, dry_res.stdout + dry_res.stderr)
            calls = [
                json.loads(line) for line in calls_log.read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(len(calls), 1)
            self.assertIn("repos/turboism/turboism-plugin-directory", calls[0])
            self.assertNotIn("POST", calls[0])
            self.assertIn("Dry Run", summary_file.read_text(encoding="utf-8"))

            # 6. HTTP 403 API error -> exit 1 + ::error:: + troubleshooting summary
            summary_file.write_text("", encoding="utf-8")
            err_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "fake-token",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                    "MOCK_GH_MODE": "403",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(err_res.returncode, 0)
            self.assertIn("::error::", err_res.stdout)
            self.assertIn("HTTP 403", err_res.stdout)
            self.assertIn("Troubleshooting", summary_file.read_text(encoding="utf-8"))

            # 7. Invalid payload_ref_key -> exit 1 + ::error::
            bad_key_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={
                    **base_env,
                    "GH_TOKEN": "fake-token",
                    "APP_CONFIGURED": "true",
                    "MISSING_ID": "false",
                    "MISSING_KEY": "false",
                    "PAYLOAD_REF_KEY": "bogus_key",
                },
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(bad_key_res.returncode, 0)
            self.assertIn("Invalid payload_ref_key", bad_key_res.stdout)

    def test_turboism_notify_and_preflight_callers_use_reusable_workflow(self) -> None:
        """All Turboism notify and preflight workflows must delegate to reusable-cross-repo-dispatch.yml."""
        expected_callers = {
            "notify-permission-vocabulary-sync.yml": "upstream-permissions-updated",
            "notify-python-ast-rules-sync.yml": "upstream-python-ast-rules-updated",
            "notify-publish-contract-sync.yml": "upstream-publish-contract-updated",
        }
        for filename, event_type in expected_callers.items():
            text = (WORKFLOWS_DIR / filename).read_text(encoding="utf-8")
            self.assertRegex(text, r"(?m)^permissions:\n  contents: read\n\n", filename)
            self.assertNotIn("schedule:", text, filename)
            self.assertNotIn("PLUGIN_DIRECTORY_DISPATCH_TOKEN", text, filename)
            self.assertNotIn("exit 0", text, filename)
            self.assertIn(
                "uses: ./.github/workflows/reusable-cross-repo-dispatch.yml", text, filename
            )
            self.assertIn(f"event_type: {event_type}", text, filename)
            self.assertIn("secrets: inherit", text, filename)

        preflight_text = PREFLIGHT_WF.read_text(encoding="utf-8")
        self.assertRegex(preflight_text, r"(?m)^permissions:\n  contents: read\n\n")
        self.assertIn("workflow_dispatch:", preflight_text)
        self.assertNotIn("schedule:", preflight_text)
        self.assertNotIn("push:", preflight_text)
        self.assertIn("dry_run: true", preflight_text)
        self.assertIn("target_repo: turboism-plugin-directory", preflight_text)
        self.assertIn("target_repo: turboism-docs", preflight_text)
        self.assertIn("secrets: inherit", preflight_text)

    def test_reusable_workflow_has_no_inline_expression_interpolation_in_run_blocks(self) -> None:
        """Ensure run: blocks never interpolate ${{ }} directly."""
        wf_text = REUSABLE_WF.read_text(encoding="utf-8")
        for step_name in ("Check GitHub App credentials", "Send repository_dispatch event"):
            script = _extract_step_run_script(wf_text, step_name)
            self.assertIsNone(
                re.search(r"\$\{\{", script),
                f"Found inline expression in run: block of {step_name}",
            )

    def test_verify_connectivity_runs_repo_check_before_dispatch(self) -> None:
        """When verify_connectivity=true, check target repo access before dispatching."""
        wf_text = REUSABLE_WF.read_text(encoding="utf-8")
        dispatch_script = _extract_step_run_script(wf_text, "Send repository_dispatch event")

        with tempfile.TemporaryDirectory(prefix="turboism-verify-conn-test-") as tmp:
            tmp_path = Path(tmp)
            bin_dir = tmp_path / "bin"
            bin_dir.mkdir()
            _write_mock_gh(bin_dir)
            calls_log = tmp_path / "gh-calls.log"
            summary_file = tmp_path / "summary.md"

            base_env = {
                **os.environ,
                "PATH": f"{bin_dir}:{os.environ.get('PATH', '')}",
                "MOCK_GH_CALLS": str(calls_log),
                "GITHUB_STEP_SUMMARY": str(summary_file),
                "GH_TOKEN": "fake-token",
                "APP_CONFIGURED": "true",
                "MISSING_ID": "false",
                "MISSING_KEY": "false",
                "TARGET_OWNER": "turboism",
                "TARGET_REPO": "turboism-plugin-directory",
                "EVENT_TYPE": "upstream-permissions-updated",
                "SOURCE_REF": "main",
                "SOURCE_SHA": "0123456789abcdef0123456789abcdef01234567",
                "SOURCE_REPO": "turboism/Turboism",
                "PAYLOAD_REF_KEY": "upstream_ref",
                "DRY_RUN": "false",
                "VERIFY_CONNECTIVITY": "true",
            }

            ok_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env=base_env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(ok_res.returncode, 0, ok_res.stdout + ok_res.stderr)
            calls = [
                json.loads(line) for line in calls_log.read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(len(calls), 2)
            self.assertIn("repos/turboism/turboism-plugin-directory", calls[0])
            self.assertNotIn("POST", calls[0])
            self.assertIn("repos/turboism/turboism-plugin-directory/dispatches", calls[1])
            self.assertIn("client_payload[verify_connectivity]=true", calls[1])
            self.assertIn(
                "Connectivity verification: `true`", summary_file.read_text(encoding="utf-8")
            )

            # Connectivity check failure must abort before POST /dispatches
            calls_log.unlink()
            summary_file.write_text("", encoding="utf-8")
            fail_res = subprocess.run(
                ["bash", "-c", dispatch_script],
                env={**base_env, "MOCK_GH_MODE": "403"},
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(fail_res.returncode, 0)
            self.assertIn("::error::Connectivity check to", fail_res.stdout)
            calls = [
                json.loads(line) for line in calls_log.read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(len(calls), 1)
            self.assertNotIn("POST", calls[0])
            self.assertIn("Connectivity Check Failed", summary_file.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
