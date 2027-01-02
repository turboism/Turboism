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

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)
from turboism_dev.java_source import (
    strip_java_comments as _strip_java_comments,
)
from turboism_dev.java_source import (
    strip_java_comments_and_strings as _strip_java_comments_and_literals,
)
from turboism_dev.plugin_sources import iter_plugin_main_java_files

AST_GREP_CONFIG = "tooling/ast-grep/sgconfig.yml"
AST_GREP_RULES_DIR = "tooling/ast-grep/rules"
IGNORE_ALLOWLIST_PATH = "tooling/ast-grep/ignore-allowlist.json"
TIMER_GUARDRAIL_ALLOWLIST_PATH = "scripts/test/timer-guardrail-allowlist.json"
STRING_ALIAS_DISPATCH_RATCHET_PATH = "tooling/ast-grep/runtime-string-alias-dispatch-ratchet.json"
HANDWRITTEN_CALLSITES_RATCHET_PATH = "tooling/ast-grep/handwritten-callsites-ratchet.json"
MIGRATED_ADAPTERS_RULE_PATH = (
    "tooling/ast-grep/rules/no-string-alias-dispatch-in-migrated-adapters.yml"
)
OPTIMIZATION_ATLAS_JAVA_ROOT = (
    "runtime/src/main/java/dev/turboism/adapter/cubism/optimization/atlas"
)
RUNTIME_MAIN_JAVA_ROOT = "runtime/src/main/java"
VERIFIED_CALL_SITE_BUNDLE_FACTORY_FILE = (
    "runtime/src/main/java/dev/turboism/mapping/verification/resolver/VerifiedCallSiteBundle.java"
)
TIMER_RULE_IDS = frozenset(
    {
        "no-fixed-delay-polling",
        "no-java-util-timer",
        "no-repeating-swing-timer",
        "no-self-rescheduling-timer",
        "no-sleep-polling-loop",
    }
)
ZERO_EXEMPTION_TIMER_RULE_IDS = frozenset(
    {
        "no-java-util-timer",
        "no-repeating-swing-timer",
    }
)
REQUIRED_TIMER_RULE_FILES = (
    "core/*/src/main/java/**/*.java",
    "runtime/src/tooling/java/**/*.java",
)
# Files that trigger an AST timer rule (e.g. UiScheduler.runOnUiThreadLater) without matching
# check_code_quality.py's regex FORBIDDEN_TIMER_PATTERN, so they exist only in ignore-allowlist.json.
AST_ONLY_TIMER_ALLOWLIST_FILES = frozenset(
    {
        "sdk/src/main/java/dev/turboism/sdk/ui/ConditionalCanvasHint.java",
    }
)
_YAML_TOP_LEVEL_KEY_RE = re.compile(r"^([A-Za-z0-9_-]+)\s*:(.*)$")
_YAML_LIST_ITEM_RE = re.compile(r"^\s+-\s+(.*)$")
_YAML_BLOCK_SCALAR_RE = re.compile(r"^[>|][+-]?\d*$")
_STRING_ALIAS_OPS = (
    r"(?:invoke|invokeStatic|readField|writeField|readStaticField"
    r"|isInstance|isExactInstance|construct|newInstance)"
)
_BY_ALIAS_OPS = (
    r"(?:methodByAlias|fieldByAlias|staticMethodByAlias|staticFieldByAlias"
    r"|constructorByAlias|classByAlias)"
)
HANDWRITTEN_CALLSITE_SUFFIXES = ("CallSites.java", "CallSiteTable.java")
VERIFIED_RESOLVER_DECL_RE = re.compile(
    r"\b(?:dev\.turboism\.mapping\.verification\.)?VerifiedMemberResolver\s+([A-Za-z_][A-Za-z0-9_]*)\b"
)
STRING_ALIAS_DISPATCH_RE = re.compile(
    r"\b[A-Za-z0-9_]*[Rr]esolver(?:\s*\(\s*\))?\s*\.\s*" + _STRING_ALIAS_OPS + r"\s*\("
)
WRAPPER_STRING_ALIAS_DISPATCH_RE = re.compile(
    r"\b(?:[a-z][A-Za-z0-9_]*(?:CallSites|Handles)|callSites|handles|dynamic|constructors)"
    r"(?:\s*\(\s*\))?\s*\.\s*" + _STRING_ALIAS_OPS + r"\s*\("
)
BY_ALIAS_DISPATCH_RE = re.compile(r"\.\s*" + _BY_ALIAS_OPS + r"\s*\(")
NEW_VERIFIED_CALL_SITE_BUNDLE_RE = re.compile(
    r"\bnew\s+(?:[A-Za-z0-9_.]+\.)?VerifiedCallSiteBundle\s*\("
)
PRIVATE_STATIC_FINAL_STRING_STMT_RE = re.compile(
    r"\bprivate\s+(?:static\s+final|final\s+static)\s+String\s+([^;{}]+);"
)
DEAD_ALIAS_CONSTANT_INIT_RE = re.compile(
    r'^(?:"(?:cubism|object-context-menu)\.[^"]*"'
    r"|(?:[A-Za-z_][A-Za-z0-9_]*\.)*[A-Za-z_][A-Za-z0-9_]*SelectorContract\.[A-Za-z0-9_]+_ALIAS"
    r"|(?:[A-Za-z_][A-Za-z0-9_]*\.)*hostSymbol\s*\([^)]*\))$"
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
    "runtime/src/tooling/java",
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
    """Locate a valid ast-grep executable on PATH or exit with installation guidance."""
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
        if key[1] in ZERO_EXEMPTION_TIMER_RULE_IDS:
            errors.append(
                f"{IGNORE_ALLOWLIST_PATH}: ast-grep-ignore exemptions are forbidden for rule '{key[1]}' ({key[0]})"
            )
            continue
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
                    if rule_id in ZERO_EXEMPTION_TIMER_RULE_IDS:
                        errors.append(
                            f"ast-grep-ignore exemption is forbidden for rule '{rule_id}' in "
                            f"{relative}:{directive_line}"
                        )
                        continue
                    observed[(relative, rule_id)] += 1

    all_keys = sorted(set(observed) | set(allowed))
    for key in all_keys:
        rel_file, rule_id = key
        actual = observed.get(key, 0)
        expected = allowed.get(key, 0)
        if expected > 0 and not (root / rel_file).is_file():
            errors.append(
                f"stale ast-grep-ignore allowlist entry points to missing file: "
                f"{rel_file} [{rule_id}]; remove from {IGNORE_ALLOWLIST_PATH}"
            )
            continue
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


def _parse_rule_yaml_top_level(
    text: str, rel_path: str
) -> tuple[dict[str, str], dict[str, list[str]], list[str]]:
    """Parse top-level keys and list items from an ast-grep rule YAML without external deps."""
    scalars: dict[str, str] = {}
    lists: dict[str, list[str]] = {}
    errors: list[str] = []
    current_key: str | None = None
    in_block_scalar = False

    for line_no, raw_line in enumerate(text.splitlines(), start=1):
        if raw_line.startswith("\t"):
            errors.append(f"{rel_path}:{line_no}: tab indentation is disallowed in rule YAML")
            continue
        stripped = raw_line.strip()
        if not stripped or stripped.startswith("#"):
            continue

        indent = len(raw_line) - len(raw_line.lstrip(" "))
        if indent == 0:
            in_block_scalar = False
            match = _YAML_TOP_LEVEL_KEY_RE.match(raw_line)
            if match is None:
                errors.append(f"{rel_path}:{line_no}: malformed top-level YAML entry")
                current_key = None
                continue
            key = match.group(1)
            raw_value = match.group(2).strip()
            if " #" in raw_value:
                raw_value = raw_value.split(" #", 1)[0].strip()
            current_key = key
            scalars[key] = raw_value
            if _YAML_BLOCK_SCALAR_RE.match(raw_value):
                in_block_scalar = True
            elif key in ("files", "ignores"):
                lists.setdefault(key, [])
                if raw_value.startswith("[") and raw_value.endswith("]"):
                    inner = raw_value[1:-1].strip()
                    if inner:
                        lists[key].extend(
                            item.strip().strip("'\"") for item in inner.split(",") if item.strip()
                        )
        elif not in_block_scalar and current_key in ("files", "ignores"):
            item_match = _YAML_LIST_ITEM_RE.match(raw_line)
            if item_match is not None:
                value = item_match.group(1).strip()
                if " #" in value:
                    value = value.split(" #", 1)[0].strip()
                value = value.strip("'\"")
                if value:
                    lists.setdefault(current_key, []).append(value)

    return scalars, lists, errors


def check_timer_rule_manifests(root: Path = ROOT) -> list[str]:
    """Verify timer ast-grep rule YAMLs are valid, cover all production roots, and ban ignores."""
    rules_dir = root / AST_GREP_RULES_DIR
    if not rules_dir.is_dir():
        return [f"missing ast-grep rules directory: {AST_GREP_RULES_DIR}"]

    errors: list[str] = []
    for rule_id in sorted(TIMER_RULE_IDS):
        rel_path = f"{AST_GREP_RULES_DIR}/{rule_id}.yml"
        rule_path = root / rel_path
        if not rule_path.is_file():
            errors.append(f"missing timer ast-grep rule manifest: {rel_path}")
            continue
        try:
            text = rule_path.read_text(encoding="utf-8")
        except (OSError, UnicodeDecodeError) as error:
            errors.append(f"failed to read timer ast-grep rule manifest {rel_path}: {error}")
            continue

        scalars, lists, parse_errors = _parse_rule_yaml_top_level(text, rel_path)
        if parse_errors:
            errors.extend(parse_errors)
            continue

        declared_id = scalars.get("id", "").strip("'\"")
        if declared_id != rule_id:
            errors.append(
                f"{rel_path}: rule id mismatch (expected '{rule_id}', found '{declared_id}')"
            )
        if "rule" not in scalars:
            errors.append(f"{rel_path}: missing required 'rule:' block")
        if "ignores" in scalars:
            errors.append(
                f"timer ast-grep rule '{rule_id}' must not declare whole-file 'ignores:' in "
                f"{rel_path}; use line-level ast-grep-ignore directives registered in "
                f"{IGNORE_ALLOWLIST_PATH}"
            )
        files = lists.get("files", [])
        if not files:
            errors.append(f"{rel_path}: missing or empty 'files:' list")
            continue
        for required_glob in REQUIRED_TIMER_RULE_FILES:
            if required_glob not in files:
                errors.append(
                    f"{rel_path}: 'files:' must include '{required_glob}' for full production coverage"
                )
    return errors


def _load_timer_guardrail_allowlist(root: Path) -> tuple[set[str], list[str]]:
    manifest_path = root / TIMER_GUARDRAIL_ALLOWLIST_PATH
    if not manifest_path.is_file():
        return set(), [f"missing timer guardrail allowlist: {TIMER_GUARDRAIL_ALLOWLIST_PATH}"]
    try:
        payload = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return set(), [
            f"invalid timer guardrail allowlist {TIMER_GUARDRAIL_ALLOWLIST_PATH}: {error}"
        ]
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        return set(), [f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}: entries must be an object"]

    entries: set[str] = set()
    errors: list[str] = []
    for rel_file, meta in payload["entries"].items():
        if not isinstance(rel_file, str) or not rel_file.strip():
            errors.append(f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}: entry key must be a non-empty string")
            continue
        if not isinstance(meta, dict):
            errors.append(
                f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}: entries[{rel_file!r}] must be an object"
            )
            continue
        entries.add(rel_file.strip())
    return entries, errors


def check_timer_allowlist_consistency(
    root: Path = ROOT,
    ast_only_exceptions: frozenset[str] = AST_ONLY_TIMER_ALLOWLIST_FILES,
) -> list[str]:
    """Verify AST timer ignore entries align with scripts/test/timer-guardrail-allowlist.json."""
    allowed, ignore_errors = _load_ignore_allowlist(root)
    if ignore_errors:
        return ignore_errors
    timer_files, timer_errors = _load_timer_guardrail_allowlist(root)
    if timer_errors:
        return timer_errors

    errors: list[str] = []
    for rel_file, rule_id in sorted(allowed):
        if rule_id not in TIMER_RULE_IDS:
            continue
        if rel_file not in timer_files and rel_file not in ast_only_exceptions:
            errors.append(
                f"orphaned AST timer ignore for '{rule_id}' in {rel_file}: not registered in "
                f"{TIMER_GUARDRAIL_ALLOWLIST_PATH} (register there or declare an explicit AST-only exception)"
            )
    for rel_file in sorted(ast_only_exceptions):
        if rel_file in timer_files:
            errors.append(
                f"redundant AST-only timer exception for {rel_file}: already registered in "
                f"{TIMER_GUARDRAIL_ALLOWLIST_PATH}"
            )
    return errors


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
            (
                f"invalid string-alias dispatch ratchet manifest "
                f"{STRING_ALIAS_DISPATCH_RATCHET_PATH}: {error}"
            )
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


def _is_handwritten_callsites_file(path: Path) -> bool:
    """True when ``path`` is a handwritten ``*CallSites.java`` or ``*CallSiteTable.java`` file."""
    return path.name.endswith(HANDWRITTEN_CALLSITE_SUFFIXES)


def _count_file_string_alias_dispatches(stripped: str, is_callsites_file: bool) -> int:
    """Count string-alias dispatches in comment/literal-stripped Java source.

    Tracks all local/field/parameter identifiers declared with type
    ``VerifiedMemberResolver`` (regardless of variable name) in addition to
    ``*resolver`` / ``*resolver()`` receiver patterns, legacy wrapper
    ``*CallSites``/``handles`` dispatchers, and ``*ByAlias`` dynamic lookups.
    """
    typed_receivers = sorted(
        {
            name
            for name in VERIFIED_RESOLVER_DECL_RE.findall(stripped)
            if not re.fullmatch(r"[A-Za-z0-9_]*[Rr]esolver", name)
        }
    )
    if typed_receivers:
        alt = "|".join(re.escape(name) for name in typed_receivers)
        combined = re.compile(
            r"\b(?:[A-Za-z0-9_]*[Rr]esolver(?:\s*\(\s*\))?|"
            + alt
            + r")\s*\.\s*"
            + _STRING_ALIAS_OPS
            + r"\s*\("
        )
        hits = len(combined.findall(stripped))
    else:
        hits = len(STRING_ALIAS_DISPATCH_RE.findall(stripped))
    if not is_callsites_file:
        hits += len(WRAPPER_STRING_ALIAS_DISPATCH_RE.findall(stripped))
        hits += len(BY_ALIAS_DISPATCH_RE.findall(stripped))
    return hits


def count_runtime_string_alias_dispatches(root: Path = ROOT) -> dict[str, int]:
    """Count per-package string-alias dispatches (direct, wrapper, and *ByAlias) in runtime."""
    runtime_root = root / RUNTIME_MAIN_JAVA_ROOT
    counts: Counter[str] = Counter()
    if not runtime_root.is_dir():
        return {}
    for java_file in sorted(runtime_root.rglob("*.java")):
        text = java_file.read_text(encoding="utf-8")
        stripped = _strip_java_comments_and_literals(text)
        hits = _count_file_string_alias_dispatches(
            stripped, is_callsites_file=_is_handwritten_callsites_file(java_file)
        )
        if hits:
            pkg = java_file.parent.relative_to(runtime_root).as_posix().replace("/", ".")
            counts[pkg] += hits
    return dict(sorted(counts.items()))


def check_no_per_call_bundle_construction(root: Path = ROOT) -> list[str]:
    """Ban direct ``new VerifiedCallSiteBundle(...)`` construction outside its factory."""
    errors: list[str] = []
    for java_file in _iter_production_java_files(root):
        relative = java_file.relative_to(root).as_posix()
        if relative == VERIFIED_CALL_SITE_BUNDLE_FACTORY_FILE:
            continue
        text = java_file.read_text(encoding="utf-8")
        if "VerifiedCallSiteBundle" not in text:
            continue
        stripped = _strip_java_comments_and_literals(text)
        for match in NEW_VERIFIED_CALL_SITE_BUNDLE_RE.finditer(stripped):
            line_no = stripped.count("\n", 0, match.start()) + 1
            errors.append(
                f"forbidden direct 'new VerifiedCallSiteBundle(...)' construction in "
                f"{relative}:{line_no}; declare a JSON call-site bundle manifest in "
                f"runtime/src/main/resources/dev/turboism/mapping/call-site-bundles/ "
                f"and reuse a lifecycle-bound table via Generated*CallSites.bind(...) "
                f"or VerifiedCallSiteBundle.build(...)"
            )
    return errors


def _load_handwritten_callsites_ratchet(
    root: Path,
) -> tuple[int, int, dict[str, int], list[str]]:
    manifest_path = root / HANDWRITTEN_CALLSITES_RATCHET_PATH
    if not manifest_path.is_file():
        return (
            0,
            0,
            {},
            [
                f"missing handwritten *CallSites.java ratchet manifest: {HANDWRITTEN_CALLSITES_RATCHET_PATH}"
            ],
        )
    try:
        payload = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return (
            0,
            0,
            {},
            [
                (
                    f"invalid handwritten *CallSites.java ratchet manifest "
                    f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: {error}"
                )
            ],
        )
    if not isinstance(payload, dict) or payload.get("schemaVersion") != 1:
        return 0, 0, {}, [f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: schemaVersion must be 1"]
    max_file_count = payload.get("maxFileCount")
    max_total_lines = payload.get("maxTotalLines")
    files_obj = payload.get("files")
    errors: list[str] = []
    if (
        not isinstance(max_file_count, int)
        or isinstance(max_file_count, bool)
        or max_file_count < 0
    ):
        errors.append(f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: maxFileCount must be an integer >= 0")
    if (
        not isinstance(max_total_lines, int)
        or isinstance(max_total_lines, bool)
        or max_total_lines < 0
    ):
        errors.append(
            f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: maxTotalLines must be an integer >= 0"
        )
    if not isinstance(files_obj, dict):
        errors.append(f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: files must be an object")
        return 0, 0, {}, errors

    allowed_files: dict[str, int] = {}
    for rel_path, max_lines in files_obj.items():
        if not isinstance(rel_path, str) or not rel_path.strip():
            errors.append(
                f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: file key must be a non-empty string"
            )
            continue
        if not isinstance(max_lines, int) or isinstance(max_lines, bool) or max_lines < 1:
            errors.append(
                f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}: files[{rel_path!r}] must be an integer >= 1"
            )
            continue
        allowed_files[rel_path.strip()] = max_lines
    return int(max_file_count or 0), int(max_total_lines or 0), allowed_files, errors


def check_handwritten_callsites_ratchet(root: Path = ROOT) -> list[str]:
    """Enforce strictly non-increasing count and line limits on handwritten *CallSites/*CallSiteTable files."""
    max_file_count, max_total_lines, allowed_files, errors = _load_handwritten_callsites_ratchet(
        root
    )
    if errors:
        return errors

    runtime_root = root / RUNTIME_MAIN_JAVA_ROOT
    observed: dict[str, int] = {}
    if runtime_root.is_dir():
        for java_file in sorted(runtime_root.rglob("*.java")):
            if not _is_handwritten_callsites_file(java_file):
                continue
            rel = java_file.relative_to(root).as_posix()
            observed[rel] = len(java_file.read_text(encoding="utf-8").splitlines())

    for rel in sorted(set(observed) | set(allowed_files)):
        actual = observed.get(rel)
        limit = allowed_files.get(rel)
        if limit is None:
            errors.append(
                f"new handwritten *CallSites.java file is forbidden: {rel} ({actual} lines); "
                f"declare a declarative JSON manifest in "
                f"runtime/src/main/resources/dev/turboism/mapping/call-site-bundles/ instead"
            )
        elif actual is None:
            errors.append(
                f"stale handwritten *CallSites.java ratchet entry points to deleted file {rel}; "
                f"remove it and tighten maxFileCount/maxTotalLines in {HANDWRITTEN_CALLSITES_RATCHET_PATH}"
            )
        elif actual > limit:
            errors.append(
                f"handwritten *CallSites.java line count exceeded in {rel}: "
                f"observed={actual}, allowed={limit} ({HANDWRITTEN_CALLSITES_RATCHET_PATH})"
            )
        elif actual < limit:
            errors.append(
                f"handwritten *CallSites.java line count dropped below ratchet in {rel}: "
                f"observed={actual}, allowed={limit}; tighten {HANDWRITTEN_CALLSITES_RATCHET_PATH}"
            )

    total_files = len(observed)
    total_lines = sum(observed.values())
    if total_files > max_file_count:
        errors.append(
            f"handwritten *CallSites.java file count exceeded: "
            f"observed={total_files}, maxFileCount={max_file_count} ({HANDWRITTEN_CALLSITES_RATCHET_PATH})"
        )
    elif total_files < max_file_count:
        errors.append(
            f"handwritten *CallSites.java file count dropped below ratchet: "
            f"observed={total_files}, maxFileCount={max_file_count}; tighten "
            f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}"
        )
    if total_lines > max_total_lines:
        errors.append(
            f"handwritten *CallSites.java total lines exceeded: "
            f"observed={total_lines}, maxTotalLines={max_total_lines} ({HANDWRITTEN_CALLSITES_RATCHET_PATH})"
        )
    elif total_lines < max_total_lines:
        errors.append(
            f"handwritten *CallSites.java total lines dropped below ratchet: "
            f"observed={total_lines}, maxTotalLines={max_total_lines}; tighten "
            f"{HANDWRITTEN_CALLSITES_RATCHET_PATH}"
        )
    return errors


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


def _load_migrated_adapter_files(root: Path) -> tuple[list[str], list[str]]:
    rule_path = root / MIGRATED_ADAPTERS_RULE_PATH
    if not rule_path.is_file():
        return [], [f"missing migrated-adapters ast-grep rule: {MIGRATED_ADAPTERS_RULE_PATH}"]
    try:
        text = rule_path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as error:
        return [], [f"failed to read {MIGRATED_ADAPTERS_RULE_PATH}: {error}"]
    _, lists, parse_errors = _parse_rule_yaml_top_level(text, MIGRATED_ADAPTERS_RULE_PATH)
    if parse_errors:
        return [], parse_errors
    files = lists.get("files", [])
    if not files:
        return [], [f"{MIGRATED_ADAPTERS_RULE_PATH}: missing or empty 'files:' list"]
    return files, []


def _iter_private_string_constant_decls(no_comments: str) -> list[tuple[int, str, str]]:
    """Return ``(line_no, name, normalized_initializer)`` for ``private static final String`` fields."""
    decls: list[tuple[int, str, str]] = []
    for stmt_match in PRIVATE_STATIC_FINAL_STRING_STMT_RE.finditer(no_comments):
        body = stmt_match.group(1)
        body_start = stmt_match.start(1)
        parts: list[tuple[int, str]] = []
        part_start = 0
        depth = 0
        in_str = False
        escaped = False
        for idx, ch in enumerate(body):
            if in_str:
                if escaped:
                    escaped = False
                elif ch == "\\":
                    escaped = True
                elif ch == '"':
                    in_str = False
            elif ch == '"':
                in_str = True
            elif ch == "(":
                depth += 1
            elif ch == ")" and depth > 0:
                depth -= 1
            elif ch == "," and depth == 0:
                parts.append((body_start + part_start, body[part_start:idx]))
                part_start = idx + 1
        parts.append((body_start + part_start, body[part_start:]))
        for offset, part in parts:
            eq_match = re.match(r"\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.+)$", part, re.DOTALL)
            if eq_match is None:
                continue
            name = eq_match.group(1)
            init = " ".join(eq_match.group(2).split())
            line_no = no_comments.count("\n", 0, offset + eq_match.start(1)) + 1
            decls.append((line_no, name, init))
    return decls


def check_dead_alias_constants(root: Path = ROOT) -> list[str]:
    """Fail when migrated adapter, atlas, or CallSiteScope files retain unused host-alias or hostSymbol constants."""
    migrated_files, errors = _load_migrated_adapter_files(root)
    if errors:
        return errors

    candidate_paths: set[str] = set(migrated_files)
    atlas_root = root / OPTIMIZATION_ATLAS_JAVA_ROOT
    if atlas_root.is_dir():
        for java_file in sorted(atlas_root.rglob("*.java")):
            candidate_paths.add(java_file.relative_to(root).as_posix())
    runtime_root = root / RUNTIME_MAIN_JAVA_ROOT
    if runtime_root.is_dir():
        for java_file in sorted(runtime_root.rglob("*.java")):
            rel = java_file.relative_to(root).as_posix()
            if rel in candidate_paths:
                continue
            if "CallSiteScope" in java_file.read_text(encoding="utf-8"):
                candidate_paths.add(rel)

    for rel in sorted(candidate_paths):
        java_file = root / rel
        if not java_file.is_file():
            continue
        text = java_file.read_text(encoding="utf-8")
        if "private" not in text or "String" not in text:
            continue
        no_comments = _strip_java_comments(text)
        target_decls = [
            (line_no, name)
            for line_no, name, init in _iter_private_string_constant_decls(no_comments)
            if DEAD_ALIAS_CONSTANT_INIT_RE.match(init)
        ]
        if not target_decls:
            continue
        stripped = _strip_java_comments_and_literals(text)
        for line_no, name in target_decls:
            if len(re.findall(r"\b" + re.escape(name) + r"\b", stripped)) <= 1:
                errors.append(
                    f"dead host-alias or hostSymbol constant '{name}' in {rel}:{line_no}; "
                    f"remove unused private static final String constant after migration"
                )
    return errors


def main() -> int:
    """Run ast-grep rule tests, production scans, and all architecture ratchets."""
    executable = binary()
    for args in (
        ("test", "--config", AST_GREP_CONFIG, "--skip-snapshot-tests"),
        ("scan", "--config", AST_GREP_CONFIG, "--error"),
    ):
        result = subprocess.run([executable, *args], cwd=ROOT, check=False)
        if result.returncode != 0:
            return result.returncode
    ratchet_errors = (
        check_timer_rule_manifests(ROOT)
        + check_ignore_ratchet(ROOT)
        + check_timer_allowlist_consistency(ROOT)
        + check_string_alias_dispatch_ratchet(ROOT)
        + check_no_per_call_bundle_construction(ROOT)
        + check_handwritten_callsites_ratchet(ROOT)
        + check_dead_alias_constants(ROOT)
    )
    if ratchet_errors:
        for error in ratchet_errors:
            print(f"checkArchitectureRules: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
