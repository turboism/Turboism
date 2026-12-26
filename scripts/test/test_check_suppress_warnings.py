#!/usr/bin/env python3
"""Unit tests for scripts/test/check_suppress_warnings.py."""

from __future__ import annotations

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/test/check_suppress_warnings.py"
sys.path.insert(0, str(ROOT / "scripts/test"))

import check_suppress_warnings as checker


class CheckSuppressWarningsTest(unittest.TestCase):
    def _write_java(self, root: Path, rel: str, content: str) -> Path:
        path = root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def test_masks_strings_text_blocks_and_comments(self) -> None:
        source = '''
package dev.example;

class Sample {
    // @SuppressWarnings("unchecked")
    /* @SuppressWarnings("rawtypes") */
    String a = "@SuppressWarnings(\\"all\\")";
    String b = """
        @SuppressWarnings("deprecation")
        """;
}
'''
        findings = checker.scan_java_text("sdk/src/main/java/dev/example/Sample.java", source)
        self.assertEqual(findings, [])

    def test_detects_inline_and_preceding_rationales(self) -> None:
        source = """
package dev.example;

class Sample {
    @SuppressWarnings("unchecked") // Rationale on same line
    void a() {}

    // Rationale on preceding line
    @SuppressWarnings("rawtypes")
    void b() {}

    /* Block rationale */
    @Override
    @SuppressWarnings("deprecation")
    void c() {}

    /** Javadoc is API documentation, not a suppression rationale. */
    @SuppressWarnings("unchecked")
    void d() {}

    @java.lang.SuppressWarnings("cast")
    void e() {}
}
"""
        findings = checker.scan_java_text("sdk/src/main/java/dev/example/Sample.java", source)
        self.assertEqual(len(findings), 5)
        self.assertEqual([f.has_rationale for f in findings], [True, True, True, False, False])

    def test_ratchet_passes_at_exact_baseline(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "sdk/src/main/java/dev/example/Sample.java",
                """
                class Sample {
                    @SuppressWarnings("unchecked") // documented
                    void a() {}
                    @SuppressWarnings("rawtypes")
                    void b() {}
                }
                """,
            )
            result = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--total-maximum",
                    "2",
                    "--undocumented-maximum",
                    "1",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("PASS:", result.stdout)

    def test_ratchet_rejects_new_undocumented_suppression(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "runtime/src/main/java/dev/example/Sample.java",
                """
                class Sample {
                    @SuppressWarnings("unchecked")
                    void a() {}
                    @SuppressWarnings("rawtypes")
                    void b() {}
                }
                """,
            )
            result = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--total-maximum",
                    "1",
                    "--undocumented-maximum",
                    "1",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("new @SuppressWarnings", result.stdout)
            self.assertIn("new undocumented @SuppressWarnings", result.stdout)

    def test_ratchet_rejects_new_documented_suppression_over_total(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "bootstrap/src/main/java/dev/example/Sample.java",
                """
                class Sample {
                    @SuppressWarnings("unchecked") // reason 1
                    void a() {}
                    @SuppressWarnings("rawtypes") // reason 2
                    void b() {}
                }
                """,
            )
            result = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--total-maximum",
                    "1",
                    "--undocumented-maximum",
                    "0",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("new @SuppressWarnings", result.stdout)

    def test_ratchet_prompts_lowering_when_count_drops(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "core/persistence/src/main/java/dev/example/Sample.java",
                """
                class Sample {
                    @SuppressWarnings("unchecked") // reason
                    void a() {}
                }
                """,
            )
            result = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--total-maximum",
                    "2",
                    "--undocumented-maximum",
                    "1",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("TOTAL_SUPPRESS_WARNINGS_MAXIMUM", result.stdout)
            self.assertIn("UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM", result.stdout)

    def test_scans_runtime_tooling_and_plugin_main_sources(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "runtime/src/tooling/java/dev/example/Tool.java",
                """
                class Tool {
                    @SuppressWarnings("unchecked") // documented tooling cast
                    void a() {}
                }
                """,
            )
            self._write_java(
                root,
                "plugins/demo/src/main/java/dev/example/DemoPlugin.java",
                """
                class DemoPlugin {
                    @SuppressWarnings("rawtypes")
                    void b() {}
                }
                """,
            )
            # Test sources under plugins must remain out of production scope.
            self._write_java(
                root,
                "plugins/demo/src/test/java/dev/example/DemoPluginTest.java",
                """
                class DemoPluginTest {
                    @SuppressWarnings("unchecked")
                    void c() {}
                }
                """,
            )
            findings = checker.scan_repository(root)
            self.assertEqual(
                [(f.path, f.has_rationale) for f in findings],
                [
                    ("runtime/src/tooling/java/dev/example/Tool.java", True),
                    ("plugins/demo/src/main/java/dev/example/DemoPlugin.java", False),
                ],
            )
            result = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--total-maximum",
                    "2",
                    "--undocumented-maximum",
                    "0",
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("new undocumented @SuppressWarnings", result.stdout)
            self.assertIn("plugins/demo/src/main/java/dev/example/DemoPlugin.java", result.stdout)

    def test_scans_nested_shared_plugin_main_sources(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "plugins/shared/psd/src/main/java/dev/example/SharedPsd.java",
                """
                class SharedPsd {
                    @SuppressWarnings("unchecked") // documented shared cast
                    void a() {}
                }
                """,
            )
            self._write_java(
                root,
                "plugins/shared/psd/src/test/java/dev/example/SharedPsdTest.java",
                """
                class SharedPsdTest {
                    @SuppressWarnings("rawtypes")
                    void b() {}
                }
                """,
            )
            findings = checker.scan_repository(root)
            self.assertEqual(
                [(f.path, f.has_rationale) for f in findings],
                [("plugins/shared/psd/src/main/java/dev/example/SharedPsd.java", True)],
            )
            self.assertEqual(
                checker.module_for_path(findings[0].path),
                "plugins/shared/psd",
            )

    def test_per_module_ratchet_blocks_cross_module_offsetting(self) -> None:
        import json

        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._write_java(
                root,
                "runtime/src/main/java/dev/example/Rt.java",
                """
                class Rt {
                    @SuppressWarnings("unchecked") // reason 1
                    void a() {}
                }
                """,
            )
            self._write_java(
                root,
                "plugins/mcp/src/main/java/dev/example/Mcp.java",
                """
                class Mcp {
                    @SuppressWarnings("unchecked") // reason 2
                    void b() {}
                }
                """,
            )
            ceilings = json.dumps({"runtime": 1, "plugins/mcp": 1})
            ok = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--module-maximums",
                    ceilings,
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(ok.returncode, 0, ok.stdout + ok.stderr)

            # Removing 1 from plugins/mcp while adding 1 in plugins/shared/psd keeps total=2
            # but must fail because plugins/shared/psd has ceiling 0 and plugins/mcp dropped.
            self._write_java(
                root,
                "plugins/mcp/src/main/java/dev/example/Mcp.java",
                "class Mcp { void b() {} }\n",
            )
            self._write_java(
                root,
                "plugins/shared/psd/src/main/java/dev/example/SharedPsd.java",
                """
                class SharedPsd {
                    @SuppressWarnings("unchecked") // new shared suppression
                    void c() {}
                }
                """,
            )
            regressed = subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    str(root),
                    "--ratchet",
                    "--module-maximums",
                    ceilings,
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(regressed.returncode, 1)
            self.assertIn(
                "new @SuppressWarnings annotation(s) in plugins/shared/psd", regressed.stdout
            )
            self.assertIn("SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE['plugins/mcp']", regressed.stdout)

            report = subprocess.run(
                [sys.executable, str(SCRIPT), str(root), "--report"],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(report.returncode, 0, report.stdout + report.stderr)
            self.assertIn("plugins/shared/psd: total=1/0, undocumented=0", report.stdout)


if __name__ == "__main__":
    unittest.main()
