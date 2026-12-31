#!/usr/bin/env python3
"""Fail-closed file and function size ratchet gate for repository scripts.

Enforces ``defaultMaxFileLines`` across non-test ``.py`` and ``.sh`` files under configured
``managedRoots`` (e.g. ``scripts/`` and ``packaging/``) and ``defaultMaxFunctionLines`` across
top-level functions and class methods in those files. Pre-existing oversized files and functions
are locked via monotonically decreasing ``legacyFileLimits`` and ``legacyFunctionLimits`` ceilings
in ``scripts/boundaries/script-ratchets.json`` with zero idle slack.
"""

from __future__ import annotations

import argparse
import ast
import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.paths import repo_root

SCHEMA_VERSION = 1
DEFAULT_CONFIG_RELPATH = "scripts/boundaries/script-ratchets.json"


@dataclass(frozen=True)
class TestFileRatchetConfig:
    """Validated file-size ratchet policy for test scripts (e.g. ``scripts/test/``)."""

    default_max_file_lines: int
    managed_roots: tuple[str, ...]
    included_extensions: tuple[str, ...]
    legacy_file_limits: dict[str, int]


@dataclass(frozen=True)
class ScriptRatchetConfig:
    """Validated ratchet policy loaded from ``scripts/boundaries/script-ratchets.json``."""

    default_max_file_lines: int
    default_max_function_lines: int
    managed_roots: tuple[str, ...]
    included_extensions: tuple[str, ...]
    excluded_path_prefixes: tuple[str, ...]
    legacy_file_limits: dict[str, int]
    legacy_function_limits: dict[str, int]
    test_file_ratchet: TestFileRatchetConfig | None = None


@dataclass(frozen=True)
class RatchetEvaluation:
    """Result of evaluating all managed scripts against a ratchet configuration."""

    regressions: list[str]
    stale: list[str]
    tightened_file_limits: dict[str, int]
    tightened_function_limits: dict[str, int]
    tightened_test_file_limits: dict[str, int] = field(default_factory=dict)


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


def _require_managed_roots(raw: Any, field_name: str) -> tuple[str, ...]:
    if not isinstance(raw, list) or not raw:
        raise ValueError(f"{field_name} must be a non-empty JSON list of directory prefixes")
    items: list[str] = []
    seen: set[str] = set()
    for idx, entry in enumerate(raw):
        if not isinstance(entry, str) or not entry.strip():
            raise ValueError(f"{field_name}[{idx}] must be a non-empty string")
        if (
            "\\" in entry
            or not entry.endswith("/")
            or entry.startswith("/")
            or ".." in entry.split("/")
        ):
            raise ValueError(
                f"{field_name}[{idx}] must be a relative POSIX directory prefix ending with '/': {entry!r}"
            )
        if entry in seen:
            raise ValueError(f"{field_name}[{idx}] duplicates managed root {entry!r}")
        seen.add(entry)
        items.append(entry)
    return tuple(items)


def _require_legacy_limits(
    raw: Any,
    field_name: str,
    *,
    default_limit: int,
    managed_roots: tuple[str, ...],
    require_separator: bool = False,
) -> dict[str, int]:
    if not isinstance(raw, dict):
        raise ValueError(f"{field_name} must be a JSON object mapping keys to integer limits")
    result: dict[str, int] = {}
    for key, value in raw.items():
        if not isinstance(key, str) or not key.strip():
            raise ValueError(f"{field_name} contains an invalid empty key")
        if "\\" in key or not any(key.startswith(prefix) for prefix in managed_roots):
            roots_desc = ", ".join(repr(prefix) for prefix in managed_roots)
            raise ValueError(
                f"{field_name}[{key!r}] must use a POSIX relative path starting with one of: {roots_desc}"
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
    managed_roots = _require_managed_roots(raw.get("managedRoots"), "managedRoots")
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
        managed_roots=managed_roots,
    )
    legacy_function_limits = _require_legacy_limits(
        raw.get("legacyFunctionLimits"),
        "legacyFunctionLimits",
        default_limit=default_max_function_lines,
        managed_roots=managed_roots,
        require_separator=True,
    )
    test_file_ratchet: TestFileRatchetConfig | None = None
    raw_test_ratchet = raw.get("testFileRatchet")
    if raw_test_ratchet is not None:
        if not isinstance(raw_test_ratchet, dict):
            raise ValueError("testFileRatchet must be a JSON object")
        test_default_max = _require_positive_int(
            raw_test_ratchet.get("defaultMaxFileLines"), "testFileRatchet.defaultMaxFileLines"
        )
        test_roots = _require_managed_roots(
            raw_test_ratchet.get("managedRoots"), "testFileRatchet.managedRoots"
        )
        test_exts = _require_string_tuple(
            raw_test_ratchet.get("includedExtensions"),
            "testFileRatchet.includedExtensions",
            require_dot=True,
        )
        test_legacy_limits = _require_legacy_limits(
            raw_test_ratchet.get("legacyFileLimits"),
            "testFileRatchet.legacyFileLimits",
            default_limit=test_default_max,
            managed_roots=test_roots,
        )
        test_file_ratchet = TestFileRatchetConfig(
            default_max_file_lines=test_default_max,
            managed_roots=test_roots,
            included_extensions=test_exts,
            legacy_file_limits=test_legacy_limits,
        )
    return ScriptRatchetConfig(
        default_max_file_lines=default_max_file_lines,
        default_max_function_lines=default_max_function_lines,
        managed_roots=managed_roots,
        included_extensions=included_extensions,
        excluded_path_prefixes=excluded_path_prefixes,
        legacy_file_limits=legacy_file_limits,
        legacy_function_limits=legacy_function_limits,
        test_file_ratchet=test_file_ratchet,
    )


def _is_excluded_script(rel_path: str, config: ScriptRatchetConfig) -> bool:
    for prefix in config.excluded_path_prefixes:
        if rel_path.startswith(prefix):
            return True
    name = Path(rel_path).name
    return name.startswith("test_") or name.endswith("_test.py") or name.endswith("_test.sh")


def _discover_script_files(root: Path, config: ScriptRatchetConfig) -> list[tuple[str, Path]]:
    discovered: dict[str, Path] = {}
    for managed_root in config.managed_roots:
        base_dir = root / managed_root.rstrip("/")
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob("*")):
            if not path.is_file() or path.suffix not in config.included_extensions:
                continue
            if "__pycache__" in path.parts:
                continue
            rel_path = path.relative_to(root).as_posix()
            if _is_excluded_script(rel_path, config):
                continue
            discovered[rel_path] = path
    return sorted(discovered.items())


def _discover_test_script_files(
    root: Path, test_config: TestFileRatchetConfig
) -> list[tuple[str, Path]]:
    discovered: dict[str, Path] = {}
    for managed_root in test_config.managed_roots:
        base_dir = root / managed_root.rstrip("/")
        if not base_dir.is_dir():
            continue
        for path in sorted(base_dir.rglob("*")):
            if not path.is_file() or path.suffix not in test_config.included_extensions:
                continue
            if "__pycache__" in path.parts:
                continue
            rel_path = path.relative_to(root).as_posix()
            discovered[rel_path] = path
    return sorted(discovered.items())


def _evaluate_test_file_ratchet(
    root: Path,
    test_config: TestFileRatchetConfig,
    regressions: list[str],
    stale: list[str],
) -> dict[str, int]:
    tightened: dict[str, int] = {}
    seen_files: set[str] = set()
    for rel_path, file_path in _discover_test_script_files(root, test_config):
        seen_files.add(rel_path)
        try:
            source = file_path.read_text(encoding="utf-8")
        except OSError as exc:
            regressions.append(f"{rel_path}: failed to read file: {exc}")
            continue
        line_count = len(source.splitlines())
        legacy_limit = test_config.legacy_file_limits.get(rel_path)
        file_limit = (
            legacy_limit if legacy_limit is not None else test_config.default_max_file_lines
        )
        if line_count > file_limit:
            kind = (
                "legacy test file ceiling"
                if legacy_limit is not None
                else "testFileRatchet.defaultMaxFileLines"
            )
            regressions.append(
                f"{rel_path}: {line_count} lines exceeds {kind} ({file_limit}); "
                "split oversized test modules along TestCase boundaries instead of growing monoliths"
            )
        elif legacy_limit is not None:
            if line_count <= test_config.default_max_file_lines:
                stale.append(
                    f"{rel_path}: {line_count} lines is now within testFileRatchet.defaultMaxFileLines "
                    f"({test_config.default_max_file_lines}); remove stale entry from "
                    "testFileRatchet.legacyFileLimits or run --tighten-ratchet"
                )
            elif line_count < legacy_limit:
                stale.append(
                    f"{rel_path}: {line_count} lines is below legacy test file ceiling "
                    f"({legacy_limit}); lower limit to {line_count} or run --tighten-ratchet"
                )
                tightened[rel_path] = line_count
            else:
                tightened[rel_path] = line_count
    for stale_file in sorted(set(test_config.legacy_file_limits) - seen_files):
        stale.append(
            f"testFileRatchet.legacyFileLimits[{stale_file!r}]: file no longer exists; "
            "remove stale entry or run --tighten-ratchet"
        )
    return dict(sorted(tightened.items()))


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


_SHELL_FUNC_HEADER_RE = re.compile(
    r"^[ \t]*(?:"
    r"function[ \t]+(?P<name1>[A-Za-z_][A-Za-z0-9_]*)(?:[ \t]*\(\))?"
    r"|(?P<name2>[A-Za-z_][A-Za-z0-9_]*)[ \t]*\(\)"
    r")[ \t]*(?P<rest>.*)$"
)
_HEREDOC_OP_RE = re.compile(
    r"(?<!<)<<(-?)[ \t]*(?:'([^']+)'|\"([^\"]+)\"|\\?([A-Za-z_][A-Za-z0-9_-]*))"
)
_SHELL_DELIMITERS = frozenset(" \t;&|(){}")


def _scan_shell_line(
    line: str,
    *,
    in_single: bool,
    in_double: bool,
) -> tuple[int, bool, bool, list[tuple[str, bool]]]:
    """Scan one non-heredoc shell line for command-group brace delta and heredoc starts."""
    brace_delta = 0
    param_depth = 0
    heredocs: list[tuple[str, bool]] = []
    idx = 0
    length = len(line)

    while idx < length:
        ch = line[idx]
        if in_single:
            if ch == "'":
                in_single = False
            idx += 1
            continue

        if ch == "\\" and idx + 1 < length:
            idx += 2
            continue

        if in_double:
            if ch == '"':
                in_double = False
            elif ch == "$" and idx + 1 < length and line[idx + 1] == "{":
                param_depth += 1
                idx += 2
                continue
            elif ch == "}" and param_depth > 0:
                param_depth -= 1
            idx += 1
            continue

        if ch == "#":
            if idx == 0 or line[idx - 1] in " \t;&|({":
                break
            idx += 1
            continue

        if ch == "'":
            in_single = True
            idx += 1
            continue

        if ch == '"':
            in_double = True
            idx += 1
            continue

        if ch == "$" and idx + 1 < length and line[idx + 1] == "{":
            param_depth += 1
            idx += 2
            continue

        if ch == "}" and param_depth > 0:
            param_depth -= 1
            idx += 1
            continue

        if ch == "<" and idx + 1 < length and line[idx + 1] == "<":
            if idx + 2 < length and line[idx + 2] == "<":
                idx += 3
                continue
            match = _HEREDOC_OP_RE.match(line, idx)
            if match:
                delimiter = match.group(2) or match.group(3) or match.group(4) or ""
                heredocs.append((delimiter, match.group(1) == "-"))
                idx = match.end()
                continue

        if ch in ("{", "}"):
            prev_ok = idx == 0 or line[idx - 1] in _SHELL_DELIMITERS
            next_ok = idx + 1 == length or line[idx + 1] in _SHELL_DELIMITERS
            if prev_ok and next_ok:
                brace_delta += 1 if ch == "{" else -1
        idx += 1

    return brace_delta, in_single, in_double, heredocs


def _collect_shell_function_spans(source: str, rel_path: str) -> dict[str, int]:
    """Collect top-level Shell function line spans in ``source`` deterministically."""
    spans: dict[str, int] = {}
    pending_heredocs: list[tuple[str, bool]] = []
    in_single = False
    in_double = False
    pending_func: tuple[str, int] | None = None
    active_func: tuple[str, int] | None = None
    brace_depth = 0

    for lineno, line in enumerate(source.splitlines(), start=1):
        if pending_heredocs:
            delimiter, strip_tabs = pending_heredocs[0]
            candidate = line.lstrip("\t") if strip_tabs else line
            if candidate == delimiter:
                pending_heredocs.pop(0)
            continue

        scan_text = line
        if active_func is None and not in_single and not in_double:
            if pending_func is not None:
                stripped = line.lstrip(" \t")
                if not stripped or stripped.startswith("#"):
                    continue
                if stripped.startswith("{"):
                    active_func = pending_func
                    pending_func = None
                    scan_text = stripped
                else:
                    pending_func = None
            if active_func is None:
                match = _SHELL_FUNC_HEADER_RE.match(line)
                if match:
                    name = match.group("name1") or match.group("name2") or ""
                    rest = match.group("rest").lstrip(" \t")
                    if rest.startswith("{"):
                        active_func = (name, lineno)
                        scan_text = rest
                    elif not rest or rest.startswith("#"):
                        pending_func = (name, lineno)
                        continue

        delta, in_single, in_double, new_heredocs = _scan_shell_line(
            scan_text, in_single=in_single, in_double=in_double
        )
        pending_heredocs.extend(new_heredocs)

        if active_func is not None:
            brace_depth += delta
            if brace_depth <= 0:
                func_name, start_lineno = active_func
                span = lineno - start_lineno + 1
                key = f"{rel_path}::{func_name}"
                spans[key] = max(span, spans.get(key, 0))
                active_func = None
                brace_depth = 0

    return spans


def evaluate_script_ratchets(root: Path, config_path: Path) -> RatchetEvaluation:
    """Evaluate all managed script files and functions against the configured ratchet ceilings."""
    config = load_ratchet_config(config_path)
    regressions: list[str] = []
    stale: list[str] = []
    tightened_file_limits: dict[str, int] = {}
    tightened_function_limits: dict[str, int] = {}
    seen_files: set[str] = set()
    seen_functions: set[str] = set()

    for rel_path, file_path in _discover_script_files(root, config):
        seen_files.add(rel_path)
        try:
            source = file_path.read_text(encoding="utf-8")
        except OSError as exc:
            regressions.append(f"{rel_path}: failed to read file: {exc}")
            continue

        line_count = len(source.splitlines())
        legacy_file_limit = config.legacy_file_limits.get(rel_path)
        file_limit = (
            legacy_file_limit if legacy_file_limit is not None else config.default_max_file_lines
        )
        if line_count > file_limit:
            kind = "legacy file ceiling" if legacy_file_limit is not None else "defaultMaxFileLines"
            regressions.append(
                f"{rel_path}: {line_count} lines exceeds {kind} ({file_limit}); "
                "decompose into smaller modules instead of growing oversized scripts"
            )
        elif legacy_file_limit is not None:
            if line_count <= config.default_max_file_lines:
                stale.append(
                    f"{rel_path}: {line_count} lines is now within defaultMaxFileLines "
                    f"({config.default_max_file_lines}); remove stale entry from legacyFileLimits "
                    "or run --tighten-ratchet"
                )
            elif line_count < legacy_file_limit:
                stale.append(
                    f"{rel_path}: {line_count} lines is below legacy file ceiling "
                    f"({legacy_file_limit}); lower limit to {line_count} or run --tighten-ratchet"
                )
                tightened_file_limits[rel_path] = line_count
            else:
                tightened_file_limits[rel_path] = line_count

        if file_path.suffix == ".py":
            try:
                fn_spans = _collect_python_function_spans(source, rel_path)
            except SyntaxError as exc:
                regressions.append(f"{rel_path}: Python syntax error prevents ratchet scan: {exc}")
                continue
        elif file_path.suffix == ".sh":
            fn_spans = _collect_shell_function_spans(source, rel_path)
        else:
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
                regressions.append(
                    f"{fn_key}: {span} lines exceeds {kind} ({fn_limit}); "
                    "extract focused helper functions instead of growing long routines"
                )
            elif legacy_fn_limit is not None:
                if span <= config.default_max_function_lines:
                    stale.append(
                        f"{fn_key}: {span} lines is now within defaultMaxFunctionLines "
                        f"({config.default_max_function_lines}); remove stale entry from "
                        "legacyFunctionLimits or run --tighten-ratchet"
                    )
                elif span < legacy_fn_limit:
                    stale.append(
                        f"{fn_key}: {span} lines is below legacy function ceiling "
                        f"({legacy_fn_limit}); lower limit to {span} or run --tighten-ratchet"
                    )
                    tightened_function_limits[fn_key] = span
                else:
                    tightened_function_limits[fn_key] = span

    for stale_file in sorted(set(config.legacy_file_limits) - seen_files):
        stale.append(
            f"legacyFileLimits[{stale_file!r}]: file no longer exists or is excluded; "
            "remove stale entry or run --tighten-ratchet"
        )
    for stale_fn in sorted(set(config.legacy_function_limits) - seen_functions):
        stale.append(
            f"legacyFunctionLimits[{stale_fn!r}]: function no longer exists; "
            "remove stale entry or run --tighten-ratchet"
        )

    tightened_test_file_limits: dict[str, int] = {}
    if config.test_file_ratchet is not None:
        tightened_test_file_limits = _evaluate_test_file_ratchet(
            root, config.test_file_ratchet, regressions, stale
        )

    return RatchetEvaluation(
        regressions=regressions,
        stale=stale,
        tightened_file_limits=dict(sorted(tightened_file_limits.items())),
        tightened_function_limits=dict(sorted(tightened_function_limits.items())),
        tightened_test_file_limits=tightened_test_file_limits,
    )


def check_script_ratchets(root: Path, config_path: Path) -> list[str]:
    """Validate script file and Python/Shell function sizes against the configured ratchet ceilings."""
    evaluation = evaluate_script_ratchets(root, config_path)
    return [*evaluation.regressions, *evaluation.stale]


def _format_inline_string_array(values: tuple[str, ...]) -> str:
    if not values:
        return "[ ]"
    return "[ " + ", ".join(json.dumps(item) for item in values) + " ]"


def _format_limits_object(limits: dict[str, int], *, indent: str = "  ") -> list[str]:
    if not limits:
        return ["{}"]
    lines = ["{"]
    items = sorted(limits.items())
    for idx, (key, value) in enumerate(items):
        comma = "," if idx + 1 < len(items) else ""
        lines.append(f"{indent}  {json.dumps(key)}: {value}{comma}")
    lines.append(f"{indent}}}")
    return lines


def write_ratchet_config(
    config_path: Path,
    config: ScriptRatchetConfig,
    *,
    legacy_file_limits: dict[str, int],
    legacy_function_limits: dict[str, int],
    legacy_test_file_limits: dict[str, int] | None = None,
) -> None:
    """Write a tightened ratchet config JSON matching Spotless Jackson formatting."""
    file_limit_lines = _format_limits_object(legacy_file_limits)
    fn_limit_lines = _format_limits_object(legacy_function_limits)
    has_test_ratchet = config.test_file_ratchet is not None
    lines = [
        "{",
        f'  "schemaVersion": {SCHEMA_VERSION},',
        f'  "defaultMaxFileLines": {config.default_max_file_lines},',
        f'  "defaultMaxFunctionLines": {config.default_max_function_lines},',
        f'  "managedRoots": {_format_inline_string_array(config.managed_roots)},',
        f'  "includedExtensions": {_format_inline_string_array(config.included_extensions)},',
        f'  "excludedPathPrefixes": {_format_inline_string_array(config.excluded_path_prefixes)},',
        f'  "legacyFileLimits": {file_limit_lines[0]}',
        *file_limit_lines[1:-1],
        *([f"{file_limit_lines[-1]},"] if len(file_limit_lines) > 1 else []),
    ]
    if len(file_limit_lines) == 1:
        lines[-1] += ","
    lines.append(f'  "legacyFunctionLimits": {fn_limit_lines[0]}')
    if len(fn_limit_lines) > 1:
        lines.extend(fn_limit_lines[1:-1])
        lines.append(f"{fn_limit_lines[-1]}," if has_test_ratchet else fn_limit_lines[-1])
    elif has_test_ratchet:
        lines[-1] += ","
    if config.test_file_ratchet is not None:
        test_cfg = config.test_file_ratchet
        effective_test_limits = (
            legacy_test_file_limits
            if legacy_test_file_limits is not None
            else test_cfg.legacy_file_limits
        )
        test_limit_lines = _format_limits_object(effective_test_limits, indent="    ")
        lines.extend(
            [
                '  "testFileRatchet": {',
                f'    "defaultMaxFileLines": {test_cfg.default_max_file_lines},',
                f'    "managedRoots": {_format_inline_string_array(test_cfg.managed_roots)},',
                f'    "includedExtensions": {_format_inline_string_array(test_cfg.included_extensions)},',
                f'    "legacyFileLimits": {test_limit_lines[0]}',
                *test_limit_lines[1:],
                "  }",
            ]
        )
    lines.append("}")
    config_path.write_text("\n".join(lines) + "\n", encoding="utf-8")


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
    parser.add_argument(
        "--tighten-ratchet",
        action="store_true",
        help=(
            "Lower recorded legacy file/function ceilings with idle slack to observed line counts "
            "(removing entries within default ceilings or no longer present); fails closed without "
            "writing if any ceiling is exceeded."
        ),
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
        config = load_ratchet_config(config_path)
        evaluation = evaluate_script_ratchets(root, config_path)
    except ValueError as exc:
        print(f"checkScriptRatchets: invalid ratchet configuration: {exc}", file=sys.stderr)
        return 1

    if args.tighten_ratchet:
        if evaluation.regressions:
            print(
                f"checkScriptRatchets: FAILED with {len(evaluation.regressions)} regression(s); "
                "refusing to tighten ratchet config:",
                file=sys.stderr,
            )
            for violation in evaluation.regressions:
                print(f"  - {violation}", file=sys.stderr)
            return 1
        if evaluation.stale:
            before_files = sum(config.legacy_file_limits.values())
            after_files = sum(evaluation.tightened_file_limits.values())
            before_fns = sum(config.legacy_function_limits.values())
            after_fns = sum(evaluation.tightened_function_limits.values())
            write_ratchet_config(
                config_path,
                config,
                legacy_file_limits=evaluation.tightened_file_limits,
                legacy_function_limits=evaluation.tightened_function_limits,
                legacy_test_file_limits=evaluation.tightened_test_file_limits,
            )
            print(
                f"checkScriptRatchets: TIGHTENED {config_path} "
                f"(files: {before_files} -> {after_files} LOC across "
                f"{len(evaluation.tightened_file_limits)} file(s); "
                f"functions: {before_fns} -> {after_fns} LOC across "
                f"{len(evaluation.tightened_function_limits)} function(s))."
            )
            return 0
        print("checkScriptRatchets: ratchet ceilings are already tight with zero idle slack.")
        return 0

    violations = [*evaluation.regressions, *evaluation.stale]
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
