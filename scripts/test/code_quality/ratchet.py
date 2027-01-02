"""CLI runner and summary reporter for check_code_quality."""

from __future__ import annotations

import argparse
import json
import re
import sys
from concurrent.futures import Future, ThreadPoolExecutor
from pathlib import Path

from code_quality.common import (
    ALL_RULES,
    JAVADOC_SCAN_RULES,
    RUNTIME_JAVADOC_SUBDOMAINS,
    QualityToolError,
)
from code_quality.javadoc import (
    _javadoc_module_for_finding,
    _javadoc_plugin_for_finding,
    _javadoc_runtime_subdomain_for_finding,
    _scan_javadoc_buckets,
)


def _facade_module():
    """Return the loaded check_code_quality facade module."""
    for mod_name in (
        "scripts.test.check_code_quality",
        "check_code_quality",
        "check_code_quality_under_test",
        "__main__",
    ):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, "CHECKS"):
            return mod
    import check_code_quality as facade

    return facade


_TOP_LEVEL_PYTHON_DOCSTRING_DIRS: frozenset[str] = frozenset({"packaging", "plugins", "testing"})


def _python_docstring_dir_for_finding(finding: str) -> str:
    """Extract the directory bucket for a python-runtime-docstrings finding."""
    match = re.search(r":\s*((?:scripts|packaging|plugins|testing)/[^:\s]+):\d+\s*$", finding)
    if not match:
        return "<unknown>"
    rel_path = match.group(1)
    if rel_path.startswith("scripts/"):
        rel = rel_path.removeprefix("scripts/")
        parts = rel.split("/")
        return "<root>" if len(parts) == 1 else parts[0]
    return rel_path.split("/", 1)[0]


def _format_python_docstring_dir(bucket: str) -> str:
    """Format a python-runtime-docstrings directory bucket for diagnostic messages."""
    if bucket in _TOP_LEVEL_PYTHON_DOCSTRING_DIRS:
        return f"{bucket}/"
    return f"scripts/{bucket}"


def _is_missing_module_docstring(finding: str) -> bool:
    """Return True if a finding represents a missing Python module docstring."""
    return finding.startswith("missing Python module docstring:")


def main() -> int:
    """Parse CLI arguments, run selected code-quality rules, and emit results."""
    _f = _facade_module()
    checks = _f.CHECKS
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument(
        "--rules",
        default=",".join(ALL_RULES),
        help=f"comma-separated subset of: {', '.join(ALL_RULES)}",
    )
    parser.add_argument(
        "--report",
        action="store_true",
        help="print per-rule counts and exit 0 (for diagnostics)",
    )
    parser.add_argument(
        "--ratchet",
        action="store_true",
        help="enforce ratcheted rules (python-runtime-docstrings) against recorded per-directory ceilings",
    )
    parser.add_argument(
        "--tighten-ratchet",
        action="store_true",
        help="lower recorded Python docstring ratchet ceilings in scripts/test/check_code_quality.py to measured counts",
    )
    parser.add_argument(
        "--python-docstring-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-directory Python docstring ceilings for self-tests",
    )
    args = parser.parse_args()

    root = Path(args.root).resolve()
    selected = [rule.strip() for rule in args.rules.split(",") if rule.strip()]
    unknown = [rule for rule in selected if rule not in checks]
    if unknown:
        print(f"FAIL: unknown rule(s): {', '.join(unknown)}", file=sys.stderr)
        return 2

    try:
        javadoc_future: Future[dict[str, list[str]]] | None = None
        needs_javadoc = any(rule in JAVADOC_SCAN_RULES for rule in selected)
        if needs_javadoc:
            executor = ThreadPoolExecutor(max_workers=1)
            javadoc_future = executor.submit(
                _scan_javadoc_buckets,
                root,
                include_package_info="javadoc-packages" in selected,
            )
        else:
            executor = None
        try:
            non_javadoc = {
                rule: checks[rule](root) for rule in selected if rule not in JAVADOC_SCAN_RULES
            }
            javadoc_buckets = javadoc_future.result() if javadoc_future is not None else None
        finally:
            if executor is not None:
                executor.shutdown(wait=True)
        results = {
            rule: (
                javadoc_buckets[rule]
                if javadoc_buckets is not None and rule in JAVADOC_SCAN_RULES
                else non_javadoc[rule]
            )
            for rule in selected
        }
    except QualityToolError as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 2

    if args.report:
        for rule, failures in results.items():
            print(f"{rule}: {len(failures)} finding(s)")
            if rule in JAVADOC_SCAN_RULES and failures:
                runtime_counts = {sub: 0 for sub in RUNTIME_JAVADOC_SUBDOMAINS}
                plugin_counts: dict[str, int] = {}
                for failure in failures:
                    mod = _javadoc_module_for_finding(failure)
                    if mod == "runtime":
                        sub = _javadoc_runtime_subdomain_for_finding(failure)
                        runtime_counts[sub] = runtime_counts.get(sub, 0) + 1
                    elif mod == "plugins":
                        pk = _javadoc_plugin_for_finding(failure)
                        plugin_counts[pk] = plugin_counts.get(pk, 0) + 1
                for sub in RUNTIME_JAVADOC_SUBDOMAINS:
                    if runtime_counts[sub]:
                        print(f"  runtime/{sub}: {runtime_counts[sub]}")
                for pk in sorted(plugin_counts):
                    print(f"  plugins/{pk}: {plugin_counts[pk]}")
            if rule == "python-runtime-docstrings":
                _, py_ceilings = _f.RATCHET_PYTHON_DOCSTRING_MAP
                mod_missing = sum(1 for f in failures if _is_missing_module_docstring(f))
                print(f"  module-docstrings: {mod_missing}/0")
                dir_counts: dict[str, int] = {d: 0 for d in py_ceilings}
                for failure in failures:
                    if not _is_missing_module_docstring(failure):
                        d = _python_docstring_dir_for_finding(failure)
                        dir_counts[d] = dir_counts.get(d, 0) + 1
                for d in sorted(dir_counts):
                    print(
                        f"  {_format_python_docstring_dir(d)}: {dir_counts[d]}/{py_ceilings.get(d, 0)}"
                    )
        return 0

    if args.tighten_ratchet:
        return _tighten_ratchet(root, results, selected)

    ratchet_constants = _f.RATCHET_CONSTANTS
    if args.ratchet and any(rule in ratchet_constants for rule in selected):
        python_docstring_overrides: dict[str, int] | None = None
        if args.python_docstring_backlog_maximums:
            try:
                parsed = json.loads(args.python_docstring_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                python_docstring_overrides = {str(d): int(val) for d, val in parsed.items()}
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(
                    f"FAIL: invalid --python-docstring-backlog-maximums: {error}",
                    file=sys.stderr,
                )
                return 2
        return _ratchet(
            results,
            selected,
            python_docstring_overrides,
        )
    failures = [failure for rule in selected for failure in results[rule]]
    if failures:
        for failure in failures:
            print(f"FAIL: {failure}")
        print(f"\n{len(failures)} code-quality finding(s)")
        return 1

    print(f"PASS: code quality clean for rules: {', '.join(selected)}")
    return 0


def _ratchet(
    results: dict[str, list[str]],
    selected: list[str],
    python_docstring_overrides: dict[str, int] | None = None,
) -> int:
    """Enforce python-runtime-docstrings as per-directory maximums while holding all other rules at 0."""
    _f = _facade_module()
    ratchet_constants = _f.RATCHET_CONSTANTS
    ratcheted = [rule for rule in selected if rule in ratchet_constants]
    strict = [
        failure for rule in selected if rule not in ratchet_constants for failure in results[rule]
    ]

    for failure in strict:
        print(f"FAIL: {failure}")

    exceeded = False
    lowered = False
    summary_parts: list[str] = []

    for rule in ratcheted:
        findings = results[rule]
        if rule == "python-runtime-docstrings":
            py_const_name, default_py_map = _f.RATCHET_PYTHON_DOCSTRING_MAP
            py_ceilings = (
                python_docstring_overrides
                if python_docstring_overrides is not None
                else default_py_map
            )
            mod_findings = [f for f in findings if _is_missing_module_docstring(f)]
            if mod_findings:
                exceeded = True
                print(
                    f"FAIL: {len(mod_findings)} missing Python module docstring(s) "
                    "(strictly held at 0)"
                )
                for failure in mod_findings[:20]:
                    print(f"  {failure}")
            dir_grouped: dict[str, list[str]] = {d: [] for d in py_ceilings}
            for failure in findings:
                if _is_missing_module_docstring(failure):
                    continue
                d = _python_docstring_dir_for_finding(failure)
                dir_grouped.setdefault(d, []).append(failure)
            for d in sorted(dir_grouped):
                dir_findings = dir_grouped[d]
                dir_ceiling = py_ceilings.get(d, 0)
                if len(dir_findings) > dir_ceiling:
                    exceeded = True
                    added = len(dir_findings) - dir_ceiling
                    print(
                        f"FAIL: {added} new {rule} finding(s) in {_format_python_docstring_dir(d)}: "
                        f"{len(dir_findings)} findings exceeds the recorded backlog of "
                        f"{dir_ceiling}"
                    )
                    for failure in dir_findings[:20]:
                        print(f"  {failure}")
                elif len(dir_findings) < dir_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in {_format_python_docstring_dir(d)} is down to "
                        f"{len(dir_findings)}; "
                        f"lower {py_const_name}[{d!r}] to {len(dir_findings)} "
                        "so the ratchet keeps holding"
                    )
            summary_parts.append(f"{rule}={sum(py_ceilings.values())}")

    if strict:
        print(f"\n{len(strict)} code-quality finding(s)")
        return 1

    if exceeded or lowered:
        return 1

    summary = ", ".join(summary_parts)
    print(f"PASS: code quality clean; ratcheted backlogs holding at {summary}")
    return 0


def _parse_backlog_dict(script_text: str, constant_name: str) -> dict[str, int] | None:
    """Parse an integer backlog dict literal from ``script_text``."""
    pattern = re.compile(
        rf"{re.escape(constant_name)}\s*(?::[^=]+)?=\s*\{{([^}}]*)\}}",
        re.DOTALL,
    )
    match = pattern.search(script_text)
    if not match:
        return None
    entries: dict[str, int] = {}
    for entry_match in re.finditer(r'"([^"]+)"\s*:\s*(-?\d+)', match.group(1)):
        entries[entry_match.group(1)] = int(entry_match.group(2))
    return entries


def _replace_backlog_dict(script_text: str, constant_name: str, updated: dict[str, int]) -> str:
    """Replace integer values inside a backlog dict literal in ``script_text``."""
    pattern = re.compile(
        rf"({re.escape(constant_name)}\s*(?::[^=]+)?=\s*\{{)([^}}]*)(\}})",
        re.DOTALL,
    )

    def _repl_block(match: re.Match[str]) -> str:
        def _repl_entry(entry_match: re.Match[str]) -> str:
            key = entry_match.group(1)
            if key in updated:
                return f'"{key}": {updated[key]}'
            return entry_match.group(0)

        new_body = re.sub(r'"([^"]+)"\s*:\s*(-?\d+)', _repl_entry, match.group(2))
        return f"{match.group(1)}{new_body}{match.group(3)}"

    return pattern.sub(_repl_block, script_text, count=1)


def _tighten_ratchet(root: Path, results: dict[str, list[str]], selected: list[str]) -> int:
    """Lower Python docstring ratchet ceilings to measured counts and reject increases."""
    _f = _facade_module()
    regressions: list[str] = []
    updates: list[str] = []

    checker_path = root / "scripts/test/check_code_quality.py"
    checker_text = checker_path.read_text(encoding="utf-8") if checker_path.is_file() else None
    checker_changed = False

    if "python-runtime-docstrings" in selected and checker_text is not None:
        py_findings = results["python-runtime-docstrings"]
        mod_missing = [f for f in py_findings if _is_missing_module_docstring(f)]
        if mod_missing:
            regressions.append(f"{len(mod_missing)} missing Python module docstring(s) exceed 0")
        py_const_name, _ = _f.RATCHET_PYTHON_DOCSTRING_MAP
        recorded_dirs = _parse_backlog_dict(checker_text, py_const_name)
        if recorded_dirs is not None:
            measured_dirs: dict[str, int] = {d: 0 for d in recorded_dirs}
            for failure in py_findings:
                if _is_missing_module_docstring(failure):
                    continue
                d = _python_docstring_dir_for_finding(failure)
                measured_dirs[d] = measured_dirs.get(d, 0) + 1
            updated_dirs = dict(recorded_dirs)
            dirs_changed = False
            for d in sorted(measured_dirs):
                actual = measured_dirs[d]
                ceiling = recorded_dirs.get(d, 0)
                if actual > ceiling:
                    regressions.append(
                        f"refusing to raise {py_const_name}[{d!r}] from {ceiling} to {actual}"
                    )
                elif actual < ceiling:
                    updated_dirs[d] = actual
                    dirs_changed = True
                    updates.append(f"{py_const_name}[{d!r}]: {ceiling} -> {actual}")
            if dirs_changed:
                checker_text = _replace_backlog_dict(checker_text, py_const_name, updated_dirs)
                checker_changed = True

    if regressions:
        for regression in regressions:
            print(f"FAIL: {regression}")
        return 1

    if checker_changed and checker_text is not None:
        checker_path.write_text(checker_text, encoding="utf-8")

    if updates:
        for update in updates:
            print(f"TIGHTENED: {update}")
        print(f"PASS: tightened {len(updates)} Python docstring ratchet ceiling(s)")
    else:
        print("PASS: Python docstring ratchet ceilings are already tight")
    return 0
