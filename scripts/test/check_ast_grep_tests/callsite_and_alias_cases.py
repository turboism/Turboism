"""Handwritten call-site ratchet and dead-alias constant gate tests for check_ast_grep.py."""

from __future__ import annotations

import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parents[2]


class HandwrittenCallSitesRatchetTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-handwritten-ratchet-"))
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        shutil.rmtree(self.tempdir, ignore_errors=True)

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_manifest(self, max_files: int, max_lines: int, files: dict[str, int]) -> None:
        self._write(
            self.mod.HANDWRITTEN_CALLSITES_RATCHET_PATH,
            json.dumps(
                {
                    "schemaVersion": 1,
                    "maxFileCount": max_files,
                    "maxTotalLines": max_lines,
                    "files": files,
                },
                indent=2,
            )
            + "\n",
        )

    def test_exact_line_count_passes(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 2, {rel: 2})
        self.assertEqual(self.mod.check_handwritten_callsites_ratchet(self.tempdir), [])

    def test_shrunk_single_file_line_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 2, {rel: 3})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("line count dropped below ratchet", errors[0])
        self.assertIn("observed=2, allowed=3", errors[0])

    def test_shrunk_total_line_count_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/LegacyCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass LegacyCallSites {}\n")
        self._write_manifest(1, 5, {rel: 2})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("total lines dropped below ratchet", errors[0])
        self.assertIn("observed=2, maxTotalLines=5", errors[0])

    def test_callsite_table_file_is_enforced_by_ratchet(self):
        rel = "runtime/src/main/java/dev/turboism/demo/EditorDynamicCallSiteTable.java"
        self._write(rel, "package dev.turboism.demo;\nclass EditorDynamicCallSiteTable {}\n")
        self._write_manifest(0, 0, {})
        unregistered_errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any(
                "new handwritten *CallSites.java file is forbidden" in e and rel in e
                for e in unregistered_errors
            ),
            unregistered_errors,
        )

        self._write_manifest(1, 2, {rel: 2})
        self.assertEqual(self.mod.check_handwritten_callsites_ratchet(self.tempdir), [])

        self._write(rel, "package dev.turboism.demo;\nclass EditorDynamicCallSiteTable {\n}\n")
        growth_errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("observed=3, allowed=2" in e and rel in e for e in growth_errors),
            growth_errors,
        )

    def test_new_unregistered_callsites_file_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/BrandNewCallSites.java"
        self._write(rel, "package dev.turboism.demo;\nclass BrandNewCallSites {}\n")
        self._write_manifest(0, 0, {})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("new handwritten *CallSites.java file is forbidden" in e for e in errors), errors
        )

    def test_line_count_growth_fails(self):
        rel = "runtime/src/main/java/dev/turboism/demo/GrowingCallSites.java"
        self._write(rel, "line1\nline2\nline3\nline4\n")
        self._write_manifest(1, 4, {rel: 3})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("observed=4, allowed=3", errors[0])

    def test_deleted_file_requires_tightening_manifest(self):
        rel = "runtime/src/main/java/dev/turboism/demo/MigratedCallSites.java"
        self._write_manifest(1, 10, {rel: 10})
        errors = self.mod.check_handwritten_callsites_ratchet(self.tempdir)
        self.assertTrue(
            any("stale handwritten *CallSites.java ratchet entry" in e for e in errors), errors
        )
        self.assertTrue(any("file count dropped below ratchet" in e for e in errors), errors)


class DeadAliasConstantsGateTest(unittest.TestCase):
    def setUp(self):
        if str(SCRIPTS_DIR) not in sys.path:
            sys.path.insert(0, str(SCRIPTS_DIR))
        import check_ast_grep

        self.mod = check_ast_grep
        self.tempdir = Path(tempfile.mkdtemp(prefix="ast-grep-dead-alias-"))
        self.addCleanup(lambda: shutil.rmtree(self.tempdir, ignore_errors=True))

    def _write(self, rel: str, content: str) -> None:
        target = self.tempdir / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")

    def _write_rule(self, files: list[str]) -> None:
        body = "id: no-string-alias-dispatch-in-migrated-adapters\nfiles:\n" + "".join(
            f"  - {rel}\n" for rel in files
        )
        self._write(self.mod.MIGRATED_ADAPTERS_RULE_PATH, body)

    def test_referenced_constants_pass_and_dead_alias_or_host_symbol_fail(self):
        live = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Live.java"
        dead = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Dead.java"
        atlas_live = f"{self.mod.OPTIMIZATION_ATLAS_JAVA_ROOT}/LiveAtlas.java"
        atlas_dead = f"{self.mod.OPTIMIZATION_ATLAS_JAVA_ROOT}/DeadAtlas.java"
        self._write_rule([live])
        self._write(
            live,
            "class Live {\n"
            '    private static final String ALIAS_LIVE = "cubism.editor-model.live";\n'
            "    private static final String CONTRACT_LIVE = SampleSelectorContract.LIVE_ALIAS;\n"
            '    private static final String UNRELATED_UNUSED = "not-a-cubism-alias";\n'
            "    String use() { return ALIAS_LIVE + CONTRACT_LIVE; }\n"
            "}\n",
        )
        self._write(
            atlas_live,
            "class LiveAtlas {\n"
            '    private static final String METHOD_LIVE = hostSymbol("model.live");\n'
            "    String use() { return METHOD_LIVE; }\n"
            "}\n",
        )
        self.assertEqual(self.mod.check_dead_alias_constants(self.tempdir), [])

        self._write_rule([live, dead])
        self._write(
            dead,
            "class Dead {\n"
            '    private static final String ALIAS_DEAD = "cubism.editor-model.dead";\n'
            "    private static final String CONTRACT_DEAD =\n"
            "            EditorMocExportSelectorContract.HIT_AREAS_OBJECT_ID_ALIAS;\n"
            "    // ALIAS_DEAD in comment\n"
            '    String lit = "CONTRACT_DEAD";\n'
            "}\n",
        )
        self._write(
            atlas_dead,
            'class DeadAtlas { private static final String METHOD_DEAD = hostSymbol("a.b"); }\n',
        )
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 3, errors)
        self.assertTrue(any("ALIAS_DEAD" in e and f"{dead}:2" in e for e in errors), errors)
        self.assertTrue(any("CONTRACT_DEAD" in e and f"{dead}:3" in e for e in errors), errors)
        self.assertTrue(any("METHOD_DEAD" in e and f"{atlas_dead}:1" in e for e in errors), errors)

    def test_call_site_scope_runtime_files_and_object_context_menu_prefix(self):
        other = "runtime/src/main/java/dev/turboism/adapter/cubism/editor/bridge/Other.java"
        scoped = "runtime/src/main/java/dev/turboism/ui/context/ScopedMenuAccess.java"
        unscoped = "runtime/src/main/java/dev/turboism/adapter/cubism/warpalt/UnscopedBridge.java"
        self._write_rule([other])
        self._write(other, "class Other {}\n")
        self._write(
            scoped,
            "class ScopedMenuAccess {\n"
            "    private static final CallSiteScope<GeneratedMenuCallSites> SCOPE = null;\n"
            '    private static final String LIVE_MENU = "object-context-menu.menu-item.create";\n'
            "    String use() { return LIVE_MENU; }\n"
            "}\n",
        )
        self._write(
            unscoped,
            "class UnscopedBridge {\n"
            '    private static final String UNSCOPED_DEAD = hostSymbol("bridge.dead");\n'
            "}\n",
        )
        self.assertEqual(self.mod.check_dead_alias_constants(self.tempdir), [])

        self._write(
            scoped,
            "class ScopedMenuAccess {\n"
            "    private static final CallSiteScope<GeneratedMenuCallSites> SCOPE = null;\n"
            '    private static final String LIVE_MENU = "object-context-menu.menu-item.create";\n'
            '    private static final String DEAD_MENU = "object-context-menu.menu.append";\n'
            '    private static final String DEAD_CUBISM = "cubism.ui-top-menu.menu.create";\n'
            "    String use() { return LIVE_MENU; }\n"
            "}\n",
        )
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 2, errors)
        self.assertTrue(any("DEAD_MENU" in e and f"{scoped}:4" in e for e in errors), errors)
        self.assertTrue(any("DEAD_CUBISM" in e and f"{scoped}:5" in e for e in errors), errors)

    def test_missing_migrated_adapters_rule_fails_closed(self):
        errors = self.mod.check_dead_alias_constants(self.tempdir)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn("missing migrated-adapters ast-grep rule", errors[0])
