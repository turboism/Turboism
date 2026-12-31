#!/usr/bin/env python3
"""Fail-closed Python static typecheck gate for active Python directories.

Runs pinned ``mypy==2.4.1`` against every active Python script across
``scripts/`` (excluding ``scripts/test/**`` and ``test_*.py``), ``packaging/``,
``plugins/``, and ``testing/`` (matching ``ACTIVE_FORMAT_DIRS`` in
``scripts/check_python_lint.py``). Every active directory (including
``scripts/preview/``) is strictly enforced at zero errors, with
``scripts/test/python-typecheck-ratchet-allowlist.json`` locked at an empty
``entries`` object.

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

from check_python_lint import ACTIVE_FORMAT_DIRS
from turboism_dev.paths import repo_root

ROOT = repo_root()
PINNED_MYPY = "2.4.1"
TARGET_PYTHON_VERSION = "3.11"
DEFAULT_BASELINE_REL = "scripts/test/python-typecheck-ratchet-allowlist.json"
DEFAULT_TEST_BASELINE_REL = "scripts/test/python-test-typecheck-ratchet-allowlist.json"
ACTIVE_TYPECHECK_DIRS: tuple[str, ...] = tuple(
    rel_dir for rel_dir in ACTIVE_FORMAT_DIRS if rel_dir != "validation/"
)
ALLOWED_RATCHET_PREFIXES: tuple[str, ...] = ()
ALLOWED_TEST_RATCHET_PREFIXES: tuple[str, ...] = ("scripts/test/",)
VALID_SCOPES: tuple[str, ...] = ("production", "test")
MYPY_ERROR_LINE_RE = re.compile(r"^([^:\n]+):(?:\d+:)?(?:\d+:)?\s*error:")


def fail(message: str) -> NoReturn:
    """Print an actionable error message to stderr and exit with code 1."""
    print(f"checkPythonTypecheck: {message}", file=sys.stderr)
    raise SystemExit(1)


def discover_typecheck_targets(root: Path = ROOT, *, scope: str = "production") -> list[str]:
    """Discover active Python scripts for ``scope`` (``production`` or ``test``) as sorted POSIX paths."""
    if scope not in VALID_SCOPES:
        fail(f"unsupported typecheck scope {scope!r}; expected one of {VALID_SCOPES}")
    scripts_dir = root / "scripts"
    if not scripts_dir.is_dir():
        fail(f"scripts directory not found: {scripts_dir}")
    targets: list[str] = []
    if scope == "test":
        test_dir = scripts_dir / "test"
        if not test_dir.is_dir():
            fail(f"test directory not found: {test_dir}")
        for path in sorted(test_dir.rglob("*.py")):
            if not path.is_file() or "__pycache__" in path.parts:
                continue
            targets.append(path.relative_to(root).as_posix())
        targets.sort()
        if not targets:
            fail(f"no Python test scripts discovered under {test_dir}")
        return targets

    for rel_dir in ACTIVE_TYPECHECK_DIRS:
        dir_name = rel_dir.rstrip("/")
        base_dir = root / dir_name
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob("*.py")):
            if not path.is_file() or "__pycache__" in path.parts:
                continue
            if dir_name == "scripts":
                rel_scripts = path.relative_to(base_dir)
                if rel_scripts.parts[0] == "test" or path.name.startswith("test_"):
                    continue
            targets.append(path.relative_to(root).as_posix())
    targets.sort()
    if not targets:
        fail(f"no active Python scripts discovered under {root}")
    return targets


def _mypy_module_name(rel_path: str, root: Path, *, scope: str = "production") -> str:
    """Compute the effective module name mypy assigns under ``--explicit-package-bases``."""
    path = root / rel_path
    bases = (
        {
            (root / "scripts" / "sdk-api").resolve(),
            root.resolve(),
        }
        if scope == "test"
        else {
            (root / "scripts").resolve(),
            (root / "scripts" / "sdk-api").resolve(),
            root.resolve(),
        }
    )
    rel_parts = Path(rel_path).with_suffix("").parts
    stem = rel_parts[-1]

    # Collect ancestor directories up to the nearest package base.
    ancestors: list[Path] = []
    cur = path.parent.resolve()
    while cur not in bases and cur != cur.parent:
        ancestors.append(cur)
        cur = cur.parent
    ancestors.reverse()

    if cur in bases and all(part.name.isidentifier() for part in ancestors):
        pkg_parts = [part.name for part in ancestors]
    else:
        # Outside a valid package hierarchy (e.g. hyphenated plugin dirs), mypy only
        # walks upward across contiguous identifier directories containing __init__.py.
        pkg_parts = []
        for parent in reversed(ancestors):
            if parent.name.isidentifier() and (parent / "__init__.py").is_file():
                pkg_parts.append(parent.name)
            else:
                break
        pkg_parts.reverse()

    if stem != "__init__":
        pkg_parts.append(stem)
    return ".".join(pkg_parts) if pkg_parts else stem


def partition_mypy_batches(
    targets: list[str],
    root: Path = ROOT,
    *,
    scope: str = "production",
) -> list[list[str]]:
    """Partition targets so no single mypy invocation contains duplicate module names."""
    batches: list[list[str]] = []
    batch_modules: list[set[str]] = []
    for target in targets:
        module_name = _mypy_module_name(target, root, scope=scope)
        placed = False
        for batch, seen in zip(batches, batch_modules, strict=True):
            if module_name not in seen:
                batch.append(target)
                seen.add(module_name)
                placed = True
                break
        if not placed:
            batches.append([target])
            batch_modules.append({module_name})
    return batches


def load_ratchet_baseline(
    baseline_path: Path,
    root: Path = ROOT,
    *,
    allowed_prefixes: tuple[str, ...] | None = None,
) -> dict[str, int]:
    """Load and validate the per-file mypy ratchet baseline JSON (fail-closed)."""
    prefixes = ALLOWED_RATCHET_PREFIXES if allowed_prefixes is None else allowed_prefixes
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
        if not rel_path.startswith(prefixes):
            fail(
                f"ratchet baseline entry outside allowed legacy directories {prefixes}: {rel_path}"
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
        json.dumps(raw, indent=2, ensure_ascii=False) + "\n",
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


def build_mypy_env(root: Path = ROOT, *, scope: str = "production") -> dict[str, str]:
    """Build subprocess environment with ``MYPYPATH`` for the requested ``scope``."""
    env = dict(os.environ)
    extra_paths = (
        [str(root / "scripts" / "sdk-api")]
        if scope == "test"
        else [str(root / "scripts"), str(root / "scripts" / "sdk-api")]
    )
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
        "--scope",
        choices=VALID_SCOPES,
        default="production",
        help=(
            "Typecheck scope: 'production' checks active production directories "
            "(default); 'test' checks scripts/test/** against its independent ratchet."
        ),
    )
    parser.add_argument(
        "--baseline",
        type=Path,
        default=None,
        help=(
            "Path to the per-file mypy ratchet baseline JSON "
            f"(default: <root>/{DEFAULT_BASELINE_REL} for production, "
            f"<root>/{DEFAULT_TEST_BASELINE_REL} for test)."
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
    """Run pinned ``mypy`` over active production or test Python scripts."""
    args = parse_args(argv)
    scope = args.scope
    root = args.root.resolve()
    default_baseline_rel = DEFAULT_TEST_BASELINE_REL if scope == "test" else DEFAULT_BASELINE_REL
    allowed_prefixes = (
        ALLOWED_TEST_RATCHET_PREFIXES if scope == "test" else ALLOWED_RATCHET_PREFIXES
    )
    baseline_path = (
        args.baseline.resolve() if args.baseline is not None else (root / default_baseline_rel)
    )

    command = mypy_command()
    verify_pinned_mypy(command)
    targets = discover_typecheck_targets(root, scope=scope)
    ceilings = load_ratchet_baseline(baseline_path, root, allowed_prefixes=allowed_prefixes)

    errors_by_file: dict[str, list[str]] = defaultdict(list)
    mypy_env = build_mypy_env(root, scope=scope)
    for batch in partition_mypy_batches(targets, root, scope=scope):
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
                *batch,
            ],
            cwd=root,
            env=mypy_env,
            capture_output=True,
            text=True,
        )

        batch_errors = parse_mypy_errors(result.stdout)
        if result.returncode != 0 and not batch_errors:
            if result.stdout.strip():
                print(result.stdout.strip(), file=sys.stderr)
            if result.stderr.strip():
                print(result.stderr.strip(), file=sys.stderr)
            fail(f"mypy exited with code {result.returncode} without parseable error diagnostics")
        for rel_path, lines in batch_errors.items():
            errors_by_file[rel_path].extend(lines)

    regressions, stale, tightened = evaluate_ratchet(dict(errors_by_file), ceilings)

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
