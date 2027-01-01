"""Java source scanning helpers shared by the development gates."""

from __future__ import annotations

import re

_JAVA_NOISE = re.compile(
    r"//[^\n]*|/\*.*?\*/|\"(?:\\.|[^\"\\])*\"|\'(?:\\.|[^\'\\])*\'",
    re.DOTALL,
)

_KOTLIN_COMMENT_OR_STRING = re.compile(
    r'"(?:\\.|[^"\\])*"|/\*[\s\S]*?\*/|//[^\n]*',
)


def strip_java_noise(text: str) -> str:
    """Blank comments and string/char literals while preserving every offset.

    Gates that look for identifiers must not count a name that only appears in a
    comment or a string literal, because such a mention never links the type.
    """

    def _repl(match: re.Match[str]) -> str:
        return "".join("\n" if character == "\n" else " " for character in match.group(0))

    return _JAVA_NOISE.sub(_repl, text)


_NON_NEWLINE = re.compile(r"[^\n]")

_JAVA_COMMENT_TOKEN = re.compile(
    r'"""[\s\S]*?(?:"""|$)'
    r'|"(?:\\[\s\S]|[^"\\])*(?:"|$)'
    r"|'(?:\\[\s\S]|[^'\\])*(?:'|$)"
    r"|//[^\n]*"
    r"|/\*[\s\S]*?(?:\*/|$)",
)

_JAVA_STRIP_ALL_TOKEN = re.compile(
    r"//[^\n]*"
    r"|/\*[\s\S]*?(?P<block_end>\*/|$)"
    r'|"""(?:\\[\s\S]|"(?!"")|[^"\\])*(?P<tb_end>"""|$)'
    r'|"(?:\\[\s\S]|[^"\\\n])*(?P<str_end>"|\n|$)'
    r"|'(?:\\[\s\S]|[^'\\\n])*(?P<chr_end>'|\n|$)",
)

_JAVA_MASK_TOKEN = re.compile(
    r'"""(?:\\[\s\S]|"(?!"")|[^"\\])*(?:"""|$)'
    r'|"(?:\\[\s\S]|[^"\\])*(?:"|$)'
    r"|'(?:\\[\s\S]|[^'\\])*(?:'|$)"
    r"|//[^\n]*"
    r"|/\*[\s\S]*?(?:\*/|$)",
)


def strip_java_comments(text: str) -> str:
    """Blank out Java ``//`` and ``/* ... */`` comments while preserving literals, offsets, and newlines."""

    def _repl(match: re.Match[str]) -> str:
        token = match.group(0)
        if token.startswith("//"):
            return " " * len(token)
        if token.startswith("/*"):
            return _NON_NEWLINE.sub(" ", token)
        return token

    return _JAVA_COMMENT_TOKEN.sub(_repl, text)


def strip_java_comments_and_strings(source: str) -> str:
    """Blank out ``//`` and ``/* */`` comments plus string/text-block/char literals, preserving newlines."""

    def _repl(match: re.Match[str]) -> str:
        token = match.group(0)
        if token.startswith("//"):
            return " "
        newlines = "\n" * token.count("\n")
        if token.startswith("/*"):
            return " " + newlines + (" " if match.group("block_end") == "*/" else "")
        if token.startswith('"""'):
            return " " + newlines + (" " if match.group("tb_end") == '"""' else "")
        if token.startswith('"'):
            return " " + newlines + (" " if match.group("str_end") == '"' else "")
        return " " + newlines + (" " if match.group("chr_end") == "'" else "")

    return _JAVA_STRIP_ALL_TOKEN.sub(_repl, source)


def mask_java_source(text: str) -> tuple[str, list[tuple[int, int, str]]]:
    """Masks string literals, char literals, text blocks, and comments to spaces,
    preserving exact character offsets and line numbers.

    Returns ``(masked_text, comments)`` where each comment is ``(start, end, raw)``.
    """
    comments: list[tuple[int, int, str]] = []

    def _repl(match: re.Match[str]) -> str:
        token = match.group(0)
        if token.startswith("//"):
            comments.append((match.start(), match.end(), token))
            return " " * len(token)
        if token.startswith("/*"):
            comments.append((match.start(), match.end(), token))
            return _NON_NEWLINE.sub(" ", token)
        return _NON_NEWLINE.sub(" ", token)

    return _JAVA_MASK_TOKEN.sub(_repl, text), comments


def strip_kotlin_comments(text: str) -> str:
    """Remove Kotlin ``//`` and ``/* ... */`` comments while preserving quoted string literals."""

    def _replace(match: re.Match[str]) -> str:
        token = match.group(0)
        return token if token.startswith('"') else " "

    return _KOTLIN_COMMENT_OR_STRING.sub(_replace, text)


def strip_inline_comment(value: str) -> str:
    """Remove an unquoted YAML/shell inline ``#`` comment and strip surrounding whitespace."""
    in_single = False
    in_double = False
    for index, ch in enumerate(value):
        if ch == "'" and not in_double:
            in_single = not in_single
        elif ch == '"' and not in_single:
            in_double = not in_double
        elif ch == "#" and not in_single and not in_double:
            if index == 0 or value[index - 1].isspace():
                return value[:index].strip()
    return value.strip()
