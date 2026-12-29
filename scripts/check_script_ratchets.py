#!/usr/bin/env python3
"""Fail-closed file and function size ratchet gate for repository scripts.

Enforces ``defaultMaxFileLines`` across non-test ``.py`` and ``.sh`` files under ``scripts/``
and ``defaultMaxFunctionLines`` across top-level functions and class methods in non-test
``.py`` files under ``scripts/``. Pre-existing oversized files and functions are locked via
monotonically decreasing ``legacyFileLimits`` and ``legacyFunctionLimits`` ceilings in
``scripts/boundaries/script-ratchets.json``.
"""

from __future__ import annotations

import argparse
import ast
import json
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.paths import repo_root

SCHEMA_VERSION = 1
DEFAULT_CONFIG_RELPATH = "scripts/boundaries/script-ratchets.json"


@dataclass(frozen=True)
class ScriptRatchetConfig:
    """Validated ratchet policy loaded from ``scripts/boundaries/script-ratchets.json``."""

    default_max_file_lines: int
    default_max_function_lines: int
    included_extensions: tuple[str, ...]
    excluded_path_prefixes: tuple[str, ...]
    legacy_file_limits: dict[str, int]
    legacy_function_limits: dict[str, int]


def _require_positive_int(raw: Any, field_name: str) -> int:
    if isinstance(raw, bool) or not isinstance(raw, int) or raw <= 0:
        raise ValueError(f"{field_name} must be a positive integer")
    return raw


def _require_string_tuple(
    raw: Any, field_name: str, *, require_dot: bool = False
) -> tuple[str, ...]:
    if not isinstance(raw, list) or (require_dot and not raw):
        raise ValueError(f"{field_name} must be a JSON list of strings")
    items: list[str] = []
    for idx, entry in enumerate(raw):
        if not isinstance(entry, str) or not entry.strip():
            raise ValueError(f"{field_name}[{idx}] must be a non-empty string")
        if require_dot and not entry.startswith("."):
            raise ValueError(f"{field_name}[{idx}] must start with '.': {entry!r}")
        items.append(entry)
    return tuple(items)


def _require_legacy_limits(
    raw: Any,
    field_name: str,
    *,
    default_limit: int,
    require_separator: bool = False,
) -> dict[str, int]:
    if not isinstance(raw, dict):
        raise ValueError(f"{field_name} must be a JSON object mapping keys to integer limits")
    result: dict[str, int] = {}
    for key, value in raw.items():
        if not isinstance(key, str) or not key.strip():
            raise ValueError(f"{field_name} contains an invalid empty key")
        if "\\" in key or not key.startswith("scripts/"):
            raise ValueError(
                f"{field_name}[{key!r}] must use POSIX relative path starting with 'scripts/'"
            )
        if require_separator and "::" not in key:
            raise ValueError(f"{field_name}[{key!r}] must use '<relpath>::<qualname>' format")
        limit = _require_positive_int(value, f"{field_name}[{key!r}]")
        if limit <= default_limit:
            raise ValueError(
                f"{field_name}[{key!r}]={limit} must exceed default limit {default_limit}; "
                "remove the legacy override once within the default ceiling"
            )
        result[key] = limit
    return result


def load_ratchet_config(config_path: Path) -> ScriptRatchetConfig:
    """Load and fail-closed validate the script ratchet JSON configuration."""
    if not config_path.is_file():
        raise ValueError(f"ratchet config file not found: {config_path}")
    try:
        raw = json.loads(config_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ValueError(f"failed to read ratchet config {config_path}: {exc}") from exc
    if not isinstance(raw, dict):
        raise ValueError(f"ratchet config {config_path} must be a JSON object")
    if raw.get("schemaVersion") != SCHEMA_VERSION:
        raise ValueError(
            f"unsupported schemaVersion={raw.get('schemaVersion')!r}; expected {SCHEMA_VERSION}"
        )
    default_max_file_lines = _require_positive_int(
        raw.get("defaultMaxFileLines"), "defaultMaxFileLines"
    )
    default_max_function_lines = _require_positive_int(
        raw.get("defaultMaxFunctionLines"), "defaultMaxFunctionLines"
    )
    included_extensions = _require_string_tuple(
        raw.get("includedExtensions"), "includedExtensions", require_dot=True
    )
    excluded_path_prefixes = _require_string_tuple(
        raw.get("excludedPathPrefixes"), "excludedPathPrefixes"
    )
    legacy_file_limits = _require_legacy_limits(
        raw.get("legacyFileLimits"),
        "legacyFileLimits",
        default_limit=default_max_file_lines,
    )
    legacy_function_limits = _require_legacy_limits(
        raw.get("legacyFunctionLimits"),
        "legacyFunctionLimits",
        default_limit=default_max_function_lines,
        require_separator=True,
    )
    return ScriptRatchetConfig(
        default_max_file_lines=default_max_file_lines,
        default_max_function_lines=default_max_function_lines,
        included_extensions=included_extensions,
        excluded_path_prefixes=excluded_path_prefixes,
        legacy_file_limits=legacy_file_limits,
        legacy_function_limits=legacy_function_limits,
    )


def _is_excluded_script(rel_path: str, config: ScriptRatchetConfig) -> bool:
    for prefix in config.excluded_path_prefixes:
        if rel_path.startswith(prefix):
            return True
    name = Path(rel_path).name
    return name.startswith("test_") or name.endswith("_test.py") or name.endswith("_test.sh")


def _discover_script_files(root: Path, config: ScriptRatchetConfig) -> list[tuple[str, Path]]:
    scripts_dir = root / "scripts"
    if not scripts_dir.is_dir():
        return []
    discovered: list[tuple[str, Path]] = []
    for path in sorted(scripts_dir.rglob("*")):
        if not path.is_file() or path.suffix not in config.included_extensions:
            continue
        if "__pycache__" in path.parts:
            continue
        rel_path = path.relative_to(root).as_posix()
        if _is_excluded_script(rel_path, config):
            continue
        discovered.append((rel_path, path))
    return discovered


def _collect_python_function_spans(source: str, rel_path: str) -> dict[str, int]:
    tree = ast.parse(source, filename=rel_path)
    spans: dict[str, int] = {}

    def _visit(node: ast.AST, prefix: str) -> None:
        for child in ast.iter_child_nodes(node):
            if isinstance(child, (ast.FunctionDef, ast.AsyncFunctionDef)):
                qualname = f"{prefix}.{child.name}" if prefix else child.name
                span = (child.end_lineno or child.lineno) - child.lineno + 1
                key = f"{rel_path}::{qualname}"
                spans[key] = max(span, spans.get(key, 0))
            elif isinstance(child, ast.ClassDef):
                qualname = f"{prefix}.{child.name}" if prefix else child.name
                _visit(child, qualname)

    _visit(tree, "")
    return spans


def check_script_ratchets(root: Path, config_path: Path) -> list[str]:
    """Validate script file and Python function sizes against the configured ratchet ceilings."""
    config = load_ratchet_config(config_path)
    violations: list[str] = []
    seen_files: set[str] = set()
    seen_functions: set[str] = set()

    for rel_path, file_path in _discover_script_files(root, config):
        seen_files.add(rel_path)
        try:
            source = file_path.read_text(encoding="utf-8")
        except OSError as exc:
            violations.append(f"{rel_path}: failed to read file: {exc}")
            continue

        line_count = len(source.splitlines())
        legacy_file_limit = config.legacy_file_limits.get(rel_path)
        file_limit = (
            legacy_file_limit if legacy_file_limit is not None else config.default_max_file_lines
        )
        if line_count > file_limit:
            kind = "legacy file ceiling" if legacy_file_limit is not None else "defaultMaxFileLines"
            violations.append(
                f"{rel_path}: {line_count} lines exceeds {kind} ({file_limit}); "
                "decompose into smaller modules instead of growing oversized scripts"
            )
        elif legacy_file_limit is not None and line_count <= config.default_max_file_lines:
            violations.append(
                f"{rel_path}: {line_count} lines is now within defaultMaxFileLines "
                f"({config.default_max_file_lines}); remove stale entry from legacyFileLimits"
            )

        if file_path.suffix != ".py":
            continue

        try:
            fn_spans = _collect_python_function_spans(source, rel_path)
        except SyntaxError as exc:
            violations.append(f"{rel_path}: Python syntax error prevents ratchet scan: {exc}")
            continue

        for fn_key, span in sorted(fn_spans.items()):
            seen_functions.add(fn_key)
            legacy_fn_limit = config.legacy_function_limits.get(fn_key)
            fn_limit = (
                legacy_fn_limit
                if legacy_fn_limit is not None
                else config.default_max_function_lines
            )
            if span > fn_limit:
                kind = (
                    "legacy function ceiling"
                    if legacy_fn_limit is not None
                    else "defaultMaxFunctionLines"
                )
                violations.append(
                    f"{fn_key}: {span} lines exceeds {kind} ({fn_limit}); "
                    "extract focused helper functions instead of growing long routines"
                )
            elif legacy_fn_limit is not None and span <= config.default_max_function_lines:
                violations.append(
                    f"{fn_key}: {span} lines is now within defaultMaxFunctionLines "
                    f"({config.default_max_function_lines}); remove stale entry from legacyFunctionLimits"
                )

    for stale_file in sorted(set(config.legacy_file_limits) - seen_files):
        violations.append(
            f"legacyFileLimits[{stale_file!r}]: file no longer exists or is excluded; remove stale entry"
        )
    for stale_fn in sorted(set(config.legacy_function_limits) - seen_functions):
        violations.append(
            f"legacyFunctionLimits[{stale_fn!r}]: function no longer exists; remove stale entry"
        )

    return violations


def _parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--root",
        type=Path,
        default=repo_root(),
        help="Repository root directory (defaults to detected repo root).",
    )
    parser.add_argument(
        "--config",
        type=Path,
        default=None,
        help=f"Path to ratchet config JSON (defaults to <root>/{DEFAULT_CONFIG_RELPATH}).",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for the fail-closed script size ratchet gate."""
    args = _parse_args(argv)
    root = args.root.resolve()
    config_path = (
        args.config if args.config is not None else root / DEFAULT_CONFIG_RELPATH
    ).resolve()
    try:
        violations = check_script_ratchets(root, config_path)
    except ValueError as exc:
        print(f"checkScriptRatchets: invalid ratchet configuration: {exc}", file=sys.stderr)
        return 1

    if violations:
        print(
            f"checkScriptRatchets: FAILED with {len(violations)} violation(s):",
            file=sys.stderr,
        )
        for violation in violations:
            print(f"  - {violation}", file=sys.stderr)
        return 1

    print("checkScriptRatchets: all script file and function size ratchets passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
