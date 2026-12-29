"""CLI runner and summary reporter for check_code_quality."""

from __future__ import annotations

import argparse
import sys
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
    args = parser.parse_args()

    root = Path(args.root).resolve()
    selected = [rule.strip() for rule in args.rules.split(",") if rule.strip()]
    unknown = [rule for rule in selected if rule not in checks]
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
                else checks[rule](root)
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
        return 0

    failures = [failure for rule in selected for failure in results[rule]]
    if failures:
        for failure in failures:
            print(f"FAIL: {failure}")
        print(f"\n{len(failures)} code-quality finding(s)")
        return 1

    print(f"PASS: code quality clean for rules: {', '.join(selected)}")
    return 0
