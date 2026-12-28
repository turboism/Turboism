#!/usr/bin/env python3
"""Stdlib runnable suite for scripts/check_remote_hygiene.py (review-fix round 2).

Run:  python3 scripts/test/test_check_remote_hygiene.py
Covers positive/negative path cases (case-insensitive, env templates
forbidden), secret-value signatures incl. fine-grained GitHub PAT (never the
value), the add-then-delete outgoing invariant, merge-resolution bypass,
rename under diff.renames=true, >1 MiB text tokens, malformed push stdin
fails closed, secret-shaped filename redaction, -C hook target resolution
from an unrelated cwd, preservation/idempotence of existing hooks, and
assistant co-author trailers in commit messages.
Runtime-constructed tokens so no literal signature exists in this source.
"""

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
import check_remote_hygiene as crh

GIT = ["git"]
CHECKER = [sys.executable, str(Path(crh.__file__))]


def run_git(repo, *args):
    return subprocess.run(GIT + list(args), cwd=repo, capture_output=True, text=True, check=True)


def fresh_repo(tmp):
    repo = os.path.join(tmp, "fixture")
    os.makedirs(repo)
    run_git(repo, "init", "-q", "-b", "main")
    run_git(repo, "config", "user.name", "Hygiene Test")
    run_git(repo, "config", "user.email", "hygiene@example.invalid")
    return repo


def commit_all(repo, msg):
    run_git(repo, "add", "-A")
    run_git(repo, "commit", "-q", "-m", msg)
    return run_git(repo, "rev-parse", "HEAD").stdout.strip()


def run_checker(repo, *args, stdin_text=None):
    return subprocess.run(
        CHECKER + list(args), cwd=repo, input=stdin_text, capture_output=True, text=True
    )


def ghp(n):
    return "ghp_" + chr(ord("A") + n % 26) * 36


class PathRuleTest(unittest.TestCase):
    def test_positive_allowed_paths(self):
        for p in [
            "src/main/java/dev/turboism/App.java",
            "packaging/plugin.json",
            ".gitignore",
            ".env.example",
            ".github/CONTRIBUTING.md",
            "scripts/dev/build-worktree.sh",
            "compatibility/cubism/verification/cubism-5.3.02-core-model-read.json",
            "sdk/api-contracts/baselines/sdk-api-v2-exact.json",
            "validation/mcp-host-probe/src/dev/turboism/Probe.java",
            "validation/mcp-host-probe/src/META-INF/turboism/plugin.json",
            "gradle/wrapper/gradle-wrapper.jar",
            "docs/notes/Live2D_Cubism.jar.md",
            ".github/workflows/remote-hygiene.yml",
        ]:
            self.assertIsNone(crh.classify_path(p), p)

    def test_ordinary_words_allowed(self):
        for p in [
            "src/prompter/PromptFactory.java",  # 'Prompt', not 'prompts'
            "src/main/resources/agent.properties",
            "tests/env_test.py",
            "src/App.env",  # basename 'App.env', not '.env*'
            "LocalConfig.java",
        ]:  # 'Local' mid-name, no dot-separated .local.
            self.assertIsNone(crh.classify_path(p), p)

    def test_negative_forbidden_paths(self):
        cases = {
            ".agent-artifacts/x/result.md": "segment:.agent-artifacts",
            ".artifacts/cat/g.json": "segment:.artifacts",
            ".research-artifacts/x.md": "segment:.research-artifacts",
            ".pi-subagents/x": "segment:.pi-subagents",
            ".claude/settings.json": "segment:.claude",
            ".cursor/rules/x.mdc": "segment:.cursor",
            ".pi/session.jsonl": "segment:.pi",
            ".windsurf/x": "segment:.windsurf",
            ".specify/memory.json": "segment:.specify",
            "cubism-ref/core-api/observed/host.json": "segment:cubism-ref",
            "docs-internal/notes.md": "segment:docs-internal",
            "docs_internal/notes.md": "segment:docs_internal",
            "evidence/host-session/result.tsv": "path:evidence",
            "generated-references/plugin-public-events.md": "segment:generated-references",
            "host-evidence/5.3.02/result.json": "segment:host-evidence",
            "research/selector-notes.md": "segment:research",
            "spec/plan.md": "path:spec",
            "specs/plan.md": "segment:specs",
            "validation-artifact/report.md": "segment:validation-artifact",
            "validation/mcp-host-probe/out/Probe.class": "validation-output:out",
            "validation/mcp-host-probe/results/result.json": "validation-output:results",
            "validation/mcp-host-probe/probe.jar": "validation-output:*.jar",
            "validation/mcp-host-probe/host.log": "validation-output:*.log",
            "prompts/foo.md": "segment:prompts",
            "AGENTS.md": "basename:agents.md",
            "nested/CLAUDE.md": "basename:claude.md",
            "GEMINI.md": "basename:gemini.md",
            "deep/COPILOT.md": "basename:copilot.md",
            ".AGENTS.md.swp": "basename:.agents.md.swp",
            ".env": "basename:.env",
            "a/.env.production": "basename:.env.*",
            "svc/.env.example": "basename:.env.*",
            "svc/.env.sample": "basename:.env.*",
            ".envrc": "basename:.envrc",
            "local.properties": "basename:local.properties",
            "config.local.json": "basename:*.local.*",
            "notes.swp": "basename:editor-swap",
            "x/.swo": "basename:editor-swap",
            ".#lockfile.txt": "basename:emacs-lock",
            "backup~": "basename:editor-backup",
            ".aider.tags.cache.v3": "basename:.aider*",
            "notes/plan.prompt.md": "suffix:*.prompt.md",
            "packaging/tool/SPEC.md": "basename:spec*.md",
            "packaging/tool/SPEC-LAUNCH.md": "basename:spec*.md",
            "runtime/logs/dialog-transform.log": "path:runtime/logs",
            "RUNTIME/LOGS/host-trace.txt": "path:runtime/logs",
            ".github/copilot-instructions.md": "basename:copilot-instructions.md",
            ".GITHUB/COPILOT-INSTRUCTIONS.MD": "basename:copilot-instructions.md",
            "certs/dev.pem": "suffix:*.pem",
            "keys/private.key": "suffix:*.key",
            "store/app.keystore": "suffix:*.keystore",
            "store/app.jks": "suffix:*.jks",
            "store/app.p12": "suffix:*.p12",
            "store/app.pfx": "suffix:*.pfx",
            "models/sample.cmo3": "suffix:*.cmo3",
            "models/sample.can3": "suffix:*.can3",
            "models/backup.cmo3.bak": "suffix:*.cmo3.bak",
            "art/texture.psd": "suffix:*.psd",
            "live2d/character.moc3": "suffix:*.moc3",
            "vendor/Live2D_Cubism.jar": "cubism-jar:live2d_cubism.jar",
            "vendor/Live2DCubismCore.jar": "cubism-jar:live2dcubismcore.jar",
            "vendor/Live2DCubismMotionSync.jar": "cubism-jar:live2dcubismmotionsync.jar",
            "vendor/Live2DCubismPFUtils.jar": "cubism-jar:live2dcubismpfutils.jar",
            "vendor/jogl-all.jar": "cubism-jar:jogl-all.jar",
        }
        for p, rule in cases.items():
            self.assertEqual(crh.classify_path(p), rule, p)

    def test_case_variant_paths_forbidden(self):
        for p in [
            ".ENV",
            "nested/AGENTS.MD",
            "GEMINI.MD",
            "Prompts/x.md",
            "CUBISM-REF/host.json",
            "DOCS-INTERNAL/migration/x.md",
            "EVIDENCE/host-session/result.tsv",
            "GENERATED-REFERENCES/report.md",
            "HOST-EVIDENCE/result.json",
            "RESEARCH/notes.md",
            ".Agent-Artifacts/x.md",
            ".CLAUDE/set.json",
            ".PI/session.jsonl",
            ".SPECIFY/task.json",
            "App.LOCAL.yaml",
            "nested/COPILOT.MD",
            "RUNTIME/LOGS/trace.log",
            "MODELS/SAMPLE.CMO3",
            "ART/TEXTURE.PSD",
            "LIVE2D/CHARACTER.MOC3",
            "ANIM/TEST.CAN3",
            "BACKUP/MODEL.CMO3.BAK",
            "VENDOR/LIVE2D_CUBISM.JAR",
            "VENDOR/JOGL-ALL.JAR",
        ]:
            self.assertIsNotNone(crh.classify_path(p), p)

    def test_model_and_psd_assets_rejected_in_staged_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-model-asset-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        for forbidden in [
            "heavy.cmo3",
            "clipmask.psd",
            "char.moc3",
            "motion.can3",
            "corrupt.cmo3.bak",
        ]:
            path = Path(repo) / forbidden
            path.write_bytes(b"\x00" * 32)
            run_git(repo, "add", forbidden)
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("heavy.cmo3: suffix:*.cmo3", out.stdout)
        self.assertIn("clipmask.psd: suffix:*.psd", out.stdout)
        self.assertIn("char.moc3: suffix:*.moc3", out.stdout)
        self.assertIn("motion.can3: suffix:*.can3", out.stdout)
        self.assertIn("corrupt.cmo3.bak: suffix:*.cmo3.bak", out.stdout)

    def test_force_added_local_reference_is_rejected_in_staged_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-local-ref-"))
        (Path(repo) / ".gitignore").write_text("/cubism-ref/\n")
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        path = Path(repo) / "cubism-ref" / "host.json"
        path.parent.mkdir(parents=True)
        path.write_text("{}\n")
        run_git(repo, "add", "-f", "cubism-ref/host.json")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("segment:cubism-ref", out.stdout)

    def test_cubism_jars_are_rejected_in_staged_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-cubism-jars-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        vendor = Path(repo) / "vendor"
        vendor.mkdir()
        for name in (
            "Live2D_Cubism.jar",
            "Live2DCubismCore.jar",
            "Live2DCubismMotionSync.jar",
            "Live2DCubismPFUtils.jar",
            "jogl-all.jar",
        ):
            (vendor / name).write_bytes(b"simulated archive fixture")
            run_git(repo, "add", f"vendor/{name}")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        for name in (
            "Live2D_Cubism.jar",
            "Live2DCubismCore.jar",
            "Live2DCubismMotionSync.jar",
            "Live2DCubismPFUtils.jar",
            "jogl-all.jar",
        ):
            self.assertIn(f"vendor/{name}: cubism-jar:{name.lower()}", out.stdout)

    def test_runtime_log_is_rejected_in_staged_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-runtime-log-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        path = Path(repo) / "runtime" / "logs" / "dialog-transform.log"
        path.parent.mkdir(parents=True)
        path.write_text("generated\n")
        run_git(repo, "add", "-f", "runtime/logs/dialog-transform.log")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("path:runtime/logs", out.stdout)


class ContentRuleTest(unittest.TestCase):
    def test_allowed_content(self):
        allowed = [
            'String dir = System.getenv("APPDATA");',
            r"run: echo \${{ secrets.NAME }} > /dev/null",
            "int prompt = 0;",
            "const env = process.env.NODE_ENV;",
            "ak = compute_average(query)",
            "# see the github_pat style docs",  # prefix + <20 chars: not a token
            'String jar = "Live2D_Cubism.jar";',  # external references are not files
            "javap -classpath /opt/refs/Live2DCubismCore.jar com.live2d.sdk.cubism.core.CubismModel",
        ]
        for text in allowed:
            self.assertEqual(crh.scan_content(text.encode()), [], text)

    def test_forbidden_secret_signatures(self):
        cases = {
            "-----BEGIN OPENSSH" + " PRIVATE KEY-----\n"
            "AAAA\n-----END OPENSSH PRIVATE KEY-----": "private-key-block",
            "token=" + ghp(0): "github-pat",
            "fine=" + "github_pat_" + "G" * 40: "github-pat-fine",
            "AKIA" + "0123456789ABCDEF": "aws-access-key",
            "xoxb-" + "123456789012-abcdefghijklmn": "slack-token",
            "sk-proj-" + "abcdefghijklmnopqrstuvwxyz": "openai-api-key",
            "AIza" + "A" * 35: "google-api-key",
            "ghp_" + "B" * 36: "github-pat",  # bare token with no key= prefix
        }
        for text, name in cases.items():
            self.assertIn(name, crh.scan_content(text.encode()), text)

    def test_bom_encoded_secret_is_scanned(self):
        """A BOM-marked UTF-16/32 blob is not binary and its secret signature is seen."""
        text = "token=" + ghp(2)
        blobs = [
            text.encode("utf-16"),  # BOM + LE
            text.encode("utf-32"),  # BOM + LE
            b"\xfe\xff" + text.encode("utf-16-be"),
            b"\x00\x00\xfe\xff" + text.encode("utf-32-be"),
        ]
        for data in blobs:
            self.assertIn("github-pat", crh.scan_content(data), data[:4])
            self.assertIn("github-pat", crh.scan_repository_content("note.txt", data), data[:4])
        plain_binary = b"\x00\x01\x02" + text.encode()
        self.assertEqual(crh.scan_content(plain_binary), [])

    def test_repository_local_machine_values_are_forbidden(self):
        cases = {
            "fixture=" + "/home/" + "r" + "ain/project.cmo3": "local-machine-home",
            "winhome=" + "C:\\Users\\" + "r" + "ain\\docs": "local-machine-home",
            "machome=" + "/Users/" + "r" + "ain/Documents": "local-machine-home",
            "ssh=" + "r" + "ain" + "@172.17.0.1": "local-machine-ssh-host",
            "key=id_ed25519_" + "turboism_arch_rebuild": "local-machine-ssh-key-name",
            "cwd=/workspace/projects/" + "turboism/.worktrees/release": "local-machine-workspace",
            "home2=/home/" + "rain" + "trap/work": "local-machine-home",
            "home3=/home/" + "rain" + "trap341/x": "local-machine-home",
            "winhome2=C:\\Users\\" + "rain" + "trap\\docs": "local-machine-home",
            "winhome3=C:\\Users\\" + "rain" + "trap341\\d": "local-machine-home",
            "ssh2=" + "rain" + "trap@172.17.0.1": "local-machine-ssh-host",
        }
        for text, rule in cases.items():
            self.assertIn(rule, crh.scan_repository_content("script.sh", text.encode()))

    def test_similarly_prefixed_fixture_workspace_is_allowed(self):
        text = "fixture=/workspace/projects/" + "turboism-legacy/cubism-ref"
        self.assertNotIn(
            "local-machine-workspace",
            crh.scan_repository_content("fixture.java", text.encode()),
        )

    def test_all_history_rejects_real_local_workspace(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-local-history-"))
        (Path(repo) / "note.txt").write_text(
            "cwd=/workspace/projects/" + "turboism/.worktrees/private\n"
        )
        commit_all(repo, "add local workspace")
        out = run_checker(repo, "--all")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("value-signature=local-machine-workspace", out.stdout)

    def test_secret_value_never_printed(self):
        secret = ghp(1)
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-secret-"))
        (Path(repo) / "bad.txt").write_text("key=" + secret + "\n")
        commit_all(repo, "add secret")
        out = run_checker(repo, "--all")
        self.assertEqual(out.returncode, 1)
        self.assertNotIn(secret, out.stdout)
        self.assertIn("value-signature=", out.stdout)

    def test_large_text_token_after_old_threshold(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-big-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        secret = ghp(2)
        big = "x" * 1_100_000 + "\nsecret=" + secret + "\n"
        (Path(repo) / "big.txt").write_text(big)
        run_git(repo, "add", "big.txt")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("value-signature=github-pat", out.stdout)
        self.assertNotIn(secret, out.stdout)

    def test_secret_shaped_filename_redacted(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-redact-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        secret = ghp(3)
        os.makedirs(os.path.join(repo, ".pi"))
        (Path(repo) / ".pi" / ("zz_" + secret + ".log")).write_text(
            "x\n"
        )  # token embedded after a word-chars prefix
        run_git(repo, "add", "-A")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1)
        self.assertNotIn(secret, out.stdout)
        self.assertIn("<redacted>", out.stdout)
        self.assertIn("segment:.pi", out.stdout)


class ModeTest(unittest.TestCase):
    def test_outgoing_deletion_of_legacy_forbidden_path_passes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-out-delete-"))
        runtime_logs = Path(repo) / "runtime" / "logs"
        runtime_logs.mkdir(parents=True)
        tracked_log = runtime_logs / "dialog-transform.log"
        tracked_log.write_text("legacy generated output\n")
        base = commit_all(repo, "legacy tracked log")
        tracked_log.unlink()
        head = commit_all(repo, "delete legacy log")
        out = run_checker(repo, "--outgoing", f"{base}..{head}")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

    def test_add_then_delete_outgoing_invariant(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-atd-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "base")
        os.makedirs(os.path.join(repo, ".agent-artifacts"))
        (Path(repo) / ".agent-artifacts" / "x.md").write_text("leak\n")
        commit_all(repo, "add artifact")
        (Path(repo) / ".agent-artifacts" / "x.md").unlink()
        del_sha = commit_all(repo, "delete artifact")
        out = run_checker(repo, "--outgoing", f"{base}..{del_sha}")
        self.assertEqual(out.returncode, 1)
        self.assertIn(".agent-artifacts/x.md", out.stdout)

    def test_merge_resolution_bypass_closed(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-merge-"))
        (Path(repo) / "config.txt").write_text("value=one\n")
        base = commit_all(repo, "base")
        run_git(repo, "checkout", "-q", "-b", "side")
        (Path(repo) / "config.txt").write_text("value=two\n")
        run_git(repo, "commit", "-q", "-am", "side change")
        run_git(repo, "checkout", "-q", "main")
        (Path(repo) / "config.txt").write_text("value=three\n")
        run_git(repo, "commit", "-q", "-am", "main change")
        p = subprocess.run(GIT + ["merge", "side"], cwd=repo, capture_output=True, text=True)
        self.assertNotEqual(p.returncode, 0)  # conflict expected
        secret = ghp(4)
        # resolution introduces BOTH a secret value and a forbidden path that
        # exist in no parent tree: only the merge result carries them
        (Path(repo) / "config.txt").write_text("value=merged\nSECRET=" + secret + "\n")
        os.makedirs(os.path.join(repo, ".agent-artifacts"))
        (Path(repo) / ".agent-artifacts" / "report.md").write_text("resolution-only\n")
        run_git(repo, "add", "-A")
        run_git(repo, "commit", "-q", "--no-edit")  # completes the merge
        merge_sha = run_git(repo, "rev-parse", "HEAD").stdout.strip()
        parents = run_git(repo, "rev-list", "--parents", "-n", "1", "HEAD").stdout.split()
        self.assertEqual(len(parents), 3, "expected a real 2-parent merge commit")
        out = run_checker(repo, "--outgoing", f"{base}..{merge_sha}")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(".agent-artifacts/report.md", out.stdout)
        self.assertIn("value-signature=github-pat", out.stdout)
        self.assertNotIn(secret, out.stdout)

    def test_rename_mutation_detected_with_renames_enabled(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-rename-"))
        run_git(repo, "config", "diff.renames", "true")
        lines = "\n".join(f"line {i:03d} alpha beta gamma delta" for i in range(300))
        (Path(repo) / "similar.txt").write_text(lines + "\n")
        base = commit_all(repo, "base")
        os.rename(os.path.join(repo, "similar.txt"), os.path.join(repo, "renamed.txt"))
        with open(os.path.join(repo, "renamed.txt"), "a") as fh:
            fh.write("secret=" + ghp(5) + "\n")
        head = commit_all(repo, "rename+mutation")
        out = run_checker(repo, "--outgoing", f"{base}..{head}")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("value-signature=github-pat", out.stdout)

    def test_outgoing_clean_range_passes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-clean-"))
        (Path(repo) / "a.txt").write_text("x\n")
        base = commit_all(repo, "base")
        (Path(repo) / "b.txt").write_text("y\n")
        head = commit_all(repo, "add clean")
        out = run_checker(repo, "--outgoing", f"{base}..{head}")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

    def test_git_error_fails_closed_without_traceback(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-giterr-"))
        (Path(repo) / "a.txt").write_text("x\n")
        commit_all(repo, "base")
        head = run_git(repo, "rev-parse", "HEAD").stdout.strip()
        out = run_checker(repo, "--outgoing", f"not-a-revision..{head}")
        self.assertEqual(out.returncode, 2)
        self.assertNotIn("Traceback", out.stderr)
        self.assertNotIn("TypeError", out.stderr)
        self.assertIn("refusing (fail closed)", out.stderr)

    def test_worktree_mode_scans_tracked_index_without_reading_ignored_env(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-worktree-"))
        (Path(repo) / ".gitignore").write_text(".env\n")
        (Path(repo) / "config.txt").write_text("fixture=/remote/fixture.cmo3\n")
        commit_all(repo, "base")
        (Path(repo) / ".env").write_text(
            "TURBOISM_HOST_VALIDATION_SSH_HOST=" + "r" + "ain" + "@172.17.0.1\n"
        )
        out = run_checker(repo, "--worktree")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

        (Path(repo) / "config.txt").write_text("fixture=" + "/home/" + "r" + "ain/project.cmo3\n")
        out = run_checker(repo, "--worktree")
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("value-signature=local-machine-home", out.stdout)

    def test_staged_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-staged-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        (Path(repo) / ".env").write_text("KEY=value\n")
        run_git(repo, "add", ".env")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 1)
        self.assertIn(".env", out.stdout)
        self.assertNotIn("KEY=value", out.stdout)

    def test_staged_deletion_of_forbidden_path_passes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-staged-delete-"))
        runtime_logs = Path(repo) / "runtime" / "logs"
        runtime_logs.mkdir(parents=True)
        tracked_log = runtime_logs / "dialog-transform.log"
        tracked_log.write_text("legacy generated output\n")
        commit_all(repo, "legacy tracked log")
        tracked_log.unlink()
        run_git(repo, "add", "-u")
        out = run_checker(repo, "--staged")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

    def test_all_history_mode(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-all-"))
        os.makedirs(os.path.join(repo, "prompts"))
        (Path(repo) / "prompts" / "x.prompt.md").write_text("leak\n")
        commit_all(repo, "add prompt")
        (Path(repo) / "prompts" / "x.prompt.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "cleanup")
        out = run_checker(repo, "--all")
        self.assertEqual(out.returncode, 1)
        self.assertIn("prompts/x.prompt.md", out.stdout)

    def test_boundary_missing_full_scan_and_write_back(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-missing-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        head = commit_all(repo, "initial commit")
        boundary = os.path.join(repo, "boundary.json")
        self.assertFalse(os.path.exists(boundary))

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertIn("clean (scanned 1, skipped 0)", out.stdout)
        self.assertTrue(os.path.exists(boundary))

        with open(boundary, encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["rules_fingerprint"], crh.compute_rules_fingerprint())
        self.assertEqual(data["tips"], [head])

    def test_boundary_hit_scans_only_new_commits(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-hit-"))
        os.makedirs(os.path.join(repo, "prompts"))
        (Path(repo) / "prompts" / "x.prompt.md").write_text("leak\n")
        commit_all(repo, "early leak")
        (Path(repo) / "prompts" / "x.prompt.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "cleanup")

        boundary = os.path.join(repo, "boundary.json")
        with open(boundary, "w", encoding="utf-8") as fh:
            json.dump(
                {
                    "rules_fingerprint": crh.compute_rules_fingerprint(),
                    "tips": [base],
                },
                fh,
            )

        (Path(repo) / "new.txt").write_text("clean\n")
        new_head = commit_all(repo, "new commit")

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertIn("clean (scanned 1, skipped 2)", out.stdout)

        with open(boundary, encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["rules_fingerprint"], crh.compute_rules_fingerprint())
        self.assertEqual(data["tips"], sorted([base, new_head]))

    def test_boundary_fingerprint_mismatch_falls_back_to_full_scan(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-mismatch-"))
        os.makedirs(os.path.join(repo, "prompts"))
        (Path(repo) / "prompts" / "x.prompt.md").write_text("leak\n")
        commit_all(repo, "early leak")
        (Path(repo) / "prompts" / "x.prompt.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "cleanup")

        boundary = os.path.join(repo, "boundary.json")
        with open(boundary, "w", encoding="utf-8") as fh:
            json.dump(
                {
                    "rules_fingerprint": "outdated_fingerprint_0123456789abcdef",
                    "tips": [base],
                },
                fh,
            )

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("prompts/x.prompt.md", out.stdout)

    def test_boundary_fingerprint_mismatch_clean_rewrites_boundary(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-rewrite-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        head = commit_all(repo, "base")

        boundary = os.path.join(repo, "boundary.json")
        with open(boundary, "w", encoding="utf-8") as fh:
            json.dump(
                {
                    "rules_fingerprint": "old_fingerprint",
                    "tips": [head],
                },
                fh,
            )

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertIn("clean (scanned 1, skipped 0)", out.stdout)

        with open(boundary, encoding="utf-8") as fh:
            data = json.load(fh)
        self.assertEqual(data["rules_fingerprint"], crh.compute_rules_fingerprint())
        self.assertEqual(data["tips"], [head])

    def test_boundary_corrupt_falls_back_to_full_scan(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-corrupt-"))
        os.makedirs(os.path.join(repo, "prompts"))
        (Path(repo) / "prompts" / "x.prompt.md").write_text("leak\n")
        commit_all(repo, "early leak")
        (Path(repo) / "prompts" / "x.prompt.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "cleanup")

        boundary = os.path.join(repo, "boundary.json")
        with open(boundary, "w", encoding="utf-8") as fh:
            fh.write("corrupted json content {{{")

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn("prompts/x.prompt.md", out.stdout)

    def test_boundary_violation_exit_code_unchanged_and_file_not_updated(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-violation-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "clean base")

        boundary = os.path.join(repo, "boundary.json")
        with open(boundary, "w", encoding="utf-8") as fh:
            json.dump(
                {
                    "rules_fingerprint": crh.compute_rules_fingerprint(),
                    "tips": [base],
                },
                fh,
            )
        initial_boundary_text = Path(boundary).read_text()

        (Path(repo) / ".env").write_text("SECRET=leaked\n")
        commit_all(repo, "add secret env")

        out = run_checker(repo, "--all", "--boundary-file", boundary)
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(".env: basename:.env", out.stdout)
        self.assertEqual(Path(boundary).read_text(), initial_boundary_text)

    def test_boundary_file_disallowed_with_non_all_modes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-bd-disallowed-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "base")
        out = run_checker(repo, "--staged", "--boundary-file", "boundary.json")
        self.assertEqual(out.returncode, 2)
        self.assertIn("--boundary-file can only be used with --all", out.stderr)


class HookTest(unittest.TestCase):
    def test_install_hooks_targets_requested_repo_from_other_cwd(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-ctgt-"))
        caller = tempfile.mkdtemp(prefix="crh-caller-")
        out = subprocess.run(
            CHECKER + ["--install-hooks", "-C", repo], cwd=caller, capture_output=True, text=True
        )
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertTrue(os.path.exists(os.path.join(repo, ".git", "hooks", "pre-commit")))
        self.assertTrue(os.path.exists(os.path.join(repo, ".git", "hooks", "commit-msg")))
        self.assertTrue(os.path.exists(os.path.join(repo, ".git", "hooks", "pre-push")))
        for hook_name in ("pre-commit", "commit-msg", "pre-push"):
            hook_path = os.path.join(repo, ".git", "hooks", hook_name)
            self.assertTrue(os.access(hook_path, os.X_OK), hook_name)
        # nothing may land in the caller cwd
        self.assertEqual(os.listdir(caller), [])

    def test_existing_different_hook_preserved_fail_closed(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-presrv-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        custom = "#!/bin/sh\necho custom\n"
        path = os.path.join(hooks, "pre-commit")
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(custom)
        os.chmod(path, 0o700)
        mode_before = os.stat(path).st_mode
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 2)
        self.assertIn("refusing to overwrite", out.stderr)
        with open(path, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), custom)  # bytes preserved
        self.assertEqual(os.stat(path).st_mode, mode_before)  # mode preserved
        self.assertFalse(os.path.exists(os.path.join(hooks, "commit-msg")))
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-push")))

    def test_identical_existing_hook_made_executable_and_stable(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-idem-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        path = os.path.join(hooks, "pre-commit")
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(crh.PRE_COMMIT_HOOK)
        os.chmod(path, 0o600)
        mode_before = os.stat(path).st_mode
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        with open(path, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), crh.PRE_COMMIT_HOOK)  # untouched bytes
        self.assertEqual(os.stat(path).st_mode & 0o111, 0o100)  # user-exec bit on
        self.assertEqual(os.stat(path).st_mode & 0o077, mode_before & 0o077)  # other bits kept
        # idempotent second install: bytes and mode stable
        mode_after = os.stat(path).st_mode
        out2 = run_checker(repo, "--install-hooks")
        self.assertEqual(out2.returncode, 0, out2.stdout + out2.stderr)
        with open(path, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), crh.PRE_COMMIT_HOOK)
        self.assertEqual(os.stat(path).st_mode, mode_after)
        self.assertTrue(os.path.exists(os.path.join(hooks, "commit-msg")))
        self.assertTrue(os.path.exists(os.path.join(hooks, "pre-push")))

    def test_hook_install_atomic_reverse_order(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-atomic-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        custom = "#!/bin/sh\necho custom-push\n"
        path = os.path.join(hooks, "pre-push")
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(custom)
        os.chmod(path, 0o700)
        mode_before = os.stat(path).st_mode
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 2)
        self.assertIn("refusing to overwrite", out.stderr)
        with open(path, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), custom)  # differing hook preserved
        self.assertEqual(os.stat(path).st_mode, mode_before)  # mode preserved
        # no partial write: the missing pre-commit and commit-msg must not have been created
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-commit")))
        self.assertFalse(os.path.exists(os.path.join(hooks, "commit-msg")))

    def test_hook_install_atomic_existing_commit_msg_differs(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-atomic-cm-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        custom = "#!/bin/sh\necho custom-commit-msg\n"
        path = os.path.join(hooks, "commit-msg")
        with open(path, "w", encoding="utf-8") as fh:
            fh.write(custom)
        os.chmod(path, 0o700)
        mode_before = os.stat(path).st_mode
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 2)
        self.assertIn("refusing to overwrite", out.stderr)
        with open(path, encoding="utf-8") as fh:
            self.assertEqual(fh.read(), custom)
        self.assertEqual(os.stat(path).st_mode, mode_before)
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-commit")))
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-push")))

    def test_hook_dangling_symlink_fails_closed_no_partial_writes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-sym-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        target = os.path.join(hooks, "pre-push-target.sh")  # must never be created
        link = os.path.join(hooks, "pre-push")
        os.symlink(target, link)
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 2)
        self.assertIn("symlink", out.stderr)
        self.assertTrue(os.path.islink(link))  # the symlink itself untouched
        self.assertFalse(os.path.exists(target))  # dangling target NOT created
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-commit")))

    def test_hook_live_symlink_fails_closed_target_untouched(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-syml-"))
        hooks = os.path.join(repo, ".git", "hooks")
        os.makedirs(hooks, exist_ok=True)
        target = os.path.join(hooks, "shared-hook.sh")
        with open(target, "w") as fh:
            fh.write("#!/bin/sh\necho shared\n")
        os.chmod(target, 0o600)
        mode_before = os.stat(target).st_mode
        link = os.path.join(hooks, "pre-push")
        os.symlink(target, link)
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 2)
        self.assertIn("symlink", out.stderr)
        self.assertTrue(os.path.islink(link))
        with open(target) as fh:
            self.assertEqual(fh.read(), "#!/bin/sh\necho shared\n")  # target bytes untouched
        self.assertEqual(os.stat(target).st_mode, mode_before)  # target mode untouched
        self.assertFalse(os.path.exists(os.path.join(hooks, "pre-commit")))

    def test_parse_push_lines_and_malformed(self):
        a = "1" * 40
        b = "2" * 40
        c = "3" * 40
        entries = crh.parse_push_lines(
            "refs/heads/main {} refs/heads/main {}\nrefs/heads/main {} refs/heads/main {}\n".format(
                a, ZERO := "0" * 40, b, c
            )
        )
        self.assertEqual(len(entries), 2)
        self.assertEqual(entries[0], ("refs/heads/main", a, "refs/heads/main", ZERO))
        self.assertEqual(entries[1], ("refs/heads/main", b, "refs/heads/main", c))

    def test_rewrite_history_prepush_gate_operable(self):
        # first history-rewrite push: remote SHA is unavailable locally
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-rw-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "clean base")
        tip = run_git(repo, "rev-parse", "HEAD").stdout.strip()
        out = run_checker(
            repo,
            "--outgoing-stdin",
            stdin_text="refs/heads/main {} refs/heads/main {}\n".format(
                tip, "07801110645aedbccb433e81e06109c631f1e026"
            ),
        )
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertIn("clean", out.stdout)

    def test_unavailable_remote_sha_full_scan_not_skip(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-rw2-"))
        os.makedirs(os.path.join(repo, ".agent-artifacts"))
        (Path(repo) / ".agent-artifacts" / "early.md").write_text("leak\n")
        commit_all(repo, "early forbidden")
        (Path(repo) / ".agent-artifacts" / "early.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        commit_all(repo, "clean tip")
        tip = run_git(repo, "rev-parse", "HEAD").stdout.strip()
        out = run_checker(
            repo,
            "--outgoing-stdin",
            stdin_text="refs/heads/main {} refs/heads/main {}\n".format(
                tip, "07801110645aedbccb433e81e06109c631f1e026"
            ),
        )
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(".agent-artifacts/early.md", out.stdout)

    def test_non_ancestor_remote_sha_scans_all_local_history(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-na-"))
        os.makedirs(os.path.join(repo, ".agent-artifacts"))
        (Path(repo) / ".agent-artifacts" / "early.md").write_text("leak\n")
        commit_all(repo, "early forbidden")
        (Path(repo) / ".agent-artifacts" / "early.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        main_tip = commit_all(repo, "main tip")
        # divergent branch tip: available locally but NOT an ancestor of main_tip
        run_git(repo, "checkout", "-q", "-b", "side", main_tip + "~1")
        (Path(repo) / "side.txt").write_text("side\n")
        run_git(repo, "add", "-A")
        run_git(repo, "commit", "-q", "-m", "side")
        side = run_git(repo, "rev-parse", "HEAD").stdout.strip()
        self.assertEqual(crh.resolve_push_base(repo, main_tip, side), None)  # non-ff
        out = run_checker(
            repo,
            "--outgoing-stdin",
            stdin_text=f"refs/heads/main {main_tip} refs/heads/main {side}\n",
        )
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(".agent-artifacts/early.md", out.stdout)

    def test_fast_forward_forbidden_deletion_passes(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-ff-delete-"))
        runtime_logs = Path(repo) / "runtime" / "logs"
        runtime_logs.mkdir(parents=True)
        tracked_log = runtime_logs / "dialog-transform.log"
        tracked_log.write_text("legacy generated output\n")
        base = commit_all(repo, "remote legacy log")
        tracked_log.unlink()
        tip = commit_all(repo, "delete legacy log")
        out = run_checker(
            repo,
            "--outgoing-stdin",
            stdin_text=f"refs/heads/main {tip} refs/heads/main {base}\n",
        )
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

    def test_fast_forward_scans_only_outgoing_range(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-ff-"))
        os.makedirs(os.path.join(repo, ".agent-artifacts"))
        (Path(repo) / ".agent-artifacts" / "early.md").write_text("leak\n")
        commit_all(repo, "early forbidden")
        (Path(repo) / ".agent-artifacts" / "early.md").unlink()
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "remote base")  # available local ancestor
        self.assertEqual(crh.resolve_push_base(repo, base, base), base)
        (Path(repo) / "more.txt").write_text("more\n")
        tip = commit_all(repo, "outgoing")
        out = run_checker(
            repo,
            "--outgoing-stdin",
            stdin_text=f"refs/heads/main {tip} refs/heads/main {base}\n",
        )
        # only the outgoing range is scanned: the early forbidden commit is
        # already on the remote and must NOT block a clean fast-forward
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

    def test_malformed_push_stdin_fails_closed(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-badstdin-"))
        out = run_checker(
            repo, "--outgoing-stdin", stdin_text="refs/heads/main %s refs/heads/main\n" % ("1" * 40)
        )
        self.assertEqual(out.returncode, 2)
        self.assertIn("malformed", out.stderr)

    def test_empty_push_stdin_fails_closed(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-emptystdin-"))
        out = run_checker(repo, "--outgoing-stdin", stdin_text="")
        self.assertEqual(out.returncode, 2)
        self.assertIn("no push refs", out.stderr)


class CommitMessageRuleTest(unittest.TestCase):
    def test_assistant_coauthor_trailer_rejected(self):
        for identity in (
            "Aider",
            "Amp",
            "Claude",
            "Cline",
            "Codex",
            "Copilot",
            "Cursor",
            "DeepSeek V4.1 Flash",
            "Devin",
            "Gemini",
            "GLM",
            "Kiro",
            "Mistral",
            "Mistral Vibe",
            "mistral-vibe",
            "OpenHands",
            "Sisyphus",
            "Vibe",
            "Windsurf",
        ):
            message = (
                "fix(scope): describe the change\n\n"
                f"Co-authored-by: {identity} <assistant@example.invalid>\n"
            )
            self.assertEqual(
                crh.scan_commit_message(message), [crh.ASSISTANT_COAUTHOR_RULE], identity
            )
        self.assertEqual(
            crh.scan_commit_message(
                "fix(scope): x\n\nco-authored-by: GitHub COPILOT <a@b.invalid>"
            ),
            [crh.ASSISTANT_COAUTHOR_RULE],
        )

    def test_vendor_domain_coauthor_trailer_rejected(self):
        self.assertEqual(
            crh.scan_commit_message(
                "fix(scope): domain only\n\nCo-authored-by: <noreply@anthropic.com>\n"
            ),
            [crh.ASSISTANT_COAUTHOR_RULE],
        )
        for domain in (
            "aider.chat",
            "all-hands.dev",
            "ampcode.com",
            "anthropic.com",
            "cline.bot",
            "codeium.com",
            "cognition.ai",
            "cursor.com",
            "deepseek.com",
            "mistral.ai",
            "openai.com",
            "zhipuai.cn",
        ):
            for trailer in (
                f"Co-authored-by: <noreply@{domain}>",
                f"Co-authored-by: Anonymous <noreply@{domain}>",
                f"Co-authored-by: Contributor <bot@sub.{domain}>",
            ):
                message = f"fix(scope): describe the change\n\n{trailer}\n"
                self.assertEqual(
                    crh.scan_commit_message(message), [crh.ASSISTANT_COAUTHOR_RULE], trailer
                )

    def test_human_and_automation_trailers_allowed(self):
        for trailer in (
            "Co-authored-by: 雨困 <raintrap341@gmail.com>",
            "Co-authored-by: Jane Doe <jane@example.com>",
            "Co-authored-by: Jane Campbell <jcampbell@example.com>",
            "Co-authored-by: Alex Champion <achampion@example.com>",
            "Co-authored-by: Sam Vibes <svibes@example.com>",
            "Co-authored-by: google-labs-stitch[bot] <315546542+google-labs-stitch[bot]@users.noreply.github.com>",
            "Co-authored-by: github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism-plugin-directory[bot] <12345+turboism-plugin-directory[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism[bot] <12345+turboism[bot]@users.noreply.github.com>",
            "Co-authored-by: turboism-agent <agent@turboism.dev>",
        ):
            message = f"fix(scope): describe the change\n\n{trailer}\n"
            self.assertEqual(crh.scan_commit_message(message), [], trailer)

        prose_message = (
            "fix(scope): mention amp, glm, vibe, and noreply@anthropic.com in body\n\n"
            "Body prose discussing amp, glm, and vibe should not be rejected.\n"
        )
        self.assertEqual(crh.scan_commit_message(prose_message), [])

    def test_accepted_bot_combined_with_assistant_trailer_rejected(self):
        bot_first = (
            "fix(scope): mixed trailers\n\n"
            "Co-authored-by: google-labs-stitch[bot] <315546542+google-labs-stitch[bot]@users.noreply.github.com>\n"
            "Co-authored-by: Claude <noreply@anthropic.com>\n"
        )
        self.assertEqual(crh.scan_commit_message(bot_first), [crh.ASSISTANT_COAUTHOR_RULE])

        assistant_first = (
            "fix(scope): mixed trailers reverse\n\n"
            "Co-authored-by: Windsurf <assistant@example.invalid>\n"
            "Co-authored-by: github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>\n"
        )
        self.assertEqual(crh.scan_commit_message(assistant_first), [crh.ASSISTANT_COAUTHOR_RULE])

    def test_commit_msg_mode_blocks_ai_and_allows_human_and_workspace_bots(self):
        tmp = tempfile.mkdtemp(prefix="crh-commit-msg-")
        bad_file = Path(tmp) / "BAD_MSG"
        bad_file.write_text(
            "feat(hooks): add guard\n\nCo-authored-by: Claude Opus 4.6 <noreply@anthropic.com>\n",
            encoding="utf-8",
        )
        out = run_checker(tmp, "--commit-msg", str(bad_file))
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(crh.ASSISTANT_COAUTHOR_RULE, out.stdout)

        for name in (
            "Jane Doe <jane@example.com>",
            "google-labs-stitch[bot] <google-labs-stitch[bot]@users.noreply.github.com>",
            "github-actions[bot] <41898282+github-actions[bot]@users.noreply.github.com>",
            "turboism-plugin-directory[bot] <bot@turboism.dev>",
            "turboism[bot] <bot@turboism.dev>",
            "turboism-agent <agent@turboism.dev>",
        ):
            good_file = Path(tmp) / "GOOD_MSG"
            good_file.write_text(
                f"feat(hooks): add guard\n\nCo-authored-by: {name}\n",
                encoding="utf-8",
            )
            out = run_checker(tmp, "--commit-msg", str(good_file))
            self.assertEqual(out.returncode, 0, f"{name}: {out.stdout}{out.stderr}")

    def test_commit_msg_strip_coauthor_removes_ai_and_preserves_human(self):
        tmp = tempfile.mkdtemp(prefix="crh-strip-")
        msg_file = Path(tmp) / "COMMIT_EDITMSG"
        msg_file.write_text(
            "feat(hooks): add guard\n\n"
            "Detailed explanation.\n\n"
            "Co-authored-by: Jane Doe <jane@example.com>\n"
            "Co-authored-by: google-labs-stitch[bot] <315546542+google-labs-stitch[bot]@users.noreply.github.com>\n"
            "Co-authored-by: Claude <noreply@anthropic.com>\n"
            "Co-authored-by: <noreply@openai.com>\n"
            "Co-authored-by: Copilot <223556219+Copilot@users.noreply.github.com>\n",
            encoding="utf-8",
        )
        out = run_checker(tmp, "--commit-msg", str(msg_file), "--strip-coauthor")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)
        self.assertIn("stripped 3", out.stdout)
        updated = msg_file.read_text(encoding="utf-8")
        self.assertIn("Co-authored-by: Jane Doe <jane@example.com>", updated)
        self.assertIn("Co-authored-by: google-labs-stitch[bot]", updated)
        self.assertNotIn("Claude", updated)
        self.assertNotIn("openai.com", updated)
        self.assertNotIn("Copilot", updated)
        self.assertEqual(crh.scan_commit_message(updated), [])

    def test_commit_msg_missing_file_fails_closed(self):
        tmp = tempfile.mkdtemp(prefix="crh-missing-msg-")
        out = run_checker(tmp, "--commit-msg", os.path.join(tmp, "DOES_NOT_EXIST"))
        self.assertEqual(out.returncode, 2)
        self.assertIn("refusing (fail closed)", out.stderr)

    def test_strip_coauthor_disallowed_without_commit_msg(self):
        tmp = tempfile.mkdtemp(prefix="crh-strip-bad-")
        out = run_checker(tmp, "--staged", "--strip-coauthor")
        self.assertEqual(out.returncode, 2)
        self.assertIn("--strip-coauthor can only be used with --commit-msg", out.stderr)

    def test_installed_commit_msg_hook_blocks_and_strips_end_to_end(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-e2e-cm-"))
        scripts_dir = Path(repo) / "scripts"
        scripts_dir.mkdir(parents=True)
        # Symlink checker and packaging deny list into the fixture repo so the
        # generated hook resolves $repo/scripts/check_remote_hygiene.py.
        os.symlink(crh.__file__, scripts_dir / "check_remote_hygiene.py")
        packaging_dir = Path(repo) / "packaging"
        packaging_dir.mkdir(parents=True)
        os.symlink(
            str(crh.FORBIDDEN_CUBISM_JAR_LIST),
            packaging_dir / "forbidden-cubism-jars.txt",
        )
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

        (Path(repo) / "a.txt").write_text("hello\n", encoding="utf-8")
        run_git(repo, "add", "a.txt")

        # 1. AI co-author trailer is rejected by default.
        bad_commit = subprocess.run(
            GIT
            + [
                "commit",
                "-q",
                "-m",
                "feat: blocked\n\nCo-authored-by: Claude <noreply@anthropic.com>",
            ],
            cwd=repo,
            capture_output=True,
            text=True,
        )
        self.assertNotEqual(bad_commit.returncode, 0)
        self.assertIn(crh.ASSISTANT_COAUTHOR_RULE, bad_commit.stdout + bad_commit.stderr)

        # 2. Strip mode strips AI trailer and allows commit to succeed.
        strip_env = dict(os.environ, TURBOISM_STRIP_COAUTHOR="1")
        stripped_commit = subprocess.run(
            GIT
            + [
                "commit",
                "-q",
                "-m",
                "feat: stripped\n\nCo-authored-by: Claude <noreply@anthropic.com>",
            ],
            cwd=repo,
            env=strip_env,
            capture_output=True,
            text=True,
        )
        self.assertEqual(
            stripped_commit.returncode, 0, stripped_commit.stdout + stripped_commit.stderr
        )
        committed_msg = run_git(repo, "log", "-1", "--pretty=%B").stdout
        self.assertNotIn("Claude", committed_msg)
        self.assertIn("feat: stripped", committed_msg)

        # 3. Accepted workspace bots and human co-author succeed in blocking mode.
        (Path(repo) / "b.txt").write_text("world\n", encoding="utf-8")
        run_git(repo, "add", "b.txt")
        bot_env = dict(
            os.environ,
            GIT_AUTHOR_NAME="google-labs-stitch[bot]",
            GIT_AUTHOR_EMAIL="google-labs-stitch[bot]@users.noreply.github.com",
        )
        bot_commit = subprocess.run(
            GIT
            + [
                "commit",
                "-q",
                "-m",
                "chore: bot commit\n\nCo-authored-by: Jane Doe <jane@example.com>",
            ],
            cwd=repo,
            env=bot_env,
            capture_output=True,
            text=True,
        )
        self.assertEqual(bot_commit.returncode, 0, bot_commit.stdout + bot_commit.stderr)

    def test_outgoing_push_rejects_assistant_trailer(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-coauthor-"))
        (Path(repo) / "ok.txt").write_text("fine\n")
        base = commit_all(repo, "clean base")
        (Path(repo) / "more.txt").write_text("more\n")
        tip = commit_all(
            repo,
            "fix(scope): landed with attribution\n\n"
            "Co-authored-by: Copilot <223556219+assistant@example.invalid>",
        )
        out = run_checker(repo, "--outgoing", base + ".." + tip)
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(tip + ": " + crh.ASSISTANT_COAUTHOR_RULE, out.stdout)

    def test_commit_headers_reject_ai_author_committer_and_vendor_domains(self):
        # AI Author only
        header_author = (
            "tree " + "1" * 40 + "\n"
            "author Mistral Vibe <vibe@mistral.ai> 1735000000 +0000\n"
            "committer Jane Doe <jane@example.com> 1735000000 +0000\n"
        )
        self.assertEqual(crh.scan_commit_headers(header_author), [crh.ASSISTANT_AUTHOR_RULE])

        # AI Committer only
        header_committer = (
            "tree " + "1" * 40 + "\n"
            "author Jane Doe <jane@example.com> 1735000000 +0000\n"
            "committer Mistral Vibe <vibe@mistral.ai> 1735000000 +0000\n"
        )
        self.assertEqual(crh.scan_commit_headers(header_committer), [crh.ASSISTANT_COMMITTER_RULE])

        # Both AI Author and AI Committer
        header_both = (
            "tree " + "1" * 40 + "\n"
            "author Mistral Vibe <vibe@mistral.ai> 1735000000 +0000\n"
            "committer Claude <noreply@anthropic.com> 1735000000 +0000\n"
        )
        self.assertEqual(
            crh.scan_commit_headers(header_both),
            [crh.ASSISTANT_AUTHOR_RULE, crh.ASSISTANT_COMMITTER_RULE],
        )

        # Email-only vendor domain match (neutral name, vendor domain & subdomain)
        for domain in crh.ASSISTANT_COAUTHOR_DOMAINS:
            for email in (f"noreply@{domain}", f"bot@sub.{domain}"):
                header_domain = (
                    "tree " + "1" * 40 + "\n"
                    f"author Anonymous Contributor <{email}> 1735000000 +0000\n"
                    "committer Jane Doe <jane@example.com> 1735000000 +0000\n"
                )
                self.assertEqual(
                    crh.scan_commit_headers(header_domain),
                    [crh.ASSISTANT_AUTHOR_RULE],
                    email,
                )

    def test_commit_headers_allow_humans_and_all_five_accepted_bots(self):
        allowed = (
            ("RainTrap341", "raintrap341@gmail.com"),
            ("雨困", "raintrap341@gmail.com"),
            ("Jane Campbell", "jcampbell@example.com"),
            ("Alex Champion", "achampion@example.com"),
            ("Sam Vibes", "svibes@example.com"),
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
            ("Turboism Agent", "agent@turboism.dev"),
        )
        for name, email in allowed:
            header = (
                "tree " + "1" * 40 + "\n"
                f"author {name} <{email}> 1735000000 +0000\n"
                f"committer {name} <{email}> 1735000000 +0000\n"
            )
            self.assertEqual(crh.scan_commit_headers(header), [], f"{name} <{email}>")

    def test_outgoing_and_all_reject_ai_author_and_committer_without_trailer(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-ai-ident-"))
        (Path(repo) / "ok.txt").write_text("fine\n", encoding="utf-8")
        base = commit_all(repo, "chore: clean base")

        # Commit 1: Mistral Vibe as both Author and Committer, no Co-authored-by trailer.
        (Path(repo) / "vibe.txt").write_text("vibe\n", encoding="utf-8")
        run_git(repo, "add", "vibe.txt")
        vibe_env = dict(
            os.environ,
            GIT_AUTHOR_NAME="Mistral Vibe",
            GIT_AUTHOR_EMAIL="vibe@mistral.ai",
            GIT_COMMITTER_NAME="Mistral Vibe",
            GIT_COMMITTER_EMAIL="vibe@mistral.ai",
        )
        subprocess.run(
            GIT + ["commit", "-q", "-m", "fix: clean subject without trailer"],
            cwd=repo,
            env=vibe_env,
            capture_output=True,
            text=True,
            check=True,
        )
        vibe_sha = run_git(repo, "rev-parse", "HEAD").stdout.strip()

        # Commit 2: Human author, AI committer (vendor domain only).
        (Path(repo) / "committer.txt").write_text("c\n", encoding="utf-8")
        run_git(repo, "add", "committer.txt")
        committer_env = dict(
            os.environ,
            GIT_AUTHOR_NAME="Jane Doe",
            GIT_AUTHOR_EMAIL="jane@example.com",
            GIT_COMMITTER_NAME="Anonymous",
            GIT_COMMITTER_EMAIL="noreply@anthropic.com",
        )
        subprocess.run(
            GIT + ["commit", "-q", "-m", "fix: human author with AI committer"],
            cwd=repo,
            env=committer_env,
            capture_output=True,
            text=True,
            check=True,
        )
        committer_sha = run_git(repo, "rev-parse", "HEAD").stdout.strip()

        for mode_args in (["--outgoing", base + ".." + committer_sha], ["--all"]):
            out = run_checker(repo, *mode_args)
            self.assertEqual(out.returncode, 1, f"{mode_args}: {out.stdout}{out.stderr}")
            self.assertIn(f"{vibe_sha}: {crh.ASSISTANT_AUTHOR_RULE}", out.stdout)
            self.assertIn(f"{vibe_sha}: {crh.ASSISTANT_COMMITTER_RULE}", out.stdout)
            self.assertIn(f"{committer_sha}: {crh.ASSISTANT_COMMITTER_RULE}", out.stdout)
            self.assertNotIn(f"{committer_sha}: {crh.ASSISTANT_AUTHOR_RULE}", out.stdout)
            # Never leak names, emails, or commit message bodies.
            combined = out.stdout + out.stderr
            self.assertNotIn("Mistral Vibe", combined)
            self.assertNotIn("vibe@mistral.ai", combined)
            self.assertNotIn("noreply@anthropic.com", combined)
            self.assertNotIn("clean subject without trailer", combined)

    def test_commit_msg_mode_blocks_ai_author_committer_even_with_strip_coauthor(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-cm-ident-"))
        msg_file = Path(repo) / "COMMIT_EDITMSG"
        msg_file.write_text(
            "fix: clean subject\n\nCo-authored-by: Claude <noreply@anthropic.com>\n",
            encoding="utf-8",
        )
        ai_env = dict(
            os.environ,
            GIT_AUTHOR_NAME="Mistral Vibe",
            GIT_AUTHOR_EMAIL="vibe@mistral.ai",
            GIT_COMMITTER_NAME="Jane Doe",
            GIT_COMMITTER_EMAIL="jane@example.com",
        )
        out = subprocess.run(
            CHECKER + ["-C", repo, "--commit-msg", str(msg_file), "--strip-coauthor"],
            cwd=repo,
            env=ai_env,
            capture_output=True,
            text=True,
        )
        self.assertEqual(out.returncode, 1, out.stdout + out.stderr)
        self.assertIn(crh.ASSISTANT_AUTHOR_RULE, out.stdout)
        self.assertNotIn(crh.ASSISTANT_COMMITTER_RULE, out.stdout)
        self.assertNotIn(crh.ASSISTANT_COAUTHOR_RULE, out.stdout)
        self.assertNotIn("Mistral Vibe", out.stdout + out.stderr)
        self.assertNotIn("vibe@mistral.ai", out.stdout + out.stderr)
        self.assertIn("user.name", out.stderr)

        # AI Committer only, no trailer.
        msg_file.write_text("fix: clean subject\n", encoding="utf-8")
        committer_env = dict(
            os.environ,
            GIT_AUTHOR_NAME="Jane Doe",
            GIT_AUTHOR_EMAIL="jane@example.com",
            GIT_COMMITTER_NAME="Mistral Vibe",
            GIT_COMMITTER_EMAIL="vibe@mistral.ai",
        )
        out_c = subprocess.run(
            CHECKER + ["-C", repo, "--commit-msg", str(msg_file)],
            cwd=repo,
            env=committer_env,
            capture_output=True,
            text=True,
        )
        self.assertEqual(out_c.returncode, 1, out_c.stdout + out_c.stderr)
        self.assertIn(crh.ASSISTANT_COMMITTER_RULE, out_c.stdout)
        self.assertNotIn(crh.ASSISTANT_AUTHOR_RULE, out_c.stdout)

        # All 5 accepted bots pass as both Author and Committer.
        for name, email in (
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
        ):
            bot_env = dict(
                os.environ,
                GIT_AUTHOR_NAME=name,
                GIT_AUTHOR_EMAIL=email,
                GIT_COMMITTER_NAME=name,
                GIT_COMMITTER_EMAIL=email,
            )
            out_bot = subprocess.run(
                CHECKER + ["-C", repo, "--commit-msg", str(msg_file)],
                cwd=repo,
                env=bot_env,
                capture_output=True,
                text=True,
            )
            self.assertEqual(out_bot.returncode, 0, f"{name}: {out_bot.stdout}{out_bot.stderr}")

    def test_installed_commit_msg_hook_blocks_ai_author_even_when_stripping(self):
        repo = fresh_repo(tempfile.mkdtemp(prefix="crh-e2e-ai-author-"))
        scripts_dir = Path(repo) / "scripts"
        scripts_dir.mkdir(parents=True)
        os.symlink(crh.__file__, scripts_dir / "check_remote_hygiene.py")
        packaging_dir = Path(repo) / "packaging"
        packaging_dir.mkdir(parents=True)
        os.symlink(
            str(crh.FORBIDDEN_CUBISM_JAR_LIST),
            packaging_dir / "forbidden-cubism-jars.txt",
        )
        out = run_checker(repo, "--install-hooks")
        self.assertEqual(out.returncode, 0, out.stdout + out.stderr)

        (Path(repo) / "x.txt").write_text("hello\n", encoding="utf-8")
        run_git(repo, "add", "x.txt")

        vibe_strip_env = dict(
            os.environ,
            TURBOISM_STRIP_COAUTHOR="1",
            GIT_AUTHOR_NAME="Mistral Vibe",
            GIT_AUTHOR_EMAIL="vibe@mistral.ai",
            GIT_COMMITTER_NAME="Mistral Vibe",
            GIT_COMMITTER_EMAIL="vibe@mistral.ai",
        )
        blocked = subprocess.run(
            GIT + ["commit", "-q", "-m", "feat: clean message with AI author"],
            cwd=repo,
            env=vibe_strip_env,
            capture_output=True,
            text=True,
        )
        self.assertNotEqual(blocked.returncode, 0)
        self.assertIn(crh.ASSISTANT_AUTHOR_RULE, blocked.stdout + blocked.stderr)
        self.assertIn(crh.ASSISTANT_COMMITTER_RULE, blocked.stdout + blocked.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
