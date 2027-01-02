"""Market manifest loading, descriptor derivation, and selection validation helpers."""

from __future__ import annotations

import json
import re
import urllib.parse
from pathlib import Path

from plugin_event_metadata import (
    EventMetadataError,
    normalize_event_contracts,
    normalize_event_metadata,
    validate_event_routes,
)
from turboism_dev.paths import repo_root

from turboism_release.market_release_io import parse_java_properties

DESCRIPTOR_ENTRY = "META-INF/turboism/plugin.json"
SIDECAR_NAME = "market-release.json"
MAX_JAR_BYTES = 16 * 1024 * 1024  # 16 MiB contract ceiling
STRICT_VERSION = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")
SOURCE_SHA = re.compile(r"^[0-9a-f]{40}$")
# Catalog v2 release channels, ordered by audience width: stable reaches every installation.
CHANNEL_PREVIEW = "preview"
CHANNEL_STABLE = "stable"
CHANNEL_RANK = {CHANNEL_PREVIEW: 0, CHANNEL_STABLE: 1}
REQUIRED_LOCALES = ("en", "ja", "ko", "zh-Hans", "zh-Hant")
REQUIRED_KEYS = ("plugin.name", "plugin.description")
DEFAULT_REPO_ROOT = repo_root(__file__)
PRODUCTION_CATALOG_KEY_ID = "turboism-official-v1"
PRODUCTION_CATALOG_PUBLIC_KEY_PEM = (
    "-----BEGIN PUBLIC KEY-----\n"
    "MCowBQYDK2VwAyEAInBe/5VBI64eUXrBC+3Wzw6NppxshBXP+ItSwNhLjfM=\n"
    "-----END PUBLIC KEY-----\n"
)

# Mirrors runtime/src/main/java/dev/turboism/core/plugin/PluginJarContract
# RETIRED_PLUGIN_IDS. The Gradle gates are authoritative; this set only keeps
# retired or superseded ids from being selected for publication in the first
# place. dev.turboism.plugin.backup is superseded by
# dev.turboism.plugin.webdav after the webdav-backup rename.
RETIRED_PLUGIN_IDS = frozenset(
    {
        "dev.turboism.plugin.logfilter",
        "dev.turboism.plugin.clipmask",
        "dev.turboism.plugin.perfopt",
        "dev.turboism.plugin.renderopt",
        "dev.turboism.plugin.backup",
    }
)

# Contamination rules are defined in turboism_release.market_release_io.


class MarketError(Exception):
    """Fatal validation/staging failure with a diagnostic message."""


def parse_strict_version(version: str) -> tuple[int, int, int]:
    """Parse strict MAJOR.MINOR.PATCH into an integer 3-tuple."""
    if not isinstance(version, str) or not STRICT_VERSION.match(version):
        raise MarketError(f"version {version!r} is not strict MAJOR.MINOR.PATCH")
    major, minor, patch = version.split(".")
    return int(major), int(minor), int(patch)


def dependency_range_contains(version_range: str, version: str) -> bool:
    """Match runtime VersionRange: exact, bounded half-open, or unbounded half-open interval."""
    strict = r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)"
    if (
        not isinstance(version_range, str)
        or re.fullmatch(rf"{strict}|\[{strict},(?:{strict})?\)", version_range) is None
    ):
        raise MarketError(f"unsupported dependency version range {version_range!r}")
    actual = parse_strict_version(version)
    if version_range.startswith("[") and version_range.endswith(")"):
        bounds = version_range[1:-1].split(",")
        if len(bounds) != 2:
            raise MarketError(f"unsupported dependency version range {version_range!r}")
        lower = parse_strict_version(bounds[0])
        if not bounds[1]:
            return lower <= actual
        upper = parse_strict_version(bounds[1])
        if lower >= upper:
            raise MarketError(f"dependency version range inverted or empty: {version_range!r}")
        return lower <= actual < upper
    return actual == parse_strict_version(version_range)


def _https_url(value: str) -> bool:
    if any(ch.isspace() for ch in value):
        return False
    try:
        parts = urllib.parse.urlsplit(value)
    except ValueError:
        return False
    return parts.scheme == "https" and bool(parts.netloc)


def load_manifest(path: Path) -> list:
    """Load and structurally validate the market manifest; return entries."""
    try:
        raw = path.read_text(encoding="utf-8")
        document = json.loads(raw)
    except (OSError, json.JSONDecodeError) as failure:
        raise MarketError(f"{path}: cannot read manifest: {failure}") from failure
    if not isinstance(document, dict):
        raise MarketError(f"{path}: manifest must be a JSON object")
    unknown = sorted(set(document) - {"schemaVersion", "plugins", "_comment"})
    if unknown:
        raise MarketError(f"{path}: unknown manifest keys: {', '.join(unknown)}")
    if document.get("schemaVersion") != 1:
        raise MarketError(f"{path}: schemaVersion must be 1")
    plugins = document.get("plugins")
    if not isinstance(plugins, list):
        raise MarketError(f"{path}: 'plugins' must be an array")
    entries = []
    for index, item in enumerate(plugins):
        where = f"{path}: plugins[{index}]"
        if not isinstance(item, dict):
            raise MarketError(f"{where}: entry must be a JSON object")
        unknown = sorted(
            set(item)
            - {"project", "channel", "cubismVersions", "repository", "support", "publication"}
        )
        if unknown:
            raise MarketError(f"{where}: unknown entry keys: {', '.join(unknown)}")
        project = item.get("project")
        if not isinstance(project, str) or not re.fullmatch(r":plugins:[a-z0-9-]+", project):
            raise MarketError(f"{where}.project: invalid Gradle project {project!r}")
        channel = item.get("channel")
        if channel not in ("stable", "preview"):
            raise MarketError(f"{where}.channel: must be 'stable' or 'preview', got {channel!r}")
        publication = item.get("publication", "withheld")
        if publication not in ("approved", "withheld"):
            raise MarketError(
                f"{where}.publication: must be 'approved' or 'withheld', got {publication!r}"
            )
        cubism_versions = item.get("cubismVersions")
        if not isinstance(cubism_versions, list):
            raise MarketError(f"{where}.cubismVersions: must be an array")
        for version in cubism_versions:
            if not isinstance(version, str) or not STRICT_VERSION.match(version):
                raise MarketError(
                    f"{where}.cubismVersions: {version!r} is not strict MAJOR.MINOR.PATCH"
                )
        urls = {}
        for key in ("repository", "support"):
            value = item.get(key)
            if not isinstance(value, str) or not _https_url(value):
                raise MarketError(f"{where}.{key}: must be an explicit public HTTPS URL")
            urls[key] = value
        entries.append(
            {
                "project": project,
                "channel": channel,
                "publication": publication,
                "cubismVersions": list(cubism_versions),
                "repository": urls["repository"],
                "support": urls["support"],
            }
        )
    projects = [entry["project"] for entry in entries]
    if len(set(projects)) != len(projects):
        raise MarketError(f"{path}: duplicate project entries")
    if projects != sorted(projects):
        raise MarketError(f"{path}: entries must be ASCII-sorted by project")
    return entries


def plugin_projects(repo_root: Path) -> set:
    """Projects included as ``:plugins:*`` in settings.gradle.kts."""
    settings = repo_root / "settings.gradle.kts"
    try:
        text = settings.read_text(encoding="utf-8")
    except OSError as failure:
        raise MarketError(f"{settings}: cannot read settings: {failure}") from failure
    return {":" + literal.strip('"') for literal in re.findall(r'"plugins:[a-z0-9-]+"', text)}


def descriptor_path(repo_root: Path, module: str) -> Path:
    """Handle descriptor path for repo_root, module."""
    return repo_root / "plugins" / module / "src/main/resources" / DESCRIPTOR_ENTRY


def load_descriptor(repo_root: Path, module: str):
    """Load the tracked descriptor; return (document dict, raw bytes)."""
    path = descriptor_path(repo_root, module)
    if not path.is_file():
        raise MarketError(f"{path}: missing tracked plugin descriptor")
    try:
        raw = path.read_bytes()
        document = json.loads(raw.decode("utf-8"))
    except (OSError, ValueError) as failure:
        raise MarketError(f"{path}: cannot parse descriptor: {failure}") from failure
    if not isinstance(document, dict):
        raise MarketError(f"{path}: descriptor must be a JSON object")
    return document, raw


def derive_descriptor(document: dict, module: str) -> dict:
    """Extract the publication-relevant descriptor data (market subset)."""

    def text(key):
        """Handle text for key."""
        value = document.get(key)
        if not isinstance(value, str) or not value.strip():
            raise MarketError(f"plugins/{module}: descriptor {key!r} must be a nonblank string")
        return value

    schema_version = document.get("schemaVersion")
    if schema_version not in (3, 4, 5):
        raise MarketError(f"plugins/{module}: descriptor schemaVersion must be 3, 4 or 5")
    try:
        event_exports, event_imports = normalize_event_metadata(document, f"plugins/{module}")
        event_contracts = normalize_event_contracts(document, f"plugins/{module}")
    except EventMetadataError as failure:
        raise MarketError(str(failure)) from failure
    plugin_id = text("id")
    if plugin_id in RETIRED_PLUGIN_IDS:
        raise MarketError(f"plugins/{module}: plugin id {plugin_id!r} is retired")
    version = text("version")
    if not STRICT_VERSION.match(version):
        raise MarketError(
            f"plugins/{module}: descriptor version {version!r} is not strict MAJOR.MINOR.PATCH"
        )
    name = text("name")
    description = text("description")
    authors = document.get("authors")
    if not isinstance(authors, list) or not authors:
        raise MarketError(f"plugins/{module}: descriptor authors must be a non-empty list")
    author = authors[0].get("name") if isinstance(authors[0], dict) else None
    if not isinstance(author, str) or not author.strip():
        raise MarketError(
            f"plugins/{module}: descriptor first author name must be a nonblank string"
        )
    category = text("category")
    tags = document.get("tags")
    if (
        not isinstance(tags, list)
        or not tags
        or not all(isinstance(t, str) and t.strip() for t in tags)
    ):
        raise MarketError(f"plugins/{module}: descriptor tags must be a non-empty list of strings")
    turboism_api = text("turboismApi")
    environment = document.get("environment")
    if not isinstance(environment, dict) or not isinstance(environment.get("requiresCubism"), bool):
        raise MarketError(
            f"plugins/{module}: descriptor environment.requiresCubism must be a boolean"
        )
    ui = environment.get("ui", "")
    if not isinstance(ui, str):
        raise MarketError(f"plugins/{module}: descriptor environment.ui must be a string")
    dependencies = document.get("dependencies")
    permissions = document.get("permissions")
    if not isinstance(dependencies, list) or not isinstance(permissions, list):
        raise MarketError(f"plugins/{module}: descriptor dependencies/permissions must be arrays")
    i18n = document.get("i18n")
    if not isinstance(i18n, dict):
        raise MarketError(f"plugins/{module}: descriptor i18n must be an object")
    base_name = i18n.get("baseName")
    if not isinstance(base_name, str) or not base_name.strip():
        raise MarketError(f"plugins/{module}: descriptor i18n.baseName must be a nonblank string")
    locales = i18n.get("locales")
    if not isinstance(locales, list) or not all(isinstance(loc, str) for loc in locales):
        raise MarketError(f"plugins/{module}: descriptor i18n.locales must be an array of strings")
    missing = [locale for locale in REQUIRED_LOCALES if locale not in locales]
    if missing:
        raise MarketError(f"plugins/{module}: descriptor i18n must declare {', '.join(missing)}")
    lifecycle = document.get("lifecycle")
    hot_reload = False
    if lifecycle is not None:
        if not isinstance(lifecycle, dict):
            raise MarketError(f"plugins/{module}: descriptor lifecycle must be an object")
        if "hotReload" in lifecycle:
            if not isinstance(lifecycle["hotReload"], bool):
                raise MarketError(
                    f"plugins/{module}: descriptor lifecycle.hotReload must be a boolean"
                )
            hot_reload = bool(lifecycle["hotReload"])
    return {
        "id": plugin_id,
        "version": version,
        "name": name,
        "description": description,
        "author": author,
        "license": text("license"),
        "category": category,
        "tags": list(tags),
        "turboismApi": turboism_api,
        "environment": {"requiresCubism": environment["requiresCubism"], "ui": ui},
        "dependencies": list(dependencies),
        "permissions": list(permissions),
        "eventExports": event_exports,
        "eventImports": event_imports,
        "eventContracts": event_contracts,
        "hotReload": hot_reload,
        "lifecycle": {"hotReload": hot_reload} if hot_reload else {},
        "i18n": {"baseName": base_name, "locales": list(locales)},
    }


def catalog_name(base_name: str, locale: str) -> str:
    """Java resource naming: zh-Hans -> base_zh_Hans.properties."""
    return base_name + "_" + locale.replace("-", "_") + ".properties"


def required_localizations(read_catalog, base_name: str, locales: list) -> dict:
    """Require nonblank plugin.name/plugin.description in every required locale."""
    result = {}
    for locale in REQUIRED_LOCALES:
        if locale not in locales:
            raise MarketError(f"i18n: locale {locale!r} is not declared")
        catalog = read_catalog(catalog_name(base_name, locale))
        if catalog is None:
            raise MarketError(f"i18n: missing catalog {catalog_name(base_name, locale)}")
        try:
            properties = parse_java_properties(catalog)
        except ValueError as failure:
            raise MarketError(f"i18n: {catalog_name(base_name, locale)}: {failure}") from failure
        entry = {}
        for key in REQUIRED_KEYS:
            value = properties.get(key)
            if not isinstance(value, str) or not value.strip():
                raise MarketError(
                    f"i18n: {catalog_name(base_name, locale)}: {key!r} must be present and nonblank"
                )
            entry[key] = value
        result[locale] = entry
    return result


def source_catalog_reader(repo_root: Path, module: str):
    """Handle source catalog reader for repo_root, module."""

    def read_catalog(name: str):
        """Read catalog."""
        path = repo_root / "plugins" / module / "src/main/resources" / name
        if not path.is_file():
            return None
        try:
            return path.read_text(encoding="utf-8")
        except OSError as failure:
            raise MarketError(f"{path}: cannot read catalog: {failure}") from failure

    return read_catalog


def verify_release_roster_sync(repo_root: Path, manifest_path: Path, entries: list) -> None:
    """Ensure the repository's market manifest stays in sync with market-plugins.txt/release-plugins.txt and cubism-versions.json."""
    default_manifest = (repo_root / "packaging/market-plugins.json").resolve()
    market_roster = repo_root / "packaging/market-plugins.txt"
    release_roster = repo_root / "packaging/release-plugins.txt"
    roster = market_roster if market_roster.is_file() else release_roster
    if manifest_path.resolve() != default_manifest or not roster.is_file():
        return
    expected_projects = [
        line.strip()
        for line in roster.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#") and line.strip() != ":plugins:core"
    ]
    actual_projects = [entry["project"] for entry in entries]
    if actual_projects != expected_projects:
        raise MarketError(
            f"{manifest_path}: project list does not match {roster} "
            f"(expected {expected_projects}, got {actual_projects})"
        )
    for entry in entries:
        if entry["channel"] != "stable":
            raise MarketError(
                f"{manifest_path}: {entry['project']} in release roster must declare channel 'stable'"
            )
        module = entry["project"][len(":plugins:") :]
        cubism_path = (
            repo_root
            / "plugins"
            / module
            / "src/main/resources/META-INF/turboism/cubism-versions.json"
        )
        if cubism_path.is_file():
            try:
                cubism_doc = json.loads(cubism_path.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError) as failure:
                raise MarketError(
                    f"{cubism_path}: cannot parse cubism-versions.json: {failure}"
                ) from failure
            descriptor_doc, _ = load_descriptor(repo_root, module)
            requires_cubism = bool(descriptor_doc.get("environment", {}).get("requiresCubism"))
            expected_versions = (
                list(cubism_doc.get("supportedVersions", [])) if requires_cubism else []
            )
            if entry["cubismVersions"] != expected_versions:
                raise MarketError(
                    f"{manifest_path}: {entry['project']} cubismVersions differs from {cubism_path}"
                )


def _normalize_projects(
    project: str | list[str] | tuple[str, ...] | set[str] | None,
) -> list[str] | None:
    if project is None:
        return None
    if isinstance(project, str):
        return [project] if project else None
    filtered = [item for item in project if item]
    return filtered or None


def select_publishable(
    prepared: list, project: str | list[str] | tuple[str, ...] | set[str] | None = None
) -> list:
    """Restrict publication to approved entries and honor optional exact project(s)."""
    requested = _normalize_projects(project)
    approved_all = [item for item in prepared if item["entry"]["publication"] == "approved"]
    if requested is None:
        return approved_all
    approved_by_project = {item["entry"]["project"]: item for item in approved_all}
    for name in requested:
        if name not in approved_by_project:
            raise MarketError(f"{name!r} is not approved for publication")
    requested_set = set(requested)
    return [item for item in approved_all if item["entry"]["project"] in requested_set]


def verify_withheld_dependencies(
    manifest_path: Path, prepared: list, approved: list, catalog_by_id: dict | None
) -> None:
    """Fail closed when an approved plugin requires a plugin the manifest withholds.

    A withheld plugin may still satisfy dependents when the catalog already carries a
    compatible release, because withholding only stops new publication.
    """
    withheld = {
        item["descriptor"]["id"]: item
        for item in prepared
        if item["entry"]["publication"] != "approved"
    }
    if not withheld:
        return
    approved_ids = {item["descriptor"]["id"] for item in approved}
    for item in approved:
        descriptor = item["descriptor"]
        for dependency in descriptor.get("dependencies", []):
            if dependency.get("type") != "required":
                continue
            dependency_id = dependency["id"]
            if dependency_id in approved_ids or dependency_id not in withheld:
                continue
            if catalog_by_id is not None and _catalog_satisfies(
                catalog_by_id.get(dependency_id), dependency["version"]
            ):
                continue
            raise MarketError(
                f"{manifest_path}: {descriptor['id']} is approved for publication but requires "
                f"{dependency_id} {dependency['version']}, which the manifest withholds and the "
                f"catalog does not provide"
            )


def _catalog_satisfies(catalog_plugin: dict | None, dependency_range: str) -> bool:
    """Return whether any active catalog release of a plugin falls inside a dependency range."""
    if not isinstance(catalog_plugin, dict):
        return False
    for release in catalog_plugin.get("releases", []):
        if not isinstance(release, dict) or release.get("status") != "active":
            continue
        try:
            if dependency_range_contains(dependency_range, release.get("version", "")):
                return True
        except (MarketError, ValueError, TypeError):
            continue
    return False


def validate_selection(repo_root: Path, manifest_path: Path) -> list:
    """Validate the manifest plus source descriptors; return prepared entries."""
    entries = load_manifest(manifest_path)
    if not entries:
        verify_release_roster_sync(repo_root, manifest_path, entries)
        return []
    verify_release_roster_sync(repo_root, manifest_path, entries)
    projects = plugin_projects(repo_root)
    prepared = []
    seen_ids: dict[str, str] = {}
    for entry in entries:
        if entry["project"] == ":plugins:core":
            raise MarketError(f"{manifest_path}: :plugins:core is not selectable for publication")
        if entry["project"] not in projects:
            raise MarketError(
                f"{manifest_path}: {entry['project']} is not a known :plugins:* module"
            )
        module = entry["project"][len(":plugins:") :]
        document, _ = load_descriptor(repo_root, module)
        descriptor = derive_descriptor(document, module)
        if descriptor["id"] in seen_ids:
            raise MarketError(
                f"{manifest_path}: duplicate descriptor id {descriptor['id']!r} "
                f"({seen_ids[descriptor['id']]} and {entry['project']})"
            )
        seen_ids[descriptor["id"]] = entry["project"]
        requires_cubism = descriptor["environment"]["requiresCubism"]
        if requires_cubism and not entry["cubismVersions"]:
            raise MarketError(
                f"{manifest_path}: {entry['project']} requires Cubism, so cubismVersions "
                "must be non-empty exact versions"
            )
        if not requires_cubism and entry["cubismVersions"]:
            raise MarketError(
                f"{manifest_path}: {entry['project']} does not require Cubism, so "
                "cubismVersions must be empty"
            )
        localizations = required_localizations(
            source_catalog_reader(repo_root, module),
            descriptor["i18n"]["baseName"],
            descriptor["i18n"]["locales"],
        )
        prepared.append(
            {
                "entry": entry,
                "module": module,
                "descriptor": descriptor,
                "localizations": localizations,
            }
        )
    try:
        validate_event_routes(
            [item["descriptor"] for item in prepared],
            require_providers=False,
        )
    except EventMetadataError as failure:
        raise MarketError(str(failure)) from failure
    return prepared
