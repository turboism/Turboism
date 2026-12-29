#!/usr/bin/env python3
"""Unit tests for scripts/generate_call_site_bundles.py."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parents[1]
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import generate_call_site_bundles as gen  # noqa: E402


class GenerateCallSiteBundlesTest(unittest.TestCase):
    def _write_json(self, path: Path, payload: object) -> Path:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
        return path

    def test_parse_and_render_deterministic(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            manifest = self._write_json(
                root / "sample.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedSampleCallSites",
                    "description": "Sample prebound call-site table.",
                    "entries": {
                        "appInstance": {
                            "alias": "cubism.sample.app.instance",
                            "kind": "staticMethod",
                        },
                        "getName": {
                            "alias": "cubism.sample.node.name",
                            "kind": "method",
                        },
                        "createNode": {
                            "alias": "cubism.sample.node.ctor",
                            "kind": "constructor",
                            "optional": True,
                        },
                        "nodeClass": {
                            "alias": "cubism.sample.node.class",
                            "kind": "class",
                        },
                        "managerSingleton": {
                            "alias": "cubism.sample.manager.instance",
                            "kind": "staticField",
                        },
                    },
                },
            )
            spec = gen.parse_bundle_manifest(manifest, "sample.json")
            first = gen.render_bundle_java(spec)
            second = gen.render_bundle_java(spec)
            self.assertEqual(first, second)
            self.assertIn(
                "public final class GeneratedSampleCallSites implements AutoCloseable", first
            )
            self.assertIn('bundle.bindStatic("cubism.sample.app.instance")', first)
            self.assertIn('bundle.bind("cubism.sample.node.name")', first)
            self.assertIn('bundle.bindConstructorOptional("cubism.sample.node.ctor")', first)
            self.assertIn('bundle.bindClass("cubism.sample.node.class")', first)
            self.assertIn('bundle.bindStaticField("cubism.sample.manager.instance")', first)
            self.assertIn("bundle.close();", first)

            reg = gen.render_registry_java([spec])
            self.assertIn("GeneratedSampleCallSites", reg)
            self.assertIn("HandleKind.STATIC_METHOD", reg)

    def test_rejects_duplicate_keys_and_invalid_kind(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            dup = root / "dup.json"
            dup.write_text(
                '{"format":"turboism.call-site-bundle/v1","format":"x"}', encoding="utf-8"
            )
            with self.assertRaises(gen.CallSiteBundleError):
                gen.parse_bundle_manifest(dup, "dup.json")

            bad_kind = self._write_json(
                root / "bad.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedBadCallSites",
                    "description": "Bad kind.",
                    "entries": {"foo": {"alias": "cubism.a.b", "kind": "unknown"}},
                },
            )
            with self.assertRaises(gen.CallSiteBundleError):
                gen.parse_bundle_manifest(bad_kind, "bad.json")

    def test_validate_bundles_detects_static_vs_instance_mismatch(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            manifest = self._write_json(
                Path(tmp) / "mismatch.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedMismatchCallSites",
                    "description": "Mismatch.",
                    "entries": {
                        "wrong": {
                            "alias": "cubism.sample.static",
                            "kind": "method",
                        }
                    },
                },
            )
            spec = gen.parse_bundle_manifest(manifest, "mismatch.json")
            selector_index = {
                "cubism.sample.static": [
                    (
                        "5.3.05",
                        {
                            "alias": "cubism.sample.static",
                            "kind": "method",
                            "requiredAccessFlags": 9,
                        },
                    )
                ]
            }
            with self.assertRaises(gen.CallSiteBundleError) as ctx:
                gen.validate_bundles_against_records([spec], selector_index)
            self.assertIn("declares instance kind", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
