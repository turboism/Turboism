"""Static architecture guard ensuring Cubism adapter EDT skip-wait paths declare Python SDK thread-affinity exemptions."""

from __future__ import annotations

import json
import re
from pathlib import Path

from turboism_dev.java_source import (
    strip_java_comments_and_strings as _strip_java_comments_and_strings,
)

from code_quality.common import java_sources

ADAPTER_CUBISM_SCAN_ROOT = "runtime/src/main/java/dev/turboism/adapter/cubism"
THREAD_AFFINITY_MANIFEST_REL_PATH = "scripts/python-sdk-thread-affinity-manifest.json"
EDT_AFFINITY_GUARD_CONFIG_REL_PATH = "scripts/test/edt-affinity-guard-config.json"

# Positive EDT branch (excluding negated `!SwingUtilities.isEventDispatchThread()` /
# `!EventQueue.isDispatchThread()` assertions).
_POSITIVE_EDT_CHECK_PATTERN = re.compile(
    r"(?<!\!)\b(?:SwingUtilities\.isEventDispatchThread|EventQueue\.isDispatchThread)\s*\(\s*\)"
)
_AWT_EVENT_LISTENER_PATTERN = re.compile(
    r"\b(?:addAWTEventListener|addHierarchyListener|addWindowListener)\s*\("
)
_EVENT_DRIVEN_WAIT_PATTERN = re.compile(
    r"\b(?:CompletableFuture|CountDownLatch|awaitFuture|awaitConditionEventDriven|awaitSessionEventDriven)\b"
)
_INLINE_EXEMPT_PATTERN = re.compile(r"//\s*@edt-affinity-exempt\s*:\s*\S+")
_VALID_AFFINITIES = frozenset({"UI_THREAD_EXEMPT", "FORBIDS_UI_THREAD"})


def _has_edt_skip_and_event_wait_pattern(raw_source: str) -> bool:
    """Return True if a Java source combines a positive EDT branch with AWT listener + wait logic."""
    stripped = _strip_java_comments_and_strings(raw_source)
    if not _AWT_EVENT_LISTENER_PATTERN.search(stripped):
        return False
    if not _EVENT_DRIVEN_WAIT_PATTERN.search(stripped):
        return False
    stripped_lines = stripped.splitlines()
    raw_lines = raw_source.splitlines()
    for idx, line in enumerate(stripped_lines):
        if not _POSITIVE_EDT_CHECK_PATTERN.search(line):
            continue
        raw_line = raw_lines[idx] if idx < len(raw_lines) else ""
        prev_raw = raw_lines[idx - 1] if idx > 0 else ""
        if _INLINE_EXEMPT_PATTERN.search(raw_line) or _INLINE_EXEMPT_PATTERN.search(prev_raw):
            continue
        return True
    return False


def _load_thread_affinity_entries(root: Path) -> tuple[dict[tuple[str, str], str], list[str]]:
    """Load registered (owner, method) -> affinity entries from the thread-affinity manifest."""
    manifest_path = root / THREAD_AFFINITY_MANIFEST_REL_PATH
    if not manifest_path.is_file():
        return {}, [f"missing {THREAD_AFFINITY_MANIFEST_REL_PATH} for edt-affinity-guard check"]
    try:
        payload = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return {}, [f"cannot parse {THREAD_AFFINITY_MANIFEST_REL_PATH}: {error}"]
    entries = payload.get("entries") if isinstance(payload, dict) else None
    if not isinstance(entries, list):
        return {}, [f"{THREAD_AFFINITY_MANIFEST_REL_PATH} must contain an 'entries' array"]
    registered: dict[tuple[str, str], str] = {}
    for entry in entries:
        if not isinstance(entry, dict):
            continue
        owner = entry.get("owner")
        method = entry.get("method")
        affinity = entry.get("affinity")
        if (
            isinstance(owner, str)
            and isinstance(method, str)
            and isinstance(affinity, str)
            and affinity in _VALID_AFFINITIES
        ):
            registered[(owner, method)] = affinity
    return registered, []


def _load_guard_config(
    root: Path,
) -> tuple[dict[str, list[tuple[str, str]]], dict[str, str], list[str]]:
    """Load sdkMappings and exemptions from scripts/test/edt-affinity-guard-config.json."""
    config_path = root / EDT_AFFINITY_GUARD_CONFIG_REL_PATH
    if not config_path.is_file():
        return (
            {},
            {},
            [f"missing {EDT_AFFINITY_GUARD_CONFIG_REL_PATH} for edt-affinity-guard check"],
        )
    try:
        payload = json.loads(config_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        return {}, {}, [f"cannot parse {EDT_AFFINITY_GUARD_CONFIG_REL_PATH}: {error}"]
    if not isinstance(payload, dict):
        return {}, {}, [f"{EDT_AFFINITY_GUARD_CONFIG_REL_PATH} must contain a JSON object"]

    raw_mappings = payload.get("sdkMappings", {})
    raw_exemptions = payload.get("exemptions", {})
    if not isinstance(raw_mappings, dict) or not isinstance(raw_exemptions, dict):
        return (
            {},
            {},
            [
                f"{EDT_AFFINITY_GUARD_CONFIG_REL_PATH} must declare object 'sdkMappings' and 'exemptions'"
            ],
        )

    errors: list[str] = []
    sdk_mappings: dict[str, list[tuple[str, str]]] = {}
    for rel_path, raw_methods in raw_mappings.items():
        if not isinstance(rel_path, str) or not isinstance(raw_methods, list) or not raw_methods:
            errors.append(
                f"invalid sdkMappings entry in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH}: {rel_path!r}"
            )
            continue
        parsed_methods: list[tuple[str, str]] = []
        for item in raw_methods:
            owner = item.get("owner") if isinstance(item, dict) else None
            method = item.get("method") if isinstance(item, dict) else None
            if (
                not isinstance(owner, str)
                or not owner.startswith("dev/turboism/sdk/")
                or not isinstance(method, str)
                or not method
            ):
                errors.append(
                    f"invalid sdkMappings target in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH} for {rel_path}: {item!r}"
                )
                continue
            parsed_methods.append((owner, method))
        sdk_mappings[rel_path] = parsed_methods

    exemptions: dict[str, str] = {}
    for rel_path, meta in raw_exemptions.items():
        rationale = meta.get("rationale") if isinstance(meta, dict) else None
        if not isinstance(rel_path, str) or not isinstance(rationale, str) or not rationale.strip():
            errors.append(
                f"invalid exemptions entry in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH}: {rel_path!r} "
                "(requires non-empty 'rationale')"
            )
            continue
        exemptions[rel_path] = rationale.strip()

    return sdk_mappings, exemptions, errors


def check_edt_affinity_guard(root: Path) -> list[str]:
    """Ensure Cubism adapter EDT skip-wait paths are mapped to thread-affinity manifest exemptions."""
    registered_affinity, manifest_errors = _load_thread_affinity_entries(root)
    sdk_mappings, exemptions, config_errors = _load_guard_config(root)
    failures: list[str] = [*manifest_errors, *config_errors]
    if failures:
        return failures

    matched_files: set[str] = set()
    for source in java_sources(root, ADAPTER_CUBISM_SCAN_ROOT):
        rel_path = source.relative_to(root).as_posix()
        text = source.read_text(encoding="utf-8")
        if _has_edt_skip_and_event_wait_pattern(text):
            matched_files.add(rel_path)

    for rel_path in sorted(matched_files):
        if rel_path in exemptions:
            continue
        if rel_path not in sdk_mappings:
            failures.append(
                "Cubism adapter file uses an EDT skip-wait branch with AWT/Hierarchy/Window "
                f"event-driven waiting but is not mapped in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH} "
                f"or annotated with '// @edt-affinity-exempt: <rationale>': {rel_path}"
            )

    for rel_path, targets in sorted(sdk_mappings.items()):
        if rel_path not in matched_files:
            failures.append(
                f"stale sdkMappings entry in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH}: "
                f"{rel_path} no longer matches the EDT skip-wait + event listener pattern"
            )
        for owner, method in targets:
            if (owner, method) not in registered_affinity:
                failures.append(
                    f"missing thread-affinity exemption in {THREAD_AFFINITY_MANIFEST_REL_PATH} "
                    f"for {owner}#{method} (required by {rel_path})"
                )

    for rel_path in sorted(exemptions):
        if rel_path not in matched_files:
            failures.append(
                f"stale exemptions entry in {EDT_AFFINITY_GUARD_CONFIG_REL_PATH}: "
                f"{rel_path} no longer matches the EDT skip-wait + event listener pattern"
            )

    return failures
