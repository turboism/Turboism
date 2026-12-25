#!/usr/bin/env python3
"""Fail-closed Python lint and format gate across repository Python directories.

Runs `ruff check` against all tracked Python roots (`scripts/`, `packaging/`,
`plugins/`, `testing/`, and `validation/`) and `ruff format --check` against
active directories (`scripts/`, `packaging/`, `plugins/`, `testing/`). Historical
host-driven probes under `validation/` remain linted but are explicitly exempt
from reformatting.

Use `--format` (or `./gradlew formatPython`) to format all active Python files
in place. The pinned ruff release keeps results identical across machines — a
different ruff version fails with an install hint rather than silently widening
or narrowing the rule set.

Install:  python3 -m pip install "ruff==0.16.9"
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
ACTIVE_FORMAT_DIRS: tuple[str, ...] = ("scripts/", "packaging/", "plugins/", "testing/")
HISTORICAL_FORMAT_EXEMPT_DIRS: tuple[str, ...] = ("validation/",)
LINT_DIRS: tuple[str, ...] = ACTIVE_FORMAT_DIRS + HISTORICAL_FORMAT_EXEMPT_DIRS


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


def verify_pinned_ruff(command: list[str]) -> None:
    version = subprocess.run(command + ["--version"], capture_output=True, text=True)
    observed = version.stdout.strip().removeprefix("ruff ")
    if observed != PINNED_RUFF:
        fail(
            f"ruff {observed} found, expected {PINNED_RUFF}; "
            f'install with: python3 -m pip install "ruff=={PINNED_RUFF}"'
        )


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Run pinned ruff lint (all tracked dirs) and format check/apply (active dirs)."
    )
    parser.add_argument(
        "--format",
        action="store_true",
        help="Format active Python directories in place instead of checking.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    command = ruff_command()
    verify_pinned_ruff(command)

    if args.format:
        result = subprocess.run(
            command + ["format", "--config", str(RUFF_CONFIG), *ACTIVE_FORMAT_DIRS],
            cwd=ROOT,
        )
        return result.returncode

    lint_result = subprocess.run(
        command + ["check", "--config", str(RUFF_CONFIG), *LINT_DIRS],
        cwd=ROOT,
    )
    format_result = subprocess.run(
        command + ["format", "--check", "--config", str(RUFF_CONFIG), *ACTIVE_FORMAT_DIRS],
        cwd=ROOT,
    )
    if format_result.returncode != 0:
        print(
            "checkPythonLint: Python formatting drift detected in active directories. "
            "Run './gradlew formatPython' (or 'python3 scripts/check_python_lint.py --format') "
            "to fix.",
            file=sys.stderr,
        )
    return 0 if (lint_result.returncode == 0 and format_result.returncode == 0) else 1


if __name__ == "__main__":
    raise SystemExit(main())
