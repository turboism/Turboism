#!/usr/bin/env python3
"""Fail-closed Python static typecheck gate for the Python SDK toolchain and templates.

Runs pinned ``mypy`` against ``scripts/generate_python_sdk.py``, ``scripts/python_sdk_gen/``,
and ``scripts/python_sdk_template/`` so static type regressions in the SDK generator, runtime
bridge, or ``turboism-plugin`` CLI are blocked before merge.

The pinned mypy release keeps diagnostics identical across machines — a missing or different
mypy version fails closed with an install hint rather than silently skipping type checking.

Install:  python3 -m pip install "mypy==2.4.1"
"""

from __future__ import annotations

import os
import shutil
import subprocess
import sys
from pathlib import Path
from typing import NoReturn

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.paths import repo_root

ROOT = repo_root()
PINNED_MYPY = "2.4.1"
TARGET_PYTHON_VERSION = "3.11"
TYPECHECK_TARGETS: tuple[str, ...] = (
    "scripts/generate_python_sdk.py",
    "scripts/python_sdk_gen",
    "scripts/python_sdk_template",
    "scripts/turboism_dev",
    "scripts/sdk-api",
    "scripts/reviewed_releases",
    "scripts/check_reviewed_releases.py",
    "scripts/check_cubism_version_coverage.py",
    "scripts/check_script_ratchets.py",
)


def fail(message: str) -> NoReturn:
    """Print an actionable error message to stderr and exit with code 1."""
    print(f"checkPythonTypecheck: {message}", file=sys.stderr)
    raise SystemExit(1)


def mypy_command() -> list[str]:
    """Locate the ``mypy`` CLI executable or fail closed with an install hint."""
    binary = shutil.which("mypy")
    if binary:
        return [binary]
    probe = subprocess.run(
        [sys.executable, "-m", "mypy", "--version"],
        capture_output=True,
        text=True,
    )
    if probe.returncode == 0:
        return [sys.executable, "-m", "mypy"]
    fail(
        f"mypy=={PINNED_MYPY} not found on PATH; install with: "
        f'python3 -m pip install "mypy=={PINNED_MYPY}"'
    )
    return []  # unreachable


def parse_mypy_version(raw_output: str) -> str:
    """Extract the semantic version token from ``mypy --version`` output."""
    tokens = raw_output.strip().split()
    if len(tokens) >= 2 and tokens[0] == "mypy":
        return tokens[1]
    return raw_output.strip()


def verify_pinned_mypy(command: list[str]) -> None:
    """Verify the discovered ``mypy`` binary matches ``PINNED_MYPY``."""
    version = subprocess.run(command + ["--version"], capture_output=True, text=True)
    if version.returncode != 0:
        fail(f"failed to query mypy version ({version.returncode}): {version.stderr.strip()}")
    observed = parse_mypy_version(version.stdout)
    if observed != PINNED_MYPY:
        fail(
            f"mypy {observed} found, expected {PINNED_MYPY}; "
            f'install with: python3 -m pip install "mypy=={PINNED_MYPY}"'
        )


def build_mypy_env() -> dict[str, str]:
    """Build subprocess environment with ``MYPYPATH`` covering ``scripts`` and ``scripts/sdk-api``."""
    env = dict(os.environ)
    extra_paths = [str(ROOT / "scripts"), str(ROOT / "scripts" / "sdk-api")]
    existing = env.get("MYPYPATH", "").strip()
    if existing:
        extra_paths.append(existing)
    env["MYPYPATH"] = os.pathsep.join(extra_paths)
    return env


def main() -> int:
    """Run pinned ``mypy`` over the Python SDK generator and template modules."""
    command = mypy_command()
    verify_pinned_mypy(command)
    result = subprocess.run(
        command
        + [
            "--python-version",
            TARGET_PYTHON_VERSION,
            "--ignore-missing-imports",
            "--follow-imports=silent",
            "--explicit-package-bases",
            "--no-incremental",
            "--",
            *TYPECHECK_TARGETS,
        ],
        cwd=ROOT,
        env=build_mypy_env(),
    )
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
