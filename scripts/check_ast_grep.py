#!/usr/bin/env python3
"""Fail-closed ast-grep rule tests, production scans, and inline-ignore ratchet."""

from __future__ import annotations

import json
import re
import shutil
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.plugin_sources import iter_plugin_main_java_files

AST_GREP_CONFIG = "tooling/ast-grep/sgconfig.yml"
IGNORE_ALLOWLIST_PATH = "tooling/ast-grep/ignore-allowlist.json"
STRING_ALIAS_DISPATCH_RATCHET_PATH = "tooling/ast-grep/runtime-string-alias-dispatch-ratchet.json"
RUNTIME_MAIN_JAVA_ROOT = "runtime/src/main/java"
_STRING_ALIAS_OPS = (
    r"(?:invoke|invokeStatic|readField|writeField|readStaticField"
    r"|isInstance|isExactInstance|construct|newInstance)"
)
STRING_ALIAS_DISPATCH_RE = re.compile(
    r"\b[A-Za-z0-9_]*[Rr]esolver\s*\.\s*" + _STRING_ALIAS_OPS + r"\s*\("
)
WRAPPER_STRING_ALIAS_DISPATCH_RE = re.compile(
    r"\b(?:[a-z][A-Za-z0-9_]*(?:CallSites|Handles)|callSites|handles|dynamic|constructors)"
    r"(?:\s*\(\s*\))?\s*\.\s*" + _STRING_ALIAS_OPS + r"\s*\("
)
VERSION_LINE = re.compile(r"^(?:ast-grep|sg)\s+\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$", re.IGNORECASE)
IGNORE_TOKEN_RE = re.compile(r"\bast-grep-ignore\b")
IGNORE_DIRECTIVE_RE = re.compile(
    r"\bast-grep-ignore[ \t]*:[ \t]*([A-Za-z0-9_.-]+(?:[ \t]*,[ \t]*[A-Za-z0-9_.-]+)*)[ \t]*\(([^)]*)\)"
)
CORE_STATIC_JAVA_ROOTS = (
    "sdk/src/main/java",
    "bootstrap/src/main/java",
    "runtime/src/main/java",
)


def valid_binary(executable: str) -> bool:
    """True when `executable` reports a valid ast-grep CLI version line.

    The probe matches version lines individually instead of comparing the whole
    output: package managers may prepend install warnings on stderr (npm blocks
    lifecycle scripts by default), and unrelated binaries (such as the Unix `sg`
    group command) must not satisfy the gate.
    """
    result = subprocess.run([executable, "--version"], capture_output=True, text=True, check=False)
    if result.returncode != 0:
        return False
    for line in (result.stdout + "\n" + result.stderr).splitlines():
        if VERSION_LINE.match(line.strip()):
            return True
    return False


def binary() -> str:
    for candidate in ("ast-grep", "sg"):
        executable = shutil.which(candidate)
        if executable is not None and valid_binary(executable):
            return executable
    sys.exit("checkArchitectureRules: ast-grep is required; install npm i -g @ast-grep/cli")


def _iter_production_java_files(root: Path) -> list[Path]:
    files: set[Path] = set()
    for rel in CORE_STATIC_JAVA_ROOTS:
        base = root / rel
        if base.is_dir():
            files.update(base.rglob("*.java"))
    core_dir = root / "core"
    if core_dir.is_dir():
        for child in sorted(core_dir.iterdir()):
            java_root = child / "src" / "main" / "java"
            if java_root.is_dir():
                files.update(java_root.rglob("*.java"))
    files.update(iter_plugin_main_java_files(root))
    return sorted(files, key=lambda path: path.relative_to(root).as_posix())


def _extract_java_comments(source: str) -> list[tuple[int, str]]:
    """Return `(start_line, comment_text)` for `//` and `/* ... */` comments, ignoring literals."""
    comments: list[tuple[int, str]] = []
    index = 0
    length = len(source)
    line = 1
    while index < length:
        ch = source[index]
        if ch == "\n":
            line += 1
            index += 1
        elif source.startswith("//", index):
            start_line = line
            end = source.find("\n", index)
            if end == -1:
                end = length
            comments.append((start_line, source[index:end]))
            index = end
        elif source.startswith("/*", index):
            start_line = line
            end = source.find("*/", index + 2)
            if end == -1:
                text = source[index:]
                comments.append((start_line, text))
                line += text.count("\n")
                index = length
            else:
                text = source[index : end + 2]
                comments.append((start_line, text))
                line += text.count("\n")
                index = end + 2
        elif source.startswith('"""', index):
            index += 3
            while index < length:
                if source[index] == "\\" and index + 1 < length:
                    if source[index + 1] == "\n":
                        line += 1
                    index += 2
                elif source.startswith('"""', index):
                    index += 3
                    break
                else:
                    if source[index] == "\n":
                        line += 1
                    index += 1
        elif ch in ('"', "'"):
            quote = ch
            index += 1
            while index < length:
                c = source[index]
                if c == "\\" and index + 1 < length:
                    if source[index + 1] == "\n":
                        line += 1
                    index += 2
                elif c == quote:
                    index += 1
                    break
                elif c == "\n":
                    line += 1
                    index += 1
                    break
                else:
                    index += 1
        else:
            index += 1
    return comments


def _load_ignore_allowlist(root: Path) -> tuple[dict[tuple[str, str], int], list[str]]:
    manifest_path = root / IGNORE_ALLOWLIST_PATH
    if not manifest_path.is_file():
        return {}, [f"missing ast-grep ignore ratchet manifest: {IGNORE_ALLOWLIST_PATH}"]
    try:
        payload = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return {}, [f"invalid ast-grep ignore ratchet manifest {IGNORE_ALLOWLIST_PATH}: {error}"]
    if not isinstance(payload, dict) or payload.get("schemaVersion") != 1:
        return {}, [f"{IGNORE_ALLOWLIST_PATH}: schemaVersion must be 1"]
    entries = payload.get("entries")
    if not isinstance(entries, list):
        return {}, [f"{IGNORE_ALLOWLIST_PATH}: entries must be a list"]

    allowed: dict[tuple[str, str], int] = {}
    errors: list[str] = []
    for idx, entry in enumerate(entries):
        if not isinstance(entry, dict):
            errors.append(f"{IGNORE_ALLOWLIST_PATH}: entries[{idx}] must be an object")
            continue
        rel_file = entry.get("file")
        rule = entry.get("rule")
        count = entry.get("count")
        rationale = entry.get("rationale")
        if not isinstance(rel_file, str) or not rel_file.strip():
            errors.append(
                f"{IGNORE_ALLOWLIST_PATH}: entries[{idx}].file must be a non-empty string"
            )
            continue
        if not isinstance(rule, str) or not rule.strip():
            errors.append(
                f"{IGNORE_ALLOWLIST_PATH}: entries[{idx}].rule must be a non-empty string"
            )
            continue
        if not isinstance(count, int) or isinstance(count, bool) or count < 1:
            errors.append(f"{IGNORE_ALLOWLIST_PATH}: entries[{idx}].count must be an integer >= 1")
            continue
        if not isinstance(rationale, str) or not rationale.strip():
            errors.append(
                f"{IGNORE_ALLOWLIST_PATH}: entries[{idx}].rationale must be a non-empty string"
            )
            continue
        key = (rel_file.strip(), rule.strip())
        if key in allowed:
            errors.append(f"{IGNORE_ALLOWLIST_PATH}: duplicate entry for {key[0]} [{key[1]}]")
            continue
        allowed[key] = count
    return allowed, errors


def check_ignore_ratchet(root: Path = ROOT) -> list[str]:
    """Verify inline `ast-grep-ignore` directives match the versioned ratchet manifest."""
    allowed, errors = _load_ignore_allowlist(root)
    if errors:
        return errors

    observed: Counter[tuple[str, str]] = Counter()
    for java_file in _iter_production_java_files(root):
        text = java_file.read_text(encoding="utf-8")
        if "ast-grep-ignore" not in text:
            continue
        relative = java_file.relative_to(root).as_posix()
        for start_line, comment in _extract_java_comments(text):
            last_end = 0
            for token_match in IGNORE_TOKEN_RE.finditer(comment):
                if token_match.start() < last_end:
                    continue
                directive_line = start_line + comment.count("\n", 0, token_match.start())
                match = IGNORE_DIRECTIVE_RE.match(comment, token_match.start())
                if match is None:
                    errors.append(
                        f"malformed ast-grep-ignore directive (must specify rule ID and "
                        f"parenthesized rationale): {relative}:{directive_line}"
                    )
                    continue
                last_end = match.end()
                rationale = match.group(2).strip()
                if not rationale:
                    errors.append(
                        f"ast-grep-ignore directive requires a non-empty parenthesized rationale: "
                        f"{relative}:{directive_line}"
                    )
                    continue
                for rule_id in (part.strip() for part in match.group(1).split(",") if part.strip()):
                    observed[(relative, rule_id)] += 1

    all_keys = sorted(set(observed) | set(allowed))
    for key in all_keys:
        rel_file, rule_id = key
        actual = observed.get(key, 0)
        expected = allowed.get(key, 0)
        if expected == 0:
            errors.append(
                f"unregistered ast-grep-ignore exemption ({actual}x) for rule '{rule_id}' in "
                f"{rel_file}; register in {IGNORE_ALLOWLIST_PATH} with review rationale or remove"
            )
        elif actual > expected:
            errors.append(
                f"ast-grep-ignore count exceeded for rule '{rule_id}' in {rel_file}: "
                f"observed={actual}, allowed={expected} ({IGNORE_ALLOWLIST_PATH})"
            )
        elif actual < expected:
            errors.append(
                f"ast-grep-ignore count dropped below ratchet for rule '{rule_id}' in {rel_file}: "
                f"observed={actual}, allowed={expected}; tighten or remove entry in "
                f"{IGNORE_ALLOWLIST_PATH}"
            )
    return errors


def _strip_java_comments_and_literals(source: str) -> str:
    """Return Java source with comments and string/char literals replaced by spaces."""
    out: list[str] = []
    index = 0
    length = len(source)
    while index < length:
        ch = source[index]
        if source.startswith("//", index):
            end = source.find("\n", index)
            if end == -1:
                break
            out.append("\n")
            index = end + 1
        elif source.startswith("/*", index):
            end = source.find("*/", index + 2)
            if end == -1:
                break
            out.append(" ")
            index = end + 2
        elif source.startswith('"""', index):
            index += 3
            out.append(" ")
            while index < length:
                if source[index] == "\\" and index + 1 < length:
                    index += 2
                elif source.startswith('"""', index):
                    index += 3
                    break
                else:
                    index += 1
        elif ch in ('"', "'"):
            quote = ch
            index += 1
            out.append(" ")
            while index < length:
                c = source[index]
                if c == "\\" and index + 1 < length:
                    index += 2
                elif c == quote:
                    index += 1
                    break
                elif c == "\n":
                    out.append("\n")
                    index += 1
                    break
                else:
                    index += 1
        else:
            out.append(ch)
            index += 1
    return "".join(out)


def _load_string_alias_dispatch_ratchet(root: Path) -> tuple[dict[str, int], list[str]]:
    manifest_path = root / STRING_ALIAS_DISPATCH_RATCHET_PATH
    if not manifest_path.is_file():
        return {}, [
            f"missing string-alias dispatch ratchet manifest: {STRING_ALIAS_DISPATCH_RATCHET_PATH}"
        ]
    try:
        payload = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return {}, [
            f"invalid string-alias dispatch ratchet manifest "
            f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: {error}"
        ]
    if not isinstance(payload, dict) or payload.get("schemaVersion") != 1:
        return {}, [f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: schemaVersion must be 1"]
    packages = payload.get("packages")
    if not isinstance(packages, dict):
        return {}, [f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: packages must be an object"]

    allowed: dict[str, int] = {}
    errors: list[str] = []
    for pkg, count in packages.items():
        if not isinstance(pkg, str) or not pkg.strip():
            errors.append(
                f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: package key must be a non-empty string"
            )
            continue
        if not isinstance(count, int) or isinstance(count, bool) or count < 1:
            errors.append(
                f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: packages[{pkg!r}] must be an integer >= 1"
            )
            continue
        allowed[pkg.strip()] = count
    return allowed, errors


def count_runtime_string_alias_dispatches(root: Path = ROOT) -> dict[str, int]:
    """Count per-package string-alias dispatches (direct and wrapper *CallSites) in runtime."""
    runtime_root = root / RUNTIME_MAIN_JAVA_ROOT
    counts: Counter[str] = Counter()
    if not runtime_root.is_dir():
        return {}
    for java_file in sorted(runtime_root.rglob("*.java")):
        text = java_file.read_text(encoding="utf-8")
        stripped = _strip_java_comments_and_literals(text)
        hits = len(STRING_ALIAS_DISPATCH_RE.findall(stripped))
        if not java_file.name.endswith("CallSites.java"):
            hits += len(WRAPPER_STRING_ALIAS_DISPATCH_RE.findall(stripped))
        if hits:
            pkg = java_file.parent.relative_to(runtime_root).as_posix().replace("/", ".")
            counts[pkg] += hits
    return dict(sorted(counts.items()))


def check_string_alias_dispatch_ratchet(root: Path = ROOT) -> list[str]:
    """Verify per-package string-alias dispatch counts in :runtime do not exceed the ratchet."""
    allowed, errors = _load_string_alias_dispatch_ratchet(root)
    if errors:
        return errors

    observed = count_runtime_string_alias_dispatches(root)
    for pkg in sorted(set(observed) | set(allowed)):
        actual = observed.get(pkg, 0)
        expected = allowed.get(pkg, 0)
        if expected == 0:
            errors.append(
                f"unregistered string-alias VerifiedMemberResolver dispatch ({actual}x) in "
                f"package '{pkg}'; migrate to prebound VerifiedCallSiteBundle handles instead of "
                f"adding new string-alias dispatches ({STRING_ALIAS_DISPATCH_RATCHET_PATH})"
            )
        elif actual > expected:
            errors.append(
                f"string-alias dispatch count exceeded in package '{pkg}': "
                f"observed={actual}, allowed={expected} ({STRING_ALIAS_DISPATCH_RATCHET_PATH})"
            )
        elif actual < expected:
            errors.append(
                f"string-alias dispatch count dropped below ratchet in package '{pkg}': "
                f"observed={actual}, allowed={expected}; tighten or remove entry in "
                f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}"
            )
    return errors


def main() -> int:
    executable = binary()
    for args in (
        ("test", "--config", AST_GREP_CONFIG, "--skip-snapshot-tests"),
        ("scan", "--config", AST_GREP_CONFIG, "--error"),
    ):
        result = subprocess.run([executable, *args], cwd=ROOT, check=False)
        if result.returncode != 0:
            return result.returncode
    ratchet_errors = check_ignore_ratchet(ROOT) + check_string_alias_dispatch_ratchet(ROOT)
    if ratchet_errors:
        for error in ratchet_errors:
            print(f"checkArchitectureRules: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
