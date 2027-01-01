#!/usr/bin/env python3
"""Audit GitHub Actions workflows for unpinned/blocked runners, non-SHA tags, and blocked Node 20 SHAs."""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from turboism_dev.java_source import (
    strip_inline_comment,
    strip_java_comments_and_strings,
)
from turboism_dev.java_source import (
    strip_kotlin_comments as _strip_kotlin_comments,
)

BLOCKED_NODE20_SHAS: dict[str, str] = {
    "0057852bfaa89a56745cba8c7296529d2fc39830": (
        "actions/cache (Node 20 v4) -> upgrade to "
        "actions/cache@55cc8345863c7cc4c66a329aec7e433d2d1c52a9 # v6.1.0"
    ),
    "0400d5f644dc74513175e3cd8d07132dd4860809": (
        "actions/cache (Node 20 v4) -> upgrade to "
        "actions/cache@55cc8345863c7cc4c66a329aec7e433d2d1c52a9 # v6.1.0"
    ),
    "ea165f8d65b6e75b540449e92b4886f43607fa02": (
        "actions/upload-artifact (Node 20 v4) -> upgrade to "
        "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2"
    ),
    "634f93cb2916e3fdff6788551b99b062d0335ce0": (
        "actions/download-artifact (Node 20 v5) -> upgrade to "
        "actions/download-artifact@9000827ccba6bdab643e8b6fd33ac0654aef8333 # v8.0.2"
    ),
    "d3f86a106a0bac45b974a628896c90dbdf5c8093": (
        "actions/download-artifact (Node 20 v4) -> upgrade to "
        "actions/download-artifact@9000827ccba6bdab643e8b6fd33ac0654aef8333 # v8.0.2"
    ),
    "11bd71901bbe5b1630ceea73d27597364c9af683": (
        "actions/checkout (Node 20 v4) -> upgrade to "
        "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1"
    ),
    "11d5960a326750d5838078e36cf38b85af677262": (
        "actions/checkout (Node 20 v4) -> upgrade to "
        "actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1"
    ),
    "49933ea5288caeca8642d1e84afbd3f7d6820020": (
        "actions/setup-node (Node 20 v4) -> upgrade to "
        "actions/setup-node@8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce # v7.2.0"
    ),
    "a26af69be951a213d495a4c3e4e4022e16d87065": (
        "actions/setup-python (Node 20 v5) -> upgrade to "
        "actions/setup-python@6d4fd22b20465ccc0f7354476588e8df7c9ca0e0 # v7.1.0"
    ),
}

BLOCKED_RUNNERS: dict[str, str] = {
    "ubuntu-22.04": "migrate to ubuntu-24.04",
}

RUN_BLOCK_RE = re.compile(r"^(\s*(?:-\s+)?)run\s*:\s*([|>](?:[+-]\d*|\d*[+-]?)?)(?:\s+#.*)?$")
RUNS_ON_RE = re.compile(r"^(\s*(?:-\s+)?)runs-on\s*:(.*)$")
MATRIX_RUNNER_RE = re.compile(r"^(\s*(?:-\s+)?)runner\s*:(.*)$")
USES_RE = re.compile(r"^(\s*(?:-\s+)?)uses\s*:(.*)$")
LATEST_RUNNER_RE = re.compile(r"\b[A-Za-z0-9._-]+-latest\b", re.IGNORECASE)
# Trusted runs use the self-hosted tw-ci pool; only external fork PRs fall back to ubuntu-latest.
APPROVED_SELF_HOSTED_FALLBACK_RUNS_ON = (
    "${{ (github.event_name != 'pull_request' || "
    "github.event.pull_request.head.repo.full_name == 'turboism/Turboism') && "
    "fromJSON('[\"self-hosted\", \"linux\", \"x64\", \"tw-ci\"]') || 'ubuntu-latest' }}"
)
BLOCKED_RUNNER_RE = re.compile(
    r"(?<![A-Za-z0-9._-])("
    + "|".join(re.escape(runner) for runner in BLOCKED_RUNNERS)
    + r")(?![A-Za-z0-9._-])",
    re.IGNORECASE,
)
FULL_SHA_RE = re.compile(r"^[0-9a-f]{40}$")


def unquote(value: str) -> str:
    """Handle unquote for value."""
    cleaned = value.strip()
    if len(cleaned) >= 2 and cleaned[0] == cleaned[-1] and cleaned[0] in ("'", '"'):
        return cleaned[1:-1].strip()
    return cleaned


def check_runner_value(value: str, display_path: str, line_no: int, context: str) -> list[str]:
    """Return unpinned or blocked runner violations found in a runner value."""
    violations: list[str] = []
    scan_value = value
    if context == "runs-on":
        # The approved fork-safe expression owns its ubuntu-latest fallback for untrusted PRs.
        scan_value = scan_value.replace(
            APPROVED_SELF_HOSTED_FALLBACK_RUNS_ON, "trusted-self-hosted-tw-ci"
        )
    for latest in LATEST_RUNNER_RE.findall(scan_value):
        if context == "runs-on":
            violations.append(
                f"{display_path}:{line_no}: unpinned runner '{latest}' in runs-on (pin an explicit OS version)"
            )
        else:
            violations.append(f"{display_path}:{line_no}: unpinned runner '{latest}' in {context}")
    for blocked in BLOCKED_RUNNER_RE.findall(scan_value):
        detail = BLOCKED_RUNNERS[blocked.lower()]
        violations.append(
            f"{display_path}:{line_no}: blocked runner '{blocked}' in {context} ({detail})"
        )
    return violations


HOST_TABLE_VERIFICATION_REUSABLE = "./.github/workflows/host-table-jar-verification.yml"
WITH_KEY_RE = re.compile(r"^(\s*)with\s*:\s*(?:#.*)?$")
REQUIRE_TOKEN_RE = re.compile(r"^(\s*)require_token\s*:(.*)$")


def _audit_release_host_table_verification_calls(lines: list[str], display_path: str) -> list[str]:
    """Ensure release workflows calling host-table-jar-verification.yml pass literal require_token: true."""
    filename = Path(display_path).name
    if not filename.startswith("release") or not filename.endswith((".yml", ".yaml")):
        return []
    violations: list[str] = []
    total = len(lines)
    for idx, raw in enumerate(lines):
        uses_match = USES_RE.match(raw)
        if not uses_match:
            continue
        ref = unquote(strip_inline_comment(uses_match.group(2)))
        if ref != HOST_TABLE_VERIFICATION_REUSABLE:
            continue
        uses_indent = len(uses_match.group(1))
        # Scan sibling keys in the same job block (before or after `uses:`) for `with:` -> `require_token:`.
        job_start = idx
        while job_start > 0:
            prev = lines[job_start - 1]
            prev_stripped = prev.lstrip()
            if prev_stripped and not prev_stripped.startswith("#"):
                if len(prev) - len(prev_stripped) < uses_indent:
                    break
            job_start -= 1
        job_end = idx + 1
        while job_end < total:
            nxt = lines[job_end]
            nxt_stripped = nxt.lstrip()
            if nxt_stripped and not nxt_stripped.startswith("#"):
                if len(nxt) - len(nxt_stripped) < uses_indent:
                    break
            job_end += 1

        require_token_value: str | None = None
        require_token_line: int | None = None
        scan = job_start
        while scan < job_end:
            with_match = WITH_KEY_RE.match(lines[scan])
            if with_match and len(with_match.group(1)) == uses_indent:
                with_indent = len(with_match.group(1))
                scan += 1
                while scan < job_end:
                    entry = lines[scan]
                    entry_stripped = entry.lstrip()
                    if not entry_stripped or entry_stripped.startswith("#"):
                        scan += 1
                        continue
                    if len(entry) - len(entry_stripped) <= with_indent:
                        break
                    req_match = REQUIRE_TOKEN_RE.match(entry)
                    if req_match:
                        require_token_value = unquote(strip_inline_comment(req_match.group(2)))
                        require_token_line = scan + 1
                    scan += 1
                continue
            scan += 1

        if require_token_value != "true":
            line_no = require_token_line if require_token_line is not None else idx + 1
            actual = "<missing>" if require_token_value is None else require_token_value
            violations.append(
                f"{display_path}:{line_no}: release workflow calling '{ref}' must pass literal "
                f"'require_token: true' under 'with:' (found '{actual}')"
            )
    return violations


SETUP_GRADLE_ACTION = "gradle/actions/setup-gradle"
# Self-hosted tw-ci jobs use the persistent /gradle-cache volume, so no workflow may write GitHub Actions Gradle caches.
SETUP_GRADLE_CACHE_WRITER_ALLOWLIST: frozenset[tuple[str, str]] = frozenset()
JOBS_KEY_RE = re.compile(r"^jobs\s*:\s*(?:#.*)?$")
JOB_ID_RE = re.compile(r"^(\s*)([A-Za-z0-9_-]+)\s*:\s*(?:#.*)?$")
STEP_WITH_KEY_RE = re.compile(r"^(\s*(?:-\s+)?)with\s*:\s*(?:#.*)?$")
STEP_ITEM_PREFIX_RE = re.compile(r"^(\s*-\s+)")
CACHE_READ_ONLY_RE = re.compile(r"^(\s*)cache-read-only\s*:(.*)$")
CACHE_CLEANUP_RE = re.compile(r"^(\s*)cache-cleanup\s*:(.*)$")
MAIN_ONLY_CACHE_READ_ONLY_RE = re.compile(
    r"^\$\{\{\s*github\.ref\s*!=\s*['\"]refs/heads/main['\"]\s*\}\}$"
)


def _audit_setup_gradle_cache_policy(lines: list[str], display_path: str) -> list[str]:
    """Enforce single-writer Gradle cache governance across all setup-gradle steps."""
    filename = Path(display_path).name
    violations: list[str] = []
    total = len(lines)
    in_jobs = False
    job_indent: int | None = None
    current_job: str | None = None
    idx = 0

    while idx < total:
        raw = lines[idx]
        stripped = raw.lstrip()
        if not stripped or stripped.startswith("#"):
            idx += 1
            continue

        run_block = RUN_BLOCK_RE.match(raw)
        if run_block:
            key_indent = len(run_block.group(1))
            idx += 1
            while idx < total:
                block_line = lines[idx]
                if not block_line.strip():
                    idx += 1
                    continue
                if len(block_line) - len(block_line.lstrip()) <= key_indent:
                    break
                idx += 1
            continue

        indent = len(raw) - len(stripped)
        if JOBS_KEY_RE.match(raw):
            in_jobs = True
            job_indent = None
            current_job = None
            idx += 1
            continue
        if in_jobs:
            if indent == 0:
                in_jobs = False
                job_indent = None
                current_job = None
            else:
                job_match = JOB_ID_RE.match(raw)
                if job_match and (job_indent is None or indent == job_indent):
                    job_indent = indent
                    current_job = job_match.group(2)

        uses_match = USES_RE.match(raw)
        if not uses_match:
            idx += 1
            continue
        ref = unquote(strip_inline_comment(uses_match.group(2)))
        action_name = ref.rsplit("@", 1)[0] if "@" in ref else ref
        if action_name != SETUP_GRADLE_ACTION:
            idx += 1
            continue

        step_key_indent = len(uses_match.group(1))
        if uses_match.group(1).lstrip().startswith("-"):
            step_start = idx
        else:
            step_start = idx
            while step_start > 0:
                prev = lines[step_start - 1]
                prev_stripped = prev.lstrip()
                if prev_stripped and not prev_stripped.startswith("#"):
                    prev_indent = len(prev) - len(prev_stripped)
                    if prev_indent < step_key_indent:
                        item_match = STEP_ITEM_PREFIX_RE.match(prev)
                        if item_match and len(item_match.group(1)) == step_key_indent:
                            step_start -= 1
                        break
                step_start -= 1

        step_end = idx + 1
        while step_end < total:
            nxt = lines[step_end]
            nxt_stripped = nxt.lstrip()
            if nxt_stripped and not nxt_stripped.startswith("#"):
                if len(nxt) - len(nxt_stripped) < step_key_indent:
                    break
            step_end += 1

        cache_read_only_value: str | None = None
        cache_read_only_line: int | None = None
        cache_cleanup_value: str | None = None
        cache_cleanup_line: int | None = None
        scan = step_start
        while scan < step_end:
            with_match = STEP_WITH_KEY_RE.match(lines[scan])
            if with_match and len(with_match.group(1)) == step_key_indent:
                with_indent = step_key_indent
                scan += 1
                while scan < step_end:
                    entry = lines[scan]
                    entry_stripped = entry.lstrip()
                    if not entry_stripped or entry_stripped.startswith("#"):
                        scan += 1
                        continue
                    if len(entry) - len(entry_stripped) <= with_indent:
                        break
                    ro_match = CACHE_READ_ONLY_RE.match(entry)
                    if ro_match:
                        cache_read_only_value = unquote(strip_inline_comment(ro_match.group(2)))
                        cache_read_only_line = scan + 1
                    cleanup_match = CACHE_CLEANUP_RE.match(entry)
                    if cleanup_match:
                        cache_cleanup_value = unquote(strip_inline_comment(cleanup_match.group(2)))
                        cache_cleanup_line = scan + 1
                    scan += 1
                continue
            scan += 1

        is_allowlisted = (
            current_job is not None
            and (filename, current_job) in SETUP_GRADLE_CACHE_WRITER_ALLOWLIST
        )
        if not is_allowlisted:
            if cache_read_only_value != "true":
                line_no = cache_read_only_line if cache_read_only_line is not None else idx + 1
                actual = "<missing>" if cache_read_only_value is None else cache_read_only_value
                job_label = current_job or "<unknown>"
                violations.append(
                    f"{display_path}:{line_no}: non-allowlisted workflow step using "
                    f"'{SETUP_GRADLE_ACTION}' (job '{job_label}') must set literal "
                    f"'cache-read-only: true' under 'with:' (found '{actual}')"
                )
        else:
            if cache_read_only_value is None or not MAIN_ONLY_CACHE_READ_ONLY_RE.match(
                cache_read_only_value
            ):
                line_no = cache_read_only_line if cache_read_only_line is not None else idx + 1
                actual = "<missing>" if cache_read_only_value is None else cache_read_only_value
                violations.append(
                    f"{display_path}:{line_no}: allowlisted cache writer step using "
                    f"'{SETUP_GRADLE_ACTION}' (job '{current_job}') must restrict cache writes "
                    f"to main via \"cache-read-only: ${{{{ github.ref != 'refs/heads/main' }}}}\" "
                    f"(found '{actual}')"
                )
            if cache_cleanup_value != "always":
                line_no = cache_cleanup_line if cache_cleanup_line is not None else idx + 1
                actual = "<missing>" if cache_cleanup_value is None else cache_cleanup_value
                violations.append(
                    f"{display_path}:{line_no}: allowlisted cache writer step using "
                    f"'{SETUP_GRADLE_ACTION}' (job '{current_job}') must set literal "
                    f"'cache-cleanup: always' under 'with:' (found '{actual}')"
                )

        idx += 1

    return violations


def audit_workflow_text(text: str, display_path: str) -> list[str]:
    """Audit a single workflow YAML document and return a list of violation messages."""
    violations: list[str] = []
    lines = text.splitlines()
    violations.extend(_audit_release_host_table_verification_calls(lines, display_path))
    violations.extend(_audit_setup_gradle_cache_policy(lines, display_path))
    index = 0
    total = len(lines)

    while index < total:
        raw = lines[index]
        stripped = raw.lstrip()
        if not stripped or stripped.startswith("#"):
            index += 1
            continue

        # Skip indented block scalars for `run: |` / `run: >` so shell code never false-positives.
        run_block = RUN_BLOCK_RE.match(raw)
        if run_block:
            key_indent = len(run_block.group(1))
            index += 1
            while index < total:
                block_line = lines[index]
                if not block_line.strip():
                    index += 1
                    continue
                if len(block_line) - len(block_line.lstrip()) <= key_indent:
                    break
                index += 1
            continue

        runs_on_match = RUNS_ON_RE.match(raw)
        if runs_on_match:
            key_indent = len(runs_on_match.group(1))
            value = strip_inline_comment(runs_on_match.group(2))
            if value:
                violations.extend(check_runner_value(value, display_path, index + 1, "runs-on"))
                index += 1
            else:
                # Multi-line YAML sequence under `runs-on:`
                index += 1
                while index < total:
                    seq_line = lines[index]
                    seq_stripped = seq_line.lstrip()
                    if not seq_stripped or seq_stripped.startswith("#"):
                        index += 1
                        continue
                    if len(seq_line) - len(seq_stripped) <= key_indent:
                        break
                    seq_val = strip_inline_comment(seq_stripped.lstrip("-").strip())
                    violations.extend(
                        check_runner_value(seq_val, display_path, index + 1, "runs-on")
                    )
                    index += 1
            continue

        matrix_runner_match = MATRIX_RUNNER_RE.match(raw)
        if matrix_runner_match:
            key_indent = len(matrix_runner_match.group(1))
            value = strip_inline_comment(matrix_runner_match.group(2))
            if value:
                violations.extend(
                    check_runner_value(value, display_path, index + 1, "matrix runner definition")
                )
                index += 1
            else:
                # Multi-line YAML sequence under `runner:`
                index += 1
                while index < total:
                    seq_line = lines[index]
                    seq_stripped = seq_line.lstrip()
                    if not seq_stripped or seq_stripped.startswith("#"):
                        index += 1
                        continue
                    if len(seq_line) - len(seq_stripped) <= key_indent:
                        break
                    seq_val = strip_inline_comment(seq_stripped.lstrip("-").strip())
                    violations.extend(
                        check_runner_value(
                            seq_val, display_path, index + 1, "matrix runner definition"
                        )
                    )
                    index += 1
            continue

        uses_match = USES_RE.match(raw)
        if uses_match:
            ref = unquote(strip_inline_comment(uses_match.group(2)))
            if ref and not ref.startswith("./"):
                if "@" not in ref:
                    violations.append(
                        f"{display_path}:{index + 1}: unpinned action reference '{ref}' (must pin a 40-character commit SHA)"
                    )
                else:
                    action_name, pin = ref.rsplit("@", 1)
                    if not FULL_SHA_RE.match(pin):
                        violations.append(
                            f"{display_path}:{index + 1}: non-SHA tag '{pin}' in uses '{ref}' (must pin a 40-character commit SHA)"
                        )
                    elif pin.lower() in BLOCKED_NODE20_SHAS:
                        detail = BLOCKED_NODE20_SHAS[pin.lower()]
                        violations.append(
                            f"{display_path}:{index + 1}: blocked Node 20 action SHA '{action_name}@{pin}' ({detail})"
                        )
            index += 1
            continue

        index += 1

    return violations


REVIEWED_EXCLUSIONS_ALLOWLIST_REL = Path(
    "scripts/test/reviewed-cubism-artifact-exclusions-allowlist.json"
)
REVIEWED_TASK_START_RE = re.compile(
    r"val\s+reviewedCubismArtifactTest\s+by\s+tasks\.registering\s*\(\s*Test::class\s*\)\s*\{"
)
INCLUDE_TESTS_MATCHING_RE = re.compile(r'includeTestsMatching\s*\(\s*"([^"\n]+)"\s*\)')
EXCLUDE_TESTS_MATCHING_RE = re.compile(r'excludeTestsMatching\s*\(\s*"([^"\n]+)"\s*\)')
INCLUDE_TAGS_REVIEWED_RE = re.compile(r'includeTags\s*\(\s*"reviewed-21jar"\s*\)')
PRE_EXISTING_MISMATCH_RE = re.compile(r"pre-existing\b[^\n]*\bmismatch", re.IGNORECASE)
CLASS_REVIEWED_TAG_RE = re.compile(r"@ReviewedCubismArtifactTest\b")
HOST_APP_LIB_TAG_RE = re.compile(r"@HostAppLibArtifactTest\b")


def _extract_reviewed_cubism_task_block(gradle_text: str) -> str | None:
    """Extract the full text (including comments) of the reviewedCubismArtifactTest task block."""
    match = REVIEWED_TASK_START_RE.search(gradle_text)
    if not match:
        return None
    brace_start = match.end() - 1
    depth = 0
    in_string = False
    in_line_comment = False
    in_block_comment = False
    escaped = False
    idx = brace_start
    length = len(gradle_text)
    while idx < length:
        ch = gradle_text[idx]
        nxt = gradle_text[idx + 1] if idx + 1 < length else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
            idx += 1
            continue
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
        if ch == "/" and nxt == "/":
            in_line_comment = True
            idx += 2
            continue
        if ch == "/" and nxt == "*":
            in_block_comment = True
            idx += 2
            continue
        if ch == '"':
            in_string = True
            idx += 1
            continue
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return gradle_text[match.start() : idx + 1]
        idx += 1
    return None


def _comment_blocks(text: str) -> list[str]:
    blocks: list[str] = []
    current: list[str] = []
    for raw_line in text.splitlines():
        stripped = raw_line.strip()
        if stripped.startswith("//"):
            current.append(stripped[2:].strip())
        else:
            if current:
                blocks.append(" ".join(current))
                current = []
    if current:
        blocks.append(" ".join(current))
    return blocks


def _has_class_level_reviewed_tag(source_text: str, simple_name: str) -> bool:
    code_only = strip_java_comments_and_strings(source_text)
    class_match = re.search(rf"\bclass\s+{re.escape(simple_name)}\b", code_only)
    if class_match is None:
        return False
    header = code_only[: class_match.start()]
    last_semi = header.rfind(";")
    declaration_prefix = header[last_semi + 1 :] if last_semi != -1 else header
    return CLASS_REVIEWED_TAG_RE.search(declaration_prefix) is not None


def audit_reviewed_cubism_artifact_exclusions(
    repo_root: Path,
    allowlist_path: Path | None = None,
    build_file_overrides: dict[str, str] | None = None,
    test_source_overrides: dict[str, str] | None = None,
) -> list[str]:
    """Enforce controlled allowlist governance for reviewedCubismArtifactTest exclusions."""
    violations: list[str] = []
    manifest_path = allowlist_path or (repo_root / REVIEWED_EXCLUSIONS_ALLOWLIST_REL)
    if not manifest_path.is_file():
        return [f"missing reviewedCubismArtifactTest exclusion allowlist: {manifest_path}"]
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        return [f"invalid JSON in {manifest_path}: {exc}"]

    modules = manifest.get("modules")
    if not isinstance(modules, dict) or not modules:
        return [f"{manifest_path}: 'modules' must be a non-empty object"]

    overrides = build_file_overrides or {}
    source_overrides = test_source_overrides or {}
    for rel_path, spec in modules.items():
        if not isinstance(spec, dict):
            violations.append(f"{manifest_path}: module '{rel_path}' entry must be an object")
            continue
        if rel_path in overrides:
            gradle_text = overrides[rel_path]
        else:
            gradle_path = repo_root / rel_path
            if not gradle_path.is_file():
                violations.append(f"{rel_path}: build file listed in allowlist does not exist")
                continue
            gradle_text = gradle_path.read_text(encoding="utf-8")

        task_block = _extract_reviewed_cubism_task_block(gradle_text)
        if task_block is None:
            violations.append(f"{rel_path}: missing reviewedCubismArtifactTest task registration")
            continue

        code_only = _strip_kotlin_comments(task_block)
        uses_tag_discovery = INCLUDE_TAGS_REVIEWED_RE.search(code_only) is not None
        actual_includes = set(INCLUDE_TESTS_MATCHING_RE.findall(code_only))
        actual_excludes = set(EXCLUDE_TESTS_MATCHING_RE.findall(code_only))

        allowed_excludes = spec.get("excludeTestsMatching", {})
        if not isinstance(allowed_excludes, dict):
            violations.append(f"{rel_path}: allowlist 'excludeTestsMatching' must be an object")
            continue
        for pattern, meta in allowed_excludes.items():
            if (
                not isinstance(meta, dict)
                or not str(meta.get("category", "")).strip()
                or not str(meta.get("rationale", "")).strip()
            ):
                violations.append(
                    f"{rel_path}: allowlist entry '{pattern}' must declare non-empty 'category' and 'rationale'"
                )
            if pattern not in actual_excludes:
                violations.append(
                    f"{rel_path}: stale excludeTestsMatching allowlist entry '{pattern}' "
                    "(remove it from scripts/test/reviewed-cubism-artifact-exclusions-allowlist.json)"
                )

        for pattern in sorted(actual_excludes):
            if pattern not in allowed_excludes:
                violations.append(
                    f"{rel_path}: unregistered excludeTestsMatching('{pattern}') in "
                    "reviewedCubismArtifactTest (register approved app/lib exclusions in "
                    "scripts/test/reviewed-cubism-artifact-exclusions-allowlist.json)"
                )

        required_whole_classes = spec.get("requiredWholeClassIncludes", [])
        if not isinstance(required_whole_classes, list):
            violations.append(f"{rel_path}: allowlist 'requiredWholeClassIncludes' must be a list")
            continue
        module_dir = Path(rel_path).parent
        for class_name in required_whole_classes:
            if uses_tag_discovery:
                source_rel = (
                    module_dir / "src/test/java" / Path(*class_name.split(".")).with_suffix(".java")
                ).as_posix()
                if source_rel in source_overrides:
                    source_text = source_overrides[source_rel]
                else:
                    source_path = repo_root / source_rel
                    if not source_path.is_file():
                        violations.append(
                            f"{rel_path}: required whole-class 21-JAR test '{class_name}' source "
                            f"file is missing ({source_rel})"
                        )
                        continue
                    source_text = source_path.read_text(encoding="utf-8")
                simple_name = class_name.rsplit(".", 1)[-1]
                if not _has_class_level_reviewed_tag(source_text, simple_name):
                    violations.append(
                        f"{rel_path}: required whole-class 21-JAR test '{class_name}' must carry "
                        "class-level @ReviewedCubismArtifactTest"
                    )
                if HOST_APP_LIB_TAG_RE.search(strip_java_comments_and_strings(source_text)):
                    violations.append(
                        f"{rel_path}: required whole-class 21-JAR test '{class_name}' must not be "
                        "narrowed by @HostAppLibArtifactTest"
                    )
            elif class_name not in actual_includes:
                violations.append(
                    f"{rel_path}: required whole-class 21-JAR test '{class_name}' is missing "
                    "from reviewedCubismArtifactTest includeTestsMatching"
                )
            matching_excludes = [
                pat
                for pat in sorted(actual_excludes)
                if pat == class_name or pat.startswith(class_name + ".")
            ]
            for pat in matching_excludes:
                violations.append(
                    f"{rel_path}: required whole-class 21-JAR test '{class_name}' must not be "
                    f"narrowed by excludeTestsMatching('{pat}')"
                )

        tracked_comments = spec.get("trackedCommentExclusions", {})
        if not isinstance(tracked_comments, dict):
            violations.append(f"{rel_path}: allowlist 'trackedCommentExclusions' must be an object")
            continue
        comment_blocks = _comment_blocks(task_block)
        matched_tracked: set[str] = set()
        for block in comment_blocks:
            for key in tracked_comments:
                if key in block:
                    matched_tracked.add(key)
            if PRE_EXISTING_MISMATCH_RE.search(block):
                if not any(key in block for key in tracked_comments):
                    violations.append(
                        f"{rel_path}: unapproved silent exclusion comment matching "
                        f"'pre-existing ... mismatch' in reviewedCubismArtifactTest: {block}"
                    )
        for key in sorted(tracked_comments):
            if key not in matched_tracked:
                violations.append(
                    f"{rel_path}: stale trackedCommentExclusions entry '{key}' "
                    "(remove it from scripts/test/reviewed-cubism-artifact-exclusions-allowlist.json)"
                )

    return violations


def collect_workflow_files(workflows_dir: Path) -> list[Path]:
    """Collect workflow files."""
    if not workflows_dir.is_dir():
        return []
    files = list(workflows_dir.glob("*.yml")) + list(workflows_dir.glob("*.yaml"))
    return sorted(set(files))


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for check-workflows.py."""
    parser = argparse.ArgumentParser(
        description="Audit GitHub Actions workflows for unpinned runners, non-SHA tags, and blocked Node 20 SHAs."
    )
    parser.add_argument(
        "--workflows-dir",
        type=Path,
        default=None,
        help="Path to the .github/workflows directory (defaults to <repo>/.github/workflows).",
    )
    parser.add_argument(
        "paths",
        nargs="*",
        type=Path,
        help="Optional explicit workflow files or directories to audit.",
    )
    args = parser.parse_args(argv)

    repo_root = Path(__file__).resolve().parent.parent
    files: list[Path] = []
    if args.paths:
        for path in args.paths:
            if path.is_dir():
                files.extend(collect_workflow_files(path))
            elif path.is_file():
                files.append(path)
            else:
                print(f"ERROR: path does not exist: {path}", file=sys.stderr)
                return 1
        files = sorted(set(files))
    else:
        workflows_dir = args.workflows_dir or (repo_root / ".github" / "workflows")
        files = collect_workflow_files(workflows_dir)

    if not files:
        print("ERROR: no workflow files found to audit.", file=sys.stderr)
        return 1

    all_violations: list[str] = []
    for wf_path in files:
        try:
            display = wf_path.resolve().relative_to(repo_root).as_posix()
        except ValueError:
            display = str(wf_path)
        all_violations.extend(audit_workflow_text(wf_path.read_text(encoding="utf-8"), display))

    if not args.paths and args.workflows_dir is None:
        all_violations.extend(audit_reviewed_cubism_artifact_exclusions(repo_root))

    if all_violations:
        print("Workflow audit failed:", file=sys.stderr)
        for violation in all_violations:
            print(f"  - {violation}", file=sys.stderr)
        return 1

    print(f"OK: audited {len(files)} workflow file(s) with 0 violations.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
