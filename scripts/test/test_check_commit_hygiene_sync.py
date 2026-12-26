#!/usr/bin/env python3
"""Stdlib unit tests for scripts/check_commit_hygiene_sync.py and commit-hygiene-sync.yml.

Run: python3 scripts/test/test_check_commit_hygiene_sync.py
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
import urllib.error
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SYNC_WORKFLOW_PATH = ROOT / ".github" / "workflows" / "commit-hygiene-sync.yml"
_SCRIPTS_DIR = str(ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import check_commit_hygiene_sync as cchs  # noqa: E402


def run_git(repo: Path, *args: str) -> str:
    env = os.environ.copy()
    env.setdefault("GIT_CONFIG_GLOBAL", "/dev/null")
    return subprocess.run(
        ["git", *args],
        cwd=repo,
        capture_output=True,
        text=True,
        check=True,
        env=env,
    ).stdout.strip()


def init_upstream_fixture(tmp: Path) -> tuple[Path, str, str, str]:
    """Create a fixture upstream repo with an older main SHA, latest main SHA, and unmerged SHA."""
    repo = tmp / "Turboism"
    repo.mkdir()
    run_git(repo, "init", "-q", "-b", "main")
    run_git(repo, "config", "user.name", "Human Maintainer")
    run_git(repo, "config", "user.email", "maintainer@example.invalid")

    wf = repo / ".github" / "workflows" / "reusable-commit-hygiene.yml"
    wf.parent.mkdir(parents=True, exist_ok=True)
    wf.write_text("name: Reusable v1\n", encoding="utf-8")
    run_git(repo, "add", ".github/workflows/reusable-commit-hygiene.yml")
    run_git(repo, "commit", "-q", "-m", "ci: add reusable commit hygiene v1")
    old_main_sha = run_git(repo, "rev-parse", "HEAD")

    # Create an unmerged feature branch commit (simulating unmerged SHA 4875cee0).
    run_git(repo, "checkout", "-q", "-b", "feature/unmerged-hygiene")
    wf.write_text("name: Reusable unmerged\n", encoding="utf-8")
    run_git(repo, "add", ".github/workflows/reusable-commit-hygiene.yml")
    run_git(repo, "commit", "-q", "-m", "ci: unmerged branch change")
    unmerged_sha = run_git(repo, "rev-parse", "HEAD")

    # Return to main and commit the latest merged reusable workflow version.
    run_git(repo, "checkout", "-q", "main")
    wf.write_text("name: Reusable v2\n", encoding="utf-8")
    run_git(repo, "add", ".github/workflows/reusable-commit-hygiene.yml")
    run_git(repo, "commit", "-q", "-m", "ci: upgrade reusable commit hygiene v2")
    latest_main_sha = run_git(repo, "rev-parse", "HEAD")

    # Add an unrelated commit on main afterwards to ensure git log targets the workflow file.
    (repo / "README.md").write_text("# Turboism\n", encoding="utf-8")
    run_git(repo, "add", "README.md")
    run_git(repo, "commit", "-q", "-m", "docs: unrelated readme update")

    return repo, old_main_sha, latest_main_sha, unmerged_sha


def make_caller_workflow(ref: str) -> str:
    return (
        "# Commit hygiene: central AI coding agent identity check.\n"
        "name: Commit hygiene\n"
        "on:\n"
        "  pull_request:\n"
        "  push:\n"
        "    branches: [main]\n"
        "permissions:\n"
        "  contents: read\n"
        "jobs:\n"
        "  commit-hygiene:\n"
        f"    uses: turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@{ref}\n"
    )


class SyncWorkflowContractTest(unittest.TestCase):
    def test_workflow_is_event_driven_and_preserves_security_guardrails(self):
        text = SYNC_WORKFLOW_PATH.read_text(encoding="utf-8")
        self.assertIn("push:", text)
        self.assertIn("pull_request:", text)
        self.assertIn("workflow_dispatch:", text)
        # Strictly event-driven: no scheduled polling or sleep loops.
        self.assertNotIn("schedule:", text)
        self.assertNotIn("cron:", text)
        self.assertNotIn("sleep ", text)
        # Core workflow security invariants.
        self.assertIn("contents: read", text)
        self.assertIn("fetch-depth: 0", text)
        self.assertIn("persist-credentials: false", text)
        self.assertIn("runs-on: ubuntu-24.04", text)
        self.assertIn("timeout-minutes: 10", text)
        self.assertRegex(text, r"uses:\s*actions/checkout@[0-9a-f]{40}")

    def test_downstream_caller_manifest_lists_all_four_repositories(self):
        repos = {caller.repo for caller in cchs.DOWNSTREAM_CALLERS}
        self.assertEqual(
            repos,
            {
                "turboism/turboism-www",
                "turboism/turboism-docs",
                "turboism/turboism-plugin-directory",
                "turboism/cubism-host-artifacts",
            },
        )
        private_repos = {caller.repo for caller in cchs.DOWNSTREAM_CALLERS if caller.private}
        self.assertEqual(private_repos, {"turboism/cubism-host-artifacts"})


class PinExtractionTest(unittest.TestCase):
    def test_extracts_sha_and_ignores_comments_and_run_blocks(self):
        sha = "8" * 40
        text = (
            "# uses: turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@main\n"
            "jobs:\n"
            "  helper:\n"
            "    steps:\n"
            "      - run: |\n"
            "          echo 'uses: turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@main'\n"
            "  commit-hygiene:\n"
            f"    uses: 'turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@{sha}' # pinned\n"
        )
        self.assertEqual(cchs.extract_reusable_pins(text), [(8, sha)])

    def test_detects_mutable_branch_and_missing_at_sign(self):
        text = (
            "jobs:\n"
            "  a:\n"
            "    uses: turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml@main\n"
            "  b:\n"
            "    uses: turboism/Turboism/.github/workflows/reusable-commit-hygiene.yml\n"
        )
        self.assertEqual(cchs.extract_reusable_pins(text), [(3, "main"), (5, "")])


class DriftAndAncestryValidationTest(unittest.TestCase):
    def test_up_to_date_main_sha_passes(self):
        with tempfile.TemporaryDirectory(prefix="chs-ok-") as tmp_dir:
            repo, _old_sha, latest_sha, _unmerged_sha = init_upstream_fixture(Path(tmp_dir))
            resolved = cchs.resolve_expected_sha(repo, "main")
            self.assertEqual(resolved, latest_sha)
            caller = cchs.DownstreamCaller(repo="turboism/turboism-www")
            violations = cchs.validate_workflow_text(
                repo, caller, make_caller_workflow(latest_sha), latest_sha, "main"
            )
            self.assertEqual(violations, [])

    def test_lagging_main_sha_reports_clear_drift_error(self):
        with tempfile.TemporaryDirectory(prefix="chs-lag-") as tmp_dir:
            repo, old_sha, latest_sha, _unmerged_sha = init_upstream_fixture(Path(tmp_dir))
            caller = cchs.DownstreamCaller(repo="turboism/turboism-www")
            violations = cchs.validate_workflow_text(
                repo, caller, make_caller_workflow(old_sha), latest_sha, "main"
            )
            self.assertEqual(len(violations), 1)
            self.assertIn("lags behind", violations[0])
            self.assertIn(old_sha, violations[0])
            self.assertIn(latest_sha, violations[0])

    def test_unmerged_non_main_sha_reports_clear_ancestry_error(self):
        with tempfile.TemporaryDirectory(prefix="chs-unmerged-") as tmp_dir:
            repo, _old_sha, latest_sha, unmerged_sha = init_upstream_fixture(Path(tmp_dir))
            caller = cchs.DownstreamCaller(repo="turboism/cubism-host-artifacts")
            violations = cchs.validate_workflow_text(
                repo, caller, make_caller_workflow(unmerged_sha), latest_sha, "main"
            )
            self.assertEqual(len(violations), 1)
            self.assertIn("not reachable on turboism/Turboism main", violations[0])
            self.assertIn(unmerged_sha, violations[0])
            self.assertIn(latest_sha, violations[0])

    def test_mutable_ref_and_missing_reference_fail_closed(self):
        with tempfile.TemporaryDirectory(prefix="chs-mutable-") as tmp_dir:
            repo, _old_sha, latest_sha, _unmerged_sha = init_upstream_fixture(Path(tmp_dir))
            caller = cchs.DownstreamCaller(repo="turboism/turboism-docs")
            mutable_violations = cchs.validate_workflow_text(
                repo, caller, make_caller_workflow("main"), latest_sha, "main"
            )
            self.assertEqual(len(mutable_violations), 1)
            self.assertIn("non-SHA mutable ref '@main'", mutable_violations[0])

            missing_violations = cchs.validate_workflow_text(
                repo, caller, "name: Empty\njobs: {}\n", latest_sha, "main"
            )
            self.assertEqual(len(missing_violations), 1)
            self.assertIn("missing reference", missing_violations[0])


class LocalAndRemoteCheckExecutionTest(unittest.TestCase):
    def test_local_root_mode_checks_all_four_callers(self):
        with tempfile.TemporaryDirectory(prefix="chs-local-") as tmp_dir:
            root = Path(tmp_dir)
            repo, old_sha, latest_sha, _unmerged_sha = init_upstream_fixture(root)
            for caller in cchs.DOWNSTREAM_CALLERS:
                wf = root / caller.repo_name / caller.workflow_path
                wf.parent.mkdir(parents=True, exist_ok=True)
                pin = old_sha if caller.repo == "turboism/turboism-docs" else latest_sha
                wf.write_text(make_caller_workflow(pin), encoding="utf-8")

            violations, notices, checked = cchs.check_callers(
                repo_root=repo,
                callers=cchs.DOWNSTREAM_CALLERS,
                expected_sha=latest_sha,
                main_ref="main",
                local_root=root,
            )
            self.assertEqual(checked, 4)
            self.assertEqual(notices, [])
            self.assertEqual(len(violations), 1)
            self.assertIn("turboism/turboism-docs", violations[0])

            # Fix the lagging caller and re-run CLI main().
            docs_wf = root / "turboism-docs" / ".github" / "workflows" / "commit-hygiene.yml"
            docs_wf.write_text(make_caller_workflow(latest_sha), encoding="utf-8")
            rc = cchs.main(
                ["--repo-root", str(repo), "--main-ref", "main", "--local-root", str(root)]
            )
            self.assertEqual(rc, 0)

    def test_private_repo_missing_token_skips_with_notice_when_allowed_and_fails_otherwise(self):
        with tempfile.TemporaryDirectory(prefix="chs-priv-") as tmp_dir:
            repo, _old_sha, latest_sha, _unmerged_sha = init_upstream_fixture(Path(tmp_dir))

            def fake_fetcher(caller, token=None):
                if caller.private and not token:
                    raise urllib.error.HTTPError(
                        url="https://api.github.com/repos/turboism/cubism-host-artifacts/contents",
                        code=404,
                        msg="Not Found",
                        hdrs={},
                        fp=None,
                    )
                return make_caller_workflow(latest_sha)

            # Allowed to skip private repo without dedicated token.
            violations, notices, checked = cchs.check_callers(
                repo_root=repo,
                callers=cchs.DOWNSTREAM_CALLERS,
                expected_sha=latest_sha,
                main_ref="main",
                allow_missing_private_token=True,
                env={},
                fetcher=fake_fetcher,
            )
            self.assertEqual(violations, [])
            self.assertEqual(checked, 3)
            self.assertEqual(len(notices), 1)
            self.assertIn("CUBISM_HOST_ARTIFACTS_TOKEN", notices[0])

            # Strict mode fails closed when private repo cannot be fetched.
            strict_violations, strict_notices, strict_checked = cchs.check_callers(
                repo_root=repo,
                callers=cchs.DOWNSTREAM_CALLERS,
                expected_sha=latest_sha,
                main_ref="main",
                allow_missing_private_token=False,
                env={},
                fetcher=fake_fetcher,
            )
            self.assertEqual(strict_checked, 3)
            self.assertEqual(strict_notices, [])
            self.assertEqual(len(strict_violations), 1)
            self.assertIn("cubism-host-artifacts", strict_violations[0])

    def test_redact_masks_tokens(self):
        secret = "ghp_" + "A" * 36
        redacted = cchs.redact(f"Authorization: Bearer {secret}")
        self.assertNotIn(secret, redacted)
        self.assertIn("<redacted>", redacted)


if __name__ == "__main__":
    unittest.main(verbosity=2)
