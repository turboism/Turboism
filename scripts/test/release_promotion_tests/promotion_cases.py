from __future__ import annotations

from release_promotion_tests.common import (
    ROOT,
    FakeGitHub,
    Path,
    archive,
    contextlib,
    copy,
    developer_artifacts,
    event_processor_archive,
    framework_artifacts,
    hashlib,
    io,
    json,
    mock,
    os,
    p,
    python_wheel_archive,
    sdk_archive,
    sidecar,
    subprocess,
    table,
    tempfile,
    unittest,
)


class PromotionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.source = self.root / "source"
        self.source.mkdir()
        (self.source / "gradle").mkdir()
        (self.source / "packaging").mkdir()
        (self.source / "gradle/common-java.gradle.kts").write_text(
            'rootProject.extra["turboismFrameworkVersion"] = "1.2.3"\n'
        )
        changelog = self.source / "docs" / "en" / "CHANGELOG.md"
        changelog.parent.mkdir(parents=True)
        changelog.write_text("## [1.2.3] - 2026-09-06\n\nTest notes\n")
        (self.source / "packaging/release-plugins.txt").write_text(":plugins:core\n:plugins:mcp\n")
        reviewed = self.source / "compatibility/cubism/reviewed-releases.json"
        reviewed.parent.mkdir(parents=True)
        reviewed.write_text(table(["5.3.04"]))
        for name, module in (
            (
                "ReviewedHostArtifacts.java",
                "runtime/src/main/java/dev/turboism/mapping/verification/contract",
            ),
            (
                "ReviewedReleaseTable.java",
                "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy",
            ),
        ):
            relative = Path(module) / name
            generated = self.source / relative
            generated.parent.mkdir(parents=True, exist_ok=True)
            generated.write_bytes((ROOT / relative).read_bytes())
        self.git("init", "-b", "main")
        self.git("add", ".")
        self.git(
            "-c",
            "user.name=Test",
            "-c",
            "user.email=test@example.invalid",
            "commit",
            "-m",
            "fixture",
        )
        self.sha = self.git("rev-parse", "HEAD")
        self.bundle = self.root / "bundle"
        self.dist = self.bundle / "windows-installer/dist"
        self.dist.mkdir(parents=True)
        (self.dist.parent / "staging").mkdir()
        archive(self.dist / "turboism-1.2.3-thin.zip", "1.2.3")
        archive(self.dist / "turboism-1.2.3-full.zip", "1.2.3", ("mcp",))
        (self.dist / "TurboismInstaller-1.2.3-full.exe").write_bytes(b"exe")
        (self.dist / "TurboismInstaller-1.2.3-thin.exe").write_bytes(b"thin")
        staged_sdk = self.dist.parent / "staging" / "graal" / "lib" / "sdk-1.2.3.jar"
        staged_sdk.parent.mkdir(parents=True)
        sdk_archive(staged_sdk)
        (self.dist / "turboism-sdk-1.2.3.jar").write_bytes(staged_sdk.read_bytes())
        event_processor_archive(self.dist / "turboism-event-processor-1.2.3.jar")
        python_wheel_archive(self.dist / "turboism_sdk-1.2.3-py3-none-any.whl", "1.2.3")
        for path in list(self.dist.iterdir()):
            sidecar(path)
        self.candidate = {
            "format": "turboism.release-candidate",
            "schemaVersion": 1,
            "source": {"repository": p.REPOSITORY, "revision": self.sha, "tag": "v1.2.3"},
            "framework": {
                "eligible": True,
                "version": "1.2.3",
                "changelog": {
                    "date": "2026-09-06",
                    "sha256": hashlib.sha256(b"Test notes\n").hexdigest(),
                },
                "artifacts": framework_artifacts(self.source, self.dist, "1.2.3"),
                "developerArtifacts": developer_artifacts(self.dist, "1.2.3"),
            },
            "plugins": {"candidates": []},
        }
        self.save_candidate()
        (self.bundle / "release-notes.md").write_text("Test notes\n")
        self.run = {
            "id": 123,
            "name": "Product release candidate",
            "path": p.WORKFLOW,
            "event": "workflow_dispatch",
            "head_branch": "main",
            "head_sha": self.sha,
            "status": "completed",
            "conclusion": "success",
            "run_attempt": 2,
            "repository": {"full_name": p.REPOSITORY},
            "head_repository": {"full_name": p.REPOSITORY},
        }
        self.gh = FakeGitHub(self.run)

    def git(self, *args):
        return subprocess.check_output(
            ["git", "-C", str(self.source), *args], text=True, stderr=subprocess.DEVNULL
        ).strip()

    def save_candidate(self):
        (self.bundle / "candidate.json").write_text(json.dumps(self.candidate))

    def promote(self, attempt=2):
        return p.promote(
            self.gh,
            self.source,
            self.bundle,
            "123",
            self.sha,
            attempt,
            "publish-github-only:" + self.sha,
        )

    def test_reviewed_table_cannot_change_after_candidate(self):
        path = self.source / "compatibility/cubism/reviewed-releases.json"
        path.write_text(path.read_text().replace('"fullRuntime": true', '"fullRuntime": false'))
        with self.assertRaisesRegex(p.ReleaseError, "source release metadata was modified"):
            self.promote()
        self.assertEqual([], self.gh.writes)
        # The same guard covers an already staged modification.
        self.git("add", str(path))
        with self.assertRaisesRegex(p.ReleaseError, "source release metadata was modified"):
            self.promote()
        self.assertEqual([], self.gh.writes)

    def test_generated_java_cannot_change_after_candidate(self):
        for name, module in (
            (
                "ReviewedHostArtifacts.java",
                "runtime/src/main/java/dev/turboism/mapping/verification/contract",
            ),
            (
                "ReviewedReleaseTable.java",
                "core/compatibility-policy/src/main/java/dev/turboism/compatibility/policy",
            ),
        ):
            with self.subTest(file=name):
                path = self.source / module / name
                original = path.read_text()
                path.write_text(original + "\n// hand edit after candidate\n")
                with self.assertRaisesRegex(p.ReleaseError, "source release metadata was modified"):
                    self.promote()
                self.assertEqual([], self.gh.writes)
                self.git("add", str(path))
                with self.assertRaisesRegex(p.ReleaseError, "source release metadata was modified"):
                    self.promote()
                self.assertEqual([], self.gh.writes)
                path.write_text(original)
                self.git("add", str(path))

    def test_promotes_exact_bytes_and_annotated_source_then_noops(self):
        self.promote()
        self.assertEqual(self.gh.tag_object["object"]["sha"], self.sha)
        self.assertEqual(self.gh.ref["object"]["type"], "tag")
        self.assertFalse(self.gh.release["draft"])
        self.assertEqual(len(self.gh.release["assets"]), 14)
        writes = copy.deepcopy(self.gh.writes)
        self.promote()
        self.assertEqual(self.gh.writes, writes)

    def test_failures_never_create_refs_releases_or_assets(self):
        mutations = [
            ("conclusion", "failure"),
            ("status", "in_progress"),
            ("event", "pull_request"),
            ("head_sha", "c" * 40),
            ("head_branch", "feature"),
            ("run_attempt", 3),
            ("path", ".github/workflows/ci.yml"),
            ("id", 456),
            ("head_repository", {"full_name": "attacker/fork"}),
        ]
        for key, value in mutations:
            with self.subTest(key=key):
                self.gh = FakeGitHub({**self.run, key: value})
                with self.assertRaises(p.ReleaseError):
                    self.promote()
                self.assertEqual(self.gh.writes, [])

    def test_new_candidate_requires_attempt_and_confirmation(self):
        with self.assertRaises(p.ReleaseError):
            self.promote(None)
        with self.assertRaises(p.ReleaseError):
            p.promote(self.gh, self.source, self.bundle, "123", self.sha, 2, "yes")
        self.assertEqual(self.gh.writes, [])

    def test_payload_tampering_rejected_before_mutation(self):
        (self.dist / "TurboismInstaller-1.2.3-full.exe").write_bytes(b"tampered")
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_notes_and_source_binding_rejected_before_mutation(self):
        for key, value in [
            ("revision", "c" * 40),
            ("tag", "v1.2.4"),
            ("repository", "attacker/fork"),
        ]:
            self.candidate["source"][key] = value
            self.save_candidate()
            with self.assertRaises(p.ReleaseError):
                self.promote()
            self.assertEqual(self.gh.writes, [])
            self.candidate["source"] = {
                "revision": self.sha,
                "tag": "v1.2.3",
                "repository": p.REPOSITORY,
            }
        self.save_candidate()
        (self.bundle / "release-notes.md").write_text("different notes")
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_verify_bundle_rejects_null_or_missing_framework_changelog(self):
        self.candidate["framework"]["changelog"] = None
        self.save_candidate()
        with self.assertRaisesRegex(p.ReleaseError, "candidate changelog binding mismatch"):
            p.verify_bundle(self.source, self.bundle, self.run, self.sha)

        changelog = self.source / "docs" / "en" / "CHANGELOG.md"
        changelog.write_text("## [1.2.2] - 2026-09-01\n\nOlder notes\n", encoding="utf-8")
        self.git("add", str(changelog))
        self.git(
            "-c",
            "user.name=Test",
            "-c",
            "user.email=test@example.invalid",
            "commit",
            "-m",
            "remove 1.2.3 notes",
        )
        new_sha = self.git("rev-parse", "HEAD")
        self.candidate["source"]["revision"] = new_sha
        self.candidate["framework"]["changelog"] = {
            "date": "2026-09-06",
            "sha256": hashlib.sha256(b"Test notes\n").hexdigest(),
        }
        self.save_candidate()
        with self.assertRaisesRegex(p.ReleaseError, "candidate changelog section must be unique"):
            p.verify_bundle(self.source, self.bundle, {**self.run, "head_sha": new_sha}, new_sha)

    def test_plugin_workflow_accepts_null_framework_changelog(self):
        plugin_run = {
            **self.run,
            "name": "Plugin release candidate",
            "path": p.PLUGIN_WORKFLOW,
            "event": "push",
            "head_branch": "main",
        }
        self.gh = FakeGitHub(plugin_run)
        self.candidate["source"]["tag"] = None
        self.candidate["framework"]["eligible"] = False
        self.candidate["framework"]["changelog"] = None
        self.save_candidate()
        result = p.promote(
            self.gh, self.source, self.bundle, "123", self.sha, 2, "publish-github-only:" + self.sha
        )
        self.assertEqual(result, "plugins")
        self.assertEqual(self.gh.writes, [])

    def test_missing_duplicate_and_symlinked_payload_rejected(self):
        file = self.bundle / "candidate.json"
        original = file.read_bytes()
        file.unlink()
        with self.assertRaises(p.ReleaseError):
            self.promote()
        file.write_bytes(original)
        other = self.bundle / "duplicate"
        other.mkdir()
        (other / "candidate.json").write_bytes(original)
        with self.assertRaises(p.ReleaseError):
            self.promote()
        (other / "candidate.json").unlink()
        (other / "link").symlink_to(self.source)
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_partial_upload_resumes_same_tag_without_rebuild(self):
        self.gh.fail_upload = True
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertTrue(self.gh.release["draft"])
        self.promote()
        self.assertEqual(sum(path == "git/refs" for _, path, _ in self.gh.writes), 1)
        self.assertEqual(len(self.gh.release["assets"]), 14)
        self.assertFalse(self.gh.release["draft"])

    def test_conflicting_tag_or_existing_assets_never_overwritten(self):
        self.promote()
        self.gh.writes.clear()
        self.gh.tag_object["object"]["sha"] = "c" * 40
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])
        self.gh.tag_object["object"]["sha"] = self.sha
        self.gh.release["assets"][0]["digest"] = "sha256:" + "c" * 64
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_newer_release_prevents_downgrade(self):
        self.gh.latest = {"tag_name": "v1.2.4"}
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_legacy_successful_push_candidate_remains_supported(self):
        self.gh.run.update(event="push", head_branch="v1.2.3")
        # Legacy inputs need no explicit attempt; the successful run still binds its artifact name.
        self.promote(None)
        self.assertFalse(self.gh.release["draft"])

    def test_local_candidate_tag_never_pushes_and_preserves_remote(self):
        remote = self.root / "remote.git"
        subprocess.run(["git", "init", "--bare", str(remote)], check=True, capture_output=True)
        self.git("remote", "add", "origin", str(remote))
        p.prepare_candidate_tag(self.source, self.sha)
        self.assertEqual(self.git("cat-file", "-t", "refs/tags/v1.2.3"), "tag")
        self.assertEqual(self.git("ls-remote", "origin", "refs/tags/v1.2.3"), "")
        with self.assertRaises(p.ReleaseError):
            p.prepare_candidate_tag(self.source, "c" * 40)

    def test_same_version_candidates_have_distinct_identities_without_remote_tags(self):
        second = self.root / "second-runner"
        subprocess.run(
            ["git", "clone", str(self.source), str(second)], check=True, capture_output=True
        )
        (second / "fix.txt").write_text("candidate fix, same version")
        subprocess.run(["git", "-C", str(second), "add", "."], check=True)
        subprocess.run(
            [
                "git",
                "-C",
                str(second),
                "-c",
                "user.name=Test",
                "-c",
                "user.email=test@example.invalid",
                "commit",
                "-m",
                "fix",
            ],
            check=True,
            capture_output=True,
        )
        other_sha = subprocess.check_output(
            ["git", "-C", str(second), "rev-parse", "HEAD"], text=True
        ).strip()
        self.assertNotEqual(other_sha, self.sha)
        self.assertEqual(p.prepare_candidate_tag(self.source, self.sha), "v1.2.3")
        self.assertEqual(p.prepare_candidate_tag(second, other_sha), "v1.2.3")
        one = p.validate_run(self.run, "123", self.sha, 2)
        two = p.validate_run({**self.run, "id": 124, "head_sha": other_sha}, "124", other_sha, 2)
        self.assertNotEqual(one["artifact_name"], two["artifact_name"])
        self.assertEqual(self.gh.writes, [])

    def test_source_metadata_modified_after_checkout_is_rejected(self):
        (self.source / "packaging/release-plugins.txt").write_text(":plugins:core\n")
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_diverged_workflow_head_warns_without_blocking_promotion(self):
        # GitHub refuses GITHUB_TOKEN ref writes for a commit whose workflow tree is not the
        # default-branch tree, but the refusal is not deterministic, so a retry must stay possible.
        with mock.patch.dict(os.environ, {"GITHUB_SHA": "d" * 40}):
            with contextlib.redirect_stderr(io.StringIO()) as stderr:
                self.promote()
        self.assertIn("differs from candidate source", stderr.getvalue())
        self.assertIn("HTTP 403", stderr.getvalue())
        self.assertEqual(self.gh.tag_object["object"]["sha"], self.sha)
        self.assertEqual(self.gh.release["tag_name"], "v1.2.3")

    def test_matching_workflow_head_emits_no_divergence_warning(self):
        with mock.patch.dict(os.environ, {"GITHUB_SHA": self.sha}):
            with contextlib.redirect_stderr(io.StringIO()) as stderr:
                self.promote()
        self.assertNotIn("differs from candidate source", stderr.getvalue())

    def test_main_advancing_cannot_retarget_candidate(self):
        # The remote branch is not consulted as the tag source; only the checked-out run SHA is used.
        self.gh.main_sha = "d" * 40
        self.promote()
        self.assertEqual(self.gh.tag_object["object"]["sha"], self.sha)

    def test_rejects_lightweight_and_incomplete_published_releases(self):
        self.gh.ref = {"object": {"type": "commit", "sha": self.sha}}
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])
        self.gh.ref = None
        self.promote()
        self.gh.writes.clear()
        self.gh.release["assets"].pop()
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_conflicting_existing_draft_is_checked_before_tag_creation(self):
        self.gh.release = {
            "id": 42,
            "tag_name": "v1.2.3",
            "draft": True,
            "prerelease": False,
            "assets": [],
        }
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_lost_ref_creation_response_resumes_only_matching_identity(self):
        original = self.gh.api

        def race(path, **kwargs):
            result = original(path, **kwargs)
            if path == "git/refs" and kwargs.get("method") == "POST":
                raise p.ReleaseError("lost response after ref creation")
            return result

        self.gh.api = race
        self.promote()
        self.assertFalse(self.gh.release["draft"])
        self.assertEqual(sum(path == "git/refs" for _, path, _ in self.gh.writes), 1)

    def test_competing_candidate_cannot_overwrite_bound_version(self):
        original = self.gh.api

        def race(path, **kwargs):
            result = original(path, **kwargs)
            if path == "git/refs" and kwargs.get("method") == "POST":
                self.gh.tag_object["object"]["sha"] = "c" * 40
                raise p.ReleaseError("another source won")
            return result

        self.gh.api = race
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertIsNone(self.gh.release)
        self.assertFalse(any(method == "PATCH" for method, _, _ in self.gh.writes))

    def test_tag_binds_payload_even_when_draft_creation_did_not_finish(self):
        original = self.gh.api

        def fail_draft(path, **kwargs):
            if path == "releases" and kwargs.get("method") == "POST":
                raise p.ReleaseError("interrupted before draft")
            return original(path, **kwargs)

        self.gh.api = fail_draft
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertIsNotNone(self.gh.ref)
        self.assertIsNone(self.gh.release)
        self.gh.api = original
        self.gh.writes.clear()
        exe = self.dist / "TurboismInstaller-1.2.3-full.exe"
        exe.write_bytes(b"another valid build at same source")
        sidecar(exe)
        self.candidate["framework"]["artifacts"] = framework_artifacts(
            self.source, self.dist, "1.2.3"
        )
        self.save_candidate()
        with self.assertRaisesRegex(p.ReleaseError, "payload conflict"):
            self.promote()
        self.assertEqual(self.gh.writes, [])

    def test_run_rerun_during_preflight_cannot_publish_old_attempt(self):
        original = self.gh.api
        observations = []

        def rerun(path, **kwargs):
            if path.startswith("actions/runs/"):
                observations.append(path)
                if len(observations) > 1:
                    self.gh.run["run_attempt"] = 3
            return original(path, **kwargs)

        self.gh.api = rerun
        with self.assertRaises(p.ReleaseError):
            self.promote()
        self.assertEqual(self.gh.writes, [])
