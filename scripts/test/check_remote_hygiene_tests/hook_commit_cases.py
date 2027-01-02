from __future__ import annotations

from check_remote_hygiene_tests.common import (
    CHECKER,
    GIT,
    Path,
    commit_all,
    crh,
    fresh_repo,
    os,
    run_checker,
    run_git,
    subprocess,
    tempfile,
    unittest,
)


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

    def test_new_branch_scans_only_commits_outside_destination_main(self):
        with tempfile.TemporaryDirectory() as root:
            repo = fresh_repo(root)
            marker = Path(repo, ".agent-artifacts", "history.md")
            marker.parent.mkdir()
            marker.write_text("existing")
            commit_all(repo, "existing history")
            run_git(repo, "switch", "-qc", "topic")
            marker.unlink()
            commit_all(repo, "remove old file")

            def check(destination: str) -> subprocess.CompletedProcess:
                tip = run_git(repo, "rev-parse", "HEAD").stdout.strip()
                return run_checker(
                    repo,
                    "--outgoing-stdin",
                    "--push-url",
                    destination,
                    stdin_text=f"refs/heads/topic {tip} refs/heads/topic {crh.ZERO_SHA}\n",
                )

            clean = check(repo)
            self.assertEqual(clean.returncode, 0, clean.stdout + clean.stderr)
            self.assertEqual(check(str(Path(root, "missing"))).returncode, 1)
            marker.write_text("new")
            commit_all(repo, "add forbidden file")
            marker.unlink()
            commit_all(repo, "remove forbidden file")
            self.assertEqual(check(repo).returncode, 1)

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
