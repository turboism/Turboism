"""Fault-isolation, partial-staging, and dual-baseline policy helpers for market releases.

Kept separate from ``scripts/release/prepare-market-release.py`` so the CLI stays
within its script-size ratchet while sharing deterministic, stdlib-only logic.
"""

from __future__ import annotations

import json
import re
from collections.abc import Callable
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any

BASELINE_FORMAT = "turboism.market-release-baseline"
SIDECAR_FORMAT = "turboism.market-release"
REPORT_FORMAT = "turboism.market-release-report"
STRICT_VERSION = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")


@dataclass(frozen=True)
class PluginFailure:
    """One per-plugin validation, catalog-drift, or dependency failure."""

    project: str
    module: str
    plugin_id: str
    version: str
    reason: str
    category: str = "error"  # "drift" | "dependency" | "error"

    def to_dict(self) -> dict[str, str]:
        """Serialize this failure record to a JSON-compatible dictionary."""
        return asdict(self)


def load_baseline_manifest(path: Path) -> dict[str, dict[str, Any]]:
    """Load a local plugin release baseline manifest or market-release sidecar.

    Accepts either:
    - ``format: "turboism.market-release-baseline"`` (schemaVersion 1)
    - ``format: "turboism.market-release"`` (schemaVersion 1 sidecar)

    Returns a mapping of ``plugin_id -> baseline_entry``.
    """
    try:
        document = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as failure:
        raise ValueError(f"{path}: cannot read baseline manifest: {failure}") from failure
    if not isinstance(document, dict):
        raise TypeError(f"{path}: baseline manifest must be a JSON object")

    fmt = document.get("format")
    schema_version = document.get("schemaVersion")
    if fmt == BASELINE_FORMAT and schema_version == 1:
        plugins = document.get("plugins")
        if not isinstance(plugins, dict):
            raise TypeError(f"{path}: baseline manifest 'plugins' must be an object")
        normalized: dict[str, dict[str, Any]] = {}
        for plugin_id, entry in plugins.items():
            if not isinstance(plugin_id, str) or not isinstance(entry, dict):
                raise TypeError(f"{path}: malformed baseline entry for {plugin_id!r}")
            normalized[plugin_id] = _normalize_baseline_entry(path, plugin_id, entry)
        return normalized

    if fmt == SIDECAR_FORMAT and schema_version == 1:
        artifacts = document.get("artifacts")
        if not isinstance(artifacts, list):
            raise TypeError(f"{path}: market-release sidecar 'artifacts' must be an array")
        normalized = {}
        for item in artifacts:
            if not isinstance(item, dict) or not isinstance(item.get("descriptor"), dict):
                raise TypeError(f"{path}: malformed artifact entry in sidecar baseline")
            descriptor = item["descriptor"]
            plugin_id = descriptor.get("id")
            if not isinstance(plugin_id, str) or not plugin_id:
                raise ValueError(f"{path}: sidecar artifact missing descriptor.id")
            if plugin_id in normalized:
                raise ValueError(f"{path}: duplicate plugin id {plugin_id!r} in sidecar baseline")
            raw_policy = item.get("policy")
            policy: dict[str, Any] = raw_policy if isinstance(raw_policy, dict) else {}
            entry = {
                "version": descriptor.get("version"),
                "channel": policy.get("channel", ""),
                "sha256": item.get("sha256"),
                "descriptorSha256": item.get("descriptorSha256"),
                "contentDigest": item.get("contentDigest"),
            }
            normalized[plugin_id] = _normalize_baseline_entry(path, plugin_id, entry)
        return normalized

    raise ValueError(
        f"{path}: unsupported baseline manifest format={fmt!r} schemaVersion={schema_version!r}"
    )


def _normalize_baseline_entry(
    path: Path, plugin_id: str, entry: dict[str, Any]
) -> dict[str, Any]:
    version = entry.get("version")
    if not isinstance(version, str) or not STRICT_VERSION.match(version):
        raise ValueError(f"{path}: baseline {plugin_id!r} version {version!r} is not strict X.Y.Z")
    channel = entry.get("channel", "")
    if not isinstance(channel, str):
        raise TypeError(f"{path}: baseline {plugin_id!r} channel must be a string")
    sha = entry.get("sha256")
    desc_sha = entry.get("descriptorSha256")
    content_digest = entry.get("contentDigest")
    if not any(isinstance(v, str) and v for v in (sha, content_digest)):
        raise ValueError(
            f"{path}: baseline {plugin_id!r} must provide at least 'sha256' or 'contentDigest'"
        )
    return {
        "version": version,
        "channel": channel,
        "sha256": sha if isinstance(sha, str) and sha else None,
        "descriptorSha256": desc_sha if isinstance(desc_sha, str) and desc_sha else None,
        "contentDigest": content_digest
        if isinstance(content_digest, str) and content_digest
        else None,
    }


def _jar_matches_baseline(
    jar_bytes: bytes,
    tracked_raw: bytes,
    baseline_entry: dict[str, Any],
    *,
    sha256_fn: Callable[[bytes], str],
    content_digest_fn: Callable[[bytes], str],
    rewrite_desc_fn: Callable[[bytes, str], bytes],
    rewrite_jar_fn: Callable[[bytes, bytes], bytes],
) -> bool:
    version = baseline_entry["version"]
    expected_digest = baseline_entry.get("contentDigest")
    if isinstance(expected_digest, str) and expected_digest:
        return content_digest_fn(jar_bytes) == expected_digest

    expected_jar_sha = baseline_entry.get("sha256")
    expected_desc_sha = baseline_entry.get("descriptorSha256")
    if isinstance(expected_jar_sha, str) and expected_jar_sha:
        if expected_desc_sha is None:
            return sha256_fn(jar_bytes) == expected_jar_sha
        rewritten_desc = rewrite_desc_fn(tracked_raw, version)
        if sha256_fn(rewritten_desc) == expected_desc_sha:
            if rewritten_desc == tracked_raw and sha256_fn(jar_bytes) == expected_jar_sha:
                return True
            rewritten_jar = rewrite_jar_fn(jar_bytes, rewritten_desc)
            if sha256_fn(rewritten_jar) == expected_jar_sha:
                return True
    return False


def check_baseline_entry(
    descriptor: dict[str, Any],
    raw: bytes,
    data: bytes,
    baseline_entry: dict[str, Any] | None,
    *,
    target_channel: str | None,
    sha256_fn: Callable[[bytes], str],
    content_digest_fn: Callable[[bytes], str],
    rewrite_desc_fn: Callable[[bytes, str], bytes],
    rewrite_jar_fn: Callable[[bytes, bytes], bytes],
    parse_version_fn: Callable[[str], tuple[int, int, int]],
    is_promotion_fn: Callable[[str, str], bool],
) -> None:
    """Validate candidate version/content against a locked local baseline snapshot.

    Raises ``ValueError`` if the committed version is older than the baseline,
    reuses the baseline version with changed content, or attempts a channel
    promotion without incrementing the version.
    """
    if not baseline_entry:
        return
    plugin_id = descriptor["id"]
    version = descriptor["version"]
    baseline_version = baseline_entry["version"]
    if parse_version_fn(version) > parse_version_fn(baseline_version):
        return
    if version != baseline_version:
        raise ValueError(
            f"{plugin_id}: committed version {version} is older than baseline version {baseline_version}"
        )
    if not _jar_matches_baseline(
        data,
        raw,
        baseline_entry,
        sha256_fn=sha256_fn,
        content_digest_fn=content_digest_fn,
        rewrite_desc_fn=rewrite_desc_fn,
        rewrite_jar_fn=rewrite_jar_fn,
    ):
        raise ValueError(
            f"{plugin_id}: commit a version above {baseline_version} for the changed plugin content "
            "(locked release baseline)"
        )
    baseline_channel = baseline_entry.get("channel", "")
    if (
        target_channel is not None
        and baseline_channel
        and is_promotion_fn(baseline_channel, target_channel)
    ):
        raise ValueError(
            f"{plugin_id}: commit a version above {baseline_version} for the channel promotion "
            "(locked release baseline)"
        )


def build_baseline_manifest(
    revision: str,
    staged_items: list[dict[str, Any]],
    existing_plugins: dict[str, dict[str, Any]] | None,
    *,
    content_digest_fn: Callable[[bytes], str],
    parse_version_fn: Callable[[str], tuple[int, int, int]],
) -> dict[str, Any]:
    """Merge staged candidate artifacts into a deterministic baseline manifest."""
    merged: dict[str, dict[str, Any]] = dict(existing_plugins or {})
    for item in staged_items:
        descriptor = item["descriptor"]
        plugin_id = descriptor["id"]
        version = descriptor["version"]
        prev = merged.get(plugin_id)
        if prev is not None and parse_version_fn(prev["version"]) > parse_version_fn(version):
            continue
        merged[plugin_id] = {
            "version": version,
            "channel": item["entry"]["channel"],
            "sha256": item["jar_sha256"],
            "descriptorSha256": item["descriptor_sha256"],
            "contentDigest": content_digest_fn(item["data"]),
        }
    return {
        "format": BASELINE_FORMAT,
        "schemaVersion": 1,
        "source": {"revision": revision},
        "plugins": {pid: merged[pid] for pid in sorted(merged)},
    }


def isolate_baseline_drift(
    failures: list[PluginFailure],
    head_jars: dict[str, bytes],
    base_build_root: Path,
    *,
    find_jar_fn: Callable[[Path, str], Path],
    content_digest_fn: Callable[[bytes], str],
    error_types: tuple[type[BaseException], ...] = (OSError, ValueError),
) -> tuple[list[PluginFailure], list[PluginFailure]]:
    """Split failures into (pr_violations, pre_existing_baseline_drift).

    A ``drift`` failure whose built HEAD JAR has the exact same content digest as
    the corresponding BASE JAR under ``base_build_root`` was not introduced by
    this PR and is returned in ``pre_existing_baseline_drift``. Non-drift errors
    and any plugin whose content changed relative to base remain blocking.
    """
    pr_violations: list[PluginFailure] = []
    baseline_drifted: list[PluginFailure] = []
    for failure in failures:
        if failure.category != "drift" or failure.module not in head_jars:
            pr_violations.append(failure)
            continue
        try:
            base_jar = find_jar_fn(base_build_root, failure.module)
            base_digest = content_digest_fn(base_jar.read_bytes())
            head_digest = content_digest_fn(head_jars[failure.module])
        except error_types:
            pr_violations.append(failure)
            continue
        if head_digest == base_digest:
            baseline_drifted.append(failure)
        else:
            pr_violations.append(failure)
    return pr_violations, baseline_drifted


def prune_skipped_dependents(
    staged_items: list[dict[str, Any]],
    published_descriptors: dict[str, dict[str, Any]],
    skipped_failures: list[PluginFailure],
    *,
    dependency_range_contains_fn: Callable[[str, str], bool],
) -> tuple[list[dict[str, Any]], dict[str, dict[str, Any]], list[PluginFailure]]:
    """Transitively prune staged plugins with damaged or incompatible required dependencies."""
    remaining_staged = list(staged_items)
    remaining_published = dict(published_descriptors)
    all_skipped = list(skipped_failures)
    skipped_ids = {item.plugin_id for item in all_skipped if item.plugin_id}

    changed = True
    while changed:
        changed = False
        next_staged: list[dict[str, Any]] = []
        for item in remaining_staged:
            descriptor = item["descriptor"]
            plugin_id = descriptor["id"]
            dep_reason = _unsatisfied_dependency_reason(
                descriptor,
                skipped_ids,
                remaining_published,
                dependency_range_contains_fn=dependency_range_contains_fn,
            )
            if dep_reason is not None:
                skipped_ids.add(plugin_id)
                remaining_published.pop(plugin_id, None)
                all_skipped.append(
                    PluginFailure(
                        project=item["entry"]["project"],
                        module=item["module"],
                        plugin_id=plugin_id,
                        version=descriptor["version"],
                        reason=dep_reason,
                        category="dependency",
                    )
                )
                changed = True
                continue
            next_staged.append(item)
        remaining_staged = next_staged

    return remaining_staged, remaining_published, all_skipped


def _unsatisfied_dependency_reason(
    descriptor: dict[str, Any],
    skipped_ids: set[str],
    published_descriptors: dict[str, dict[str, Any]],
    *,
    dependency_range_contains_fn: Callable[[str, str], bool],
) -> str | None:
    for dependency in descriptor.get("dependencies", []):
        if dependency.get("type") != "required":
            continue
        dep_id = dependency["id"]
        dep_range = dependency["version"]
        if dep_id in skipped_ids:
            return (
                f"{descriptor['id']} {descriptor['version']} requires skipped dependency "
                f"{dep_id} {dep_range}"
            )
        target = published_descriptors.get(dep_id)
        if target is None:
            continue
        if not dependency_range_contains_fn(dep_range, target["version"]):
            return (
                f"{descriptor['id']} {descriptor['version']} requires "
                f"{dep_id} {dep_range}, but publication provides {target['version']}"
            )
    return None


def format_aggregated_errors(failures: list[PluginFailure]) -> str:
    """Format one or more plugin failures into a diagnostic error message."""
    if len(failures) == 1:
        return failures[0].reason
    lines = [f"{len(failures)} plugin(s) failed release validation:"]
    for failure in failures:
        lines.append(f"  - {failure.reason}")
    return "\n".join(lines)


def write_release_report(
    path: Path,
    *,
    selected: list[dict[str, Any]],
    skipped: list[PluginFailure],
    baseline_drifted: list[PluginFailure],
    errors: list[PluginFailure],
) -> None:
    """Write a deterministic JSON summary of staged, skipped, and failed plugins."""
    payload = {
        "format": REPORT_FORMAT,
        "schemaVersion": 1,
        "selected": [
            {
                "project": item["entry"]["project"],
                "module": item["module"],
                "plugin_id": item["descriptor"]["id"],
                "version": item["descriptor"]["version"],
            }
            for item in selected
        ],
        "skipped": [failure.to_dict() for failure in skipped],
        "baselineDrifted": [failure.to_dict() for failure in baseline_drifted],
        "errors": [failure.to_dict() for failure in errors],
    }
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
