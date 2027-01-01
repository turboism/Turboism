from __future__ import annotations

from check_remote_hygiene_tests.common import (
    GIT,
    Path,
    commit_all,
    crh,
    fresh_repo,
    ghp,
    json,
    os,
    run_checker,
    run_git,
    subprocess,
    tempfile,
    unittest,
)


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

    def test_repo_root_missing_markers_raises_value_error(self):
        import remote_hygiene_rules

        with tempfile.TemporaryDirectory() as directory:
            orphan = Path(directory) / "orphan.py"
            orphan.write_text("# orphan\n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "no Turboism repository root"):
                remote_hygiene_rules._repo_root(orphan)
