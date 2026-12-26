#!/usr/bin/env python3
"""Audit and ratchet @SuppressWarnings annotations in production Java sources.

Scans production roots (sdk, core/*, bootstrap, runtime main and tooling, and
first-party plugins) for every real ``@SuppressWarnings`` (or
``@java.lang.SuppressWarnings``) annotation (ignoring occurrences inside
comments, string literals, char literals, and text blocks).

Each suppression is classified as documented when it carries an inline rationale
comment (a non-empty ``// ...`` or non-Javadoc ``/* ... */`` comment on the
annotation's line(s) or immediately preceding the annotation).

In ``--ratchet`` mode (used by ``devCheck``), the check:
1. Fails if total ``@SuppressWarnings`` count exceeds ``TOTAL_SUPPRESS_WARNINGS_MAXIMUM``.
2. Fails if undocumented ``@SuppressWarnings`` count exceeds
   ``UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM`` (blocking any new suppression without
   an inline rationale).
3. Fails if either count drops below its recorded maximum, prompting the author
   to lower the constant so the ratchet never loosens.

Usage: check_suppress_warnings.py [repo-root] [--ratchet] [--report]
"""

from __future__ import annotations

import argparse
from bisect import bisect_right
import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.plugin_sources import (
    PLUGIN_ROOT,
    PLUGIN_SOURCE_BUCKET,
    iter_plugin_main_java_files,
)


CORE_PRODUCTION_ROOTS = (
    "sdk/src/main/java",
    "core/contract/src/main/java",
    "core/persistence/src/main/java",
    "core/compatibility-policy/src/main/java",
    "core/event-processor/src/main/java",
    "bootstrap/src/main/java",
    "runtime/src/main/java",
    "runtime/src/tooling/java",
)
CORE_ROOT_TO_MODULE: dict[str, str] = {
    "sdk/src/main/java": "sdk",
    "core/contract/src/main/java": "core/contract",
    "core/persistence/src/main/java": "core/persistence",
    "core/compatibility-policy/src/main/java": "core/compatibility-policy",
    "core/event-processor/src/main/java": "core/event-processor",
    "bootstrap/src/main/java": "bootstrap",
    "runtime/src/main/java": "runtime",
    "runtime/src/tooling/java": "runtime/tooling",
}
PLUGIN_REPORT_BUCKET = PLUGIN_SOURCE_BUCKET

# Recorded per-module ratchet ceilings for production Java sources (core + runtime tooling +
# plugins). Unlisted plugins (including plugins/shared/*) default to 0. Lower entries whenever
# suppressions are removed so no module can offset another module's regression.
SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE: dict[str, int] = {
    "sdk": 6,
    "core/contract": 0,
    "core/persistence": 2,
    "core/compatibility-policy": 0,
    "core/event-processor": 0,
    "bootstrap": 1,
    "runtime": 302,
    "runtime/tooling": 0,
    "plugins/acp": 8,
    "plugins/history-panel": 1,
    "plugins/mcp": 34,
    "plugins/model-import-3d": 3,
    "plugins/parameter-lock": 1,
}
TOTAL_SUPPRESS_WARNINGS_MAXIMUM = sum(SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE.values())
UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM = 0

SUPPRESS_WARNINGS_RE = re.compile(r"@(?:java\.lang\.)?SuppressWarnings\b")


@dataclass(frozen=True)
class SuppressionFinding:
    path: str
    line: int
    has_rationale: bool
    snippet: str


def mask_java_source(text: str) -> tuple[str, list[tuple[int, int, str]]]:
    """Masks string literals, char literals, text blocks, and comments to spaces,
    preserving exact character offsets and line numbers.

    Returns ``(masked_text, comments)`` where each comment is ``(start, end, raw)``.
    """
    n = len(text)
    out = list(text)
    comments: list[tuple[int, int, str]] = []
    i = 0
    while i < n:
        c = text[i]
        # Text block: """
        if c == '"' and i + 2 < n and text[i + 1] == '"' and text[i + 2] == '"':
            start = i
            i += 3
            while i + 2 < n:
                if (
                    text[i] == '"'
                    and text[i + 1] == '"'
                    and text[i + 2] == '"'
                    and text[i - 1] != "\\"
                ):
                    break
                i += 1
            i = min(n, i + 3)
            for k in range(start, i):
                if text[k] != "\n":
                    out[k] = " "
        # Regular string literal: "..."
        elif c == '"':
            start = i
            i += 1
            while i < n and text[i] != '"':
                if text[i] == "\\":
                    i += 1
                i += 1
            i = min(n, i + 1)
            for k in range(start, i):
                if text[k] != "\n":
                    out[k] = " "
        # Char literal: '...'
        elif c == "'":
            start = i
            i += 1
            while i < n and text[i] != "'":
                if text[i] == "\\":
                    i += 1
                i += 1
            i = min(n, i + 1)
            for k in range(start, i):
                if text[k] != "\n":
                    out[k] = " "
        # Line comment: //
        elif c == "/" and i + 1 < n and text[i + 1] == "/":
            start = i
            end = text.find("\n", i)
            if end == -1:
                end = n
            comments.append((start, end, text[start:end]))
            for k in range(start, end):
                out[k] = " "
            i = end
        # Block comment: /* ... */
        elif c == "/" and i + 1 < n and text[i + 1] == "*":
            start = i
            end = text.find("*/", i + 2)
            if end == -1:
                end = n
            else:
                end += 2
            comments.append((start, end, text[start:end]))
            for k in range(start, end):
                if text[k] != "\n":
                    out[k] = " "
            i = end
        else:
            i += 1
    return "".join(out), comments


def _comment_has_rationale_text(raw_comment: str) -> bool:
    """Returns True if a comment is a non-Javadoc comment with meaningful text."""
    if raw_comment.startswith("/**") and not raw_comment.startswith("/***"):
        return False
    if raw_comment.startswith("//"):
        body = raw_comment[2:].strip()
    elif raw_comment.startswith("/*"):
        body = raw_comment[2:]
        if body.endswith("*/"):
            body = body[:-2]
        body = re.sub(r"(?m)^\s*\*\s?", "", body).strip()
    else:
        return False
    return bool(re.search(r"[A-Za-z0-9]", body))


def _annotation_end_offset(masked_text: str, match_end: int) -> int:
    """Finds the end offset of a @SuppressWarnings(...) annotation if it has arguments."""
    n = len(masked_text)
    i = match_end
    while i < n and masked_text[i].isspace():
        i += 1
    if i >= n or masked_text[i] != "(":
        return match_end
    depth = 0
    while i < n:
        if masked_text[i] == "(":
            depth += 1
        elif masked_text[i] == ")":
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return match_end


def _line_starts(text: str) -> list[int]:
    """Returns sorted 0-based start offsets for every line in ``text``."""
    starts = [0]
    pos = text.find("\n")
    while pos != -1:
        starts.append(pos + 1)
        pos = text.find("\n", pos + 1)
    return starts


def scan_java_text(relative_path: str, text: str) -> list[SuppressionFinding]:
    """Scans a single Java file's text for @SuppressWarnings annotations."""
    if "SuppressWarnings" not in text:
        return []
    masked, comments = mask_java_source(text)
    if not SUPPRESS_WARNINGS_RE.search(masked):
        return []
    lines = text.splitlines()
    masked_lines = masked.splitlines()
    starts = _line_starts(text)

    # Map 1-based line numbers to whether a non-Javadoc rationale comment covers that line.
    rationale_lines: set[int] = set()
    for c_start, c_end, raw in comments:
        if not _comment_has_rationale_text(raw):
            continue
        start_line = bisect_right(starts, c_start)
        end_line = bisect_right(starts, max(c_start, c_end - 1))
        for ln in range(start_line, end_line + 1):
            rationale_lines.add(ln)

    findings: list[SuppressionFinding] = []
    for match in SUPPRESS_WARNINGS_RE.finditer(masked):
        start_line = bisect_right(starts, match.start())
        end_offset = _annotation_end_offset(masked, match.end())
        end_line = bisect_right(starts, max(match.start(), end_offset - 1))

        # Check same line(s) spanned by the annotation, or the immediately preceding line.
        has_rationale = any(ln in rationale_lines for ln in range(start_line, end_line + 1))
        if not has_rationale and start_line > 1:
            # Walk up across immediately preceding lines that are pure comments or annotations
            # (stopping at blank lines or executable code).
            prev = start_line - 1
            while prev >= 1:
                if prev in rationale_lines:
                    has_rationale = True
                    break
                stripped_masked = masked_lines[prev - 1].strip()
                if stripped_masked.startswith("@"):
                    prev -= 1
                    continue
                break

        snippet = lines[start_line - 1].strip() if 1 <= start_line <= len(lines) else ""
        findings.append(
            SuppressionFinding(
                path=relative_path,
                line=start_line,
                has_rationale=has_rationale,
                snippet=snippet,
            )
        )
    return findings


def module_for_path(relative_path: str) -> str:
    """Classifies a repository-relative Java path into its owning ratchet module bucket."""
    for root_prefix, module_name in CORE_ROOT_TO_MODULE.items():
        if relative_path.startswith(root_prefix + "/"):
            return module_name
    if relative_path.startswith(f"{PLUGIN_ROOT}/"):
        parts = relative_path.split("/")
        if len(parts) >= 3 and parts[1] == "shared":
            return f"plugins/shared/{parts[2]}"
        if len(parts) >= 2:
            return f"plugins/{parts[1]}"
    return "other"


def scan_repository(repo_root: Path) -> list[SuppressionFinding]:
    """Scans all production Java roots (core, runtime tooling, and plugins/**) under ``repo_root``."""
    findings: list[SuppressionFinding] = []
    for rel_root in CORE_PRODUCTION_ROOTS:
        root_dir = repo_root / rel_root
        if not root_dir.is_dir():
            continue
        for java_file in sorted(root_dir.rglob("*.java")):
            rel_path = java_file.relative_to(repo_root).as_posix()
            text = java_file.read_text(encoding="utf-8")
            findings.extend(scan_java_text(rel_path, text))
    for java_file in iter_plugin_main_java_files(repo_root):
        rel_path = java_file.relative_to(repo_root).as_posix()
        text = java_file.read_text(encoding="utf-8")
        findings.extend(scan_java_text(rel_path, text))
    return findings


def evaluate_ratchet(
    findings: list[SuppressionFinding],
    total_maximum: int | None = None,
    undocumented_maximum: int = UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM,
    module_maximums: dict[str, int] | None = None,
) -> tuple[int, list[str]]:
    """Evaluates per-module (or legacy scalar total) and undocumented suppression ceilings."""
    total = len(findings)
    undocumented = [f for f in findings if not f.has_rationale]
    undoc_count = len(undocumented)
    messages: list[str] = []
    failed = False
    lowered = False

    if total_maximum is not None:
        if total > total_maximum:
            failed = True
            added = total - total_maximum
            messages.append(
                f"FAIL: {added} new @SuppressWarnings annotation(s): "
                f"{total} total exceeds the recorded maximum of {total_maximum}"
            )
    else:
        ceilings = (
            module_maximums if module_maximums is not None else SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE
        )
        by_module: dict[str, list[SuppressionFinding]] = {mod: [] for mod in ceilings}
        for finding in findings:
            mod = module_for_path(finding.path)
            by_module.setdefault(mod, []).append(finding)

        for mod in sorted(by_module):
            mod_findings = by_module[mod]
            ceiling = ceilings.get(mod, 0)
            if len(mod_findings) > ceiling:
                failed = True
                added = len(mod_findings) - ceiling
                messages.append(
                    f"FAIL: {added} new @SuppressWarnings annotation(s) in {mod}: "
                    f"{len(mod_findings)} exceeds the recorded maximum of {ceiling}"
                )
                for finding in mod_findings[:10]:
                    messages.append(f"  {finding.path}:{finding.line}: {finding.snippet}")
            elif len(mod_findings) < ceiling:
                lowered = True
                messages.append(
                    f"FAIL: @SuppressWarnings count in {mod} is down to {len(mod_findings)}; "
                    f"lower SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE[{mod!r}] to {len(mod_findings)} "
                    "so the ratchet keeps holding"
                )

    if undoc_count > undocumented_maximum:
        failed = True
        added = undoc_count - undocumented_maximum
        messages.append(
            f"FAIL: {added} new undocumented @SuppressWarnings annotation(s) without an inline rationale: "
            f"{undoc_count} undocumented exceeds the recorded maximum of {undocumented_maximum}"
        )
        for finding in undocumented[:20]:
            messages.append(f"  {finding.path}:{finding.line}: {finding.snippet}")

    if failed:
        return 1, messages

    if total_maximum is not None and total < total_maximum:
        lowered = True
        messages.append(
            f"FAIL: total @SuppressWarnings count is down to {total}; lower "
            f"TOTAL_SUPPRESS_WARNINGS_MAXIMUM to {total} so the ratchet keeps holding"
        )
    if undoc_count < undocumented_maximum:
        lowered = True
        messages.append(
            f"FAIL: undocumented @SuppressWarnings count is down to {undoc_count}; lower "
            f"UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM to {undoc_count} so the ratchet keeps holding"
        )

    if lowered:
        return 1, messages

    messages.append(
        f"PASS: @SuppressWarnings ratchet holding at total={total}, "
        f"undocumented={undoc_count} (documented={total - undoc_count})"
    )
    return 0, messages


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "repo_root",
        nargs="?",
        default=str(Path(__file__).resolve().parents[2]),
        help="Repository root directory (defaults to this script's repository).",
    )
    parser.add_argument(
        "--ratchet",
        action="store_true",
        help="Enforce recorded total and undocumented @SuppressWarnings ceilings.",
    )
    parser.add_argument(
        "--report",
        action="store_true",
        help="Print counts and per-root summary without failing.",
    )
    parser.add_argument(
        "--total-maximum",
        type=int,
        default=None,
        help="Override scalar total ceiling instead of per-module ceilings (for tests).",
    )
    parser.add_argument(
        "--module-maximums",
        type=str,
        default=None,
        help="JSON object overriding per-module ceilings (for tests).",
    )
    parser.add_argument(
        "--undocumented-maximum",
        type=int,
        default=UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM,
        help="Override UNDOCUMENTED_SUPPRESS_WARNINGS_MAXIMUM (for tests).",
    )
    args = parser.parse_args(argv)

    repo_root = Path(args.repo_root).resolve()
    findings = scan_repository(repo_root)
    undocumented = [f for f in findings if not f.has_rationale]

    if args.report:
        print(f"total: {len(findings)}")
        print(f"documented: {len(findings) - len(undocumented)}")
        print(f"undocumented: {len(undocumented)}")
        by_module: dict[str, list[SuppressionFinding]] = {}
        for f in findings:
            by_module.setdefault(module_for_path(f.path), []).append(f)
        ordered_modules = list(CORE_ROOT_TO_MODULE.values())
        plugin_modules = sorted(
            {
                mod
                for mod in (*SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE, *by_module)
                if mod.startswith("plugins/")
            }
        )
        for mod in (*ordered_modules, *plugin_modules):
            items = by_module.get(mod, [])
            undoc = sum(1 for item in items if not item.has_rationale)
            ceiling = SUPPRESS_WARNINGS_MAXIMUM_BY_MODULE.get(mod, 0)
            print(f"  {mod}: total={len(items)}/{ceiling}, undocumented={undoc}")
        return 0

    if args.ratchet:
        module_maximums: dict[str, int] | None = None
        if args.module_maximums:
            try:
                parsed = json.loads(args.module_maximums)
                if not isinstance(parsed, dict):
                    raise ValueError("must be a JSON object")
                module_maximums = {str(mod): int(val) for mod, val in parsed.items()}
            except (ValueError, TypeError, json.JSONDecodeError) as error:
                print(f"FAIL: invalid --module-maximums: {error}", file=sys.stderr)
                return 2
        code, messages = evaluate_ratchet(
            findings,
            total_maximum=args.total_maximum,
            undocumented_maximum=args.undocumented_maximum,
            module_maximums=module_maximums,
        )
        for msg in messages:
            print(msg)
        return code

    if undocumented:
        for finding in undocumented:
            print(f"FAIL: {finding.path}:{finding.line}: missing rationale: {finding.snippet}")
        print(
            f"\n{len(undocumented)} undocumented @SuppressWarnings finding(s) out of {len(findings)} total"
        )
        return 1

    print(f"PASS: all {len(findings)} @SuppressWarnings annotation(s) carry inline rationales")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
