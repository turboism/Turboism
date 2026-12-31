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


def strip_java_comments(text: str) -> str:
    """Blank out Java ``//`` and ``/* ... */`` comments while preserving literals, offsets, and newlines."""
    out = list(text)
    i, n = 0, len(text)
    in_string = in_char = in_textblock = False
    while i < n:
        c = text[i]
        if in_string:
            if c == "\\":
                i += 2
                continue
            if c == '"':
                in_string = False
        elif in_char:
            if c == "\\":
                i += 2
                continue
            if c == "'":
                in_char = False
        elif in_textblock:
            if text.startswith('"""', i):
                in_textblock = False
                i += 2
        elif c == '"':
            if text.startswith('"""', i):
                in_textblock = True
                i += 2
            else:
                in_string = True
        elif c == "'":
            in_char = True
        elif c == "/" and i + 1 < n and text[i + 1] == "/":
            j = i
            while j < n and text[j] != "\n":
                out[j] = " "
                j += 1
            i = j
            continue
        elif c == "/" and i + 1 < n and text[i + 1] == "*":
            j = i
            while j + 1 < n and text[j : j + 2] != "*/":
                if text[j] != "\n":
                    out[j] = " "
                j += 1
            end = min(j + 2, n)
            for k in range(j, end):
                if text[k] != "\n":
                    out[k] = " "
            i = end
            continue
        i += 1
    return "".join(out)


def strip_java_comments_and_strings(source: str) -> str:
    """Blank out ``//`` and ``/* */`` comments plus string/text-block/char literals, preserving newlines."""
    output: list[str] = []
    state = "code"
    escaped = False
    index = 0
    length = len(source)
    while index < length:
        character = source[index]
        if state == "code":
            if source.startswith("//", index):
                output.append(" ")
                state = "line"
                index += 2
            elif source.startswith("/*", index):
                output.append(" ")
                state = "block"
                index += 2
            elif source.startswith('"""', index):
                output.append(" ")
                state = "text_block"
                escaped = False
                index += 3
            elif character == '"':
                output.append(" ")
                state = "string"
                escaped = False
                index += 1
            elif character == "'":
                output.append(" ")
                state = "char"
                escaped = False
                index += 1
            else:
                output.append(character)
                index += 1
        elif state == "line":
            if character == "\n":
                output.append("\n")
                state = "code"
            index += 1
        elif state == "block":
            if source.startswith("*/", index):
                output.append(" ")
                state = "code"
                index += 2
            else:
                if character == "\n":
                    output.append("\n")
                index += 1
        elif state == "text_block":
            if character == "\\" and not escaped:
                escaped = True
                index += 1
            elif escaped:
                if character == "\n":
                    output.append("\n")
                escaped = False
                index += 1
            elif source.startswith('"""', index):
                output.append(" ")
                state = "code"
                index += 3
            else:
                if character == "\n":
                    output.append("\n")
                index += 1
        else:
            closing = '"' if state == "string" else "'"
            if character == "\\" and not escaped:
                escaped = True
                index += 1
            elif escaped:
                if character == "\n":
                    output.append("\n")
                escaped = False
                index += 1
            elif character == closing:
                output.append(" ")
                state = "code"
                index += 1
            elif character == "\n":
                output.append("\n")
                state = "code"
                index += 1
            else:
                index += 1
    return "".join(output)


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
