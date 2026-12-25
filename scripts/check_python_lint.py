#!/usr/bin/env python3
"""Fail-closed Python lint and format gate.

Runs `ruff check` across all tracked Python directories (`scripts/`, `packaging/`,
`plugins/`, `testing/`, `validation/`) and `ruff format --check` across active
directories (`scripts/`, `packaging/`, `plugins/`, `testing/`) against the repo's
`tooling/ruff.toml`. Historical `validation/` probes remain explicitly exempt from
reformatting.

The pinned release keeps results identical across machines — a different ruff version
fails with an install hint rather than silently widening or narrowing the rule set.

Install:  python3 -m pip install "ruff==0.16.9"
Format:   ./gradlew formatPython  (or: python3 scripts/check_python_lint.py --format)
"""

from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
from typing import NoReturn

from turboism_dev.paths import repo_root

ROOT = repo_root()
RUFF_CONFIG = ROOT / "tooling/ruff.toml"
PINNED_RUFF = "0.16.9"

ACTIVE_PYTHON_DIRS = ("scripts/", "packaging/", "plugins/", "testing/")
HISTORICAL_EXEMPT_PYTHON_DIRS = ("validation/",)
LINT_TARGETS = ACTIVE_PYTHON_DIRS + HISTORICAL_EXEMPT_PYTHON_DIRS


def fail(message: str) -> NoReturn:
    print(f"checkPythonLint: {message}", file=sys.stderr)
    raise SystemExit(1)


def ruff_command() -> list[str]:
    binary = shutil.which("ruff")
    if binary:
        return [binary]
    probe = subprocess.run(
        [sys.executable, "-m", "ruff", "--version"],
        capture_output=True,
        text=True,
    )
    if probe.returncode == 0:
        return [sys.executable, "-m", "ruff"]
    fail(
        f"ruff=={PINNED_RUFF} not found on PATH; install with: "
        f'python3 -m pip install "ruff=={PINNED_RUFF}"'
    )
    return []  # unreachable


def require_pinned_ruff() -> list[str]:
    command = ruff_command()
    version = subprocess.run(command + ["--version"], capture_output=True, text=True)
    observed = version.stdout.strip().removeprefix("ruff ")
    if observed != PINNED_RUFF:
        fail(
            f"ruff {observed} found, expected {PINNED_RUFF}; "
            f'install with: python3 -m pip install "ruff=={PINNED_RUFF}"'
        )
    return command


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Fail-closed Python lint and format gate.")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--format",
        action="store_true",
        help="Format active Python directories in place with the pinned ruff release.",
    )
    mode.add_argument(
        "--check-only",
        action="store_true",
        help="Run only `ruff check` without `ruff format --check`.",
    )
    mode.add_argument(
        "--format-check-only",
        action="store_true",
        help="Run only `ruff format --check` on active Python directories.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    command = require_pinned_ruff()

    if args.format:
        result = subprocess.run(
            command + ["format", "--config", str(RUFF_CONFIG), *ACTIVE_PYTHON_DIRS],
            cwd=ROOT,
        )
        return result.returncode

    exit_code = 0
    if not args.format_check_only:
        lint_result = subprocess.run(
            command + ["check", "--config", str(RUFF_CONFIG), *LINT_TARGETS],
            cwd=ROOT,
        )
        if lint_result.returncode != 0:
            exit_code = lint_result.returncode

    if not args.check_only:
        format_result = subprocess.run(
            command + ["format", "--check", "--config", str(RUFF_CONFIG), *ACTIVE_PYTHON_DIRS],
            cwd=ROOT,
        )
        if format_result.returncode != 0:
            print(
                "checkPythonLint: Python formatting drift detected in active directories; "
                "run './gradlew formatPython' or 'python3 scripts/check_python_lint.py --format'.",
                file=sys.stderr,
            )
            exit_code = format_result.returncode

    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
