#!/usr/bin/env python3
"""Validates local relative Markdown links and images under docs/ and plugins/*/README*.md.

Offline-only by design: external URLs (http://, https://, mailto:, etc.) and pure
intra-page #anchor links are ignored, and no network requests are ever made.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path
from urllib.parse import unquote

_SCRIPTS_DIR = str(Path(__file__).resolve().parents[1])
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.paths import repo_root

FENCE_OPEN_RE = re.compile(r"^[ \t]{0,3}(`{3,}|~{3,})")
INLINE_CODE_RE = re.compile(r"(`+)(?:(?!\1).)*?\1")
# Matches standard Markdown links and images, including nested image-in-link syntax
# such as `[![alt](img.png)](target.md)`.
INLINE_LINK_RE = re.compile(r"!?\[(?:[^\[\]]|\[[^\]]*\])*\]\(([^)\n]+)\)")
REF_LINK_DEF_RE = re.compile(r"^[ \t]{0,3}\[([^\]]+)\]:[ \t]*(\S+)")
CHANGELOG_HEADING_RE = re.compile(r"^## \[([^\]]+)\](?: - (\d{4}-\d{2}-\d{2}))?$")
UNRELEASED_COMPARE_RE = re.compile(r"/compare/v?([^/\s]+)\.\.\.HEAD$")
EXTERNAL_SCHEME_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")


def iter_target_files(root: Path) -> list[Path]:
    """Return sorted Markdown files in docs/ and plugins/*/README*.md."""
    docs_files = sorted(p for p in (root / "docs").rglob("*.md") if p.is_file())
    plugin_readmes = sorted(p for p in (root / "plugins").glob("*/README*.md") if p.is_file())
    return docs_files + plugin_readmes


def _extract_destination(raw: str) -> str:
    """Strip optional angle brackets and link titles from a Markdown link destination."""
    cleaned = raw.strip()
    if not cleaned:
        return ""
    if cleaned.startswith("<"):
        end = cleaned.find(">")
        if end != -1:
            return cleaned[1:end].strip()
    return cleaned.split()[0]


def _is_relative_local_target(destination: str) -> bool:
    if not destination or destination.startswith("#"):
        return False
    return not EXTERNAL_SCHEME_RE.match(destination)


def extract_relative_links(text: str) -> list[tuple[int, str]]:
    """Return (1-based line number, raw destination) for relative links outside code blocks."""
    results: list[tuple[int, str]] = []
    fence_char: str | None = None
    fence_len = 0

    for lineno, line in enumerate(text.splitlines(), 1):
        fence_match = FENCE_OPEN_RE.match(line)
        if fence_match:
            marker = fence_match.group(1)
            if fence_char is None:
                fence_char = marker[0]
                fence_len = len(marker)
                continue
            if (
                marker[0] == fence_char
                and len(marker) >= fence_len
                and not line[fence_match.end() :].strip()
            ):
                fence_char = None
                fence_len = 0
                continue
        if fence_char is not None:
            continue

        ref_match = REF_LINK_DEF_RE.match(line)
        if ref_match:
            dest = _extract_destination(ref_match.group(2))
            if _is_relative_local_target(dest):
                results.append((lineno, dest))
            continue

        stripped = INLINE_CODE_RE.sub("", line)
        # Also catch inner image destinations inside nested `[![alt](img)](link)` by
        # scanning the text iteratively when needed.
        for match in INLINE_LINK_RE.finditer(stripped):
            full_match = match.group(0)
            dest = _extract_destination(match.group(1))
            if _is_relative_local_target(dest):
                results.append((lineno, dest))
            if full_match.startswith("[!["):
                inner_start = full_match.find("](")
                if inner_start != -1:
                    inner_end = full_match.find(")", inner_start + 2)
                    if inner_end != -1:
                        inner_dest = _extract_destination(full_match[inner_start + 2 : inner_end])
                        if _is_relative_local_target(inner_dest):
                            results.append((lineno, inner_dest))

    return results


def is_localized_changelog(path: Path, root: Path) -> bool:
    """Return True for docs/*/CHANGELOG.md files."""
    rel_parts = path.relative_to(root).parts
    return len(rel_parts) == 3 and rel_parts[0] == "docs" and rel_parts[2] == "CHANGELOG.md"


def check_changelog_references(text: str, rel_file: str) -> list[str]:
    """Validate that every ## [<label>] heading in a CHANGELOG has a matching ref link
    and that [Unreleased]: compares against the latest released version heading.
    """
    headings: list[tuple[int, str]] = []
    ref_defs: dict[str, tuple[int, str]] = {}
    fence_char: str | None = None
    fence_len = 0

    for lineno, line in enumerate(text.splitlines(), 1):
        fence_match = FENCE_OPEN_RE.match(line)
        if fence_match:
            marker = fence_match.group(1)
            if fence_char is None:
                fence_char = marker[0]
                fence_len = len(marker)
                continue
            if (
                marker[0] == fence_char
                and len(marker) >= fence_len
                and not line[fence_match.end() :].strip()
            ):
                fence_char = None
                fence_len = 0
                continue
        if fence_char is not None:
            continue

        heading_match = CHANGELOG_HEADING_RE.match(line.rstrip())
        if heading_match:
            headings.append((lineno, heading_match.group(1)))
            continue

        ref_match = REF_LINK_DEF_RE.match(line)
        if ref_match:
            label = ref_match.group(1)
            dest = _extract_destination(ref_match.group(2))
            if label not in ref_defs:
                ref_defs[label] = (lineno, dest)

    errors: list[str] = []
    for lineno, label in headings:
        if label not in ref_defs:
            errors.append(
                f"{rel_file}:{lineno}: missing reference link definition for heading '[{label}]'"
            )

    unreleased_index = next(
        (idx for idx, (_, label) in enumerate(headings) if label == "Unreleased"),
        None,
    )
    if (
        unreleased_index is not None
        and unreleased_index + 1 < len(headings)
        and "Unreleased" in ref_defs
    ):
        latest_version = headings[unreleased_index + 1][1]
        unreleased_lineno, unreleased_dest = ref_defs["Unreleased"]
        compare_match = UNRELEASED_COMPARE_RE.search(unreleased_dest)
        if not compare_match:
            errors.append(
                f"{rel_file}:{unreleased_lineno}: [Unreleased] reference link {unreleased_dest!r}"
                f" does not compare against latest version 'v{latest_version}'"
            )
        elif compare_match.group(1) != latest_version:
            errors.append(
                f"{rel_file}:{unreleased_lineno}: [Unreleased] compare base"
                f" 'v{compare_match.group(1)}' does not match latest version 'v{latest_version}'"
            )

    return errors


def check_file(path: Path, root: Path) -> list[str]:
    """Validate all relative local links in a single Markdown file."""
    text = path.read_text(encoding="utf-8", errors="strict")
    rel_file = path.relative_to(root).as_posix()
    errors: list[str] = []
    for lineno, destination in extract_relative_links(text):
        path_part = destination.split("#", 1)[0].split("?", 1)[0]
        if not path_part:
            continue
        decoded = unquote(path_part)
        if decoded.startswith("/"):
            target = (root / decoded.lstrip("/")).resolve()
        else:
            target = (path.parent / decoded).resolve()
        if not target.exists():
            errors.append(f"{rel_file}:{lineno}: broken relative link {destination!r}")
    if is_localized_changelog(path, root):
        errors.extend(check_changelog_references(text, rel_file))
    return errors


def check_repo(root: Path) -> tuple[int, list[str]]:
    """Scan all target Markdown files under root and return (file_count, errors)."""
    files = iter_target_files(root)
    errors: list[str] = []
    for path in files:
        errors.extend(check_file(path, root))
    return len(files), errors


def main() -> int:
    root = repo_root()
    file_count, errors = check_repo(root)
    if errors:
        print(
            f"Markdown relative link check failed ({len(errors)} broken link(s)):", file=sys.stderr
        )
        for error in errors:
            print(f"- {error}", file=sys.stderr)
        return 1
    print(f"PASS: {file_count} Markdown files have 0 broken relative links")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
