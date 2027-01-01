#!/usr/bin/env python3
"""Synthetic regression for DRAFT declaration diagnostics and retained evidence expansion."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from materialize_draft_contracts import (
    OVERRIDES_FORMAT,
    load_evidence,
    render,
    resolve_draft_releases,
)

from scripts.test.reviewed_releases_fixture import table


class DraftDeclarationDiagnosticTest(unittest.TestCase):
    def test_missing_alias_names_the_required_declaration(self):
        for family, record_family in [
            ("editor-model-read", "editor-model"),
            ("ui-test", "ui-test"),
        ]:
            with self.subTest(family=family), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                version, alias = "9.9.99", "cubism.fixture.new-selector"

                def put(relative, value, *, _root=root):
                    path = _root / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(json.dumps(value), encoding="utf-8")

                put("compatibility/cubism/reviewed-releases.json", json.loads(table([version])))
                put(
                    f"build/generated/verification/cubism-{version}-{record_family}.json",
                    {"selectors": [{"alias": alias}]},
                )
                declaration = f"compatibility/cubism/draft-src/{family}.json"
                put(declaration, {"family": family, "releases": [version], "entries": {}})
                with self.assertRaises(ValueError) as failure:
                    render(root)
                message = str(failure.exception)
                self.assertIn(f"cubism-{version}-{family}.json", message)
                self.assertIn(alias, message)
                self.assertIn(f"version {version}", message)
                self.assertIn(f"add entries.{alias} with a template index", message)
                self.assertIn(str(Path(declaration)), message)


class RetainedEvidenceExpansionTest(unittest.TestCase):
    """Retained evidence must expand to the exact per-version pack bytes."""

    FAMILY = "ui-test"
    VERSION = "9.9.99"
    RECORD_NAME = f"cubism-{VERSION}-{FAMILY}.json"
    ARTIFACT_SHA256 = "a" * 64

    def _root(self, directory: str) -> Path:
        root = Path(directory)
        baseline = {
            "format": "turboism.mapping.pack",
            "schemaVersion": 1,
            "status": "DRAFT",
            "cubismVersion": "${version}",
            "entries": [{"profile": "cubism-${version}", "runtime": "fixture/Old"}],
            "metadata": {
                "artifactSha256": "${artifactSha256}",
                "selectorCount": "${selectorCount}",
            },
        }
        baseline_path = (
            root / "compatibility/cubism/mapping-packs/draft/baseline" / f"{self.FAMILY}.json"
        )
        baseline_path.parent.mkdir(parents=True, exist_ok=True)
        baseline_path.write_text(json.dumps(baseline, indent=2) + "\n", encoding="utf-8")
        overrides = {
            "format": OVERRIDES_FORMAT,
            "schemaVersion": 1,
            "family": self.FAMILY,
            "baselineVersion": self.VERSION,
            "overrides": {},
        }
        overrides_path = (
            root / "compatibility/cubism/mapping-packs/draft/overrides" / f"{self.FAMILY}.json"
        )
        overrides_path.parent.mkdir(parents=True, exist_ok=True)
        overrides_path.write_text(json.dumps(overrides, indent=2) + "\n", encoding="utf-8")
        records = {
            self.RECORD_NAME: {
                "artifact": {
                    "name": "Live2D_Cubism.jar",
                    "size": 1,
                    "sha256": self.ARTIFACT_SHA256,
                },
                "profileId": f"cubism-{self.VERSION}",
                "verificationId": f"cubism-{self.VERSION}.{self.FAMILY}.static",
                "selectors": [{"alias": "fixture.selector"}],
                "capabilityIds": ["fixture.capability"],
            },
        }
        return root, records

    def test_baseline_tokens_expand_to_record_derived_literals(self):
        with tempfile.TemporaryDirectory() as directory:
            root, records = self._root(directory)
            evidence = load_evidence(root, records)
            pack = json.loads(evidence[self.FAMILY][self.VERSION])
            self.assertEqual(self.VERSION, pack["cubismVersion"])
            self.assertEqual(f"cubism-{self.VERSION}", pack["entries"][0]["profile"])
            self.assertEqual(self.ARTIFACT_SHA256, pack["metadata"]["artifactSha256"])
            self.assertEqual(1, pack["metadata"]["selectorCount"])

    def test_override_patches_rebuild_every_declared_version(self):
        with tempfile.TemporaryDirectory() as directory:
            root, records = self._root(directory)
            newer = "9.9.100"
            records[f"cubism-{newer}-{self.FAMILY}.json"] = dict(
                records[self.RECORD_NAME], profileId=f"cubism-{newer}"
            )
            overrides_path = (
                root / "compatibility/cubism/mapping-packs/draft/overrides" / f"{self.FAMILY}.json"
            )
            overrides = json.loads(overrides_path.read_text(encoding="utf-8"))
            overrides["overrides"] = {
                newer: [{"op": "replace", "path": "/entries/0/runtime", "value": "fixture/New"}]
            }
            overrides_path.write_text(json.dumps(overrides, indent=2) + "\n", encoding="utf-8")

            evidence = load_evidence(root, records)
            self.assertEqual(
                "fixture/Old",
                json.loads(evidence[self.FAMILY][self.VERSION])["entries"][0]["runtime"],
            )
            self.assertEqual(
                "fixture/New", json.loads(evidence[self.FAMILY][newer])["entries"][0]["runtime"]
            )


class DeclarativeDraftReleasesTest(unittest.TestCase):
    """Open-ended release ranges and envelope-derived releases must expand deterministically."""

    VERSIONS = ["5.0.00", "5.1.00", "5.2.00", "5.3.05"]

    def test_open_range_releases_string(self):
        self.assertEqual(
            self.VERSIONS,
            resolve_draft_releases({"releases": "5.0.00-"}, self.VERSIONS),
        )
        self.assertEqual(
            ["5.1.00", "5.2.00", "5.3.05"],
            resolve_draft_releases({"releases": "5.1.00-"}, self.VERSIONS),
        )

    def test_omitted_releases_derived_from_envelopes(self):
        source = {
            "envelopes": [
                {"versions": "5.1.00-5.2.00", "value": {}},
                {"versions": "5.3.05-", "value": {}},
            ]
        }
        self.assertEqual(
            ["5.1.00", "5.2.00", "5.3.05"],
            resolve_draft_releases(source, self.VERSIONS),
        )

    def test_invalid_releases_rejected(self):
        with self.assertRaises(ValueError):
            resolve_draft_releases({"releases": "5.9.99-"}, self.VERSIONS)
        with self.assertRaises(ValueError):
            resolve_draft_releases({"envelopes": []}, self.VERSIONS)

    def test_malformed_envelopes_raise_contextual_value_error(self):
        with self.assertRaisesRegex(ValueError, r"envelopes\[0\].*versions"):
            resolve_draft_releases({"envelopes": [{"value": {}}]}, self.VERSIONS)
        with self.assertRaisesRegex(ValueError, r"envelopes\[1\].*versions"):
            resolve_draft_releases(
                {"envelopes": [{"versions": "5.0.00-", "value": {}}, "not-a-dict"]},
                self.VERSIONS,
            )
        with self.assertRaisesRegex(ValueError, r"envelopes\[0\]\['versions'\]"):
            resolve_draft_releases({"envelopes": [{"versions": "", "value": {}}]}, self.VERSIONS)

    def test_render_wraps_missing_envelope_versions_as_value_error(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version = "9.9.99"

            def put(relative, value):
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(json.dumps(value), encoding="utf-8")

            put("compatibility/cubism/reviewed-releases.json", json.loads(table([version])))
            put(
                f"build/generated/verification/cubism-{version}-ui-test.json",
                {"selectors": []},
            )
            put(
                "compatibility/cubism/draft-src/ui-test.json",
                {"family": "ui-test", "envelopes": [{"value": {}}], "entries": {}},
            )
            with self.assertRaises(ValueError) as failure:
                render(root)
            self.assertIn("invalid family/release declaration", str(failure.exception))
            self.assertIn("envelopes[0]", str(failure.exception))

    def test_render_rejects_malformed_envelopes_entries_and_templates_as_value_error(self):
        version = "9.9.99"
        alias = "cubism.fixture.selector"
        record = {
            "artifact": {"name": "Live2D_Cubism.jar", "size": 1, "sha256": "a" * 64},
            "profileId": f"cubism-{version}",
            "verificationId": f"cubism-{version}.ui-test.static",
            "selectors": [
                {
                    "alias": alias,
                    "mappingId": "cubism.fixture.mapping",
                    "kind": "class",
                    "ownerInternalName": "fixture/Owner",
                }
            ],
            "capabilityIds": ["fixture.cap"],
        }
        cases = [
            (
                "missing entries",
                {"family": "ui-test", "releases": [version]},
                r"missing or invalid 'entries'",
            ),
            (
                "missing envelopes",
                {
                    "family": "ui-test",
                    "releases": [version],
                    "entries": {alias: [{"versions": f"{version}-", "template": 0}]},
                    "templates": [{"annotations": {}, "includeDescriptor": False}],
                },
                r"missing or empty 'envelopes'",
            ),
            (
                "missing template key in entry rule",
                {
                    "family": "ui-test",
                    "releases": [version],
                    "envelopes": [{"versions": f"{version}-", "value": {}}],
                    "entries": {alias: [{"versions": f"{version}-"}]},
                    "templates": [{"annotations": {}, "includeDescriptor": False}],
                },
                r"missing required 'template'",
            ),
            (
                "missing templates",
                {
                    "family": "ui-test",
                    "releases": [version],
                    "envelopes": [{"versions": f"{version}-", "value": {}}],
                    "entries": {alias: [{"versions": f"{version}-", "template": 0}]},
                },
                r"missing or invalid 'templates'",
            ),
            (
                "out-of-range template index",
                {
                    "family": "ui-test",
                    "releases": [version],
                    "envelopes": [{"versions": f"{version}-", "value": {}}],
                    "entries": {alias: [{"versions": f"{version}-", "template": 5}]},
                    "templates": [{"annotations": {}, "includeDescriptor": False}],
                },
                r"template index 5 out of range",
            ),
        ]
        for label, draft_src, pattern in cases:
            with self.subTest(case=label), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)

                def put(relative, value, *, _root=root):
                    path = _root / relative
                    path.parent.mkdir(parents=True, exist_ok=True)
                    path.write_text(json.dumps(value), encoding="utf-8")

                put("compatibility/cubism/reviewed-releases.json", json.loads(table([version])))
                put(f"build/generated/verification/cubism-{version}-ui-test.json", record)
                put("compatibility/cubism/draft-src/ui-test.json", draft_src)
                with self.assertRaisesRegex(ValueError, pattern):
                    render(root)


if __name__ == "__main__":
    unittest.main()
