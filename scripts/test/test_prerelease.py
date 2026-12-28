"""Beta and Nightly share verified publication, never a mutable channel toggle."""

import hashlib
import importlib
import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts/release"))
from turboism_release.build_identity import identity


class PrereleaseTest(unittest.TestCase):
    def setUp(self):
        try:
            self.p = importlib.import_module("turboism_release.prerelease")
        except ModuleNotFoundError:
            self.fail("Shared prerelease publication is not implemented")

    def receipt(self, version="1.2.3-beta.2"):
        return dict(identity(version, "a" * 40, "123", 1), buildNumber=7)

    def test_receipt_channel_is_part_of_immutable_identity(self):
        r = self.receipt()
        body = "<!-- turboism-build-v1 " + json.dumps(r) + " -->"
        self.assertEqual(self.p.receipt_from_body(body, "beta"), r)
        with self.assertRaises(ValueError):
            self.p.receipt_from_body(body, "nightly")
        with self.assertRaises(ValueError):
            self.p.receipt_from_body(body * 2, "beta")

    def test_both_prereleases_require_exactly_ten_assets(self):
        for version, wheel in [
            ("1.2.3-beta.2", "turboism_sdk-1.2.3b2-py3-none-any.whl"),
            ("1.2.3-0.nightly.7", "turboism_sdk-1.2.3.dev7-py3-none-any.whl"),
        ]:
            names = self.p.names_for(version)
            self.assertEqual(len(names), 10)
            self.assertIn(wheel, names)
            self.assertIn(wheel + ".sha256", names)
        with self.assertRaises(ValueError):
            self.p.names_for("1.2.3")

    def test_canonical_sets_support_legacy_and_modern_and_reject_invalid(self):
        for version in ["1.2.3-beta.2", "1.2.3-0.nightly.7"]:
            sets = self.p.canonical_sets_for(version)
            self.assertEqual(len(sets), 6)
            self.assertEqual(self.p.names_for(version), sets[0])
            self.assertEqual({len(s) for s in sets}, {8, 10, 12})
        with self.assertRaises(ValueError):
            self.p.canonical_sets_for("1.2.3")
        # Test missing_assets with a legacy asset set
        v = "1.2.3-0.nightly.7"
        legacy_names = [
            f"TurboismInstaller-{v}.exe",
            f"TurboismInstaller-{v}.jar",
            f"turboism-{v}-full.zip",
            f"turboism-{v}-lite.zip",
        ]
        legacy_set = {name for item in legacy_names for name in (item, item + ".sha256")}
        raw = {
            "id": 100,
            "tag_name": "v" + v,
            "draft": False,
            "prerelease": True,
            "assets": [
                {"name": x, "state": "uploaded", "size": 10, "digest": "sha256:" + "a" * 64}
                for x in legacy_set
            ],
        }
        expected = {x: {"size": 10, "sha256": "a" * 64} for x in legacy_set}
        self.assertEqual(self.p.missing_assets(raw, expected, "v" + v), [])
        # Invalid set is rejected
        expected_bad = {**expected, "invalid.zip": {"size": 10, "sha256": "a" * 64}}
        with self.assertRaises(ValueError):
            self.p.missing_assets(raw, expected_bad, "v" + v)

    def test_beta_publication_resumes_identical_files_and_never_becomes_latest(self):
        from turboism_release.promotion import ReleaseError

        from scripts.test.test_release_promotion import FakeGitHub as Base

        class Remote(Base):
            def api(self, path, *, method="GET", data=None, optional=False):
                result = super().api(path, method=method, data=data, optional=optional)
                if path == "releases" and method == "POST":
                    self.release.update(prerelease=True, body=data["body"])
                if path == "releases/42" and method == "PATCH" and data.get("draft") is False:
                    self.release["published_at"] = "2026-09-09T00:00:00Z"
                return result

            def upload(self, tag, path):
                super().upload(tag, path)
                self.release["assets"][-1]["state"] = "uploaded"

        api = Remote({})
        receipt = self.receipt()
        notes = "<!-- turboism-build-v1 " + json.dumps(receipt) + " -->"
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            for name in self.p.names_for(receipt["version"]):
                (root / name).write_bytes(b"checked")
            manifest = {
                "version": receipt["version"],
                "artifacts": [
                    {
                        "name": f.name,
                        "size": f.stat().st_size,
                        "sha256": hashlib.sha256(f.read_bytes()).hexdigest(),
                    }
                    for f in root.iterdir()
                ],
            }
            api.fail_upload = True
            with self.assertRaises(ReleaseError):
                self.p.publish(api, root, receipt, manifest, notes)
            self.assertTrue(api.release["draft"])
            self.p.publish(api, root, receipt, manifest, notes)
            self.assertFalse(api.release["draft"])
            self.assertTrue(api.release["prerelease"])
            self.assertEqual(api.release["make_latest"], "false")
            count = len(api.writes)
            self.p.publish(api, root, receipt, manifest, notes)
            self.assertEqual(len(api.writes), count)
            api.release["assets"][0]["digest"] = "sha256:" + "b" * 64
            with self.assertRaises(ValueError):
                self.p.publish(api, root, receipt, manifest, notes)

    def _beta_repo(self, root: Path, *, with_changelog: bool, with_translations: bool):
        from scripts.test.reviewed_releases_fixture import table

        (root / "gradle").mkdir(parents=True)
        (root / "gradle/common-java.gradle.kts").write_text(
            'extra["turboismFrameworkVersion"] = "1.2.3"\n', encoding="utf-8"
        )
        changelog = root / "docs/en/CHANGELOG.md"
        changelog.parent.mkdir(parents=True)
        if with_changelog:
            changelog.write_text(
                "## [1.2.3] - 2026-09-12\n\n### Added\n\n- Real change\n", encoding="utf-8"
            )
        else:
            changelog.write_text(
                "## [1.2.2] - 2026-09-01\n\n### Added\n\n- Old change\n", encoding="utf-8"
            )
        if with_translations:
            rn = root / "release-notes/1.2.3.json"
            rn.parent.mkdir(parents=True)
            rn.write_text(
                json.dumps(
                    {
                        "schemaVersion": 1,
                        "version": "1.2.3",
                        "locales": {"zh": "新增改动", "ja": "変更を追加", "ko": "변경 사항 추가"},
                    }
                ),
                encoding="utf-8",
            )
        reviewed = root / "compatibility/cubism/reviewed-releases.json"
        reviewed.parent.mkdir(parents=True)
        reviewed.write_text(table(["5.3.04"]), encoding="utf-8")

    def test_default_beta_prepare_and_verify_fail_closed_when_changelog_missing(self):
        from unittest.mock import patch

        receipt = self.receipt("1.2.3-beta.1")
        manifest = {"version": receipt["version"]}
        with tempfile.TemporaryDirectory() as d:
            root = Path(d) / "repo"
            bundle = Path(d) / "bundle"
            bundle.mkdir(parents=True)
            self._beta_repo(root, with_changelog=False, with_translations=False)
            with patch.object(self.p, "verify_files", return_value=(manifest, receipt)):
                with self.assertRaises(ValueError):
                    self.p.prepare(
                        object(),
                        root,
                        bundle,
                        receipt["sourceRevision"],
                        "123",
                        1,
                        receipt["version"],
                    )
                # Prepare with explicit QA fallback, then confirm default verify_candidate still rejects it.
                self.p.prepare(
                    object(),
                    root,
                    bundle,
                    receipt["sourceRevision"],
                    "123",
                    1,
                    receipt["version"],
                    allow_synthetic_qa_fallback=True,
                )
                with self.assertRaises(ValueError):
                    self.p.verify_candidate(
                        object(), root, bundle, receipt["sourceRevision"], "123", 1, "beta"
                    )

    def test_explicit_qa_fallback_verifies_markers_and_rejects_tampered_notes(self):
        from unittest.mock import patch

        receipt = self.receipt("1.2.3-beta.1")
        manifest = {"version": receipt["version"]}
        with tempfile.TemporaryDirectory() as d:
            root = Path(d) / "repo"
            bundle = Path(d) / "bundle"
            bundle.mkdir(parents=True)
            self._beta_repo(root, with_changelog=False, with_translations=False)
            with patch.object(self.p, "verify_files", return_value=(manifest, receipt)):
                self.p.prepare(
                    object(),
                    root,
                    bundle,
                    receipt["sourceRevision"],
                    "123",
                    1,
                    receipt["version"],
                    allow_synthetic_qa_fallback=True,
                )
                checked_manifest, checked_receipt, notes = self.p.verify_candidate(
                    object(),
                    root,
                    bundle,
                    receipt["sourceRevision"],
                    "123",
                    1,
                    "beta",
                    allow_synthetic_qa_fallback=True,
                )
                self.assertEqual(checked_manifest, manifest)
                self.assertEqual(checked_receipt, receipt)
                self.assertEqual(notes.count("<!-- turboism-notes-v1 "), 1)
                self.assertEqual(notes.count("<!-- turboism-compatibility-v1 "), 1)
                self.assertEqual(notes.count("<!-- turboism-build-v1 "), 1)
                (bundle / "release-notes.md").write_text(notes + "tampered", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "Candidate notes are not source-bound"):
                    self.p.verify_candidate(
                        object(),
                        root,
                        bundle,
                        receipt["sourceRevision"],
                        "123",
                        1,
                        "beta",
                        allow_synthetic_qa_fallback=True,
                    )

    def test_verify_built_identity_records_notes_mode_for_fallback_and_reviewed_beta(self):
        from unittest.mock import patch

        from scripts.test import verify_built_identity as vbi

        receipt = self.receipt("1.2.3-beta.1")
        manifest = {"version": receipt["version"]}
        for with_notes, expected_mode in [(False, "synthetic-qa-fallback"), (True, "reviewed")]:
            with self.subTest(with_notes=with_notes), tempfile.TemporaryDirectory() as d:
                root = Path(d) / "repo"
                dist = Path(d) / "dist"
                dist.mkdir(parents=True)
                bundle = Path(d) / "qa-candidate"
                self._beta_repo(root, with_changelog=with_notes, with_translations=with_notes)
                with patch.object(self.p, "verify_files", return_value=(manifest, receipt)):
                    report = vbi.verify_prerelease_qa(
                        root, dist, bundle, receipt, vbi.QALedger(receipt)
                    )
                self.assertEqual(report["notesMode"], expected_mode)
                self.assertTrue(report["tamperedNotesRejected"])
                self.assertTrue(report["prereleaseCandidateVerified"])
