"""Lightweight fail-closed KDoc scanner for buildSrc Kotlin sources."""

from __future__ import annotations

import re
from pathlib import Path

from code_quality.common import KDOC_SCAN_ROOTS

_NON_PUBLIC_MODIFIERS = frozenset({"private", "internal", "protected", "override"})

_KOTLIN_DECL_RE = re.compile(
    r"^(?P<modifiers>(?:(?:public|private|internal|protected|open|final|abstract|sealed|"
    r"data|value|enum|annotation|inner|inline|noinline|crossinline|infix|operator|"
    r"suspend|tailrec|external|actual|expect|const|lateinit|override|companion)\s+)*)"
    r"(?P<kind>class|interface|object|fun)\b"
    r"(?:\s*<[^>]+>)?"
    r"\s+(?P<name>[A-Za-z_][A-Za-z0-9_]*)"
)

_KDOC_BLOCK_RE = re.compile(r"/\*\*([\s\S]*?)\*/")


def _kotlin_sources(root: Path, relative: str) -> list[Path]:
    """Return sorted ``*.kt`` files (excluding ``*.gradle.kts``) under ``root / relative``."""
    base = root / relative
    if not base.exists():
        return []
    return sorted(p for p in base.rglob("*.kt") if p.is_file())


def _has_non_empty_kdoc(comment_body: str) -> bool:
    """Return True when a ``/** ... */`` block contains non-whitespace documentation text."""
    for raw_line in comment_body.splitlines():
        cleaned = raw_line.strip().lstrip("*").strip()
        if cleaned:
            return True
    return False


def _strip_leading_annotations(line: str) -> str:
    """Strip inline leading Kotlin annotations such as ``@JvmOverloads`` from a declaration line."""
    rest = line.lstrip()
    while rest.startswith("@"):
        idx = 1
        length = len(rest)
        while idx < length and (rest[idx].isalnum() or rest[idx] in "_.:"):
            idx += 1
        if idx < length and rest[idx] == "(":
            depth = 1
            idx += 1
            in_str = False
            escaped = False
            while idx < length and depth > 0:
                ch = rest[idx]
                if in_str:
                    if escaped:
                        escaped = False
                    elif ch == "\\":
                        escaped = True
                    elif ch == '"':
                        in_str = False
                else:
                    if ch == '"':
                        in_str = True
                    elif ch == "(":
                        depth += 1
                    elif ch == ")":
                        depth -= 1
                idx += 1
        rest = rest[idx:].lstrip()
    return rest


def _has_preceding_kdoc(lines: list[str], decl_index: int) -> bool:
    """Return True if the declaration at ``decl_index`` is immediately preceded by a non-empty KDoc."""
    idx = decl_index - 1
    while idx >= 0:
        stripped = lines[idx].strip()
        if not stripped:
            idx -= 1
            continue
        if stripped.startswith("@"):
            idx -= 1
            continue
        if stripped.endswith("*/"):
            # Walk backward to find the matching opening `/**`.
            block_lines = [stripped]
            start = idx
            while start >= 0 and "/*" not in lines[start]:
                start -= 1
                if start >= 0:
                    block_lines.append(lines[start].strip())
            if start < 0:
                return False
            block_text = "\n".join(reversed(block_lines))
            match = _KDOC_BLOCK_RE.search(block_text)
            if not match:
                return False
            return _has_non_empty_kdoc(match.group(1))
        return False
    return False


def _update_brace_depth_and_comment_state(
    line: str,
    in_block_comment: bool,
) -> tuple[int, bool]:
    """Return ``(net_brace_delta, next_in_block_comment)`` ignoring comments and string literals."""
    delta = 0
    idx = 0
    length = len(line)
    in_string = False
    in_char = False
    escaped = False
    while idx < length:
        ch = line[idx]
        nxt = line[idx + 1] if idx + 1 < length else ""
        if in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                idx += 2
                continue
            idx += 1
            continue
        if in_string:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == '"':
                in_string = False
            idx += 1
            continue
        if in_char:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == "'":
                in_char = False
            idx += 1
            continue
        if ch == "/" and nxt == "/":
            break
        if ch == "/" and nxt == "*":
            in_block_comment = True
            idx += 2
            continue
        if ch == '"':
            in_string = True
            idx += 1
            continue
        if ch == "'":
            in_char = True
            idx += 1
            continue
        if ch == "{":
            delta += 1
        elif ch == "}":
            delta -= 1
        idx += 1
    return delta, in_block_comment


def _kdoc_findings_for_file(display: str, text: str) -> list[str]:
    """Scan a single Kotlin source file for undocumented public types, objects, and functions."""
    findings: list[str] = []
    lines = text.splitlines()
    depth = 0
    in_block_comment = False
    # Stack of (entry_depth, skip_members) for enclosing scopes.
    # Function bodies and private/internal/protected scopes set skip_members=True.
    skip_until_depth: int | None = None

    for idx, raw_line in enumerate(lines):
        line_in_comment = in_block_comment
        delta, next_in_block_comment = _update_brace_depth_and_comment_state(
            raw_line, in_block_comment
        )
        next_depth = depth + delta

        if not line_in_comment and skip_until_depth is None:
            candidate = _strip_leading_annotations(raw_line)
            match = _KOTLIN_DECL_RE.match(candidate)
            if match:
                modifiers = set(match.group("modifiers").split())
                kind = match.group("kind")
                name = match.group("name")
                is_non_public = bool(modifiers & _NON_PUBLIC_MODIFIERS)

                if not is_non_public:
                    if not _has_preceding_kdoc(lines, idx):
                        findings.append(
                            f"undocumented public Kotlin {kind} {name}: {display}:{idx + 1}"
                        )

                # Enter a non-public scope or a function body: do not require KDoc on local/private members.
                if (is_non_public or kind == "fun") and next_depth > depth:
                    skip_until_depth = depth

        depth = next_depth
        in_block_comment = next_in_block_comment
        if skip_until_depth is not None and depth <= skip_until_depth:
            skip_until_depth = None

    return findings


def check_kdoc(root: Path) -> list[str]:
    """Check public classes, interfaces, objects, and functions under ``KDOC_SCAN_ROOTS`` for KDoc."""
    failures: list[str] = []
    for relative in KDOC_SCAN_ROOTS:
        for source in _kotlin_sources(root, relative):
            display = source.relative_to(root).as_posix()
            failures.extend(_kdoc_findings_for_file(display, source.read_text(encoding="utf-8")))
    return failures
