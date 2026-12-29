#!/usr/bin/env python3
"""Prune superseded GitHub Actions Gradle build-cache and home snapshots on refs/heads/main."""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Callable
from dataclasses import dataclass
from datetime import datetime
from typing import Any

TARGET_REF = "refs/heads/main"
BUILD_CACHE_KEY_PREFIX = "gradle-build-cache-v2-"
GRADLE_HOME_KEY_PREFIX = "gradle-home-v2|Linux-X64|dev-check"

MIN_RETENTION = 1
MAX_RETENTION = 2
DEFAULT_KEEP_BUILD_CACHE = 1
DEFAULT_KEEP_GRADLE_HOME = 2
PER_PAGE = 100
API_VERSION = "2022-11-28"


@dataclass(frozen=True)
class CacheEntry:
    """Metadata for a single GitHub Actions cache entry."""

    cache_id: int
    key: str
    ref: str
    created_at: str
    size_in_bytes: int


@dataclass(frozen=True)
class PrunePlan:
    """Partition of cache entries into kept, to-delete, and skipped buckets."""

    kept: list[CacheEntry]
    to_delete: list[CacheEntry]
    skipped: list[CacheEntry]


@dataclass(frozen=True)
class PruneSummary:
    """Aggregate result counts and reclaimed byte total from a cache pruning run."""

    kept: int
    deleted: int
    already_gone: int
    skipped: int
    reclaimed_bytes: int
    dry_run: bool


def _parse_created_at(value: str) -> datetime:
    normalized = value.strip()
    if normalized.endswith("Z"):
        normalized = normalized[:-1] + "+00:00"
    return datetime.fromisoformat(normalized)


def _validate_retention(name: str, value: int) -> int:
    if value < MIN_RETENTION or value > MAX_RETENTION:
        raise ValueError(
            f"{name} must be between {MIN_RETENTION} and {MAX_RETENTION} (got {value})"
        )
    return value


def classify_cache_key(key: str) -> str | None:
    """Return the allowlisted pruning bucket for a cache key, or None to skip."""
    if key.startswith(BUILD_CACHE_KEY_PREFIX):
        return "build_cache"
    if key.startswith(GRADLE_HOME_KEY_PREFIX):
        return "gradle_home"
    return None


def parse_cache_entry(raw: dict[str, Any]) -> CacheEntry:
    """Convert a raw GitHub Actions cache API dictionary into a ``CacheEntry``."""
    return CacheEntry(
        cache_id=int(raw["id"]),
        key=str(raw.get("key", "")),
        ref=str(raw.get("ref", "")),
        created_at=str(raw.get("created_at", "")),
        size_in_bytes=int(raw.get("size_in_bytes", 0)),
    )


def select_caches_to_delete(
    entries: list[CacheEntry],
    *,
    target_ref: str = TARGET_REF,
    keep_build_cache: int = DEFAULT_KEEP_BUILD_CACHE,
    keep_gradle_home: int = DEFAULT_KEEP_GRADLE_HOME,
) -> PrunePlan:
    """Partition cache entries into kept, to_delete, and skipped using the strict prefix allowlist."""
    keep_limits = {
        "build_cache": _validate_retention("keep_build_cache", keep_build_cache),
        "gradle_home": _validate_retention("keep_gradle_home", keep_gradle_home),
    }

    buckets: dict[str, list[CacheEntry]] = {"build_cache": [], "gradle_home": []}
    skipped: list[CacheEntry] = []

    for entry in entries:
        if entry.ref != target_ref:
            skipped.append(entry)
            continue
        bucket = classify_cache_key(entry.key)
        if bucket is None:
            skipped.append(entry)
            continue
        buckets[bucket].append(entry)

    kept: list[CacheEntry] = []
    to_delete: list[CacheEntry] = []
    for bucket_name in ("build_cache", "gradle_home"):
        ordered = sorted(
            buckets[bucket_name],
            key=lambda item: (_parse_created_at(item.created_at), item.cache_id),
            reverse=True,
        )
        limit = keep_limits[bucket_name]
        kept.extend(ordered[:limit])
        to_delete.extend(ordered[limit:])

    return PrunePlan(kept=kept, to_delete=to_delete, skipped=skipped)


def _github_headers(token: str) -> dict[str, str]:
    return {
        "Accept": "application/vnd.github+json",
        "Authorization": f"Bearer {token}",
        "X-GitHub-Api-Version": API_VERSION,
        "User-Agent": "turboism-prune-gradle-build-cache",
    }


def list_actions_caches(
    api_base: str,
    repo: str,
    token: str,
    *,
    target_ref: str = TARGET_REF,
    opener: Callable[[urllib.request.Request], Any] = urllib.request.urlopen,
) -> list[CacheEntry]:
    """Fetch all GitHub Actions cache entries for target_ref across all pages."""
    entries: list[CacheEntry] = []
    page = 1
    while True:
        query = urllib.parse.urlencode(
            {"ref": target_ref, "per_page": str(PER_PAGE), "page": str(page)}
        )
        url = f"{api_base.rstrip('/')}/repos/{repo}/actions/caches?{query}"
        request = urllib.request.Request(url, headers=_github_headers(token), method="GET")
        with opener(request) as response:
            payload = json.loads(response.read().decode("utf-8"))
        raw_caches = payload.get("actions_caches", [])
        if not isinstance(raw_caches, list):
            raise RuntimeError(f"Unexpected actions_caches payload on page {page}")
        for raw in raw_caches:
            if isinstance(raw, dict):
                entries.append(parse_cache_entry(raw))
        total_count = int(payload.get("total_count", len(entries)))
        if not raw_caches or len(raw_caches) < PER_PAGE or len(entries) >= total_count:
            break
        page += 1
    return entries


def delete_actions_cache(
    api_base: str,
    repo: str,
    token: str,
    cache_id: int,
    *,
    opener: Callable[[urllib.request.Request], Any] = urllib.request.urlopen,
) -> bool:
    """Delete a single cache entry. Returns True if deleted, False if already gone (HTTP 404)."""
    url = f"{api_base.rstrip('/')}/repos/{repo}/actions/caches/{cache_id}"
    request = urllib.request.Request(url, headers=_github_headers(token), method="DELETE")
    try:
        with opener(request):
            return True
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            return False
        raise


def prune_caches(
    api_base: str,
    repo: str,
    token: str,
    *,
    target_ref: str = TARGET_REF,
    keep_build_cache: int = DEFAULT_KEEP_BUILD_CACHE,
    keep_gradle_home: int = DEFAULT_KEEP_GRADLE_HOME,
    dry_run: bool = False,
    opener: Callable[[urllib.request.Request], Any] = urllib.request.urlopen,
) -> PruneSummary:
    """List, partition, and prune superseded GitHub Actions caches for ``target_ref``."""
    entries = list_actions_caches(api_base, repo, token, target_ref=target_ref, opener=opener)
    plan = select_caches_to_delete(
        entries,
        target_ref=target_ref,
        keep_build_cache=keep_build_cache,
        keep_gradle_home=keep_gradle_home,
    )

    for entry in plan.kept:
        print(
            f"KEEP   id={entry.cache_id} size={entry.size_in_bytes} created_at={entry.created_at} key={entry.key}"
        )

    deleted = 0
    already_gone = 0
    reclaimed_bytes = 0
    for entry in plan.to_delete:
        if dry_run:
            print(
                f"DRYRUN id={entry.cache_id} size={entry.size_in_bytes} created_at={entry.created_at} key={entry.key}"
            )
            deleted += 1
            reclaimed_bytes += entry.size_in_bytes
            continue
        removed = delete_actions_cache(api_base, repo, token, entry.cache_id, opener=opener)
        if removed:
            print(
                f"DELETE id={entry.cache_id} size={entry.size_in_bytes} created_at={entry.created_at} key={entry.key}"
            )
            deleted += 1
            reclaimed_bytes += entry.size_in_bytes
        else:
            print(
                f"GONE   id={entry.cache_id} size={entry.size_in_bytes} created_at={entry.created_at} key={entry.key} (HTTP 404)"
            )
            already_gone += 1

    print(
        f"SUMMARY ref={target_ref} kept={len(plan.kept)} deleted={deleted} "
        f"already_gone={already_gone} skipped={len(plan.skipped)} "
        f"reclaimed_bytes={reclaimed_bytes} dry_run={dry_run}"
    )
    return PruneSummary(
        kept=len(plan.kept),
        deleted=deleted,
        already_gone=already_gone,
        skipped=len(plan.skipped),
        reclaimed_bytes=reclaimed_bytes,
        dry_run=dry_run,
    )


def _parse_bool(value: str) -> bool:
    return value.strip().lower() in {"1", "true", "yes"}


def main(argv: list[str] | None = None) -> int:
    """Parse CLI arguments and prune superseded Gradle caches on ``refs/heads/main``."""
    parser = argparse.ArgumentParser(
        description="Prune superseded Gradle build-cache and Gradle home snapshots on refs/heads/main."
    )
    parser.add_argument(
        "--repo",
        default=os.environ.get("GITHUB_REPOSITORY", ""),
        help="GitHub repository in owner/repo format (defaults to GITHUB_REPOSITORY).",
    )
    parser.add_argument(
        "--api-url",
        default=os.environ.get("GITHUB_API_URL", "https://api.github.com"),
        help="GitHub REST API base URL (defaults to GITHUB_API_URL).",
    )
    parser.add_argument(
        "--keep-build-cache",
        type=int,
        default=int(os.environ.get("KEEP_BUILD_CACHE") or DEFAULT_KEEP_BUILD_CACHE),
        help="Number of newest gradle-build-cache-v2-* snapshots to retain (1 or 2; default: 1).",
    )
    parser.add_argument(
        "--keep-gradle-home",
        type=int,
        default=int(os.environ.get("KEEP_GRADLE_HOME") or DEFAULT_KEEP_GRADLE_HOME),
        help="Number of newest gradle-home-v2|Linux-X64|dev-check snapshots to retain (1 or 2; default: 2).",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        default=_parse_bool(os.environ.get("DRY_RUN", "false")),
        help="Log candidate deletions without calling DELETE.",
    )
    args = parser.parse_args(argv)

    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token:
        print("ERROR: GITHUB_TOKEN is required.", file=sys.stderr)
        return 1
    if not args.repo or "/" not in args.repo:
        print(f"ERROR: invalid --repo value: {args.repo!r}", file=sys.stderr)
        return 1

    try:
        prune_caches(
            args.api_url,
            args.repo,
            token,
            keep_build_cache=args.keep_build_cache,
            keep_gradle_home=args.keep_gradle_home,
            dry_run=args.dry_run,
        )
    except (ValueError, RuntimeError, urllib.error.URLError) as exc:
        print(f"ERROR: failed to prune Gradle caches: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
