"""Automated tests for the headless kernel-runtime-startup-time benchmark harness."""

import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path

BENCH_DIR = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location(
    "kernel_runtime_startup_bench",
    BENCH_DIR / "run-startup-bench.py",
)
BENCH = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(BENCH)


class KernelRuntimeStartupBenchUnitTest(unittest.TestCase):
    def test_summarize_iterations_computes_median_and_phase_medians(self):
        samples = [
            {
                "totalInitMs": 100.0,
                "homeAndConfigMs": 20.0,
                "runtimeServicesMs": 30.0,
                "pluginLoadMs": 50.0,
                "shutdownMs": 10.0,
                "loadedPlugins": 3,
                "failedPlugins": 0,
            },
            {
                "totalInitMs": 140.0,
                "homeAndConfigMs": 30.0,
                "runtimeServicesMs": 40.0,
                "pluginLoadMs": 70.0,
                "shutdownMs": 12.0,
                "loadedPlugins": 3,
                "failedPlugins": 0,
            },
            {
                "totalInitMs": 120.0,
                "homeAndConfigMs": 25.0,
                "runtimeServicesMs": 35.0,
                "pluginLoadMs": 60.0,
                "shutdownMs": 11.0,
                "loadedPlugins": 3,
                "failedPlugins": 0,
            },
        ]
        summary = BENCH.summarize_iterations(samples, warmup=1, plugins=3, heap_mb=256)
        self.assertEqual(BENCH.REPORT_FORMAT, summary["format"])
        self.assertEqual(1, summary["schemaVersion"])
        self.assertEqual(BENCH.METRIC_ID, summary["metricId"])
        self.assertEqual("ms", summary["unit"])
        self.assertEqual(120.0, summary["medianMs"])
        self.assertEqual(100.0, summary["minMs"])
        self.assertEqual(140.0, summary["maxMs"])
        self.assertEqual(120.0, summary["meanMs"])
        self.assertEqual(25.0, summary["phaseMediansMs"]["homeAndConfigMs"])
        self.assertEqual(35.0, summary["phaseMediansMs"]["runtimeServicesMs"])
        self.assertEqual(60.0, summary["phaseMediansMs"]["pluginLoadMs"])
        self.assertTrue(summary["config"]["headless"])

    def test_cli_rejects_invalid_bounds(self):
        parser = BENCH.build_parser()
        for bad_args in (
            ["--warmup", "-1"],
            ["--iterations", "0"],
            ["--plugins", "-1"],
            ["--heap-mb", "32"],
        ):
            with self.subTest(bad_args=bad_args), self.assertRaises(SystemExit):
                args = parser.parse_args(bad_args)
                BENCH.validate_args(parser, args)

    def test_parse_single_iteration_output_finds_json_line(self):
        sample = BENCH.parse_single_iteration_output(
            'some-warning-line\n{"totalInitMs":123.456,"loadedPlugins":2,"failedPlugins":0}\n'
        )
        self.assertEqual(123.456, sample["totalInitMs"])
        self.assertEqual(2, sample["loadedPlugins"])

    def test_headless_end_to_end_benchmark_runs_cleanly(self):
        parser = BENCH.build_parser()
        argv = ["--warmup", "0", "--iterations", "2", "--plugins", "2", "--quiet"]
        pre_resolved_cp = os.environ.get("TURBOISM_STARTUP_BENCH_CP")
        if pre_resolved_cp:
            argv.extend(["--classpath", pre_resolved_cp])
        init_script = os.environ.get("TURBOISM_STARTUP_BENCH_GRADLE_INIT")
        if init_script:
            argv.extend(["--gradle-init-script", init_script])
        java_home = os.environ.get("JAVA_HOME")
        if java_home:
            argv.extend(["--java-home", java_home])
        with tempfile.TemporaryDirectory() as directory:
            out_path = Path(directory) / "summary.json"
            argv.extend(["--json-output", str(out_path)])
            args = parser.parse_args(argv)
            BENCH.validate_args(parser, args)
            summary = BENCH.run_benchmark(args)
            out_path.write_text(json.dumps(summary), encoding="utf-8")

            self.assertEqual(BENCH.METRIC_ID, summary["metricId"])
            self.assertEqual(2, len(summary["iterations"]))
            self.assertGreater(summary["medianMs"], 0.0)
            for sample in summary["iterations"]:
                self.assertEqual(2, sample["loadedPlugins"])
                self.assertEqual(0, sample["failedPlugins"])
                self.assertGreater(sample["totalInitMs"], 0.0)


if __name__ == "__main__":
    unittest.main()
