#!/usr/bin/env python3
"""Fail-closed Python lint gate for all tracked Python files in the repository.

Runs `ruff check` against the repo's tooling/ruff.toml. The pinned release keeps results
identical across machines — a different ruff version fails with an install hint
rather than silently widening or narrowing the rule set.

Install:  python3 -m pip install "ruff==0.16.9"
"""
from __future__ import annotations

import shutil
import subprocess
import sys
from typing import NoReturn

from turboism_dev.paths import repo_root

ROOT = repo_root()
RUFF_CONFIG = ROOT / "tooling/ruff.toml"
PINNED_RUFF = "0.16.9"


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
    fail(f"ruff=={PINNED_RUFF} not found on PATH; install with: "
         f"python3 -m pip install \"ruff=={PINNED_RUFF}\"")
    return []  # unreachable


def tracked_python_files() -> list[str]:
    ls = subprocess.run(
        ["git", "ls-files", "-z", "*.py"],
        cwd=ROOT,
        capture_output=True,
        text=True,
    )
    if ls.returncode != 0:
        fail(f"git ls-files failed ({ls.returncode}): {ls.stderr.strip()}")
    files = [path for path in ls.stdout.split("\0") if path]
    if not files:
        fail("no tracked Python files found; run this gate from the repository root.")
    return files


def iter_batches(paths: list[str], max_chars: int = 16_000) -> list[list[str]]:
    batches: list[list[str]] = []
    current: list[str] = []
    size = 0
    for path in paths:
        entry_size = len(path) + 1
        if current and size + entry_size > max_chars:
            batches.append(current)
            current = []
            size = 0
        current.append(path)
        size += entry_size
    if current:
        batches.append(current)
    return batches


def main() -> int:
    command = ruff_command()
    version = subprocess.run(command + ["--version"], capture_output=True, text=True)
    observed = version.stdout.strip().removeprefix("ruff ")
    if observed != PINNED_RUFF:
        fail(f"ruff {observed} found, expected {PINNED_RUFF}; "
             f"install with: python3 -m pip install \"ruff=={PINNED_RUFF}\"")
    files = tracked_python_files()
    returncode = 0
    for batch in iter_batches(files):
        result = subprocess.run(
            command + ["check", "--config", str(RUFF_CONFIG), "--", *batch],
            cwd=ROOT,
        )
        if result.returncode != 0:
            returncode = result.returncode
    return returncode


if __name__ == "__main__":
    raise SystemExit(main())
