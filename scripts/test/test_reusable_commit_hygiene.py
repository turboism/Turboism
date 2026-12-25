#!/usr/bin/env python3
"""Stdlib unit tests for .github/workflows/reusable-commit-hygiene.yml.

Run: python3 scripts/test/test_reusable_commit_hygiene.py

Extracts the exact Python checker embedded in the reusable GitHub Actions
workflow so there is a single source of truth, and validates:
  - workflow contract (workflow_call, contents:read, fetch-depth:0,
    persist-credentials:false, 40-char checkout SHA, explicit runner & timeout,
    no inline ${{ ... }} expressions inside run: blocks);
  - parity with scripts/check_remote_hygiene.py ASSISTANT_COAUTHOR_IDENTITIES;
  - rejection of all disallowed AI coding agent Co-authored-by trailers;
  - acceptance of human contributors and all five accepted workspace bots;
  - pull_request (base..head) and push (before..after) range scanning without
    failing on pre-existing historical Claude commits;
  - non-leakage of commit message bodies, diffs, or secrets in output.
"""

import os
import re
import subprocess
import sys
import tempfile
import textwrap
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW_PATH = ROOT / ".github" / "workflows" / "reusable-commit-hygiene.yml"
_SCRIPTS_DIR = str(ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
import check_remote_hygiene as crh  # noqa: E402


def extract_embedded_python(workflow_text):
    """Extract the python3 heredoc body from reusable-commit-hygiene.yml."""
    match = re.search(
        r"python3\s+-\s+<<'PY'\n(.*?)\n[ \t]*PY(?:\n|\Z)",
        workflow_text,
        re.DOTALL,
    )
    if not match:
        raise AssertionError("embedded python3 heredoc not found in reusable-commit-hygiene.yml")
    return textwrap.dedent(match.group(1))


def load_embedded_module():
    source = extract_embedded_python(WORKFLOW_PATH.read_text(encoding="utf-8"))
    namespace = {"__name__": "reusable_commit_hygiene_embedded"}
    exec(compile(source, str(WORKFLOW_PATH), "exec"), namespace)
    return source, namespace


EMBEDDED_SOURCE, CHECKER = load_embedded_module()


def run_git(repo, *args, env=None):
    merged_env = os.environ.copy()
    if env:
        merged_env.update(env)
    return subprocess.run(
        ["git"] + list(args),
        cwd=repo,
        capture_output=True,
        text=True,
        check=True,
        env=merged_env,
    )


def fresh_repo(tmp):
    repo = os.path.join(tmp, "fixture")
    os.makedirs(repo)
    run_git(repo, "init", "-q", "-b", "main")
    run_git(repo, "config", "user.name", "Human Contributor")
    run_git(repo, "config", "user.email", "human@example.invalid")
    return repo


def commit_file(repo, rel_path, content, message, author_name=None, author_email=None):
    target = Path(repo) / rel_path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding="utf-8")
    run_git(repo, "add", rel_path)
    env = {}
    if author_name:
        env["GIT_AUTHOR_NAME"] = author_name
        env["GIT_COMMITTER_NAME"] = author_name
    if author_email:
        env["GIT_AUTHOR_EMAIL"] = author_email
        env["GIT_COMMITTER_EMAIL"] = author_email
    run_git(repo, "commit", "-q", "-m", message, env=env)
    return run_git(repo, "rev-parse", "HEAD").stdout.strip()


def run_embedded_cli(repo, env_overrides):
    env = os.environ.copy()
    for key in (
        "EVENT_NAME",
        "PR_BASE_SHA",
        "PR_HEAD_SHA",
        "PUSH_BEFORE_SHA",
        "PUSH_AFTER_SHA",
        "GITHUB_SHA",
    ):
        env.pop(key, None)
    env.update(env_overrides)
    return subprocess.run(
        [sys.executable, "-c", EMBEDDED_SOURCE],
        cwd=repo,
        capture_output=True,
        text=True,
        env=env,
    )


class WorkflowContractTest(unittest.TestCase):
    def test_workflow_structure_and_security_guardrails(self):
        text = WORKFLOW_PATH.read_text(encoding="utf-8")
        self.assertIn("workflow_call:", text)
        self.assertIn("contents: read", text)
        self.assertIn("fetch-depth: 0", text)
        self.assertIn("persist-credentials: false", text)
        self.assertIn("runs-on: ubuntu-24.04", text)
        self.assertIn("timeout-minutes: 10", text)
        self.assertRegex(text, r"uses:\s*actions/checkout@[0-9a-f]{40}")
        self.assertNotIn("secrets.", text)
        self.assertNotIn("paths-ignore:", text)
        # Ensure embedded python has no inline GitHub Actions expressions.
        self.assertNotIn("${{", EMBEDDED_SOURCE)

    def test_identity_list_matches_remote_hygiene_baseline(self):
        self.assertEqual(
            set(CHECKER["ASSISTANT_COAUTHOR_IDENTITIES"]),
            set(crh.ASSISTANT_COAUTHOR_IDENTITIES),
        )
        self.assertEqual(
            set(CHECKER["ASSISTANT_COAUTHOR_DOMAINS"]),
            set(crh.ASSISTANT_COAUTHOR_DOMAINS),
        )
        self.assertEqual(
            set(CHECKER["ACCEPTED_BOT_IDENTITIES"]),
            set(crh.ACCEPTED_COAUTHOR_BOTS),
        )


class CommitMessageScannerTest(unittest.TestCase):
    def test_all_disallowed_ai_agent_trailers_rejected(self):
        cases = (
            "Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>",
            "Co-authored-by: GitHub Copilot <223556219+copilot@users.noreply.github.com>",
            "Co-authored-by: Devin <devin@cognition.ai>",
            "Co-authored-by: Cursor Agent <cursoragent@cursor.com>",
            "Co-authored-by: Gemini Code Assist <gemini@google.com>",
            "Co-authored-by: DeepSeek V4.1 Flash <deepseek@example.invalid>",
            "Co-authored-by: Codex <codex@openai.com>",
            "Co-authored-by: aider <aider@example.invalid>",
            "Co-authored-by: OpenHands <openhands@all-hands.dev>",
            "Co-authored-by: GLM <glm@example.invalid>",
            "Co-authored-by: Sisyphus <sisyphus@example.invalid>",
            "Co-authored-by: Windsurf <assistant@example.invalid>",
            "Co-authored-by: <noreply@anthropic.com>",
            "Co-authored-by: Anonymous <bot@sub.openai.com>",
            "  co-authored-by: CLAUDE <claude@anthropic.com>",
        )
        for trailer in cases:
            msg = f"fix(ci): update workflow\n\n{trailer}\n"
            self.assertEqual(
                CHECKER["scan_commit_message"](msg),
                [CHECKER["ASSISTANT_COAUTHOR_RULE"]],
                trailer,
            )

    def test_human_coauthors_allowed(self):
        cases = (
            "Co-authored-by: RainTrap341 <raintrap341@gmail.com>",
            "Co-authored-by: 雨困 <raintrap341@gmail.com>",
            "Co-authored-by: Alice Example <alice@example.org>",
        )
        for trailer in cases:
            msg = f"feat: add feature\n\n{trailer}\n"
            self.assertEqual(CHECKER["scan_commit_message"](msg), [], trailer)

    def test_all_five_accepted_workspace_bots_allowed(self):
        accepted_bots = (
            "Co-authored-by: google-labs-stitch[bot] <315546542+google-labs-stitch[bot]@users.noreply.github.com>",
            "Co-authored-by: github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism-plugin-directory[bot] <356926499+turboism-plugin-directory[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism[bot] <123456+turboism[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism-agent <agent@turboism.dev>",
            "Co-authored-by: Turboism Agent <agent@turboism.dev>",
        )
        for trailer in accepted_bots:
            msg = f"chore: automated update\n\n{trailer}\n"
            self.assertEqual(CHECKER["scan_commit_message"](msg), [], trailer)

    def test_spoofed_or_mixed_trailers_rejected(self):
        spoofed = (
            "fix: try to spoof\n\n"
            "Co-authored-by: Claude (via github-actions[bot]) <noreply@anthropic.com>\n"
        )
        self.assertEqual(
            CHECKER["scan_commit_message"](spoofed),
            [CHECKER["ASSISTANT_COAUTHOR_RULE"]],
        )
        mixed = (
            "fix: mixed trailers\n\n"
            "Co-authored-by: github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>\n"
            "Co-authored-by: Claude Sonnet 5.5 <noreply@anthropic.com>\n"
        )
        self.assertEqual(
            CHECKER["scan_commit_message"](mixed),
            [CHECKER["ASSISTANT_COAUTHOR_RULE"]],
        )


class GitRangeExecutionTest(unittest.TestCase):
    def test_pr_range_ignores_historical_claude_commits_and_blocks_new_violation(self):
        with tempfile.TemporaryDirectory(prefix="rch-pr-") as tmp:
            repo = fresh_repo(tmp)
            commit_file(
                repo,
                "legacy.txt",
                "old\n",
                "feat: pre-existing historical commit\n\n"
                "Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>",
            )
            base = commit_file(repo, "main.txt", "main\n", "chore: baseline main commit")

            # Clean PR commit on top of historical Claude commit passes.
            run_git(repo, "checkout", "-q", "-b", "clean-pr")
            clean_head = commit_file(
                repo,
                "catalog/v2/submissions/plugin.json",
                "{}\n",
                "feat: add plugin submission\n\n"
                "Co-authored-by: turboism-plugin-directory[bot] "
                "<356926499+turboism-plugin-directory[bot]@users.noreply.github.com>",
                author_name="google-labs-stitch[bot]",
                author_email="315546542+google-labs-stitch[bot]@users.noreply.github.com",
            )
            res = run_embedded_cli(
                repo,
                {
                    "EVENT_NAME": "pull_request",
                    "PR_BASE_SHA": base,
                    "PR_HEAD_SHA": clean_head,
                },
            )
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            self.assertIn("scanned 1 commit(s)", res.stdout)

            # PR commit touching catalog/v2/submissions/ with AI trailer fails and leaks no body/secret.
            run_git(repo, "checkout", "-q", "-b", "bad-pr", base)
            secret_marker = "ghp_" + "A" * 36
            bad_head = commit_file(
                repo,
                "catalog/v2/submissions/bad.json",
                "{}\n",
                f"feat: bad submission {secret_marker}\n\n"
                "Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>",
            )
            res_bad = run_embedded_cli(
                repo,
                {
                    "EVENT_NAME": "pull_request",
                    "PR_BASE_SHA": base,
                    "PR_HEAD_SHA": bad_head,
                },
            )
            self.assertEqual(res_bad.returncode, 1, res_bad.stdout + res_bad.stderr)
            self.assertIn(f"{bad_head}: assistant-coauthor-trailer", res_bad.stdout)
            self.assertNotIn("Claude Sonnet", res_bad.stdout + res_bad.stderr)
            self.assertNotIn(secret_marker, res_bad.stdout + res_bad.stderr)

    def test_push_range_ignores_historical_claude_commits_and_checks_new_push(self):
        with tempfile.TemporaryDirectory(prefix="rch-push-") as tmp:
            repo = fresh_repo(tmp)
            commit_file(
                repo,
                "legacy.txt",
                "old\n",
                "feat: legacy commit\n\nCo-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>",
            )
            before = commit_file(repo, "base.txt", "base\n", "chore: base")
            after_clean = commit_file(
                repo,
                "ok.txt",
                "ok\n",
                "chore: automated sync",
                author_name="turboism-agent",
                author_email="agent@turboism.dev",
            )
            res = run_embedded_cli(
                repo,
                {
                    "EVENT_NAME": "push",
                    "PUSH_BEFORE_SHA": before,
                    "PUSH_AFTER_SHA": after_clean,
                    "GITHUB_SHA": after_clean,
                },
            )
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)

            after_bad = commit_file(
                repo,
                "bad.txt",
                "bad\n",
                "fix: new push violation\n\nCo-authored-by: GitHub Copilot <copilot@github.com>",
            )
            res_bad = run_embedded_cli(
                repo,
                {
                    "EVENT_NAME": "push",
                    "PUSH_BEFORE_SHA": after_clean,
                    "PUSH_AFTER_SHA": after_bad,
                    "GITHUB_SHA": after_bad,
                },
            )
            self.assertEqual(res_bad.returncode, 1, res_bad.stdout + res_bad.stderr)
            self.assertIn(f"{after_bad}: assistant-coauthor-trailer", res_bad.stdout)

    def test_all_five_accepted_bots_as_commit_authors_pass(self):
        bots = (
            (
                "google-labs-stitch[bot]",
                "315546542+google-labs-stitch[bot]@users.noreply.github.com",
            ),
            ("github-actions[bot]", "41898282+github-actions[bot]@users.noreply.github.com"),
            (
                "turboism-plugin-directory[bot]",
                "356926499+turboism-plugin-directory[bot]@users.noreply.github.com",
            ),
            ("turboism[bot]", "123456+turboism[bot]@users.noreply.github.com"),
            ("turboism-agent", "agent@turboism.dev"),
        )
        with tempfile.TemporaryDirectory(prefix="rch-bots-") as tmp:
            repo = fresh_repo(tmp)
            base = commit_file(repo, "init.txt", "init\n", "chore: init")
            head = base
            for idx, (name, email) in enumerate(bots):
                head = commit_file(
                    repo,
                    f"bot-{idx}.txt",
                    f"{name}\n",
                    f"chore: commit by {name}",
                    author_name=name,
                    author_email=email,
                )
            res = run_embedded_cli(
                repo,
                {
                    "EVENT_NAME": "pull_request",
                    "PR_BASE_SHA": base,
                    "PR_HEAD_SHA": head,
                },
            )
            self.assertEqual(res.returncode, 0, res.stdout + res.stderr)
            self.assertIn("scanned 5 commit(s)", res.stdout)

    def test_missing_pr_env_fails_closed(self):
        with tempfile.TemporaryDirectory(prefix="rch-err-") as tmp:
            repo = fresh_repo(tmp)
            commit_file(repo, "init.txt", "init\n", "chore: init")
            res = run_embedded_cli(repo, {"EVENT_NAME": "pull_request"})
            self.assertEqual(res.returncode, 2)
            self.assertIn("fail closed", res.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
