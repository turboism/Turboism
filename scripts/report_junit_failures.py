#!/usr/bin/env python3
"""Parse Gradle JUnit XML reports, emit GitHub Actions ::error annotations, and write step summary."""

from __future__ import annotations

import argparse
import os
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

DEFAULT_GLOB = "**/test-results/*/TEST-*.xml"
MAX_ANNOTATIONS = 50
MAX_SUMMARY_CASES = 50
MAX_DETAIL_CHARS = 2_000
MAX_ANNOTATION_CHARS = 500


@dataclass(frozen=True)
class JUnitFailure:
    """Single failed or errored JUnit test case."""

    module: str
    classname: str
    name: str
    kind: str
    failure_type: str
    message: str
    details: str
    report_path: str

    @property
    def full_name(self) -> str:
        """Return qualified test identifier."""
        if self.classname:
            return f"{self.classname}.{self.name}"
        return self.name


def infer_module(xml_path: Path, root: Path) -> str:
    """Infer Gradle module label from a JUnit XML path relative to the repository root."""
    try:
        rel = xml_path.resolve().relative_to(root.resolve())
    except ValueError:
        rel = xml_path
    parts = rel.parts
    if "build" in parts:
        build_index = parts.index("build")
        if (
            build_index == 0
            and len(parts) >= 4
            and parts[1] == "worktree"
            and "test-results" in parts
        ):
            tr_index = parts.index("test-results")
            if tr_index > 3:
                return ":" + ":".join(parts[3:tr_index])
            return ":"
        if build_index == 0:
            return ":"
        return ":" + ":".join(parts[:build_index])
    return rel.parent.as_posix() or "."


def parse_junit_xml(xml_path: Path, root: Path) -> tuple[list[JUnitFailure], str | None]:
    """Parse one JUnit XML file and return its failures plus an optional parse error message."""
    try:
        rel_path = xml_path.resolve().relative_to(root.resolve()).as_posix()
    except ValueError:
        rel_path = xml_path.as_posix()
    try:
        tree = ET.parse(xml_path)
    except (ET.ParseError, OSError) as exc:
        return [], f"Could not parse JUnit report {rel_path}: {exc}"

    xml_root = tree.getroot()
    suites = [xml_root] if xml_root.tag == "testsuite" else list(xml_root.findall(".//testsuite"))
    module = infer_module(xml_path, root)
    failures: list[JUnitFailure] = []

    for suite in suites:
        suite_name = (suite.attrib.get("name") or "").strip()
        for testcase in suite.findall("testcase"):
            classname = (testcase.attrib.get("classname") or suite_name).strip()
            name = (testcase.attrib.get("name") or "<unknown>").strip()
            for tag in ("failure", "error"):
                for elem in testcase.findall(tag):
                    failure_type = (elem.attrib.get("type") or "").strip()
                    message = (elem.attrib.get("message") or "").strip()
                    details = (elem.text or "").strip()
                    if not message and details:
                        message = details.splitlines()[0].strip()
                    failures.append(
                        JUnitFailure(
                            module=module,
                            classname=classname,
                            name=name,
                            kind=tag,
                            failure_type=failure_type,
                            message=message,
                            details=details,
                            report_path=rel_path,
                        )
                    )
    return failures, None


def collect_failures(
    root: Path,
    pattern: str = DEFAULT_GLOB,
) -> tuple[list[Path], list[JUnitFailure], list[str]]:
    """Scan JUnit XML files under root and collect all test failures and parse warnings."""
    xml_files = sorted(path for path in root.glob(pattern) if path.is_file())
    failures: list[JUnitFailure] = []
    warnings: list[str] = []
    for xml_path in xml_files:
        file_failures, warning = parse_junit_xml(xml_path, root)
        failures.extend(file_failures)
        if warning is not None:
            warnings.append(warning)
    failures.sort(key=lambda item: (item.module, item.classname, item.name, item.kind))
    return xml_files, failures, warnings


def _escape_command_data(value: str) -> str:
    """Escape message body for GitHub Actions workflow commands."""
    return value.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def _escape_command_property(value: str) -> str:
    """Escape property value (e.g. title) for GitHub Actions workflow commands."""
    return _escape_command_data(value).replace(":", "%3A").replace(",", "%2C")


def _truncate(text: str, max_chars: int) -> str:
    """Truncate text cleanly to max_chars."""
    if len(text) <= max_chars:
        return text
    return text[: max_chars - 3].rstrip() + "..."


def format_annotations(
    failures: list[JUnitFailure],
    max_annotations: int = MAX_ANNOTATIONS,
) -> list[str]:
    """Format GitHub Actions ::error workflow command lines for failed test cases."""
    lines: list[str] = []
    for item in failures[:max_annotations]:
        title = f"{item.module} {item.full_name}"
        summary_parts: list[str] = []
        if item.failure_type:
            summary_parts.append(item.failure_type)
        if item.message:
            summary_parts.append(item.message)
        elif item.details:
            summary_parts.append(item.details.splitlines()[0].strip())
        else:
            summary_parts.append(f"Test {item.kind} without message")
        body = _truncate(": ".join(summary_parts), MAX_ANNOTATION_CHARS)
        lines.append(
            f"::error title={_escape_command_property(title)}::{_escape_command_data(body)}"
        )
    if len(failures) > max_annotations:
        omitted = len(failures) - max_annotations
        lines.append(
            "::warning title=JUnit%20failure%20annotations%20truncated::"
            f"{omitted} additional failing test(s) omitted from annotations; see Job Summary and uploaded JUnit reports."
        )
    return lines


def _escape_md_cell(text: str) -> str:
    """Escape pipe and newline characters for a Markdown table cell."""
    return " ".join(text.splitlines()).replace("|", "\\|").strip()


def format_step_summary(
    xml_count: int,
    failures: list[JUnitFailure],
    warnings: list[str],
    max_cases: int = MAX_SUMMARY_CASES,
) -> str:
    """Render a Markdown summary suitable for GITHUB_STEP_SUMMARY."""
    lines: list[str] = ["## JUnit Test Failure Summary", ""]
    if not failures:
        lines.append(
            f"Scanned **{xml_count}** JUnit XML report(s); no failing `<testcase>` entries were found. "
            "The failure likely occurred during compilation, formatting, or another non-JUnit check."
        )
        if warnings:
            lines.append("")
            lines.append("### Report Parse Warnings")
            for warning in warnings:
                lines.append(f"- `{warning}`")
        lines.append("")
        return "\n".join(lines)

    modules = sorted({item.module for item in failures})
    lines.append(
        f"Detected **{len(failures)}** failing test case(s) across **{len(modules)}** module(s) "
        f"(scanned **{xml_count}** JUnit XML report(s))."
    )
    lines.append("")
    lines.append("| Module | Test | Kind | Message |")
    lines.append("| --- | --- | --- | --- |")
    for item in failures[:max_cases]:
        msg = _truncate(_escape_md_cell(item.message or item.failure_type or "-"), 160)
        lines.append(
            f"| `{_escape_md_cell(item.module)}` | `{_escape_md_cell(item.full_name)}` "
            f"| `{item.kind}` | {msg} |"
        )
    if len(failures) > max_cases:
        lines.append("")
        lines.append(
            f"_Showing first {max_cases} of {len(failures)} failures. Download the uploaded JUnit report artifact for full details._"
        )

    lines.append("")
    lines.append("### Failure Stack Excerpts")
    lines.append("")
    for item in failures[:max_cases]:
        excerpt = _truncate(item.details or item.message or "(no stack trace)", MAX_DETAIL_CHARS)
        lines.append(
            f"<details><summary><code>{item.module}</code> — <code>{item.full_name}</code></summary>"
        )
        lines.append("")
        lines.append("```text")
        lines.append(excerpt)
        lines.append("```")
        lines.append("</details>")
        lines.append("")

    if warnings:
        lines.append("### Report Parse Warnings")
        lines.append("")
        for warning in warnings:
            lines.append(f"- `{warning}`")
        lines.append("")

    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    """CLI entry point."""
    parser = argparse.ArgumentParser(
        description="Scan Gradle JUnit XML reports and publish GitHub Actions annotations and step summary."
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.cwd(),
        help="Repository root directory to scan (defaults to current working directory).",
    )
    parser.add_argument(
        "--glob",
        default=DEFAULT_GLOB,
        help=f"Glob pattern relative to --root (default: {DEFAULT_GLOB}).",
    )
    parser.add_argument(
        "--summary-file",
        type=Path,
        default=None,
        help="Path to append Markdown summary (defaults to $GITHUB_STEP_SUMMARY when set).",
    )
    parser.add_argument(
        "--max-annotations",
        type=int,
        default=MAX_ANNOTATIONS,
        help=f"Maximum ::error annotations to emit (default: {MAX_ANNOTATIONS}).",
    )
    args = parser.parse_args(argv)

    xml_files, failures, warnings = collect_failures(args.root, args.glob)
    for line in format_annotations(failures, max_annotations=args.max_annotations):
        print(line)
    for warning in warnings:
        print(f"::warning title=JUnit%20XML%20parse%20warning::{_escape_command_data(warning)}")

    summary_path: Path | None = args.summary_file
    if summary_path is None:
        env_summary = os.environ.get("GITHUB_STEP_SUMMARY", "").strip()
        if env_summary:
            summary_path = Path(env_summary)

    summary_markdown = format_step_summary(len(xml_files), failures, warnings)
    if summary_path is not None:
        summary_path.parent.mkdir(parents=True, exist_ok=True)
        with summary_path.open("a", encoding="utf-8") as handle:
            handle.write(summary_markdown)
            if not summary_markdown.endswith("\n"):
                handle.write("\n")

    print(
        f"JUnit failure reporter scanned {len(xml_files)} XML report(s) and found {len(failures)} failure(s).",
        file=sys.stderr,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
