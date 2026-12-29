#!/usr/bin/env python3
"""Fail-closed Python static typecheck gate for all non-test Python scripts under ``scripts/``.

Runs pinned ``mypy==2.4.1`` against every non-test Python script under ``scripts/``
(excluding ``scripts/test/**`` and ``test_*.py``). Core governance and SDK directories are
strictly enforced at zero errors, while legacy debt in ``scripts/dev/`` and
``scripts/preview/`` is pinned to exact per-file ceilings in
``scripts/test/python-typecheck-ratchet-allowlist.json``.

The pinned mypy release keeps diagnostics identical across machines — a missing or different
mypy version, corrupt baseline, unexempted error, exceeded ceiling, or stale ceiling fails
closed rather than silently skipping type checking.

Install:  python3 -m pip install "mypy==2.4.1"
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from collections import defaultdict
from pathlib import Path
from typing import NoReturn

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.paths import repo_root

ROOT = repo_root()
PINNED_MYPY = "2.4.1"
TARGET_PYTHON_VERSION = "3.11"
DEFAULT_BASELINE_REL = "scripts/test/python-typecheck-ratchet-allowlist.json"
ALLOWED_RATCHET_PREFIXES: tuple[str, ...] = ("scripts/dev/", "scripts/preview/")
MYPY_ERROR_LINE_RE = re.compile(r"^([^:\n]+):(?:\d+:)?(?:\d+:)?\s*error:")


def fail(message: str) -> NoReturn:
    """Print an actionable error message to stderr and exit with code 1."""
    print(f"checkPythonTypecheck: {message}", file=sys.stderr)
    raise SystemExit(1)


def discover_typecheck_targets(root: Path = ROOT) -> list[str]:
    """Discover all non-test Python scripts under ``scripts/`` as sorted POSIX relative paths."""
    scripts_dir = root / "scripts"
    if not scripts_dir.is_dir():
        fail(f"scripts directory not found: {scripts_dir}")
    targets: list[str] = []
    for path in sorted(scripts_dir.rglob("*.py")):
        if not path.is_file() or "__pycache__" in path.parts:
            continue
        rel_scripts = path.relative_to(scripts_dir)
        if rel_scripts.parts[0] == "test" or path.name.startswith("test_"):
            continue
        targets.append(path.relative_to(root).as_posix())
    if not targets:
        fail(f"no non-test Python scripts discovered under {scripts_dir}")
    return targets


def load_ratchet_baseline(baseline_path: Path, root: Path = ROOT) -> dict[str, int]:
    """Load and validate the per-file mypy ratchet baseline JSON (fail-closed)."""
    if not baseline_path.is_file():
        fail(f"ratchet baseline not found: {baseline_path}")
    try:
        raw = json.loads(baseline_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        fail(f"failed to read ratchet baseline {baseline_path}: {error}")

    if not isinstance(raw, dict):
        fail(f"ratchet baseline {baseline_path} must be a JSON object")
    entries = raw.get("entries")
    if not isinstance(entries, dict):
        fail(f"ratchet baseline {baseline_path} must contain an 'entries' object")

    ceilings: dict[str, int] = {}
    for rel_path, spec in entries.items():
        if not isinstance(rel_path, str) or not rel_path:
            fail(f"invalid entry key in {baseline_path}: {rel_path!r}")
        if any(token in rel_path for token in ("*", "?", "[", "]")) or not rel_path.endswith(".py"):
            fail(
                f"ratchet baseline entry must be an exact .py file path (no directory or glob "
                f"exemptions): {rel_path!r}"
            )
        if not rel_path.startswith(ALLOWED_RATCHET_PREFIXES):
            fail(
                f"ratchet baseline entry outside allowed legacy directories "
                f"{ALLOWED_RATCHET_PREFIXES}: {rel_path}"
            )
        if not (root / rel_path).is_file():
            fail(f"ratchet baseline entry does not exist on disk: {rel_path}")
        if not isinstance(spec, dict) or set(spec.keys()) != {"maxErrors"}:
            fail(f"ratchet baseline entry {rel_path} must be an object with exact key 'maxErrors'")
        max_errors = spec.get("maxErrors")
        if not isinstance(max_errors, int) or isinstance(max_errors, bool) or max_errors <= 0:
            fail(
                f"ratchet baseline entry {rel_path} must have a positive integer maxErrors, "
                f"got {max_errors!r}"
            )
        ceilings[rel_path] = max_errors
    return ceilings


def write_ratchet_baseline(baseline_path: Path, updated: dict[str, int]) -> None:
    """Write updated per-file ceilings back to the ratchet baseline JSON."""
    raw = json.loads(baseline_path.read_text(encoding="utf-8"))
    raw["entries"] = {path: {"maxErrors": updated[path]} for path in sorted(updated)}
    baseline_path.write_text(
        json.dumps(raw, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )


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


def build_mypy_env(root: Path = ROOT) -> dict[str, str]:
    """Build subprocess environment with ``MYPYPATH`` covering ``scripts`` and ``scripts/sdk-api``."""
    env = dict(os.environ)
    extra_paths = [str(root / "scripts"), str(root / "scripts" / "sdk-api")]
    existing = env.get("MYPYPATH", "").strip()
    if existing:
        extra_paths.append(existing)
    env["MYPYPATH"] = os.pathsep.join(extra_paths)
    return env


def parse_mypy_errors(stdout: str) -> dict[str, list[str]]:
    """Group ``mypy`` error lines by normalized POSIX file path."""
    errors_by_file: dict[str, list[str]] = defaultdict(list)
    for line in stdout.splitlines():
        match = MYPY_ERROR_LINE_RE.match(line)
        if match:
            rel_path = match.group(1).replace("\\", "/")
            errors_by_file[rel_path].append(line)
    return dict(errors_by_file)


def evaluate_ratchet(
    errors_by_file: dict[str, list[str]],
    ceilings: dict[str, int],
) -> tuple[list[str], list[str], dict[str, int]]:
    """Compare observed mypy errors against per-file ceilings.

    Returns ``(regressions, stale_ceilings, tightened_ceilings)``.
    """
    regressions: list[str] = []
    stale: list[str] = []
    tightened: dict[str, int] = {}

    all_files = sorted(set(errors_by_file) | set(ceilings))
    for rel_path in all_files:
        observed = errors_by_file.get(rel_path, [])
        actual = len(observed)
        ceiling = ceilings.get(rel_path, 0)
        if actual > ceiling:
            if ceiling == 0:
                regressions.append(
                    f"unexempted mypy error(s) in {rel_path}: {actual} error(s) (ceiling is 0)"
                )
            else:
                regressions.append(
                    f"mypy error count regressed in {rel_path}: {actual} > allowed {ceiling}"
                )
            regressions.extend(f"  {line}" for line in observed)
        elif actual < ceiling:
            if actual == 0:
                stale.append(
                    f"stale ratchet ceiling for {rel_path}: 0 errors observed (recorded {ceiling}); "
                    "remove entry or run --tighten-ratchet"
                )
            else:
                stale.append(
                    f"stale ratchet ceiling for {rel_path}: {actual} errors observed "
                    f"(recorded {ceiling}); lower maxErrors to {actual} or run --tighten-ratchet"
                )
                tightened[rel_path] = actual
        elif actual > 0:
            tightened[rel_path] = actual

    return regressions, stale, tightened


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    """Parse CLI arguments for ``check_python_typecheck.py``."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=ROOT,
        help="Repository root directory (default: detected repository root).",
    )
    parser.add_argument(
        "--baseline",
        type=Path,
        default=None,
        help=(
            "Path to the per-file mypy ratchet baseline JSON "
            f"(default: <root>/{DEFAULT_BASELINE_REL})."
        ),
    )
    parser.add_argument(
        "--tighten-ratchet",
        action="store_true",
        help=(
            "Lower recorded per-file ceilings in the ratchet baseline JSON to observed counts "
            "(removing zeroed entries); fails closed without writing if any error increased."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    """Run pinned ``mypy`` over all non-test Python scripts under ``scripts/``."""
    args = parse_args(argv)
    root = args.root.resolve()
    baseline_path = (
        args.baseline.resolve() if args.baseline is not None else (root / DEFAULT_BASELINE_REL)
    )

    command = mypy_command()
    verify_pinned_mypy(command)
    targets = discover_typecheck_targets(root)
    ceilings = load_ratchet_baseline(baseline_path, root)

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
            *targets,
        ],
        cwd=root,
        env=build_mypy_env(root),
        capture_output=True,
        text=True,
    )

    errors_by_file = parse_mypy_errors(result.stdout)
    if result.returncode != 0 and not errors_by_file:
        if result.stdout.strip():
            print(result.stdout.strip(), file=sys.stderr)
        if result.stderr.strip():
            print(result.stderr.strip(), file=sys.stderr)
        fail(f"mypy exited with code {result.returncode} without parseable error diagnostics")

    regressions, stale, tightened = evaluate_ratchet(errors_by_file, ceilings)

    if args.tighten_ratchet:
        if regressions:
            for line in regressions:
                print(f"FAIL: {line}", file=sys.stderr)
            return 1
        if stale:
            write_ratchet_baseline(baseline_path, tightened)
            print(
                f"TIGHTENED: updated {baseline_path} "
                f"({sum(ceilings.values())} -> {sum(tightened.values())} ratcheted error(s) "
                f"across {len(tightened)} file(s))"
            )
            return 0
        print(
            f"PASS: ratchet baseline is already tight across {len(targets)} source files "
            f"({sum(ceilings.values())} ratcheted error(s) in {len(ceilings)} file(s))"
        )
        return 0

    if regressions or stale:
        for line in regressions:
            print(f"FAIL: {line}", file=sys.stderr)
        for line in stale:
            print(f"FAIL: {line}", file=sys.stderr)
        return 1

    print(
        f"PASS: mypy {PINNED_MYPY} checked {len(targets)} source files "
        f"(0 unexempted errors; {sum(ceilings.values())} ratcheted errors across "
        f"{len(ceilings)} legacy files)"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
