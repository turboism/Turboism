"""Delivery consistency checks between changelogs, roadmap/README counts, and packaging rosters."""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any

RELEASE_PLUGINS_PATH = Path("packaging/release-plugins.txt")
MARKET_PLUGINS_PATH = Path("packaging/market-plugins.txt")
PLUGINS_DIR = Path("plugins")
PLUGIN_DESCRIPTOR_REL = Path("src/main/resources/META-INF/turboism/plugin.json")
MIN_ENFORCED_VERSION = (0, 70, 20)

_SEMVER_RE = re.compile(
    r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z.-]+))?$"
)
_CLAUSE_SPLIT_RE = re.compile(r"(?:[;；。]|(?<=[.!?])\s+)")

_BUNDLED_CLAIM_RE = re.compile(
    r"(?:"
    r"\b(?:official\s+)?bundled\s+plugins?\b"
    r"|\bship(?:s|ped)?\s+bundled\b"
    r"|\bstandard\s+release\s+packages?\b"
    r"|官方内置插件|内置插件"
    r"|公式同梱プラグイン|同梱プラグイン"
    r"|공식\s*번들\s*플러그인|번들\s*플러그인"
    r")",
    re.IGNORECASE,
)

_MARKET_CLAIM_RE = re.compile(
    r"(?:"
    r"\b(?:published|publish|listed|released)\b[^;；。.]*\bPlugin\s+Market(?:place)?\b"
    r"|上架插件市场|发布到插件市场|插件市场发布"
    r"|プラグインマーケット(?:へ|に)(?:公開|掲載)"
    r"|플러그인\s*마켓에\s*(?:게시|등록|출시)"
    r")",
    re.IGNORECASE,
)

_DEV_ONLY_QUALIFIER_RE = re.compile(
    r"(?:"
    r"\bdevelopment-only\b"
    r"|\bsource-repository\b"
    r"|仅源码开发态|仅限开发阶段|开发态插件"
    r"|ソースリポジトリ限定|開発専用"
    r"|소스\s*저장소\s*전용|개발\s*전용"
    r")",
    re.IGNORECASE,
)

_DOC_COUNT_CHECKS: tuple[tuple[Path, re.Pattern[str], str], ...] = (
    (
        Path("docs/ROADMAP.md"),
        re.compile(
            r"\b(\d+)\s+first-party\s+plugins\s+ship\s+in\s+standard\s+release\s+packages\b"
        ),
        "bundled first-party plugin count",
    ),
    (
        Path("README.md"),
        re.compile(r"Standard\s+packages\s+include\s+\*\*(\d+)\s+first-party\s+plugins\*\*"),
        "bundled first-party plugin count",
    ),
    (
        Path("docs/en/README.md"),
        re.compile(r"Standard\s+packages\s+include\s+\*\*(\d+)\s+first-party\s+plugins\*\*"),
        "bundled first-party plugin count",
    ),
    (
        Path("docs/zh/README.md"),
        re.compile(r"标准发行包内置\s+\*\*(\d+)\s+个第一方插件\*\*"),
        "bundled first-party plugin count",
    ),
    (
        Path("docs/ja/README.md"),
        re.compile(r"標準パッケージには\s+\*\*(\d+)\s+個のファーストパーティプラグイン\*\*"),
        "bundled first-party plugin count",
    ),
    (
        Path("docs/ko/README.md"),
        re.compile(r"표준\s+패키지에는\s+\*\*퍼스트파티\s+플러그인\s+(\d+)개\*\*"),
        "bundled first-party plugin count",
    ),
)

# Short/generic single-word slugs that should only match when formatted as code or bold.
_GENERIC_SINGLE_WORD_SLUGS = frozenset({"core", "demo", "parameter"})


def load_plugin_roster(path: Path) -> set[str]:
    """Reads plugin module slugs from a packaging allowlist file."""
    if not path.is_file():
        return set()
    names: set[str] = set()
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if line and not line.startswith("#"):
            names.add(line.removeprefix(":plugins:"))
    return names


def is_enforced_version(version: str) -> bool:
    """Returns True for Unreleased and versions >= 0.70.20 (excluding pre-0.70.20 history)."""
    if version == "Unreleased":
        return True
    match = _SEMVER_RE.fullmatch(version)
    if not match:
        return False
    major, minor, patch = int(match.group(1)), int(match.group(2)), int(match.group(3))
    prerelease = match.group(4)
    core = (major, minor, patch)
    if core > MIN_ENFORCED_VERSION:
        return True
    if core < MIN_ENFORCED_VERSION:
        return False
    return prerelease is None


def _compile_alias_pattern(alias: str, *, require_markdown_emphasis: bool) -> re.Pattern[str]:
    escaped = re.escape(alias)
    if require_markdown_emphasis:
        return re.compile(rf"(?:\*\*{escaped}\*\*|`{escaped}`)", re.IGNORECASE)
    return re.compile(rf"(?<![0-9A-Za-z_-]){escaped}(?![0-9A-Za-z_-])", re.IGNORECASE)


def _discover_plugin_aliases(repo_root: Path) -> dict[str, list[tuple[str, re.Pattern[str]]]]:
    plugins_dir = repo_root / PLUGINS_DIR
    if not plugins_dir.is_dir():
        return {}
    aliases_by_slug: dict[str, list[tuple[str, re.Pattern[str]]]] = {}
    for descriptor_path in sorted(plugins_dir.glob(f"*/{PLUGIN_DESCRIPTOR_REL}")):
        slug = descriptor_path.parents[5].name
        try:
            descriptor = json.loads(descriptor_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError):
            continue
        raw_aliases: list[str] = [slug]
        title_slug = " ".join(part.capitalize() for part in slug.split("-"))
        if title_slug.lower() != slug.lower():
            raw_aliases.append(title_slug)
        display_name = descriptor.get("name")
        if isinstance(display_name, str) and display_name.strip():
            raw_aliases.append(display_name.strip())

        seen: set[str] = set()
        compiled: list[tuple[str, re.Pattern[str]]] = []
        for alias in raw_aliases:
            key = alias.lower()
            if key in seen:
                continue
            seen.add(key)
            require_emphasis = slug in _GENERIC_SINGLE_WORD_SLUGS and " " not in alias
            compiled.append(
                (alias, _compile_alias_pattern(alias, require_markdown_emphasis=require_emphasis))
            )
        aliases_by_slug[slug] = compiled
    return aliases_by_slug


def _matching_plugins(
    clause: str,
    candidate_slugs: set[str],
    aliases_by_slug: dict[str, list[tuple[str, re.Pattern[str]]]],
) -> list[tuple[str, str]]:
    found: list[tuple[str, str]] = []
    for slug in sorted(candidate_slugs):
        for alias, pattern in aliases_by_slug.get(slug, ()):
            if pattern.search(clause):
                found.append((slug, alias))
                break
    return found


def validate_changelog_delivery(
    repo_root: Path,
    document: dict[str, Any],
    *,
    release_plugins: set[str],
    market_plugins: set[str],
) -> list[str]:
    """Checks Unreleased and >= 0.70.20 changelog entries against release/market plugin rosters."""
    aliases_by_slug = _discover_plugin_aliases(repo_root)
    all_slugs = set(aliases_by_slug)
    non_release_slugs = all_slugs - release_plugins
    non_market_slugs = all_slugs - market_plugins

    targets: list[tuple[str, dict[str, Any]]] = []
    unreleased = document.get("unreleased")
    if isinstance(unreleased, dict):
        targets.append(("Unreleased", unreleased))
    for release in document.get("releases", []):
        if isinstance(release, dict):
            version = str(release.get("version", ""))
            if is_enforced_version(version):
                targets.append((version, release))

    errors: list[str] = []
    for version, block in targets:
        sections = block.get("sections", {})
        if not isinstance(sections, dict):
            continue
        for category, items in sections.items():
            if not isinstance(items, list):
                continue
            for item in items:
                if not isinstance(item, dict):
                    continue
                for lang, text in item.items():
                    if not isinstance(text, str) or not text.strip():
                        continue
                    for clause in _CLAUSE_SPLIT_RE.split(text):
                        clause = clause.strip()
                        if not clause or _DEV_ONLY_QUALIFIER_RE.search(clause):
                            continue
                        if _BUNDLED_CLAIM_RE.search(clause):
                            for slug, alias in _matching_plugins(
                                clause, non_release_slugs, aliases_by_slug
                            ):
                                errors.append(
                                    f"changelog {version} ({lang}/{category}): clause describes "
                                    f"'{alias}' (:plugins:{slug}) as bundled, but it is not listed "
                                    f"in {RELEASE_PLUGINS_PATH}"
                                )
                        if _MARKET_CLAIM_RE.search(clause):
                            for slug, alias in _matching_plugins(
                                clause, non_market_slugs, aliases_by_slug
                            ):
                                errors.append(
                                    f"changelog {version} ({lang}/{category}): clause describes "
                                    f"'{alias}' (:plugins:{slug}) as published to Plugin Market, "
                                    f"but it is not listed in {MARKET_PLUGINS_PATH}"
                                )
    return errors


def validate_doc_bundled_counts(repo_root: Path, expected_count: int) -> list[str]:
    """Checks bundled plugin counts in docs/ROADMAP.md and localized READMEs against the roster."""
    errors: list[str] = []
    for rel_path, pattern, label in _DOC_COUNT_CHECKS:
        full_path = repo_root / rel_path
        if not full_path.is_file():
            continue
        text = full_path.read_text(encoding="utf-8")
        match = pattern.search(text)
        if not match:
            errors.append(
                f"{rel_path}: missing expected {label} statement matching "
                f"{RELEASE_PLUGINS_PATH} ({expected_count} plugins)"
            )
            continue
        actual_count = int(match.group(1))
        if actual_count != expected_count:
            errors.append(
                f"{rel_path}: declares {actual_count} bundled first-party plugins, "
                f"expected {expected_count} to match {RELEASE_PLUGINS_PATH}"
            )
    return errors


def validate_delivery_consistency(repo_root: Path, document: dict[str, Any]) -> list[str]:
    """Runs changelog and roadmap/README delivery consistency checks against packaging rosters."""
    release_path = repo_root / RELEASE_PLUGINS_PATH
    if not release_path.is_file():
        return []
    release_plugins = load_plugin_roster(release_path)
    market_path = repo_root / MARKET_PLUGINS_PATH
    market_plugins = load_plugin_roster(market_path) if market_path.is_file() else release_plugins

    errors: list[str] = []
    errors.extend(
        validate_changelog_delivery(
            repo_root,
            document,
            release_plugins=release_plugins,
            market_plugins=market_plugins,
        )
    )
    errors.extend(validate_doc_bundled_counts(repo_root, len(release_plugins)))
    return errors
