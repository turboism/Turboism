#!/usr/bin/env python3
"""Unit tests for scripts/report_junit_failures.py."""

from __future__ import annotations

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
_SCRIPTS_DIR = str(ROOT / "scripts")
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

import report_junit_failures  # noqa: E402


class ReportJUnitFailuresTest(unittest.TestCase):
    """Tests JUnit XML discovery, GitHub Actions annotation formatting, and step summary output."""

    def test_collects_failures_and_errors_and_writes_annotations_and_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            runtime_xml = (
                root
                / "runtime/build/test-results/test/TEST-dev.turboism.pluginmanagement.PluginMarketServiceTest.xml"
            )
            runtime_xml.parent.mkdir(parents=True, exist_ok=True)
            runtime_xml.write_text(
                """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="dev.turboism.pluginmanagement.PluginMarketServiceTest" tests="2" failures="1" errors="0">
  <testcase name="passingTest()" classname="dev.turboism.pluginmanagement.PluginMarketServiceTest" time="0.1"/>
  <testcase name="tempDirCleanup()" classname="dev.turboism.pluginmanagement.PluginMarketServiceTest" time="0.2">
    <failure message="Failed to delete temp directory&#10;line2" type="java.io.IOException">java.io.IOException: Failed to delete temp directory
    at org.junit.jupiter.engine.TempDir.close(TempDir.java:42)</failure>
  </testcase>
</testsuite>
""",
                encoding="utf-8",
            )

            plugin_xml = (
                root
                / "plugins/parameter-sync/build/test-results/test/TEST-dev.turboism.plugin.parametersync.ui.ParameterSyncDialogTest.xml"
            )
            plugin_xml.parent.mkdir(parents=True, exist_ok=True)
            plugin_xml.write_text(
                """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="ParameterSyncDialogTest" tests="1" failures="0" errors="1">
  <testcase name="escapeTest()" classname="dev.turboism.plugin.parametersync.ui.ParameterSyncDialogTest" time="0.3">
    <error message="expected: &lt;false&gt; but was: &lt;true&gt;" type="org.opentest4j.AssertionFailedError">AssertionFailedError: expected: &lt;false&gt; but was: &lt;true&gt;
    at ParameterSyncDialogTest.java:723</error>
  </testcase>
</testsuite>
""",
                encoding="utf-8",
            )

            summary_path = root / "summary.md"
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                exit_code = report_junit_failures.main(
                    ["--root", str(root), "--summary-file", str(summary_path)]
                )

            self.assertEqual(0, exit_code)
            out_lines = [line for line in stdout.getvalue().splitlines() if line.strip()]
            self.assertEqual(2, len(out_lines))
            self.assertTrue(out_lines[0].startswith("::error title=%3Aplugins%3Aparameter-sync "))
            self.assertIn("ParameterSyncDialogTest.escapeTest()", out_lines[0])
            self.assertTrue(out_lines[1].startswith("::error title=%3Aruntime "))
            self.assertIn("Failed to delete temp directory%0Aline2", out_lines[1])

            summary = summary_path.read_text(encoding="utf-8")
            self.assertIn("Detected **2** failing test case(s) across **2** module(s)", summary)
            self.assertIn("`:plugins:parameter-sync`", summary)
            self.assertIn("`:runtime`", summary)
            self.assertIn("ParameterSyncDialogTest.java:723", summary)
            self.assertIn("TempDir.java:42", summary)

    def test_handles_zero_failures_gracefully(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            summary_path = root / "summary.md"
            stdout = io.StringIO()
            with redirect_stdout(stdout):
                exit_code = report_junit_failures.main(
                    ["--root", str(root), "--summary-file", str(summary_path)]
                )

            self.assertEqual(0, exit_code)
            self.assertEqual("", stdout.getvalue().strip())
            summary = summary_path.read_text(encoding="utf-8")
            self.assertIn("no failing `<testcase>` entries were found", summary)

    def test_caps_annotations_and_emits_truncation_warning(self) -> None:
        failures = [
            report_junit_failures.JUnitFailure(
                module=":runtime",
                classname="dev.turboism.SampleTest",
                name=f"case{index}()",
                kind="failure",
                failure_type="AssertionError",
                message=f"boom {index}",
                details=f"stack {index}",
                report_path="runtime/build/test-results/test/TEST-SampleTest.xml",
            )
            for index in range(4)
        ]
        lines = report_junit_failures.format_annotations(failures, max_annotations=2)
        self.assertEqual(3, len(lines))
        self.assertTrue(lines[0].startswith("::error "))
        self.assertTrue(lines[1].startswith("::error "))
        self.assertTrue(lines[2].startswith("::warning "))
        self.assertIn("2 additional failing test(s)", lines[2])

    def test_supports_worktree_build_layout(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            xml_path = (
                root
                / "build/worktree/main/acp/test-results/test/TEST-dev.turboism.plugin.acp.SampleTest.xml"
            )
            xml_path.parent.mkdir(parents=True, exist_ok=True)
            xml_path.write_text(
                """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="SampleTest" tests="1" failures="1" errors="0">
  <testcase name="boom()" classname="dev.turboism.plugin.acp.SampleTest" time="0.1">
    <failure message="assertion failed" type="org.opentest4j.AssertionFailedError">stack</failure>
  </testcase>
</testsuite>
""",
                encoding="utf-8",
            )
            xml_files, failures, warnings = report_junit_failures.collect_failures(root)
            self.assertEqual(1, len(xml_files))
            self.assertEqual([], warnings)
            self.assertEqual(1, len(failures))
            self.assertEqual(":acp", failures[0].module)


if __name__ == "__main__":
    unittest.main()
