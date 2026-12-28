"""Frozen history and locale data must not weaken immutable candidate publication."""

import importlib
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts.test.reviewed_releases_fixture import table

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release import prerelease
from turboism_release.build_identity import identity
from turboism_release.release_notes import COMPATIBILITY_MATRIX


class ReleaseDetailsTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        reviewed = self.root / "compatibility/cubism/reviewed-releases.json"
        reviewed.parent.mkdir(parents=True, exist_ok=True)
        reviewed.write_bytes((ROOT / "compatibility/cubism/reviewed-releases.json").read_bytes())
        # The matrix is a generated build product: the release fixture only needs
        # the cross-check projection, derived from the reviewed table itself.
        matrix = self.root / COMPATIBILITY_MATRIX
        matrix.parent.mkdir(parents=True, exist_ok=True)
        matrix.write_text(
            json.dumps(
                {
                    "format": "turboism.compatibility-matrix/v1",
                    "reviewedVersions": [
                        r["version"]
                        for r in json.loads(reviewed.read_text(encoding="utf-8"))["releases"]
                    ],
                }
            ),
            encoding="utf-8",
        )
        self.git("init", "-q")
        self.git("config", "user.name", "Tests")
        self.git("config", "user.email", "tests@example.invalid")
        self.base = self.commit("initial")
        self.head = self.commit("fix: preserve <original> & safe subjects")
        self.receipt = {**identity("1.2.3-0.nightly.7", self.head, "123", 1), "buildNumber": 7}

    def git(self, *args):
        return subprocess.run(
            ["git", "-C", str(self.root), *args], check=True, capture_output=True, text=True
        ).stdout.strip()

    def commit(self, subject):
        p = self.root / "file.txt"
        p.write_text(subject)
        self.git("add", "file.txt")
        self.git("commit", "-qm", subject)
        return self.git("rev-parse", "HEAD")

    def module(self):
        try:
            return importlib.import_module("turboism_release.release_notes")
        except ModuleNotFoundError:
            self.fail("Frozen localized release notes are missing")

    def test_nightly_renders_real_changes_and_does_not_follow_later_commits(self):
        m = self.module()
        context = m.history_context(self.root, self.head, self.base, "v1.2.2")
        notes = m.render_nightly(self.receipt, context)
        for lang in ["en", "zh", "ja", "ko"]:
            self.assertIn("fix: preserve", notes[lang])
            self.assertIn(self.head, notes[lang])
            self.assertIn(f"{self.base}...{self.head}", notes[lang])
        original = dict(notes)
        self.commit("later change must not appear")
        self.assertEqual(m.validate_context(self.root, self.receipt, context), context)
        self.assertEqual(m.render_nightly(self.receipt, context), original)

    def test_reviewed_locales_accept_korean_and_reject_unknown_languages(self):
        m = self.module()
        english = "### Added\n\n- Change"
        self.assertEqual(m.stable_metadata(self.root, "1.2.3", self.head, english), "")
        marker = self.root / "scripts/release/turboism_release/release_notes.py"
        marker.parent.mkdir(parents=True)
        marker.write_text("# new pipeline")
        path = self.root / "release-notes/1.2.3.json"
        path.parent.mkdir()
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.3",
                    "locales": {"zh": "新增改动", "ja": "変更を追加", "ko": "변경 사항 추가"},
                }
            )
        )
        locales = m.reviewed_locales(self.root, "1.2.3", english)
        self.assertEqual(locales["ko"], "변경 사항 추가")
        self.assertEqual(sorted(locales), ["en", "ja", "ko", "zh"])
        # A language outside the reviewed matrix must fail closed, not be dropped.
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.3",
                    "locales": {"zh": "新增改动", "de": "Neuerungen"},
                }
            )
        )
        with self.assertRaises(ValueError):
            m.stable_metadata(self.root, "1.2.3", self.head, english)
        # Korean stays optional at the reproduction layer: an older file without it
        # still verifies and falls back. candidate_notes enforces the full matrix.
        path.write_text(
            json.dumps({"schemaVersion": 1, "version": "1.2.3", "locales": {"zh": "新增改动"}})
        )
        self.assertEqual(sorted(m.reviewed_locales(self.root, "1.2.3", english)), ["en", "zh"])

    def test_beta_candidate_requires_reviewed_zh_ja_ko_translations(self):
        m = self.module()
        (self.root / "gradle").mkdir()
        (self.root / "gradle/common-java.gradle.kts").write_text(
            'extra["turboismFrameworkVersion"] = "1.2.3"\n'
        )
        english = "### Added\n\n- Change"
        changelog = self.root / "docs" / "en" / "CHANGELOG.md"
        changelog.parent.mkdir(parents=True)
        changelog.write_text("## [1.2.3] - 2026-09-12\n\n" + english + "\n")
        receipt = {**identity("1.2.3-beta.1", self.head, "123", 1), "buildNumber": 7}
        # Missing translations file fails closed instead of shipping English-only.
        with self.assertRaises(ValueError):
            m.candidate_notes(self.root, receipt, None)
        path = self.root / "release-notes/1.2.3.json"
        path.parent.mkdir()
        # A partially translated file is not publishable either.
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.3",
                    "locales": {"zh": "新增改动", "ja": "変更を追加"},
                }
            )
        )
        with self.assertRaises(ValueError):
            m.candidate_notes(self.root, receipt, None)
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.3",
                    "locales": {"zh": "新增改动", "ja": "変更を追加", "ko": "변경 사항 추가"},
                }
            )
        )
        body = m.candidate_notes(self.root, receipt, None)
        self.assertIn("turboism-notes-v1", body)
        self.assertIn("변경 사항 추가", body)
        self.assertEqual(body.count("<!-- turboism-compatibility-v1 "), 1)

    def test_beta_synthetic_qa_fallback_is_opt_in_and_preserves_markers(self):
        m = self.module()
        (self.root / "gradle").mkdir()
        (self.root / "gradle/common-java.gradle.kts").write_text(
            'extra["turboismFrameworkVersion"] = "1.2.4"\n'
        )
        changelog = self.root / "docs" / "en" / "CHANGELOG.md"
        changelog.parent.mkdir(parents=True)
        changelog.write_text("## [1.2.3] - 2026-09-12\n\n### Added\n\n- Earlier release\n")
        receipt = {**identity("1.2.4-beta.1", self.head, "123", 1), "buildNumber": 7}
        # Default behavior fails closed when the beta changelog heading is absent.
        with self.assertRaises(ValueError):
            m.candidate_notes(self.root, receipt, None)
        # Explicit QA fallback succeeds with all 4 locales and all 3 markers.
        locales, mode = m.resolve_beta_locales(self.root, receipt, allow_synthetic_qa_fallback=True)
        self.assertEqual(mode, "synthetic-qa-fallback")
        self.assertEqual(sorted(locales), ["en", "ja", "ko", "zh"])
        body = m.candidate_notes(self.root, receipt, None, allow_synthetic_qa_fallback=True)
        self.assertEqual(body.count("<!-- turboism-notes-v1 "), 1)
        self.assertEqual(body.count("<!-- turboism-compatibility-v1 "), 1)
        self.assertEqual(body.count("<!-- turboism-build-v1 "), 1)
        # Also falls back when English heading exists but zh/ja/ko translations are absent.
        changelog.write_text("## [1.2.4] - 2026-09-13\n\n### Added\n\n- Unlocalized draft\n")
        with self.assertRaises(ValueError):
            m.candidate_notes(self.root, receipt, None)
        _, mode_missing_i18n = m.resolve_beta_locales(
            self.root, receipt, allow_synthetic_qa_fallback=True
        )
        self.assertEqual(mode_missing_i18n, "synthetic-qa-fallback")
        # Once reviewed translations exist, even opt-in fallback uses the reviewed notes path.
        path = self.root / "release-notes/1.2.4.json"
        path.parent.mkdir()
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.4",
                    "locales": {"zh": "新增改动", "ja": "変更を追加", "ko": "변경 사항 추가"},
                }
            )
        )
        reviewed_map, mode_reviewed = m.resolve_beta_locales(
            self.root, receipt, allow_synthetic_qa_fallback=True
        )
        self.assertEqual(mode_reviewed, "reviewed")
        self.assertIn("Unlocalized draft", reviewed_map["en"])
        reviewed_body = m.candidate_notes(
            self.root, receipt, None, allow_synthetic_qa_fallback=True
        )
        self.assertIn("변경 사항 추가", reviewed_body)
        self.assertNotIn("Synthetic QA-only", reviewed_body)

    def test_context_tampering_and_nonancestor_fail(self):
        m = self.module()
        c = m.history_context(self.root, self.head, self.base, "v1.2.2")
        changed = json.loads(json.dumps(c))
        changed["commits"][0]["subject"] = "invented change"
        with self.assertRaises(ValueError):
            m.validate_context(self.root, self.receipt, changed)
        with self.assertRaises(ValueError):
            m.history_context(self.root, self.base, self.head, "v1.2.3")

    def test_preparation_freezes_v2_context_verification_never_selects_remote_baseline(self):
        m = self.module()
        bundle = self.root / "bundle"
        bundle.mkdir()
        context = m.history_context(self.root, self.head, self.base, "v1.2.2")
        with (
            patch.object(
                prerelease,
                "verify_files",
                return_value=({"version": self.receipt["version"]}, self.receipt),
            ),
            patch.object(m, "select_context", return_value=context) as select,
        ):
            value = prerelease.prepare(
                object(), self.root, bundle, self.head, "123", 1, self.receipt["version"]
            )
            self.assertEqual(value["schemaVersion"], 2)
            self.assertEqual(value["notesContext"], context)
            select.side_effect = AssertionError("Publishing must not query a moving baseline")
            manifest, receipt, notes = prerelease.verify_candidate(
                object(), self.root, bundle, self.head, "123", 1, "nightly"
            )
            self.assertIn("fix: preserve", notes)
            self.assertEqual(receipt, self.receipt)
            self.assertEqual(notes.count("<!-- turboism-compatibility-v1 "), 1)

    def test_v1_candidate_notes_still_verify_unchanged(self):
        bundle = self.root / "bundle"
        bundle.mkdir()
        notes = prerelease.notes_for(self.root, self.receipt)
        manifest = {"version": self.receipt["version"]}
        value = {
            "schemaVersion": 1,
            "type": "turboism.prerelease-candidate",
            "receipt": self.receipt,
            "manifest": manifest,
        }
        (bundle / "release-notes.md").write_text(notes)
        (bundle / "prerelease-candidate.json").write_text(json.dumps(value))
        with patch.object(prerelease, "verify_files", return_value=(manifest, self.receipt)):
            self.assertEqual(
                prerelease.verify_candidate(object(), self.root, bundle, self.head, "123", 1)[2],
                notes,
            )

    def test_stable_locales_render_reviewed_bodies_and_legacy_body_stays_identical(self):
        m = self.module()
        english = "### Added\n\n- Change"
        self.assertEqual(m.stable_metadata(self.root, "1.2.3", self.head, english), "")
        marker = self.root / "scripts/release/turboism_release/release_notes.py"
        marker.parent.mkdir(parents=True)
        marker.write_text("# new pipeline")
        path = self.root / "release-notes/1.2.3.json"
        path.parent.mkdir()
        path.write_text(
            json.dumps(
                {
                    "schemaVersion": 1,
                    "version": "1.2.3",
                    "locales": {"zh": "新增改动", "ja": "変更を追加"},
                }
            )
        )
        text = m.stable_metadata(self.root, "1.2.3", self.head, english)
        self.assertIn("新增改动", text)
        self.assertIn(self.head, text)
        self.assertEqual(text.count("<!-- turboism-compatibility-v1 "), 1)

    def test_first_nightly_uses_published_ancestral_stable_not_later_release(self):
        m = self.module()
        raws = [
            {
                "tag_name": "v1.2.2",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-09-01T00:00:00Z",
            },
            {
                "tag_name": "v1.2.3",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-09-20T00:00:00Z",
            },
        ]

        class API:
            def api(_, path, **kwargs):
                if path.startswith("releases?"):
                    return raws
                if path == "git/ref/tags/v1.2.2":
                    return {"object": {"type": "commit", "sha": self.base}}
                raise AssertionError(path)

        c = m.select_context(API(), self.root, self.receipt, cutoff="2026-09-11T00:00:00Z")
        self.assertEqual(c["baseRevision"], self.base)
        self.assertEqual(c["baseTag"], "v1.2.2")

    def test_select_context_skips_pre_rewrite_nightlies_and_bootstraps_from_stable(self):
        m = self.module()
        from turboism_release import nightly as n

        raws = [
            {
                "id": 1003,
                "tag_name": "v0.43.10-0.nightly.3",
                "draft": False,
                "prerelease": True,
                "published_at": "2026-08-01T00:00:00Z",
                "body": "broken-receipt",
                "assets": [],
            },
            {
                "id": 1088,
                "tag_name": f"v0.68.1-0.nightly.{n.PRE_REWRITE_MAX_BUILD_NUMBER}",
                "draft": False,
                "prerelease": True,
                "published_at": "2026-09-02T00:00:00Z",
                "body": "<!-- turboism-build-v1 "
                + json.dumps(
                    {
                        **identity(
                            f"0.68.1-0.nightly.{n.PRE_REWRITE_MAX_BUILD_NUMBER}", "4" * 40, "88", 1
                        ),
                        "buildNumber": n.PRE_REWRITE_MAX_BUILD_NUMBER,
                    }
                )
                + " -->",
                "assets": [],
            },
            {
                "id": 2000,
                "tag_name": "v0.70.3",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-09-05T00:00:00Z",
            },
        ]
        candidate_receipt = {
            **identity(
                f"0.70.4-0.nightly.{n.PRE_REWRITE_MAX_BUILD_NUMBER + 1}", self.head, "189", 1
            ),
            "buildNumber": n.PRE_REWRITE_MAX_BUILD_NUMBER + 1,
        }

        class API:
            def api(_, path, **kwargs):
                if path.startswith("releases?"):
                    return raws
                if path == "git/ref/tags/v0.70.3":
                    return {"object": {"type": "commit", "sha": self.base}}
                raise AssertionError(f"unexpected API call for pre-rewrite nightly: {path}")

        with patch.object(
            n, "validate_published", side_effect=AssertionError("must skip pre-rewrite nightlies")
        ):
            c = m.select_context(API(), self.root, candidate_receipt, cutoff="2026-09-11T00:00:00Z")
        self.assertEqual(c["baseRevision"], self.base)
        self.assertEqual(c["baseTag"], "v0.70.3")

    def test_select_context_validates_post_cutoff_nightly_and_fails_closed_when_tampered(self):
        m = self.module()
        import base64

        from turboism_release import nightly as n

        post_num = n.PRE_REWRITE_MAX_BUILD_NUMBER + 1
        prior_version = f"0.70.4-0.nightly.{post_num}"
        prior_receipt = {**identity(prior_version, self.base, "201", 1), "buildNumber": post_num}
        asset_names = sorted(n.names_for(prior_version))
        prior_raw = {
            "id": 2001,
            "tag_name": "v" + prior_version,
            "draft": False,
            "prerelease": True,
            "published_at": "2026-09-06T00:00:00Z",
            "body": "<!-- turboism-build-v1 " + json.dumps(prior_receipt) + " -->",
            "assets": [
                {"name": name, "state": "uploaded", "size": 123, "digest": "sha256:" + "c" * 64}
                for name in asset_names
            ],
        }
        candidate_receipt = {
            **identity(f"0.70.4-0.nightly.{post_num + 1}", self.head, "202", 1),
            "buildNumber": post_num + 1,
        }

        class ValidAPI:
            def api(_, path, **kwargs):
                if path.startswith("releases?"):
                    return [prior_raw]
                if path == "git/ref/tags/v" + prior_version:
                    return {"object": {"type": "commit", "sha": self.base}}
                if path.startswith("contents/entries/201-1.json"):
                    return {
                        "encoding": "base64",
                        "content": base64.b64encode(json.dumps(prior_receipt).encode()).decode(),
                    }
                raise AssertionError(path)

        c = m.select_context(
            ValidAPI(), self.root, candidate_receipt, cutoff="2026-09-11T00:00:00Z"
        )
        self.assertEqual(c["baseRevision"], self.base)
        self.assertEqual(c["baseTag"], "v" + prior_version)

        class TamperedTagAPI(ValidAPI):
            def api(_, path, **kwargs):
                if path == "git/ref/tags/v" + prior_version:
                    return {"object": {"type": "commit", "sha": "f" * 40}}
                return super().api(path, **kwargs)

        with self.assertRaises(ValueError):
            m.select_context(
                TamperedTagAPI(), self.root, candidate_receipt, cutoff="2026-09-11T00:00:00Z"
            )

    def test_compatibility_marker_derives_admitted_versions_ranges_and_is_deterministic(self):
        m = self.module()
        marker = m.compatibility_marker(ROOT)
        self.assertEqual(marker, m.compatibility_marker(ROOT))
        self.assertTrue(marker.startswith("<!-- turboism-compatibility-v1 "))
        self.assertTrue(marker.endswith(" -->\n"))
        self.assertLess(len(marker.encode("utf-8")), 4096)
        payload = json.loads(marker[len("<!-- turboism-compatibility-v1 ") : -len(" -->\n")])
        self.assertEqual(payload["schemaVersion"], 1)
        self.assertEqual(payload["platforms"], ["windows-x64"])
        self.assertEqual(payload["matrixUrl"], "https://turboism.dev/docs/use/compatibility")
        expected_versions = [
            "5.0.00",
            "5.0.01",
            "5.0.02",
            "5.0.03",
            "5.0.04",
            "5.0.05",
            "5.0.06",
            "5.1.00",
            "5.1.01",
            "5.1.02",
            "5.1.03",
            "5.2.00",
            "5.2.01",
            "5.2.02",
            "5.2.03",
            "5.3.00",
            "5.3.01",
            "5.3.02",
            "5.3.03",
            "5.3.04",
            "5.3.05",
        ]
        self.assertEqual(payload["cubismEditor"]["versions"], expected_versions)
        self.assertEqual(
            payload["cubismEditor"]["ranges"],
            [{"from": expected_versions[0], "to": expected_versions[-1]}],
        )

    def test_compatibility_ranges_follow_reviewed_order_and_reject_invalid_inputs(self):
        m = self.module()
        self.assertEqual(
            m.collapse_ranges(["5.2.03", "5.3.02", "5.3.03"]),
            [{"from": "5.2.03", "to": "5.2.03"}, {"from": "5.3.02", "to": "5.3.03"}],
        )
        self.assertEqual(
            m.collapse_ranges(["5.0.06", "5.1.00"]),
            [{"from": "5.0.06", "to": "5.1.00"}],
        )
        self.assertEqual(
            m.collapse_ranges(["5.0.05", "5.1.00"]),
            [{"from": "5.0.05", "to": "5.0.05"}, {"from": "5.1.00", "to": "5.1.00"}],
        )
        for invalid in [[], ["5.3.03", "5.3.02"], ["5.3.02", "5.3.02"], ["4.2.00"]]:
            with self.assertRaises(ValueError):
                m.collapse_ranges(invalid)

    def test_compatibility_marker_checks_sources_and_publication_budget(self):
        m = self.module()
        with tempfile.TemporaryDirectory() as d:
            empty = Path(d)
            with self.assertRaises(ValueError):
                m.compatibility_marker(empty)
            artifacts = empty / "compatibility/cubism/reviewed-releases.json"
            artifacts.parent.mkdir(parents=True)
            artifacts.write_text(table(["5.2.03", "5.3.02", "5.3.03"]))
            sub_marker = m.compatibility_marker(empty)
            sub_payload = json.loads(
                sub_marker[len("<!-- turboism-compatibility-v1 ") : -len(" -->\n")]
            )
            self.assertEqual(
                sub_payload["cubismEditor"]["versions"], ["5.2.03", "5.3.02", "5.3.03"]
            )
            self.assertEqual(
                sub_payload["cubismEditor"]["ranges"],
                [{"from": "5.2.03", "to": "5.2.03"}, {"from": "5.3.02", "to": "5.3.03"}],
            )
            matrix = empty / COMPATIBILITY_MATRIX
            matrix.parent.mkdir(parents=True, exist_ok=True)
            matrix.write_text(
                json.dumps(
                    {
                        "format": "turboism.compatibility-matrix/v1",
                        "reviewedVersions": ["5.2.03", "5.3.03"],
                    }
                )
            )
            with self.assertRaises(ValueError):
                m.compatibility_marker(empty)
        context = m.history_context(self.root, self.head, self.base, "v1.2.2")
        nightly_body = m.candidate_notes(self.root, self.receipt, context)
        self.assertLess(len(nightly_body.encode("utf-8")), 65000)
        self.assertEqual(nightly_body.count("<!-- turboism-compatibility-v1 "), 1)


if __name__ == "__main__":
    unittest.main()
