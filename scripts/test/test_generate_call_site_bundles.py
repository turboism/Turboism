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

import generate_call_site_bundles as gen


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
                "public final class GeneratedSampleCallSites implements AutoCloseable",
                first,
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
                '{"format":"turboism.call-site-bundle/v1","format":"x"}',
                encoding="utf-8",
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

    def test_strict_accessors_and_alias_indexes(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            manifest = self._write_json(
                Path(tmp) / "strict.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedStrictCallSites",
                    "description": "Strict optional accessors with alias index.",
                    "strictAccessors": True,
                    "aliasIndexes": ["method", "staticField"],
                    "entries": {
                        "strictMethod": {
                            "alias": "cubism.sample.strict-method",
                            "kind": "method",
                            "optional": True,
                        },
                        "nullableMethod": {
                            "alias": "cubism.sample.nullable-method",
                            "kind": "method",
                            "optional": True,
                            "strict": False,
                        },
                        "modeField": {
                            "alias": "cubism.sample.mode",
                            "kind": "staticField",
                            "optional": True,
                        },
                    },
                },
            )
            spec = gen.parse_bundle_manifest(manifest, "strict.json")
            rendered = gen.render_bundle_java(spec)
            self.assertIn(
                "import dev.turboism.mapping.verification.VerifiedAccessException;",
                rendered,
            )
            self.assertIn('return require(strictMethod, "cubism.sample.strict-method");', rendered)
            self.assertIn("public boolean hasStrictMethod()", rendered)
            self.assertIn("return strictMethod != null;", rendered)
            self.assertIn("return nullableMethod;", rendered)
            self.assertIn(
                "public VerifiedMethodCallSite methodByAlias(final String alias)",
                rendered,
            )
            self.assertIn(
                "public VerifiedFieldHandle staticFieldByAlias(final String alias)",
                rendered,
            )
            self.assertIn(
                'case "cubism.sample.strict-method" -> require(strictMethod, alias);',
                rendered,
            )
            self.assertIn(
                "public static GeneratedStrictCallSites bind(final VerifiedCallSiteBundle bundle)",
                rendered,
            )

    def test_validate_bundles_accepts_init_method_selector_for_constructor(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            manifest = self._write_json(
                Path(tmp) / "ctor.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedCtorCallSites",
                    "description": "Constructor selector stored as method/<init>.",
                    "entries": {
                        "colorCtor": {
                            "alias": "cubism.sample.color.ctor",
                            "kind": "constructor",
                        }
                    },
                },
            )
            spec = gen.parse_bundle_manifest(manifest, "ctor.json")
            selector_index = {
                "cubism.sample.color.ctor": [
                    (
                        "5.3.05",
                        {
                            "alias": "cubism.sample.color.ctor",
                            "kind": "method",
                            "memberName": "<init>",
                            "requiredAccessFlags": 1,
                        },
                    )
                ]
            }
            gen.validate_bundles_against_records([spec], selector_index)

    def test_sub_table_composition_and_cycle_detection(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            child_path = self._write_json(
                root / "child.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample.sub",
                    "className": "GeneratedChildCallSites",
                    "description": "Child slice.",
                    "entries": {
                        "leaf": {
                            "alias": "cubism.sample.leaf",
                            "kind": "method",
                            "optional": True,
                        }
                    },
                },
            )
            parent_path = self._write_json(
                root / "parent.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedParentCallSites",
                    "description": "Parent composed table.",
                    "subTables": {"child": "child.json"},
                    "entries": {"rootOp": {"alias": "cubism.sample.root", "kind": "method"}},
                },
            )
            child_spec = gen.parse_bundle_manifest(child_path, "child.json")
            parent_spec = gen.parse_bundle_manifest(parent_path, "parent.json")
            by_resource = gen.validate_sub_table_graph([child_spec, parent_spec])
            rendered = gen.render_bundle_java(parent_spec, by_resource)
            self.assertIn("import dev.turboism.sample.sub.GeneratedChildCallSites;", rendered)
            self.assertIn("private final GeneratedChildCallSites child;", rendered)
            self.assertIn("this.child = GeneratedChildCallSites.bind(bundle);", rendered)
            self.assertIn("public GeneratedChildCallSites child()", rendered)

            # Circular subTables reference must fail closed.
            cyc_a = self._write_json(
                root / "cyc-a.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedCycA",
                    "description": "Cycle A.",
                    "subTables": {"b": "cyc-b.json"},
                },
            )
            cyc_b = self._write_json(
                root / "cyc-b.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "GeneratedCycB",
                    "description": "Cycle B.",
                    "subTables": {"a": "cyc-a.json"},
                },
            )
            with self.assertRaises(gen.CallSiteBundleError) as ctx:
                gen.validate_sub_table_graph(
                    [
                        gen.parse_bundle_manifest(cyc_a, "cyc-a.json"),
                        gen.parse_bundle_manifest(cyc_b, "cyc-b.json"),
                    ]
                )
            self.assertIn("circular subTables", str(ctx.exception))

    def test_lazy_bundle_renders_dynamic_table_accessors_and_rejects_invalid_options(
        self,
    ) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            manifest = self._write_json(
                root / "lazy-sample.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.adapter.cubism.editor.host",
                    "className": "EditorLazySampleCallSites",
                    "description": "Lazy sample call-site table.",
                    "lazy": True,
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
                    },
                },
            )
            spec = gen.parse_bundle_manifest(manifest, "lazy-sample.json")
            self.assertTrue(spec.lazy)
            rendered = gen.render_bundle_java(spec)
            self.assertIn(
                "public final class EditorLazySampleCallSites implements AutoCloseable",
                rendered,
            )
            self.assertNotIn(
                "import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;",
                rendered,
            )
            self.assertIn(
                "public EditorLazySampleCallSites(final EditorDynamicCallSiteTable table)",
                rendered,
            )
            self.assertIn(
                "public static EditorLazySampleCallSites bind(final VerifiedMemberResolver resolver)",
                rendered,
            )
            self.assertIn(
                "public static EditorLazySampleCallSites open(final VerifiedMemberResolver resolver, final String ownerName)",
                rendered,
            )
            self.assertIn(
                'return table.requireStaticMethod("cubism.sample.app.instance");',
                rendered,
            )
            self.assertIn('return table.requireMethod("cubism.sample.node.name");', rendered)
            self.assertIn('return table.requireConstructor("cubism.sample.node.ctor");', rendered)
            self.assertIn('return table.requireClassCheck("cubism.sample.node.class");', rendered)
            self.assertIn("return table.boundHandleCount();", rendered)

            bad_lazy = self._write_json(
                root / "bad-lazy.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "BadLazyCallSites",
                    "description": "Invalid lazy flag.",
                    "lazy": "yes",
                    "entries": {
                        "getName": {
                            "alias": "cubism.sample.node.name",
                            "kind": "method",
                        }
                    },
                },
            )
            with self.assertRaises(gen.CallSiteBundleError):
                gen.parse_bundle_manifest(bad_lazy, "bad-lazy.json")

            bad_combo = self._write_json(
                root / "bad-combo.json",
                {
                    "format": "turboism.call-site-bundle/v1",
                    "schemaVersion": 1,
                    "package": "dev.turboism.sample",
                    "className": "BadLazyComboCallSites",
                    "description": "Lazy with aliasIndex.",
                    "lazy": True,
                    "aliasIndex": True,
                    "entries": {
                        "getName": {
                            "alias": "cubism.sample.node.name",
                            "kind": "method",
                        }
                    },
                },
            )
            with self.assertRaises(gen.CallSiteBundleError):
                gen.parse_bundle_manifest(bad_combo, "bad-combo.json")


if __name__ == "__main__":
    unittest.main()
