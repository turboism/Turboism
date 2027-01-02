#!/usr/bin/env python3
"""Run offline host tooling contracts selected by the completed-commit gate."""

import argparse
import os
import re
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PYTHON_SDK_PATTERNS = (
    "test_generate_python_sdk.py",
    "test_python_event_subscription.py",
    "test_python_worker_sandbox.py",
)
PATTERNS = (
    "test_host_validation_*.py",
    "test_campaign_wave_runner.py",
    "test_cubism_validation_inventory.py",
    "test_external_psd_*.py",
    "test_cubism_version_matrix_*.py",
    "test_manifest_renderer.py",
    "test_cubism_host_validation_*.py",
    "test_cleanup_host_artifacts.py",
    "test_turboism_dev.py",
    "test_plugin_package_builder.py",
    "test_host_task_processes.py",
    "test_axiomatic_design_matrix.py",
    "test_check_script_ratchets.py",
    "test_report_junit_failures.py",
    "test_reusable_cross_repo_dispatch.py",
    *PYTHON_SDK_PATTERNS,
    "test_run_host_tooling_selftest.py",
)
SHELL_TESTS = (
    "test_worktree_id_resolution.sh",
    "test_worktree_artifact_boundary.sh",
)
# unittest reports its own count on stderr ("Ran 3 tests in 0.12s") and older
# interpreters still exit 0 when the count is zero, so the runner reads it back.
SUMMARY = re.compile(r"^Ran (\d+) tests? in ", re.MULTILINE)


def _run_pattern_file(pattern_file: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [
            sys.executable,
            "-m",
            "unittest",
            "discover",
            "-s",
            "scripts/test",
            "-p",
            pattern_file.name,
        ],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )


def _tests_run(result: subprocess.CompletedProcess[str]) -> int | None:
    """Tests unittest reported, or None when it never produced a summary."""
    match = SUMMARY.search(result.stderr or "")
    return int(match.group(1)) if match else None


def _report(result: subprocess.CompletedProcess[str], label: str) -> int:
    """Forward one capture and fail closed when the run proved nothing."""
    if result.stdout:
        sys.stdout.write(result.stdout)
    if result.stderr:
        sys.stderr.write(result.stderr)
    if result.returncode != 0:
        return 1
    ran = _tests_run(result)
    if not ran:
        print(f"FAIL {label}: unittest ran no test", flush=True)
        return 1
    return 0


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--suite",
        choices=("all", "python-sdk"),
        default="all",
        help="Selftest suite to execute (default: all).",
    )
    return parser.parse_args([] if argv is None else argv)


def main(argv: list[str] | None = None) -> int:
    args = _parse_args(argv)
    selected_patterns = PYTHON_SDK_PATTERNS if args.suite == "python-sdk" else PATTERNS
    selected_shell_tests = () if args.suite == "python-sdk" else SHELL_TESTS

    status = 0
    test_dir = ROOT / "scripts" / "test"
    workers = min(4, os.cpu_count() or 4)
    for pattern in selected_patterns:
        started = time.monotonic()
        matched = sorted(test_dir.glob(pattern))
        if not matched:
            # A pattern that selects nothing must not pass as "no findings".
            print(f"FAIL {pattern}: no test file matches the pattern", flush=True)
            status = 1
        elif len(matched) > 1:
            with ThreadPoolExecutor(max_workers=workers) as executor:
                for res in executor.map(_run_pattern_file, matched):
                    status = max(status, _report(res, pattern))
        else:
            status = max(status, _report(_run_pattern_file(matched[0]), pattern))
        print(f"TIMING {pattern}: {time.monotonic() - started:.1f}s", flush=True)
    for name in selected_shell_tests:
        started = time.monotonic()
        result = subprocess.run(["bash", str(ROOT / "scripts/test" / name)], cwd=ROOT, check=False)
        status = max(status, int(result.returncode != 0))
        print(f"TIMING {name}: {time.monotonic() - started:.1f}s", flush=True)
    return status


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
