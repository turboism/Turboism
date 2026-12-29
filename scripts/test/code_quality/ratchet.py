"""Javadoc ratchet enforcement, tightening, and CLI runner for check_code_quality."""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

from code_quality.common import (
    ALL_RULES,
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
    """Return the loaded check_code_quality facade module for ratchet constants."""
    for mod_name in (
        "scripts.test.check_code_quality",
        "check_code_quality",
        "check_code_quality_under_test",
        "__main__",
    ):
        mod = sys.modules.get(mod_name)
        if mod is not None and hasattr(mod, "RATCHET_MODULE_MAPS"):
            return mod
    import check_code_quality as facade

    return facade


def _python_docstring_dir_for_finding(finding: str) -> str:
    """Extract the top-level ``scripts/`` directory bucket for a python-runtime-docstrings finding."""
    match = re.search(r":\s*(scripts/[^:\s]+):\d+\s*$", finding)
    if not match:
        return "<unknown>"
    rel = match.group(1).removeprefix("scripts/")
    parts = rel.split("/")
    return "<root>" if len(parts) == 1 else parts[0]


def _is_missing_module_docstring(finding: str) -> bool:
    """Return True if a finding represents a missing Python module docstring."""
    return finding.startswith("missing Python module docstring:")


def main() -> int:
    _f = _facade_module()
    CHECKS = _f.CHECKS
    JAVADOC_SCAN_RULES = _f.JAVADOC_SCAN_RULES
    RATCHET_CONSTANTS = _f.RATCHET_CONSTANTS
    RATCHET_RUNTIME_SUBDOMAIN_MAPS = _f.RATCHET_RUNTIME_SUBDOMAIN_MAPS
    RATCHET_PLUGIN_MAPS = _f.RATCHET_PLUGIN_MAPS
    JAVADOC_BACKLOG_MAXIMUM = _f.JAVADOC_BACKLOG_MAXIMUM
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
        help="print per-rule counts and exit 0 (use while a rule is still being closed)",
    )
    parser.add_argument(
        "--ratchet",
        action="store_true",
        help=(
            "enforce javadoc rules as non-increasing maximums instead of zero, so new "
            "undocumented public API fails while existing backlogs burn down"
        ),
    )
    parser.add_argument(
        "--tighten-ratchet",
        action="store_true",
        help=(
            "lower recorded :runtime subdomain ceilings in scripts/test/check_code_quality.py "
            "to current measured counts; fails closed without writing if any ceiling would increase"
        ),
    )
    parser.add_argument(
        "--backlog-maximum",
        type=int,
        default=JAVADOC_BACKLOG_MAXIMUM,
        help=(
            "override the recorded javadoc type/method maximum; exists so the self-test can "
            "exercise both ratchet branches without depending on the production constant's value"
        ),
    )
    parser.add_argument(
        "--constructor-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-constructors maximum for self-tests",
    )
    parser.add_argument(
        "--member-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-members maximum for self-tests",
    )
    parser.add_argument(
        "--tag-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-tags maximum for self-tests",
    )
    parser.add_argument(
        "--package-info-backlog-maximum",
        type=int,
        default=None,
        help="override the recorded javadoc-packages maximum for self-tests",
    )
    parser.add_argument(
        "--module-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-module ceilings by rule for self-tests",
    )
    parser.add_argument(
        "--runtime-subdomain-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding :runtime per-subdomain ceilings by rule for self-tests",
    )
    parser.add_argument(
        "--plugin-backlog-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-plugin ceilings by rule for self-tests",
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
    unknown = [rule for rule in selected if rule not in CHECKS]
    if unknown:
        print(f"FAIL: unknown rule(s): {', '.join(unknown)}", file=sys.stderr)
        return 2

    try:
        javadoc_buckets: dict[str, list[str]] | None = None
        if any(rule in JAVADOC_SCAN_RULES for rule in selected):
            javadoc_buckets = _scan_javadoc_buckets(
                root,
                include_package_info="javadoc-packages" in selected,
            )
        results = {
            rule: (
                javadoc_buckets[rule]
                if javadoc_buckets is not None and rule in JAVADOC_SCAN_RULES
                else CHECKS[rule](root)
            )
            for rule in selected
        }
    except QualityToolError as error:
        print(f"FAIL: {error}", file=sys.stderr)
        return 2

    if args.tighten_ratchet:
        return _tighten_ratchet(root, results, selected)

    if args.report:
        for rule, failures in results.items():
            print(f"{rule}: {len(failures)} finding(s)")
            if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS:
                _, ceilings = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
                counts = {sub: 0 for sub in RUNTIME_JAVADOC_SUBDOMAINS}
                for failure in failures:
                    if _javadoc_module_for_finding(failure) == "runtime":
                        sub = _javadoc_runtime_subdomain_for_finding(failure)
                        counts[sub] = counts.get(sub, 0) + 1
                for sub in RUNTIME_JAVADOC_SUBDOMAINS:
                    print(f"  runtime/{sub}: {counts[sub]}/{ceilings.get(sub, 0)}")
            if rule in RATCHET_PLUGIN_MAPS:
                _, plugin_ceilings = RATCHET_PLUGIN_MAPS[rule]
                plugin_counts: dict[str, int] = {pk: 0 for pk in plugin_ceilings}
                for failure in failures:
                    if _javadoc_module_for_finding(failure) == "plugins":
                        pk = _javadoc_plugin_for_finding(failure)
                        plugin_counts[pk] = plugin_counts.get(pk, 0) + 1
                for pk in sorted(plugin_counts):
                    print(f"  plugins/{pk}: {plugin_counts[pk]}/{plugin_ceilings.get(pk, 0)}")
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
                    print(f"  scripts/{d}: {dir_counts[d]}/{py_ceilings.get(d, 0)}")
        return 0

    if args.ratchet and any(rule in RATCHET_CONSTANTS for rule in selected):
        scalar_overrides: dict[str, int | None] = {
            "javadoc": args.backlog_maximum,
            "javadoc-constructors": args.constructor_backlog_maximum,
            "javadoc-members": args.member_backlog_maximum,
            "javadoc-tags": args.tag_backlog_maximum,
            "javadoc-packages": args.package_info_backlog_maximum,
        }
        module_overrides: dict[str, dict[str, int]] = {}
        if args.module_backlog_maximums:
            try:
                parsed = json.loads(args.module_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, mod_map in parsed.items():
                    if not isinstance(mod_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    module_overrides[str(rule_name)] = {
                        str(mod): int(val) for mod, val in mod_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(f"FAIL: invalid --module-backlog-maximums: {error}", file=sys.stderr)
                return 2
        runtime_subdomain_overrides: dict[str, dict[str, int]] = {}
        if args.runtime_subdomain_backlog_maximums:
            try:
                parsed = json.loads(args.runtime_subdomain_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, sub_map in parsed.items():
                    if not isinstance(sub_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    runtime_subdomain_overrides[str(rule_name)] = {
                        str(sub): int(val) for sub, val in sub_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(
                    f"FAIL: invalid --runtime-subdomain-backlog-maximums: {error}",
                    file=sys.stderr,
                )
                return 2
        plugin_overrides: dict[str, dict[str, int]] = {}
        if args.plugin_backlog_maximums:
            try:
                parsed = json.loads(args.plugin_backlog_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                for rule_name, plug_map in parsed.items():
                    if not isinstance(plug_map, dict):
                        raise ValueError(f"override for {rule_name!r} must be a JSON object")
                    plugin_overrides[str(rule_name)] = {
                        str(plug): int(val) for plug, val in plug_map.items()
                    }
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(
                    f"FAIL: invalid --plugin-backlog-maximums: {error}",
                    file=sys.stderr,
                )
                return 2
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
            scalar_overrides,
            module_overrides,
            runtime_subdomain_overrides,
            plugin_overrides,
            python_docstring_overrides,
            root=root,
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
    scalar_overrides: dict[str, int | None],
    module_overrides: dict[str, dict[str, int]] | None = None,
    runtime_subdomain_overrides: dict[str, dict[str, int]] | None = None,
    plugin_overrides: dict[str, dict[str, int]] | None = None,
    python_docstring_overrides: dict[str, int] | None = None,
    *,
    root: Path | None = None,
) -> int:
    """Enforces javadoc rules as per-module, :runtime per-subdomain, and per-plugin maximums."""
    _f = _facade_module()
    RATCHET_CONSTANTS = _f.RATCHET_CONSTANTS
    RATCHET_MODULE_MAPS = _f.RATCHET_MODULE_MAPS
    RATCHET_RUNTIME_SUBDOMAIN_MAPS = _f.RATCHET_RUNTIME_SUBDOMAIN_MAPS
    RATCHET_PLUGIN_MAPS = _f.RATCHET_PLUGIN_MAPS
    module_overrides = module_overrides or {}
    runtime_subdomain_overrides = runtime_subdomain_overrides or {}
    plugin_overrides = plugin_overrides or {}
    ratcheted = [rule for rule in selected if rule in RATCHET_CONSTANTS]
    strict = [
        failure for rule in selected if rule not in RATCHET_CONSTANTS for failure in results[rule]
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
                        f"FAIL: {added} new {rule} finding(s) in scripts/{d}: "
                        f"{len(dir_findings)} findings exceeds the recorded backlog of "
                        f"{dir_ceiling}"
                    )
                    for failure in dir_findings[:20]:
                        print(f"  {failure}")
                elif len(dir_findings) < dir_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in scripts/{d} is down to {len(dir_findings)}; "
                        f"lower {py_const_name}[{d!r}] to {len(dir_findings)} "
                        "so the ratchet keeps holding"
                    )
            summary_parts.append(f"{rule}={sum(py_ceilings.values())}")
            continue

        scalar = scalar_overrides.get(rule)
        use_per_module = rule in RATCHET_MODULE_MAPS and scalar is None
        if not use_per_module:
            maximum = 0 if scalar is None else scalar
            if len(findings) > maximum:
                exceeded = True
                added = len(findings) - maximum
                label = (
                    "undocumented public API item(s)" if rule == "javadoc" else f"{rule} finding(s)"
                )
                print(
                    f"FAIL: {added} new {label}: "
                    f"{len(findings)} findings exceeds the recorded backlog of {maximum}"
                )
                for failure in findings[:20]:
                    print(f"  {failure}")
            elif len(findings) < maximum:
                lowered = True
                constant = RATCHET_CONSTANTS[rule]
                print(
                    f"FAIL: {rule} backlog is down to {len(findings)}; lower "
                    f"{constant} to {len(findings)} so the ratchet keeps holding"
                )
            summary_parts.append(f"{rule}={maximum}")
            continue

        constant_name, default_map = RATCHET_MODULE_MAPS[rule]
        ceilings = module_overrides.get(rule, default_map)
        grouped: dict[str, list[str]] = {mod: [] for mod in ceilings}
        for failure in findings:
            mod = _javadoc_module_for_finding(failure)
            grouped.setdefault(mod, []).append(failure)

        for mod in sorted(grouped):
            mod_findings = grouped[mod]
            ceiling = ceilings.get(mod, 0)
            if len(mod_findings) > ceiling:
                exceeded = True
                added = len(mod_findings) - ceiling
                print(
                    f"FAIL: {added} new {rule} finding(s) in {mod}: "
                    f"{len(mod_findings)} findings exceeds the recorded backlog of {ceiling}"
                )
                for failure in mod_findings[:20]:
                    print(f"  {failure}")
            elif len(mod_findings) < ceiling:
                lowered = True
                print(
                    f"FAIL: {rule} backlog in {mod} is down to {len(mod_findings)}; lower "
                    f"{constant_name}[{mod!r}] to {len(mod_findings)} so the ratchet keeps holding"
                )

        if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS and (
            rule in runtime_subdomain_overrides or rule not in module_overrides
        ):
            sub_constant_name, default_sub_map = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
            sub_ceilings = runtime_subdomain_overrides.get(rule, default_sub_map)
            sub_grouped: dict[str, list[str]] = {sub: [] for sub in sub_ceilings}
            for failure in grouped.get("runtime", []):
                sub = _javadoc_runtime_subdomain_for_finding(failure)
                sub_grouped.setdefault(sub, []).append(failure)

            for sub in sorted(sub_grouped):
                sub_findings = sub_grouped[sub]
                sub_ceiling = sub_ceilings.get(sub, 0)
                if len(sub_findings) > sub_ceiling:
                    exceeded = True
                    added = len(sub_findings) - sub_ceiling
                    print(
                        f"FAIL: {added} new {rule} finding(s) in runtime/{sub}: "
                        f"{len(sub_findings)} findings exceeds the recorded backlog of {sub_ceiling}"
                    )
                    for failure in sub_findings[:20]:
                        print(f"  {failure}")
                elif len(sub_findings) < sub_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in runtime/{sub} is down to {len(sub_findings)}; "
                        f"lower {sub_constant_name}[{sub!r}] to {len(sub_findings)} "
                        "so the ratchet keeps holding"
                    )

        if rule in RATCHET_PLUGIN_MAPS and (
            rule in plugin_overrides or rule not in module_overrides
        ):
            plugin_field_name, default_plugin_map = RATCHET_PLUGIN_MAPS[rule]
            plug_ceilings = plugin_overrides.get(rule, default_plugin_map)
            plug_grouped: dict[str, list[str]] = {pk: [] for pk in plug_ceilings}
            for failure in grouped.get("plugins", []):
                pk = _javadoc_plugin_for_finding(failure)
                plug_grouped.setdefault(pk, []).append(failure)

            for pk in sorted(plug_grouped):
                plug_findings = plug_grouped[pk]
                plug_ceiling = plug_ceilings.get(pk, 0)
                if len(plug_findings) > plug_ceiling:
                    exceeded = True
                    added = len(plug_findings) - plug_ceiling
                    print(
                        f"FAIL: {added} new {rule} finding(s) in plugins/{pk}: "
                        f"{len(plug_findings)} findings exceeds the recorded backlog of "
                        f"{plug_ceiling}"
                    )
                    for failure in plug_findings[:20]:
                        print(f"  {failure}")
                elif len(plug_findings) < plug_ceiling:
                    lowered = True
                    print(
                        f"FAIL: {rule} backlog in plugins/{pk} is down to {len(plug_findings)}; "
                        f"lower plugins[{pk!r}][{plugin_field_name!r}] to {len(plug_findings)} "
                        "so the ratchet keeps holding"
                    )

        summary_parts.append(f"{rule}={sum(ceilings.values())}")

    if strict:
        print(f"\n{len(strict)} code-quality finding(s)")
        return 1

    if exceeded or lowered:
        return 1

    summary = ", ".join(summary_parts)
    print(
        f"PASS: code quality clean; javadoc backlogs holding at {summary} "
        "with no new undocumented public API"
    )
    return 0


def _parse_runtime_subdomain_dict(script_text: str, constant_name: str) -> dict[str, int] | None:
    """Parses a JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN dict literal from script_text."""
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


def _replace_runtime_subdomain_dict(
    script_text: str, constant_name: str, updated: dict[str, int]
) -> str:
    """Replaces integer values inside a JAVADOC_RUNTIME_*_BACKLOG_BY_SUBDOMAIN dict literal."""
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
    """Lowers :runtime subdomain Javadoc ceilings to measured counts; rejects increases."""
    _f = _facade_module()
    RATCHET_MODULE_MAPS = _f.RATCHET_MODULE_MAPS
    RATCHET_RUNTIME_SUBDOMAIN_MAPS = _f.RATCHET_RUNTIME_SUBDOMAIN_MAPS
    regressions: list[str] = []
    updates: list[str] = []

    if "javadoc" in selected and results["javadoc"]:
        regressions.append(
            f"{len(results['javadoc'])} undocumented public type/method finding(s) exceed 0"
        )

    checker_path = root / "scripts/test/check_code_quality.py"
    checker_text = checker_path.read_text(encoding="utf-8") if checker_path.is_file() else None
    checker_changed = False

    for rule in selected:
        if rule not in RATCHET_MODULE_MAPS:
            continue
        findings = results[rule]
        grouped: dict[str, list[str]] = {}
        for failure in findings:
            mod = _javadoc_module_for_finding(failure)
            grouped.setdefault(mod, []).append(failure)

        if rule in RATCHET_RUNTIME_SUBDOMAIN_MAPS and checker_text is not None:
            sub_const_name, _ = RATCHET_RUNTIME_SUBDOMAIN_MAPS[rule]
            recorded_subs = _parse_runtime_subdomain_dict(checker_text, sub_const_name)
            if recorded_subs is not None:
                measured_subs: dict[str, int] = {sub: 0 for sub in recorded_subs}
                for failure in grouped.get("runtime", []):
                    sub = _javadoc_runtime_subdomain_for_finding(failure)
                    measured_subs[sub] = measured_subs.get(sub, 0) + 1
                updated_subs = dict(recorded_subs)
                sub_changed = False
                for sub in sorted(measured_subs):
                    actual = measured_subs[sub]
                    ceiling = recorded_subs.get(sub, 0)
                    if actual > ceiling:
                        regressions.append(
                            f"refusing to raise {sub_const_name}[{sub!r}] from {ceiling} to {actual}"
                        )
                    elif actual < ceiling:
                        updated_subs[sub] = actual
                        sub_changed = True
                        updates.append(f"{sub_const_name}[{sub!r}]: {ceiling} -> {actual}")
                if sub_changed:
                    checker_text = _replace_runtime_subdomain_dict(
                        checker_text, sub_const_name, updated_subs
                    )
                    checker_changed = True

    if "python-runtime-docstrings" in selected and checker_text is not None:
        py_findings = results["python-runtime-docstrings"]
        mod_missing = [f for f in py_findings if _is_missing_module_docstring(f)]
        if mod_missing:
            regressions.append(f"{len(mod_missing)} missing Python module docstring(s) exceed 0")
        py_const_name, _ = _f.RATCHET_PYTHON_DOCSTRING_MAP
        recorded_dirs = _parse_runtime_subdomain_dict(checker_text, py_const_name)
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
                checker_text = _replace_runtime_subdomain_dict(
                    checker_text, py_const_name, updated_dirs
                )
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
        print(f"PASS: tightened {len(updates)} Javadoc ratchet ceiling(s)")
    else:
        print("PASS: Javadoc ratchet ceilings are already tight")
    return 0
