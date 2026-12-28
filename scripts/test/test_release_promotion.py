"""Candidate promotion tests: real local Git/payload verification, fake remote mutations."""

from __future__ import annotations

import contextlib
import copy
import hashlib
import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from scripts.test.reviewed_releases_fixture import table

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import promotion as p
from turboism_release.candidate import developer_artifacts, framework_artifacts

from scripts.test.test_release_tooling import (
    archive,
    event_processor_archive,
    python_wheel_archive,
    sdk_archive,
    sidecar,
)


class FakeGitHub:
    def __init__(self, run):
        self.run = run
        self.ref = None
        self.tag_object = None
        self.release = None
        self.latest = None
        self.writes = []
        self.fail_upload = False

    def api(self, path, *, method="GET", data=None, optional=False):
        if method == "GET":
            if path.startswith("actions/runs/"):
                return copy.deepcopy(self.run)
            if path.startswith("git/ref/"):
                return copy.deepcopy(self.ref)
            if path.startswith("git/tags/"):
                return copy.deepcopy(self.tag_object)
            if path == "releases/latest":
                return copy.deepcopy(self.latest)
            if path.startswith("releases/tags/"):
                # GitHub hides unpublished drafts from this endpoint (HTTP 404),
                # so a draft is only observable through the paginated list API.
                if self.release is None or self.release.get("draft") is True:
                    if optional:
                        return None
                    raise p.ReleaseError(f"GitHub GET {path} failed (HTTP 404)")
                if path != "releases/tags/" + self.release["tag_name"]:
                    raise AssertionError(path)
                return copy.deepcopy(self.release)
            if path.startswith("releases?per_page="):
                return [] if self.release is None else [copy.deepcopy(self.release)]
            if path.startswith("releases/"):
                if self.release is not None and path == f"releases/{self.release['id']}":
                    return copy.deepcopy(self.release)
                if optional:
                    return None
                raise p.ReleaseError(f"GitHub GET {path} failed (HTTP 404)")
            raise AssertionError(path)
        self.writes.append((method, path, copy.deepcopy(data)))
        if path == "git/tags":
            self.tag_object = {
                "sha": "b" * 40,
                "tag": data["tag"],
                "message": data["message"],
                "object": {"type": "commit", "sha": data["object"]},
            }
            return self.tag_object
        if path == "git/refs":
            self.ref = {"object": {"type": "tag", "sha": data["sha"]}}
            return self.ref
        if path == "releases":
            self.release = {
                "id": 42,
                "tag_name": data["tag_name"],
                "draft": True,
                "prerelease": False,
                "assets": [],
            }
            return self.release
        if path.startswith("releases/"):
            if self.release is not None and path == f"releases/{self.release['id']}":
                self.release.update(data)
                return self.release
            raise AssertionError(path)
        raise AssertionError(path)

    def upload(self, tag, path):
        if self.fail_upload:
            self.fail_upload = False
            raise p.ReleaseError("injected upload failure")
        self.writes.append(("upload", tag, path.name))
        self.release["assets"].append(
            {
                "name": path.name,
                "size": path.stat().st_size,
                "digest": "sha256:" + hashlib.sha256(path.read_bytes()).hexdigest(),
            }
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
                "runtime/src/main/java/dev/turboism/mapping/verification",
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
                "runtime/src/main/java/dev/turboism/mapping/verification",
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


class TransportAndWorkflowTest(unittest.TestCase):
    def test_only_confirmed_404_means_absent(self):
        from unittest.mock import patch

        for status in [None, 403, 404, 500]:
            with self.subTest(status=status):
                stdout = (
                    ""
                    if status is None
                    else f"HTTP/2.0 {status} Error\r\nContent-Type: application/json\r\n\r\n{{}}"
                )
                result = subprocess.CompletedProcess([], 1, stdout, "not found")
                with patch.object(p.subprocess, "run", return_value=result):
                    if status == 404:
                        self.assertIsNone(p.GitHub().api("git/ref/tags/v1.2.3", optional=True))
                    else:
                        with self.assertRaises(p.ReleaseError):
                            p.GitHub().api("git/ref/tags/v1.2.3", optional=True)

    def test_error_detail_includes_github_message(self):
        from unittest.mock import patch

        stdout = 'HTTP/2.0 403 Forbidden\r\nContent-Type: application/json\r\n\r\n{"message":"Resource not accessible by integration"}'
        result = subprocess.CompletedProcess(
            [], 1, stdout, "gh: Resource not accessible by integration (HTTP 403)"
        )
        with patch.object(p.subprocess, "run", return_value=result):
            with self.assertRaises(p.ReleaseError) as ctx:
                p.GitHub().api(
                    "git/refs", method="POST", data={"ref": "refs/tags/v1.2.3", "sha": "a" * 40}
                )
        self.assertIn("HTTP 403", str(ctx.exception))
        self.assertIn("Resource not accessible by integration", str(ctx.exception))

    def test_transport_parses_success_and_never_force_uploads(self):
        from unittest.mock import patch

        response = subprocess.CompletedProcess(
            [], 0, 'HTTP/2.0 200 OK\nContent-Type: application/json\n\n{"id":123}', ""
        )
        with patch.object(p.subprocess, "run", return_value=response) as run:
            self.assertEqual(p.GitHub().api("actions/runs/123"), {"id": 123})
            p.GitHub().upload("v1.2.3", Path("fixture.zip"))
            self.assertNotIn("--clobber", run.call_args.args[0])

    def test_upload_many_uploads_all_assets(self):
        from unittest.mock import patch

        ok = subprocess.CompletedProcess([], 0, "", "")
        paths = [Path("a.zip"), Path("a.zip.sha256"), Path("b.exe"), Path("b.exe.sha256")]
        with patch.object(p.subprocess, "run", return_value=ok) as run:
            p.GitHub().upload_many("v1.2.3", paths)
            self.assertEqual(run.call_count, 4)
            uploaded = {Path(call.args[0][4]).name for call in run.call_args_list}
            self.assertEqual(uploaded, {path.name for path in paths})

    def test_get_retries_transient_failures_and_succeeds(self):
        from unittest.mock import patch

        fail_res = subprocess.CompletedProcess(
            [], 1, "HTTP/2.0 502 Bad Gateway\r\n\r\n{}", "bad gateway"
        )
        ok_res = subprocess.CompletedProcess(
            [], 0, 'HTTP/2.0 200 OK\r\nContent-Type: application/json\r\n\r\n{"status":"ahead"}', ""
        )
        with patch.object(p.subprocess, "run", side_effect=[fail_res, ok_res]) as mock_run:
            with patch("time.sleep") as mock_sleep:
                res = p.GitHub().api("compare/aaa...bbb")
                self.assertEqual(res, {"status": "ahead"})
                self.assertEqual(mock_run.call_count, 2)
                mock_sleep.assert_called_once_with(1)

    def test_protected_promotion_uses_trusted_tooling_and_exact_artifact(self):
        workflow = (ROOT / ".github/workflows/release-github-only.yml").read_text()
        self.assertIn("if: github.ref == 'refs/heads/main'", workflow)
        self.assertIn("environment: production-release", workflow)
        self.assertIn("group: turboism-production-release", workflow)
        self.assertIn("path: release-tools", workflow)
        self.assertIn("path: release-source", workflow)
        self.assertIn("ref: ${{ github.sha }}", workflow)
        self.assertIn("name: ${{ steps.source.outputs.artifact_name }}", workflow)
        self.assertIn("run-id: ${{ inputs.candidate_run_id }}", workflow)
        self.assertIn('--attempt "$RUN_ATTEMPT"', workflow)
        self.assertNotIn("./gradlew", workflow)
        self.assertNotIn("--clobber", workflow)
        self.assertLess(
            workflow.index("Download verified candidate payload"),
            workflow.index("Preflight candidate payload before any remote mutation"),
        )
        self.assertLess(
            workflow.index("Preflight candidate payload before any remote mutation"),
            workflow.index("Dispatch or resume exact Plugin Directory request"),
        )
        self.assertLess(
            workflow.index("Verify public signed catalog and planned plugin bytes"),
            workflow.index("Verify payload then create or resume official tag and Release"),
        )
        self.assertFalse((ROOT / ".github/workflows/release-publisher.yml").exists())
        self.assertNotIn("turboism/turboism-updates", workflow)
        self.assertNotIn("UPDATES_RELEASE_DISPATCH_TOKEN", workflow)

    def test_verify_only_checks_candidate_without_remote_mutations(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            tag = p.promote(
                fx.gh,
                fx.source,
                fx.bundle,
                "123",
                fx.sha,
                2,
                "publish-github-only:" + fx.sha,
                verify_only=True,
            )
            self.assertEqual(tag, "v1.2.3")
            self.assertEqual(fx.gh.writes, [])
        finally:
            fx.doCleanups()

    def test_verify_only_plugin_candidate_framework_input_validation(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            plugin_run = {
                **fx.run,
                "name": "Plugin release candidate",
                "path": p.PLUGIN_WORKFLOW,
            }
            plugin_bundle = fx.root / "plugin-bundle"
            (plugin_bundle / "release-orchestrator").mkdir(parents=True)
            (plugin_bundle / "release-orchestrator" / "candidate.json").write_text(
                json.dumps(
                    {
                        "format": "turboism.release-candidate",
                        "schemaVersion": 1,
                        "source": {"repository": p.REPOSITORY, "revision": fx.sha, "tag": None},
                        "framework": {"eligible": False},
                        "plugins": {"candidates": []},
                    }
                )
            )
            gh = FakeGitHub(plugin_run)
            for mode in ("admit", "none"):
                with self.subTest(accepted_mode=mode):
                    result = p.promote(
                        gh,
                        fx.source,
                        plugin_bundle,
                        "123",
                        fx.sha,
                        2,
                        "publish-github-only:" + fx.sha,
                        verify_only=True,
                        framework_publish=mode,
                    )
                    self.assertEqual(result, "plugins")
                    self.assertEqual(gh.writes, [])

            with self.assertRaisesRegex(p.ReleaseError, "framework_publish=initialize"):
                p.promote(
                    gh,
                    fx.source,
                    plugin_bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="initialize",
                )
            self.assertEqual(gh.writes, [])

            for mode in ("admit", "none"):
                with self.subTest(reactivate_mode=mode):
                    with self.assertRaisesRegex(p.ReleaseError, "framework_reactivate"):
                        p.promote(
                            gh,
                            fx.source,
                            plugin_bundle,
                            "123",
                            fx.sha,
                            2,
                            "publish-github-only:" + fx.sha,
                            verify_only=True,
                            framework_publish=mode,
                            framework_reactivate=True,
                        )
                    self.assertEqual(gh.writes, [])
        finally:
            fx.doCleanups()

    def test_verify_only_product_candidate_requires_framework_documents_unless_none(self):
        fx = PromotionTest()
        fx.setUp()
        try:
            for mode in ("admit", "initialize"):
                with self.subTest(missing_both=mode):
                    with self.assertRaisesRegex(
                        p.ReleaseError, "signed framework update documents"
                    ):
                        p.promote(
                            fx.gh,
                            fx.source,
                            fx.bundle,
                            "123",
                            fx.sha,
                            2,
                            "publish-github-only:" + fx.sha,
                            verify_only=True,
                            framework_publish=mode,
                        )
                    self.assertEqual(fx.gh.writes, [])

            # Product candidate without framework documents is accepted when framework_publish == 'none'.
            tag = p.promote(
                fx.gh,
                fx.source,
                fx.bundle,
                "123",
                fx.sha,
                2,
                "publish-github-only:" + fx.sha,
                verify_only=True,
                framework_publish="none",
            )
            self.assertEqual(tag, "v1.2.3")
            self.assertEqual(fx.gh.writes, [])

            # Missing framework-update directory alone is rejected.
            orch = fx.bundle / "release-orchestrator"
            orch.mkdir(parents=True)
            evidence = orch / "framework-bootstrap-evidence.json"
            evidence.write_text("{}")
            with self.assertRaisesRegex(p.ReleaseError, "signed framework update documents"):
                p.promote(
                    fx.gh,
                    fx.source,
                    fx.bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="admit",
                )
            self.assertEqual(fx.gh.writes, [])

            # Missing framework-bootstrap-evidence.json alone is rejected.
            evidence.unlink()
            update_dir = orch / "framework-update"
            update_dir.mkdir()
            with self.assertRaisesRegex(p.ReleaseError, "signed framework update documents"):
                p.promote(
                    fx.gh,
                    fx.source,
                    fx.bundle,
                    "123",
                    fx.sha,
                    2,
                    "publish-github-only:" + fx.sha,
                    verify_only=True,
                    framework_publish="admit",
                )
            self.assertEqual(fx.gh.writes, [])

            # Both present passes preflight for admit and initialize.
            evidence.write_text("{}")
            for mode in ("admit", "initialize"):
                with self.subTest(present_mode=mode):
                    tag = p.promote(
                        fx.gh,
                        fx.source,
                        fx.bundle,
                        "123",
                        fx.sha,
                        2,
                        "publish-github-only:" + fx.sha,
                        verify_only=True,
                        framework_publish=mode,
                    )
                    self.assertEqual(tag, "v1.2.3")
                    self.assertEqual(fx.gh.writes, [])
        finally:
            fx.doCleanups()

    def test_cli_forwards_framework_preflight_options_to_promote(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "promotion_cli", ROOT / "scripts/release/promote-github-release.py"
        )
        cli = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cli)
        env = {
            "GITHUB_ACTIONS": "true",
            "GITHUB_REPOSITORY": p.REPOSITORY,
            "GITHUB_REF": "refs/heads/main",
            "GITHUB_EVENT_NAME": "workflow_dispatch",
        }
        with (
            patch.dict(cli.os.environ, env, clear=True),
            patch.object(cli, "promote", return_value="v1.2.3") as mock_promote,
        ):
            rc = cli.main(
                [
                    "promote",
                    "--verify-only",
                    "--run-id",
                    "123",
                    "--source-sha",
                    "a" * 40,
                    "--attempt",
                    "1",
                    "--source-root",
                    ".",
                    "--bundle-root",
                    ".",
                    "--confirmation",
                    "publish-github-only:" + "a" * 40,
                    "--framework-publish",
                    "initialize",
                    "--framework-reactivate",
                ]
            )
        self.assertEqual(rc, 0)
        self.assertEqual(mock_promote.call_args.kwargs["verify_only"], True)
        self.assertEqual(mock_promote.call_args.kwargs["framework_publish"], "initialize")
        self.assertEqual(mock_promote.call_args.kwargs["framework_reactivate"], True)

    def test_plugin_publication_polling_retries_with_backoff_until_verified(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "verify_plugin_pub", ROOT / "scripts/release/verify-plugin-publication.py"
        )
        vpp = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(vpp)
        attempts = []
        sleeps = []
        now = [0.0]

        def clock():
            return now[0]

        def sleeper(seconds):
            sleeps.append(seconds)
            now[0] += seconds

        def fake_verify_once(*_args):
            attempts.append(now[0])
            if len(attempts) < 3:
                raise vpp.ReleaseError("catalog still serving old generation")
            return {
                "schemaVersion": 2,
                "catalogFingerprint": {"catalogVersion": "2"},
                "plugins": [],
            }

        with patch.object(vpp, "verify_once", side_effect=fake_verify_once):
            out = vpp.poll_until_verified(
                [{"id": "dev.turboism.plugin.mcp", "version": "0.67.0"}],
                ROOT,
                vpp.CATALOG_URL,
                vpp.SIGNATURE_URL,
                timeout=300.0,
                initial_interval=5.0,
                clock=clock,
                sleeper=sleeper,
            )
        self.assertEqual(out["catalogFingerprint"]["catalogVersion"], "2")
        self.assertEqual(len(attempts), 3)
        self.assertEqual(sleeps, [5.0, 7.5])

    def test_direct_local_promotion_is_refused_without_remote_calls(self):
        import importlib.util
        from unittest.mock import patch

        spec = importlib.util.spec_from_file_location(
            "promotion_cli", ROOT / "scripts/release/promote-github-release.py"
        )
        cli = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cli)
        with patch.dict(cli.os.environ, {}, clear=True), patch.object(cli.GitHub, "api") as api:
            self.assertEqual(
                cli.main(
                    [
                        "promote",
                        "--run-id",
                        "123",
                        "--source-sha",
                        "a" * 40,
                        "--attempt",
                        "1",
                        "--source-root",
                        ".",
                        "--bundle-root",
                        ".",
                        "--confirmation",
                        "publish-github-only:" + "a" * 40,
                    ]
                ),
                1,
            )
            api.assert_not_called()


if __name__ == "__main__":
    unittest.main()
