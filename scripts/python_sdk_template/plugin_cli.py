#!/usr/bin/env python3
"""Official zero-dependency CLI for scaffolding, validating, and packaging Turboism Python plugins.

Provides three subcommands:

- ``init`` — scaffold or re-identify a Python plugin project with explicit ``environment.requiresCubism``,
  unit test starter, and mypy/pyright type-checking configs.
- ``validate`` — offline preflight validation for both plugin source directories and packaged ``.zip``
  archives, aligned with ``PythonPluginManifestReader``, ``PythonPluginZipInstaller``, and the plugin
  directory preflight contract.
- ``package`` — validate-first deterministic ``.zip`` builder with fixed ZipInfo timestamps, normalized
  POSIX permissions, lexicographical entry ordering, and ``.sha256`` checksum sidecar generation.
"""

from __future__ import annotations

import argparse
import ast
import hashlib
import json
import re
import shutil
import stat
import subprocess
import sys
import urllib.parse
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any

MANIFEST_FILE = "plugin.json"
CANONICAL_FORMAT = "turboism.plugin.meta"
MAX_MANIFEST_BYTES = 64 * 1024
CUBISM_SIDECAR_FILE = "cubism-versions.json"
CUBISM_SIDECAR_FORMAT = "turboism.plugin-cubism-versions/v1"
MAX_SIDECAR_BYTES = 64 * 1024
MAX_SIDECAR_VERSIONS = 256
MAX_SIDECAR_VERSION_LENGTH = 32
MAX_ZIP_BYTES = 32 * 1024 * 1024
MAX_UNCOMPRESSED_BYTES = 128 * 1024 * 1024
MAX_ENTRIES = 2048
MAX_COMPRESSION_RATIO = 200.0
MAX_PERMISSIONS = 64
MAX_TAGS = 12
DETERMINISTIC_ZIP_TIMESTAMP = (1980, 1, 1, 0, 0, 0)
POSIX_FILE_MODE = 0o100644 << 16
POSIX_DIR_MODE = 0o040755 << 16

EXCLUDED_TOP_LEVEL = frozenset(
    {
        ".git",
        ".github",
        ".venv",
        "venv",
        "dist",
        "build",
        "scripts",
        "tests",
        "__pycache__",
        ".pytest_cache",
        ".mypy_cache",
        ".ruff_cache",
        "requirements.txt",
        "pyproject.toml",
        "pyrightconfig.json",
    }
)
EXCLUDED_DIR_NAMES = frozenset(
    {
        "__pycache__",
        ".git",
        ".pytest_cache",
        ".mypy_cache",
        ".ruff_cache",
    }
)
EXCLUDED_FILE_SUFFIXES = frozenset({".pyc", ".pyo"})

ALLOWED_SCHEMA_VERSIONS = frozenset({2, 3, 4, 5})
ALLOWED_LANGUAGES = frozenset({"py", "python"})
ALLOWED_PYTHON_FIELDS = frozenset({"requiresPython", "vendorDir"})
ALLOWED_ENVIRONMENT_FIELDS = frozenset({"requiresCubism", "ui"})
ALLOWED_ENV_UI = frozenset({"none", "swing", "embedded"})
ALLOWED_LIFECYCLE_FIELDS = frozenset({"hotReload"})
ALLOWED_PERMISSION_SCOPES = frozenset({"application", "user"})
ALLOWED_DEPENDENCY_TYPES = frozenset({"required", "optional"})
ALLOWED_DEPENDENCY_ORDERINGS = frozenset({"none", "before", "after"})
OFFICIAL_CATEGORIES = frozenset(
    {
        "modeling",
        "workflow",
        "appearance",
        "analysis",
        "performance",
        "integration",
        "system",
        "development",
    }
)
RESERVED_PLUGIN_IDS = frozenset({"dev.turboism.core", "dev.turboism.runtime.internal"})

_FALLBACK_PERMISSION_IDS = frozenset(
    {
        "turboism.action.register",
        "turboism.action.invoke",
        "turboism.ui.menu.contribute",
        "turboism.ui.toolbar.contribute",
        "turboism.ui.toolbar.main.contribute",
        "turboism.ui.toolbar.palette.contribute",
        "turboism.ui.toolbar.mesh.contribute",
        "turboism.ui.context-menu.contribute",
        "turboism.ui.context-source.read",
        "turboism.ui.overlay.contribute",
        "turboism.ui.viewport.read",
        "turboism.ui.dialog.contribute",
        "turboism.ui.dialog.automate",
        "turboism.ui.panel.contribute",
        "turboism.ui.settings.contribute",
        "turboism.ui.file-chooser.request",
        "turboism.ui.status.notify",
        "turboism.ui.canvas.hint",
        "turboism.ui.appearance.modify",
        "turboism.ui.appearance.observe",
        "turboism.config.plugin.read",
        "turboism.config.plugin.write",
        "turboism.cubism.project.read",
        "turboism.cubism.model.read",
        "turboism.cubism.model.write",
        "turboism.cubism.edit",
        "turboism.cubism.parameter.read",
        "turboism.cubism.mesh.read",
        "turboism.cubism.mesh.automesh.contribute",
        "turboism.cubism.model.observe",
        "turboism.cubism.model.intercept",
        "turboism.cubism.backup.observe",
        "turboism.cubism.selection.observe",
        "turboism.ui.scene-table.observe",
        "turboism.cubism.log.observe",
        "turboism.performance.sample.observe",
        "turboism.action.invocation.observe",
        "turboism.plugin.lifecycle.observe",
        "turboism.cubism.recent-file.read",
        "turboism.ui.recent-preview.contribute",
        "turboism.ui.recent-preview.manage",
        "turboism.event.publish",
        "turboism.event.subscribe",
        "turboism.file.read",
        "turboism.file.write",
        "turboism.performance.stats.read",
        "turboism.host.unsafe",
        "turboism.network.fetch",
        "turboism.process.run",
        "turboism.mcp.connection.read",
        "turboism.mcp.connection.publish",
    }
)


def _load_fallback_reviewed_cubism_versions() -> tuple[str, ...]:
    try:
        candidate = (
            Path(__file__).resolve().parents[2]
            / "compatibility"
            / "cubism"
            / "reviewed-releases.json"
        )
        if candidate.is_file():
            data = json.loads(candidate.read_text(encoding="utf-8"))
            versions: list[str] = []
            for release in data.get("releases", []):
                if isinstance(release, dict) and isinstance(release.get("version"), str):
                    ver = release["version"].strip()
                    if ver and ver not in versions:
                        versions.append(ver)
            if versions:
                return tuple(versions)
    except Exception:
        pass
    return ("5.3.05",)


try:
    from . import _plugin_cli_data as _cli_data  # type: ignore[attr-defined]

    DEFAULT_SDK_VERSION: str = str(_cli_data.SDK_VERSION)
    KNOWN_PERMISSION_IDS: frozenset[str] = frozenset(_cli_data.KNOWN_PERMISSION_IDS)
    REVIEWED_CUBISM_VERSIONS: tuple[str, ...] = tuple(_cli_data.REVIEWED_CUBISM_VERSIONS)
except Exception:
    DEFAULT_SDK_VERSION = "0.70.17"
    KNOWN_PERMISSION_IDS = _FALLBACK_PERMISSION_IDS
    REVIEWED_CUBISM_VERSIONS = _load_fallback_reviewed_cubism_versions()

RE_PLUGIN_ID = re.compile(r"^[a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+$")
RE_SEMVER = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
RE_CUBISM_VERSION = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")
RE_VERSION_RANGE_INTERVAL = re.compile(
    r"^\[((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)),"
    r"((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))?\)$"
)
RE_KEBAB_TOKEN = re.compile(r"^[a-z0-9]+(?:-[a-z0-9]+)*$")
RE_PEP440_CLAUSE = re.compile(r"^\s*(===|~=|==|!=|<=|>=|<|>)\s*([^\s,;]+)\s*$")
RE_PEP440_VERSION = re.compile(
    r"^v?"
    r"(?:(?P<epoch>[0-9]+)!)?"
    r"(?P<release>[0-9]+(?:\.[0-9]+)*)"
    r"(?:[._-]?(?P<preL>alpha|beta|preview|pre|rc|a|b|c)[._-]?(?P<preN>[0-9]+)?)?"
    r"(?:(?:-(?P<postN1>[0-9]+))|(?:[._-]?(?P<postL>post|rev|r)[._-]?(?P<postN2>[0-9]+)?))?"
    r"(?:[._-]?(?P<devL>dev)[._-]?(?P<devN>[0-9]+)?)?"
    r"(?:\+(?P<local>[a-z0-9]+(?:[._-][a-z0-9]+)*))?"
    r"$",
    re.IGNORECASE,
)
RE_PEP440_WILDCARD = re.compile(
    r"^v?(?:(?P<epoch>[0-9]+)!)?(?P<release>[0-9]+(?:\.[0-9]+)*)\.\*$",
    re.IGNORECASE,
)
RE_CLASS_NAME = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
RE_MODULE_SEGMENT = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")


@dataclass(frozen=True)
class ValidationIssue:
    """Single structured validation finding."""

    code: str
    path: str
    message: str


def _base_semver(version: str) -> str:
    """Extract the leading ``MAJOR.MINOR.PATCH`` core from a release version string."""
    match = re.match(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", version.strip())
    return match.group(0) if match else "0.70.17"


def _is_strict_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def is_valid_version_range(value: str) -> bool:
    """Return True when ``value`` is a valid exact version or half-open interval."""
    if not isinstance(value, str) or not value:
        return False
    if RE_SEMVER.fullmatch(value):
        return True
    match = RE_VERSION_RANGE_INTERVAL.fullmatch(value)
    if not match:
        return False
    lower = tuple(int(part) for part in match.group(1).split("."))
    upper_text = match.group(2)
    if upper_text is None:
        return True
    upper = tuple(int(part) for part in upper_text.split("."))
    return lower < upper


def validate_pep440_specifier(specifier: str) -> str | None:
    """Validate a PEP 440 specifier set aligned with ``PythonVersionSpec.java``.

    Returns an error message when invalid, or ``None`` when valid.
    """
    if not isinstance(specifier, str) or not specifier.strip():
        return "python.requiresPython must not be empty"
    trimmed = specifier.strip()
    if len(trimmed) > 128:
        return "python.requiresPython must contain 1-128 characters"
    for raw_part in trimmed.split(","):
        clause = raw_part.strip()
        if not clause:
            return f"Invalid PEP 440 requiresPython specifier: {specifier}"
        match = RE_PEP440_CLAUSE.fullmatch(clause)
        if not match:
            return f"Invalid PEP 440 requiresPython clause '{clause}' in '{specifier}'"
        op = match.group(1)
        token = match.group(2)
        if op == "===":
            continue
        if token.endswith(".*"):
            if op not in ("==", "!="):
                return f"Wildcard '.*' is only allowed with '==' or '!=' in requiresPython: {specifier}"
            if not RE_PEP440_WILDCARD.fullmatch(token):
                return f"Invalid wildcard version '{token}' in requiresPython: {specifier}"
            continue
        ver_match = RE_PEP440_VERSION.fullmatch(token)
        if not ver_match:
            return f"Invalid PEP 440 version '{token}' in requiresPython: {specifier}"
        release_parts = ver_match.group("release").split(".")
        local = ver_match.group("local")
        if op == "~=":
            if len(release_parts) < 2:
                return f"Compatible release operator '~=' requires at least two release segments: {specifier}"
            if local is not None:
                return (
                    f"Local version label is not allowed with '~=' in requiresPython: {specifier}"
                )
        elif op in ("<", "<=", ">", ">=") and local is not None:
            return f"Local version label is not allowed with '{op}' in requiresPython: {specifier}"
    return None


def _is_safe_archive_path(raw_name: str, is_dir: bool) -> bool:
    name = raw_name[:-1] if is_dir and raw_name.endswith("/") else raw_name
    if not name:
        return False
    if "\\" in name or ":" in name or name.startswith("/") or name.endswith("/"):
        return False
    if "\x00" in name or any(ord(ch) < 32 for ch in name):
        return False
    for segment in name.split("/"):
        if segment in ("", ".", ".."):
            return False
    return True


def _normalize_relative_path(raw_path: str) -> str | None:
    normalized = raw_path.replace("\\", "/")
    if normalized.startswith("/") or ":" in normalized:
        return None
    segments: list[str] = []
    for segment in normalized.split("/"):
        if segment in ("", "."):
            continue
        if segment == "..":
            return None
        segments.append(segment)
    return "/".join(segments) if segments else None


def _split_entry(raw_entry: str) -> tuple[str, str] | None:
    if ":" in raw_entry:
        file_part, symbol_part = raw_entry.split(":", 1)
        file_part = file_part.strip()
        symbol_part = symbol_part.strip()
        if not file_part or not symbol_part:
            return None
        return file_part, symbol_part
    return raw_entry.strip(), ""


def _top_level_ast_symbols(source_text: str, filename: str) -> tuple[set[str] | None, str | None]:
    try:
        tree = ast.parse(source_text, filename=filename)
    except SyntaxError as exc:
        return None, f"SyntaxError in {filename} (line {exc.lineno}): {exc.msg}"

    symbols: set[str] = set()
    for node in tree.body:
        if isinstance(node, (ast.ClassDef, ast.FunctionDef, ast.AsyncFunctionDef)):
            symbols.add(node.name)
        elif isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name):
                    symbols.add(target.id)
        elif isinstance(node, ast.AnnAssign) and isinstance(node.target, ast.Name):
            symbols.add(node.target.id)
        elif isinstance(node, ast.ImportFrom):
            for alias in node.names:
                symbols.add(alias.asname or alias.name)
        elif isinstance(node, ast.Import):
            for alias in node.names:
                symbols.add(alias.asname or alias.name.split(".", 1)[0])
    return symbols, None


def _validate_manifest_dict(
    manifest: Any,
    relative_files: dict[str, bytes],
    relative_dirs: set[str],
    *,
    require_turboism_api: bool = False,
) -> list[ValidationIssue]:
    issues: list[ValidationIssue] = []

    if not isinstance(manifest, dict):
        return [
            ValidationIssue(
                "PLUGIN_META_INVALID_JSON", MANIFEST_FILE, "plugin.json must be a JSON object"
            )
        ]

    schema_version = manifest.get("schemaVersion")
    if not _is_strict_int(schema_version) or schema_version not in ALLOWED_SCHEMA_VERSIONS:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_SCHEMA_VERSION",
                "schemaVersion",
                "schemaVersion must be an integer in 2..5",
            )
        )
        effective_schema = 3
    else:
        effective_schema = int(schema_version)

    fmt = manifest.get("format")
    if fmt is not None and fmt != CANONICAL_FORMAT:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_FORMAT", "format", f'format must be "{CANONICAL_FORMAT}"'
            )
        )

    plugin_id = manifest.get("id")
    if (
        not isinstance(plugin_id, str)
        or not RE_PLUGIN_ID.fullmatch(plugin_id)
        or len(plugin_id) > 128
    ):
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_ID",
                "id",
                "id must be a lowercase reverse-domain identifier (e.g. com.example.my-plugin)",
            )
        )
    elif plugin_id in RESERVED_PLUGIN_IDS:
        issues.append(
            ValidationIssue("PLUGIN_RESERVED_ID", "id", f"Plugin id '{plugin_id}' is reserved")
        )

    name = manifest.get("name")
    if not isinstance(name, str) or not name.strip() or len(name) > 120:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_NAME", "name", "name must be a non-empty string (1-120 chars)"
            )
        )

    version = manifest.get("version")
    if not isinstance(version, str) or not RE_SEMVER.fullmatch(version):
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_VERSION", "version", "version must be strict MAJOR.MINOR.PATCH"
            )
        )

    description = manifest.get("description")
    if description is not None and (not isinstance(description, str) or len(description) > 500):
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_DESCRIPTION",
                "description",
                "description must be a string up to 500 characters",
            )
        )

    language = manifest.get("language")
    if not isinstance(language, str) or language.strip().lower() not in ALLOWED_LANGUAGES:
        issues.append(
            ValidationIssue(
                "PYTHON_PLUGIN_BAD_LANGUAGE", "language", "language must be 'py' or 'python'"
            )
        )

    if "entrypoints" in manifest:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_UNKNOWN_FIELD",
                "entrypoints",
                "Python plugin.json must declare 'entry' instead of 'entrypoints'",
            )
        )

    raw_entry = manifest.get("entry")
    if not isinstance(raw_entry, str) or not raw_entry.strip() or len(raw_entry.strip()) > 512:
        issues.append(
            ValidationIssue("PYTHON_PLUGIN_BAD_ENTRY", "entry", "entry must be a non-empty string")
        )
    else:
        split = _split_entry(raw_entry.strip())
        if split is None:
            issues.append(
                ValidationIssue(
                    "PYTHON_PLUGIN_BAD_ENTRY",
                    "entry",
                    f"Invalid Python plugin entry format: {raw_entry}",
                )
            )
        else:
            file_part, symbol_part = split
            rel_entry = _normalize_relative_path(file_part)
            if rel_entry is None or rel_entry not in relative_files:
                issues.append(
                    ValidationIssue(
                        "PYTHON_PLUGIN_MISSING_ENTRY_FILE",
                        "entry",
                        f"Python plugin entry file is missing or invalid: {file_part}",
                    )
                )
            else:
                try:
                    entry_text = relative_files[rel_entry].decode("utf-8")
                except UnicodeDecodeError:
                    issues.append(
                        ValidationIssue(
                            "PYTHON_PLUGIN_ENTRY_ENCODING",
                            "entry",
                            f"Python plugin entry file is not valid UTF-8: {rel_entry}",
                        )
                    )
                else:
                    symbols, syntax_err = _top_level_ast_symbols(entry_text, rel_entry)
                    if syntax_err is not None:
                        issues.append(
                            ValidationIssue("PYTHON_PLUGIN_ENTRY_SYNTAX", "entry", syntax_err)
                        )
                    elif symbol_part and (symbols is None or symbol_part not in symbols):
                        issues.append(
                            ValidationIssue(
                                "PYTHON_PLUGIN_MISSING_ENTRY_SYMBOL",
                                "entry",
                                f"Entry symbol '{symbol_part}' was not found at module level in {rel_entry}",
                            )
                        )

    turboism_api = manifest.get("turboismApi")
    if turboism_api is not None:
        if not isinstance(turboism_api, str) or not is_valid_version_range(turboism_api):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_VERSION_RANGE",
                    "turboismApi",
                    f"Invalid turboismApi version range: {turboism_api!r}",
                )
            )
    elif effective_schema >= 3 or require_turboism_api:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_MISSING", "turboismApi", "Missing required string field: turboismApi"
            )
        )

    environment = manifest.get("environment")
    if not isinstance(environment, dict):
        issues.append(
            ValidationIssue(
                "PLUGIN_META_MISSING_ENVIRONMENT",
                "environment",
                "environment must be an object explicitly declaring boolean 'requiresCubism'",
            )
        )
    else:
        for key in environment:
            if key not in ALLOWED_ENVIRONMENT_FIELDS:
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_UNKNOWN_ENVIRONMENT_FIELD",
                        f"environment.{key}",
                        f"Unknown environment field '{key}'",
                    )
                )
        req_cubism = environment.get("requiresCubism")
        if not isinstance(req_cubism, bool):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_ENVIRONMENT",
                    "environment.requiresCubism",
                    "environment.requiresCubism must be explicitly declared as a boolean (true or false)",
                )
            )
        ui = environment.get("ui")
        if ui is not None and (not isinstance(ui, str) or ui not in ALLOWED_ENV_UI):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_ENVIRONMENT_UI",
                    "environment.ui",
                    f"environment.ui must be one of {sorted(ALLOWED_ENV_UI)}",
                )
            )

    if effective_schema >= 3 and "hotReload" in manifest:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_UNKNOWN_FIELD",
                "hotReload",
                "Use lifecycle.hotReload instead of top-level hotReload in schemaVersion >= 3",
            )
        )
    elif "hotReload" in manifest and "lifecycle" in manifest:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_LIFECYCLE",
                "lifecycle",
                "Cannot declare both hotReload and lifecycle",
            )
        )

    lifecycle = manifest.get("lifecycle")
    if lifecycle is not None:
        if not isinstance(lifecycle, dict):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_LIFECYCLE", "lifecycle", "lifecycle must be an object"
                )
            )
        else:
            for key in lifecycle:
                if key not in ALLOWED_LIFECYCLE_FIELDS:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_UNKNOWN_LIFECYCLE_FIELD",
                            f"lifecycle.{key}",
                            f"Unknown lifecycle field '{key}'",
                        )
                    )
            if "hotReload" in lifecycle and not isinstance(lifecycle["hotReload"], bool):
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_BAD_LIFECYCLE",
                        "lifecycle.hotReload",
                        "lifecycle.hotReload must be boolean",
                    )
                )

    permissions = manifest.get("permissions")
    if permissions is not None:
        if not isinstance(permissions, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_PERMISSIONS", "permissions", "permissions must be an array"
                )
            )
        elif len(permissions) > MAX_PERMISSIONS:
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_TOO_MANY_PERMISSIONS",
                    "permissions",
                    f"permissions must contain at most {MAX_PERMISSIONS} entries",
                )
            )
        else:
            for idx, item in enumerate(permissions):
                item_path = f"permissions[{idx}]"
                if isinstance(item, str):
                    if effective_schema >= 3:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_PERMISSION",
                                item_path,
                                "schemaVersion >= 3 requires permission objects {id, scope, reason}",
                            )
                        )
                    else:
                        perm_id = item.strip()
                        if perm_id not in KNOWN_PERMISSION_IDS:
                            issues.append(
                                ValidationIssue(
                                    "PLUGIN_META_UNKNOWN_PERMISSION",
                                    item_path,
                                    f"Unknown permission id '{perm_id}'",
                                )
                            )
                elif isinstance(item, dict):
                    perm_id = item.get("id")
                    if not isinstance(perm_id, str) or perm_id.strip() not in KNOWN_PERMISSION_IDS:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_UNKNOWN_PERMISSION",
                                f"{item_path}.id",
                                f"Unknown permission id {perm_id!r}",
                            )
                        )
                    scope = item.get("scope")
                    if scope is not None and (
                        not isinstance(scope, str) or scope not in ALLOWED_PERMISSION_SCOPES
                    ):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_PERMISSION_SCOPE",
                                f"{item_path}.scope",
                                f"Permission scope must be one of {sorted(ALLOWED_PERMISSION_SCOPES)}",
                            )
                        )
                    reason = item.get("reason")
                    if effective_schema >= 3 and (
                        not isinstance(reason, str) or not reason.strip()
                    ):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_PERMISSION_REASON",
                                f"{item_path}.reason",
                                "Permission reason must be a non-empty string",
                            )
                        )
                else:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_PERMISSION",
                            item_path,
                            "Permission entry must be a permission object or (v2) string",
                        )
                    )

    category = manifest.get("category")
    if category is not None:
        if not isinstance(category, str) or category not in OFFICIAL_CATEGORIES:
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_CATEGORY",
                    "category",
                    f"category must be one of {sorted(OFFICIAL_CATEGORIES)}",
                )
            )

    tags = manifest.get("tags")
    if tags is not None:
        if not isinstance(tags, list) or len(tags) > MAX_TAGS:
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_TAGS",
                    "tags",
                    f"tags must be an array of at most {MAX_TAGS} tokens",
                )
            )
        else:
            seen_tags: set[str] = set()
            for idx, tag in enumerate(tags):
                if (
                    not isinstance(tag, str)
                    or not (2 <= len(tag) <= 32)
                    or not RE_KEBAB_TOKEN.fullmatch(tag)
                ):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_TAG",
                            f"tags[{idx}]",
                            "tag must be a 2-32 character lowercase kebab-case token",
                        )
                    )
                elif tag in seen_tags:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_DUPLICATE_TAG", f"tags[{idx}]", f"Duplicate tag '{tag}'"
                        )
                    )
                else:
                    seen_tags.add(tag)

    website = manifest.get("website")
    if website is not None:
        if not isinstance(website, str):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_WEBSITE", "website", "website must be an HTTP(S) URL"
                )
            )
        elif website.strip():
            parsed_url = urllib.parse.urlsplit(website.strip())
            if parsed_url.scheme.lower() not in ("http", "https") or not parsed_url.hostname:
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_BAD_WEBSITE",
                        "website",
                        "website must be an absolute HTTP(S) URL",
                    )
                )

    authors = manifest.get("authors")
    if authors is not None:
        if not isinstance(authors, list):
            issues.append(
                ValidationIssue("PLUGIN_META_BAD_AUTHORS", "authors", "authors must be an array")
            )
        else:
            for idx, author in enumerate(authors):
                if isinstance(author, str) and effective_schema == 2:
                    if not author.strip():
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_AUTHOR",
                                f"authors[{idx}]",
                                "Author name cannot be blank",
                            )
                        )
                elif isinstance(author, dict):
                    aname = author.get("name")
                    if not isinstance(aname, str) or not aname.strip() or len(aname) > 120:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_AUTHOR",
                                f"authors[{idx}].name",
                                "Author name must be a non-empty string (1-120 chars)",
                            )
                        )
                else:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_AUTHOR", f"authors[{idx}]", "Author must be an object"
                        )
                    )

    python_cfg = manifest.get("python")
    if python_cfg is not None:
        if not isinstance(python_cfg, dict):
            issues.append(
                ValidationIssue("PYTHON_CONFIG_INVALID", "python", "python must be an object")
            )
        else:
            for key in python_cfg:
                if key not in ALLOWED_PYTHON_FIELDS:
                    issues.append(
                        ValidationIssue(
                            "PYTHON_CONFIG_UNKNOWN_FIELD",
                            f"python.{key}",
                            f"Unknown python manifest field: {key}",
                        )
                    )
            req_py = python_cfg.get("requiresPython")
            if req_py is not None:
                if not isinstance(req_py, str):
                    issues.append(
                        ValidationIssue(
                            "PYTHON_REQUIRES_INVALID",
                            "python.requiresPython",
                            "python.requiresPython must be a string",
                        )
                    )
                else:
                    py_err = validate_pep440_specifier(req_py)
                    if py_err is not None:
                        issues.append(
                            ValidationIssue(
                                "PYTHON_REQUIRES_INVALID", "python.requiresPython", py_err
                            )
                        )

            vendor_dir = python_cfg.get("vendorDir")
            if vendor_dir is not None:
                if (
                    not isinstance(vendor_dir, str)
                    or not vendor_dir.strip()
                    or len(vendor_dir.strip()) > 512
                ):
                    issues.append(
                        ValidationIssue(
                            "PYTHON_VENDOR_DIR_INVALID",
                            "python.vendorDir",
                            "python.vendorDir must be a non-empty relative path (1-512 chars)",
                        )
                    )
                else:
                    norm_vendor = _normalize_relative_path(vendor_dir.strip())
                    if norm_vendor is None:
                        issues.append(
                            ValidationIssue(
                                "PYTHON_VENDOR_DIR_UNSAFE",
                                "python.vendorDir",
                                f"python.vendorDir must be a safe relative path inside the plugin: {vendor_dir}",
                            )
                        )
                    elif norm_vendor not in relative_dirs:
                        issues.append(
                            ValidationIssue(
                                "PYTHON_VENDOR_DIR_MISSING",
                                "python.vendorDir",
                                f"python.vendorDir does not exist or is not a directory: {vendor_dir}",
                            )
                        )

    return issues


def _reject_duplicate_json_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    result: dict[str, Any] = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"Duplicate JSON key: {key!r}")
        result[key] = value
    return result


def _validate_cubism_version_list(
    raw_versions: Any, field: str
) -> tuple[list[str], list[ValidationIssue]]:
    if not isinstance(raw_versions, list) or len(raw_versions) == 0:
        return [], [
            ValidationIssue(
                "CUBISM_SIDECAR_MISSING_VERSIONS",
                f"{CUBISM_SIDECAR_FILE}:{field}",
                f"{field} must be a non-empty array",
            )
        ]
    if len(raw_versions) > MAX_SIDECAR_VERSIONS:
        return [], [
            ValidationIssue(
                "CUBISM_SIDECAR_TOO_MANY_VERSIONS",
                f"{CUBISM_SIDECAR_FILE}:{field}",
                f"{field} declares more than {MAX_SIDECAR_VERSIONS} versions",
            )
        ]
    issues: list[ValidationIssue] = []
    versions: list[str] = []
    seen: set[str] = set()
    for idx, item in enumerate(raw_versions):
        if (
            not isinstance(item, str)
            or len(item) > MAX_SIDECAR_VERSION_LENGTH
            or not RE_CUBISM_VERSION.fullmatch(item)
        ):
            issues.append(
                ValidationIssue(
                    "CUBISM_SIDECAR_BAD_VERSION",
                    f"{CUBISM_SIDECAR_FILE}:{field}[{idx}]",
                    f"{field}[{idx}] is not a MAJOR.MINOR.PATCH version",
                )
            )
            continue
        if item in seen:
            issues.append(
                ValidationIssue(
                    "CUBISM_SIDECAR_DUPLICATE_VERSION",
                    f"{CUBISM_SIDECAR_FILE}:{field}[{idx}]",
                    f"{field}[{idx}] repeats a declared version",
                )
            )
            continue
        seen.add(item)
        versions.append(item)
    return versions, issues


def validate_cubism_sidecar_bytes(
    sidecar_bytes: bytes, expected_plugin_id: str | None
) -> list[ValidationIssue]:
    """Validate ``cubism-versions.json`` bytes against ``CubismVersionSidecar`` rules."""
    if len(sidecar_bytes) > MAX_SIDECAR_BYTES:
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_TOO_LARGE",
                CUBISM_SIDECAR_FILE,
                f"sidecar exceeds {MAX_SIDECAR_BYTES} bytes",
            )
        ]
    try:
        text = sidecar_bytes.decode("utf-8")
    except UnicodeDecodeError as exc:
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_INVALID_JSON",
                CUBISM_SIDECAR_FILE,
                f"sidecar is not valid UTF-8 JSON: {exc}",
            )
        ]
    if not text.strip():
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_NOT_AN_OBJECT",
                CUBISM_SIDECAR_FILE,
                "sidecar root must be a JSON object",
            )
        ]
    try:
        document = json.loads(text, object_pairs_hook=_reject_duplicate_json_keys)
    except (json.JSONDecodeError, ValueError) as exc:
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_INVALID_JSON",
                CUBISM_SIDECAR_FILE,
                f"sidecar is not a readable JSON document: {exc}",
            )
        ]
    if not isinstance(document, dict):
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_NOT_AN_OBJECT",
                CUBISM_SIDECAR_FILE,
                "sidecar root must be a JSON object",
            )
        ]

    issues: list[ValidationIssue] = []
    fmt = document.get("format")
    if not isinstance(fmt, str) or fmt != CUBISM_SIDECAR_FORMAT:
        issues.append(
            ValidationIssue(
                "CUBISM_SIDECAR_BAD_FORMAT",
                f"{CUBISM_SIDECAR_FILE}:format",
                f"format must be {CUBISM_SIDECAR_FORMAT}",
            )
        )
    declared_plugin = document.get("plugin")
    if not isinstance(declared_plugin, str) or (
        expected_plugin_id is not None and declared_plugin != expected_plugin_id
    ):
        issues.append(
            ValidationIssue(
                "CUBISM_SIDECAR_PLUGIN_MISMATCH",
                f"{CUBISM_SIDECAR_FILE}:plugin",
                "plugin must equal the owning descriptor id",
            )
        )
    supported, supported_issues = _validate_cubism_version_list(
        document.get("supportedVersions"), "supportedVersions"
    )
    issues.extend(supported_issues)
    if "fullFeatureVersions" in document:
        full_features, ff_issues = _validate_cubism_version_list(
            document.get("fullFeatureVersions"), "fullFeatureVersions"
        )
        issues.extend(ff_issues)
        if not supported_issues and not ff_issues:
            supported_set = set(supported)
            if any(ver not in supported_set for ver in full_features):
                issues.append(
                    ValidationIssue(
                        "CUBISM_SIDECAR_FULL_FEATURE_NOT_SUPPORTED",
                        f"{CUBISM_SIDECAR_FILE}:fullFeatureVersions",
                        "fullFeatureVersions must be a subset of supportedVersions",
                    )
                )
    return issues


def _validate_optional_cubism_sidecar(
    manifest: Any,
    relative_files: dict[str, bytes],
    relative_dirs: set[str],
) -> list[ValidationIssue]:
    expected_plugin_id = (
        manifest.get("id")
        if isinstance(manifest, dict) and isinstance(manifest.get("id"), str)
        else None
    )
    if CUBISM_SIDECAR_FILE in relative_dirs:
        return [
            ValidationIssue(
                "CUBISM_SIDECAR_UNREADABLE",
                CUBISM_SIDECAR_FILE,
                f"{CUBISM_SIDECAR_FILE} must be a regular file",
            )
        ]
    sidecar_bytes = relative_files.get(CUBISM_SIDECAR_FILE)
    if sidecar_bytes is None:
        return []
    return validate_cubism_sidecar_bytes(sidecar_bytes, expected_plugin_id)


def validate_directory(
    plugin_dir: Path,
    *,
    require_turboism_api: bool = False,
) -> list[ValidationIssue]:
    """Validate an unpacked Python plugin source directory."""
    if not plugin_dir.exists() or not plugin_dir.is_dir():
        return [
            ValidationIssue(
                "PLUGIN_DIR_MISSING", str(plugin_dir), f"Plugin directory not found: {plugin_dir}"
            )
        ]
    if plugin_dir.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_DIR_SYMLINK", str(plugin_dir), "Plugin directory must not be a symlink"
            )
        ]

    manifest_path = plugin_dir / MANIFEST_FILE
    if not manifest_path.exists() or not manifest_path.is_file() or manifest_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_META_MISSING", MANIFEST_FILE, f"Missing regular {MANIFEST_FILE}"
            )
        ]

    manifest_bytes = manifest_path.read_bytes()
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ]

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ]

    issues: list[ValidationIssue] = []
    relative_files: dict[str, bytes] = {}
    relative_dirs: set[str] = set()
    total_bytes = 0
    entry_count = 0

    for child in sorted(plugin_dir.iterdir()):
        name = child.name
        if name in EXCLUDED_TOP_LEVEL or name.startswith("."):
            continue
        if child.is_symlink():
            issues.append(
                ValidationIssue("ARCHIVE_SYMLINK", name, f"Symbolic links are not allowed: {name}")
            )
            continue
        if child.is_file():
            if child.suffix in EXCLUDED_FILE_SUFFIXES:
                continue
            data = child.read_bytes()
            relative_files[name] = data
            total_bytes += len(data)
            entry_count += 1
        elif child.is_dir():
            relative_dirs.add(name)
            for item in sorted(child.rglob("*")):
                rel_parts = item.relative_to(plugin_dir).parts
                if any(part in EXCLUDED_DIR_NAMES for part in rel_parts):
                    continue
                rel = item.relative_to(plugin_dir).as_posix()
                if item.is_symlink():
                    issues.append(
                        ValidationIssue(
                            "ARCHIVE_SYMLINK", rel, f"Symbolic links are not allowed: {rel}"
                        )
                    )
                    continue
                if item.is_dir():
                    relative_dirs.add(rel)
                elif item.is_file():
                    if item.suffix in EXCLUDED_FILE_SUFFIXES:
                        continue
                    data = item.read_bytes()
                    relative_files[rel] = data
                    total_bytes += len(data)
                    entry_count += 1

    if entry_count > MAX_ENTRIES:
        issues.append(
            ValidationIssue(
                "ARCHIVE_TOO_MANY_ENTRIES",
                ".",
                f"Plugin has {entry_count} files (max {MAX_ENTRIES})",
            )
        )
    if total_bytes > MAX_UNCOMPRESSED_BYTES:
        issues.append(
            ValidationIssue(
                "ARCHIVE_TOO_LARGE",
                ".",
                f"Uncompressed plugin size ({total_bytes} bytes) exceeds {MAX_UNCOMPRESSED_BYTES} bytes",
            )
        )

    issues.extend(
        _validate_manifest_dict(
            manifest,
            relative_files,
            relative_dirs,
            require_turboism_api=require_turboism_api,
        )
    )
    issues.extend(_validate_optional_cubism_sidecar(manifest, relative_files, relative_dirs))
    return issues


def validate_zip(
    zip_path: Path,
    *,
    require_turboism_api: bool = False,
) -> list[ValidationIssue]:
    """Validate a packaged Python plugin ``.zip`` archive."""
    if not zip_path.exists() or not zip_path.is_file() or zip_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_ZIP_UNREADABLE",
                str(zip_path),
                f"ZIP file is missing or unreadable: {zip_path}",
            )
        ]

    zip_size = zip_path.stat().st_size
    if zip_size <= 0 or zip_size > MAX_ZIP_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_ZIP_TOO_LARGE",
                str(zip_path),
                f"Python plugin ZIP must be between 1 byte and {MAX_ZIP_BYTES} bytes",
            )
        ]

    issues: list[ValidationIssue] = []
    try:
        zf_ctx = zipfile.ZipFile(zip_path, "r")
    except zipfile.BadZipFile as exc:
        return [
            ValidationIssue(
                "PYTHON_PLUGIN_ZIP_INVALID", str(zip_path), f"Invalid ZIP archive: {exc}"
            )
        ]

    with zf_ctx as zf:
        infos = zf.infolist()
        if len(infos) > MAX_ENTRIES:
            issues.append(
                ValidationIssue(
                    "ARCHIVE_TOO_MANY_ENTRIES",
                    str(zip_path),
                    f"ZIP has {len(infos)} entries (max {MAX_ENTRIES})",
                )
            )

        seen_lower: dict[str, str] = {}
        file_bytes_raw: dict[str, bytes] = {}
        dir_paths_raw: set[str] = set()
        total_uncompressed = 0

        for info in infos:
            is_dir = info.is_dir()
            name = info.filename
            if not _is_safe_archive_path(name, is_dir):
                issues.append(
                    ValidationIssue("ARCHIVE_PATH_UNSAFE", name, f"Unsafe ZIP entry path: {name}")
                )
                continue

            mode = (info.external_attr >> 16) & 0o170000
            if mode == stat.S_IFLNK:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_SYMLINK", name, f"ZIP entry must not be a symlink: {name}"
                    )
                )
                continue

            normalized = name[:-1] if is_dir and name.endswith("/") else name
            lower_key = normalized.lower()
            if lower_key in seen_lower:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_PATH_COLLISION",
                        name,
                        f"Conflicting ZIP entry path: {name} collides with {seen_lower[lower_key]}",
                    )
                )
                continue
            seen_lower[lower_key] = name

            if is_dir:
                dir_paths_raw.add(normalized)
                continue

            total_uncompressed += info.file_size
            if total_uncompressed > MAX_UNCOMPRESSED_BYTES:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_TOO_LARGE",
                        name,
                        f"Uncompressed ZIP size exceeds {MAX_UNCOMPRESSED_BYTES} bytes",
                    )
                )
                return issues

            if (
                info.compress_size > 0
                and (info.file_size / info.compress_size) > MAX_COMPRESSION_RATIO
            ):
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_COMPRESSION_RATIO",
                        name,
                        f"Compression ratio for {name} exceeds {MAX_COMPRESSION_RATIO}:1",
                    )
                )
                continue
            if info.compress_size == 0 and info.file_size > 0:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_COMPRESSION_RATIO",
                        name,
                        f"Suspicious zero compressed size with non-empty payload for {name}",
                    )
                )
                continue

            payload = zf.read(info)
            if len(payload) > MAX_UNCOMPRESSED_BYTES:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_TOO_LARGE", name, f"Entry {name} exceeds uncompressed size cap"
                    )
                )
                return issues
            file_bytes_raw[normalized] = payload
            parent = normalized.rsplit("/", 1)[0] if "/" in normalized else ""
            while parent:
                dir_paths_raw.add(parent)
                parent = parent.rsplit("/", 1)[0] if "/" in parent else ""

    if issues:
        return issues

    root_prefix = ""
    if MANIFEST_FILE not in file_bytes_raw:
        top_levels = {
            path.split("/", 1)[0]
            for path in (*file_bytes_raw.keys(), *dir_paths_raw)
            if path.split("/", 1)[0] != "__MACOSX"
        }
        if len(top_levels) == 1:
            single = next(iter(top_levels))
            if f"{single}/{MANIFEST_FILE}" in file_bytes_raw:
                root_prefix = f"{single}/"
            else:
                return [
                    ValidationIssue(
                        "PLUGIN_META_MISSING",
                        MANIFEST_FILE,
                        "ZIP archive must contain plugin.json at root or inside a single folder",
                    )
                ]
        else:
            return [
                ValidationIssue(
                    "PLUGIN_META_MISSING",
                    MANIFEST_FILE,
                    "ZIP archive must contain plugin.json at root or inside a single folder",
                )
            ]

    relative_files: dict[str, bytes] = {}
    for path, payload in file_bytes_raw.items():
        if root_prefix:
            if path.startswith(root_prefix):
                relative_files[path[len(root_prefix) :]] = payload
        else:
            relative_files[path] = payload

    relative_dirs: set[str] = set()
    for dpath in dir_paths_raw:
        if root_prefix:
            if dpath.startswith(root_prefix):
                trimmed = dpath[len(root_prefix) :]
                if trimmed:
                    relative_dirs.add(trimmed)
        elif dpath:
            relative_dirs.add(dpath)

    manifest_bytes = relative_files.get(MANIFEST_FILE)
    if manifest_bytes is None:
        return [
            ValidationIssue("PLUGIN_META_MISSING", MANIFEST_FILE, "Missing plugin.json in archive")
        ]
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ]

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ]

    issues.extend(
        _validate_manifest_dict(
            manifest,
            relative_files,
            relative_dirs,
            require_turboism_api=require_turboism_api,
        )
    )
    issues.extend(_validate_optional_cubism_sidecar(manifest, relative_files, relative_dirs))
    return issues


def validate_target(target: Path) -> list[ValidationIssue]:
    """Validate either a plugin source directory or a ``.zip`` archive."""
    if target.is_file() and target.suffix.lower() == ".zip":
        return validate_zip(target)
    return validate_directory(target)


def _sanitize_filename(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]", "_", value)


def _read_requirements(req_path: Path) -> list[str]:
    if not req_path.is_file():
        return []
    lines: list[str] = []
    for raw in req_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        lines.append(line)
    return lines


def _vendor_dependencies(project_root: Path, vendor_dir: Path, req_path: Path) -> None:
    reqs = _read_requirements(req_path)
    if vendor_dir.exists():
        shutil.rmtree(vendor_dir)
    vendor_dir.mkdir(parents=True, exist_ok=True)
    if not reqs:
        return
    cmd = [
        sys.executable,
        "-m",
        "pip",
        "install",
        "--only-binary=:all:",
        "--platform",
        "any",
        "--implementation",
        "py",
        "--abi",
        "none",
        "--no-compile",
        "--upgrade",
        "--target",
        str(vendor_dir),
        "-r",
        str(req_path),
    ]
    subprocess.run(cmd, cwd=project_root, check=True)


def _collect_package_entries(
    project_root: Path, vendor_rel: str | None
) -> tuple[list[tuple[str, bytes]], list[str]]:
    file_entries: list[tuple[str, bytes]] = []
    dir_entries: set[str] = set()

    for child in sorted(project_root.iterdir()):
        name = child.name
        if name in EXCLUDED_TOP_LEVEL or name.startswith("."):
            continue
        if child.is_symlink():
            raise ValueError(f"Symbolic links are not allowed in plugin archives: {child}")
        if child.is_file():
            if child.suffix in EXCLUDED_FILE_SUFFIXES:
                continue
            file_entries.append((name, child.read_bytes()))
        elif child.is_dir():
            has_files = False
            for item in sorted(child.rglob("*")):
                rel_parts = item.relative_to(project_root).parts
                if any(part in EXCLUDED_DIR_NAMES for part in rel_parts):
                    continue
                if item.is_symlink():
                    raise ValueError(f"Symbolic links are not allowed in plugin archives: {item}")
                if item.is_file():
                    if item.suffix in EXCLUDED_FILE_SUFFIXES:
                        continue
                    rel = item.relative_to(project_root).as_posix()
                    file_entries.append((rel, item.read_bytes()))
                    has_files = True
            if not has_files and vendor_rel and name == vendor_rel.split("/", 1)[0]:
                dir_entries.add(vendor_rel.rstrip("/") + "/")

    if vendor_rel:
        norm_vendor = vendor_rel.strip("/")
        if not any(rel.startswith(norm_vendor + "/") for rel, _ in file_entries):
            dir_entries.add(norm_vendor + "/")

    file_entries.sort(key=lambda item: item[0])
    return file_entries, sorted(dir_entries)


def package_plugin(
    project_root: Path,
    *,
    output: Path | None = None,
    skip_vendor: bool = False,
    write_sha256: bool = True,
) -> tuple[Path, str]:
    """Validate and package a Python plugin directory into a deterministic ``.zip`` and ``.sha256``."""
    project_root = project_root.resolve()
    manifest_path = project_root / MANIFEST_FILE
    if not manifest_path.is_file():
        raise ValueError(f"Missing {MANIFEST_FILE} in {project_root}")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    python_cfg = manifest.get("python")
    vendor_rel: str | None = None
    if isinstance(python_cfg, dict) and python_cfg.get("vendorDir") is not None:
        raw_vendor = str(python_cfg["vendorDir"]).strip()
        norm_vendor = _normalize_relative_path(raw_vendor)
        if norm_vendor is None:
            raise ValueError(
                f"python.vendorDir must be a safe relative path inside the plugin: {raw_vendor}"
            )
        vendor_rel = norm_vendor
        vendor_dir = project_root / norm_vendor
        if not skip_vendor:
            _vendor_dependencies(project_root, vendor_dir, project_root / "requirements.txt")
        elif not vendor_dir.exists():
            vendor_dir.mkdir(parents=True, exist_ok=True)

    issues = validate_directory(project_root, require_turboism_api=True)
    if issues:
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in issues)
        raise ValueError(f"Plugin validation failed before packaging:\n{formatted}")

    plugin_id = str(manifest["id"]).strip()
    version = str(manifest["version"]).strip()
    if output is None:
        dist_dir = project_root / "dist"
        dist_dir.mkdir(parents=True, exist_ok=True)
        zip_path = dist_dir / f"{_sanitize_filename(plugin_id)}-{_sanitize_filename(version)}.zip"
    else:
        zip_path = output.resolve()
        zip_path.parent.mkdir(parents=True, exist_ok=True)

    file_entries, dir_entries = _collect_package_entries(project_root, vendor_rel)
    all_entries: list[tuple[str, bytes | None]] = [
        *((d, None) for d in dir_entries),
        *((name, payload) for name, payload in file_entries),
    ]
    all_entries.sort(key=lambda item: item[0])

    tmp_path = zip_path.with_suffix(zip_path.suffix + ".tmp")
    with zipfile.ZipFile(tmp_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for arcname, payload in all_entries:
            info = zipfile.ZipInfo(arcname, date_time=DETERMINISTIC_ZIP_TIMESTAMP)
            info.create_system = 3
            if payload is None:
                info.compress_type = zipfile.ZIP_STORED
                info.external_attr = POSIX_DIR_MODE
                zf.writestr(info, b"")
            else:
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = POSIX_FILE_MODE
                zf.writestr(info, payload)

    zip_issues = validate_zip(tmp_path, require_turboism_api=True)
    if zip_issues:
        tmp_path.unlink(missing_ok=True)
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in zip_issues)
        raise ValueError(f"Packaged ZIP failed post-build validation:\n{formatted}")

    tmp_path.replace(zip_path)
    digest = hashlib.sha256(zip_path.read_bytes()).hexdigest()
    if write_sha256:
        sha_path = Path(f"{zip_path}.sha256")
        sha_path.write_text(f"{digest}  {zip_path.name}\n", encoding="utf-8")
    return zip_path, digest


def _parse_bool(value: str) -> bool:
    lowered = value.strip().lower()
    if lowered in ("1", "true", "yes", "y"):
        return True
    if lowered in ("0", "false", "no", "n"):
        return False
    raise argparse.ArgumentTypeError(f"Expected boolean value (true/false), got: {value!r}")


def _prompt_value(label: str, default: str, non_interactive: bool) -> str:
    if non_interactive:
        return default
    try:
        entered = input(f"{label} [{default}]: ").strip()
    except EOFError:
        return default
    return entered or default


def _normalize_module_path(module_arg: str) -> str:
    cleaned = module_arg.strip().replace("\\", "/")
    if not cleaned.endswith(".py"):
        cleaned += ".py"
    norm = _normalize_relative_path(cleaned)
    if norm is None or not norm.endswith(".py"):
        raise ValueError(f"Invalid Python module path: {module_arg!r}")
    stem = norm[:-3]
    for seg in stem.split("/"):
        if not RE_MODULE_SEGMENT.fullmatch(seg):
            raise ValueError(f"Module path segment '{seg}' must be a valid Python identifier")
    return norm


def _render_starter_plugin(plugin_id: str, class_name: str, requires_cubism: bool) -> str:
    action_id = f"{plugin_id}.bump-angle" if requires_cubism else f"{plugin_id}.ping"
    action_label = "Bump Angle X (+5)" if requires_cubism else "Ping Plugin"
    if requires_cubism:
        return (
            '"""Starter full-lifecycle Turboism Python plugin."""\n'
            "\n"
            "from __future__ import annotations\n"
            "\n"
            "from typing import Any\n"
            "\n"
            "from turboism.action import Action\n"
            "from turboism.cubism.id import ParameterId\n"
            "from turboism.plugin import PluginContext\n"
            "\n"
            "\n"
            f"class {class_name}:\n"
            '    """Registers a sample action that nudges ParamAngleX on the active model."""\n'
            "\n"
            "    def __init__(self) -> None:\n"
            "        self.ctx: PluginContext | None = None\n"
            "        self.registration: Any = None\n"
            "\n"
            "    def init(self, ctx: PluginContext) -> None:\n"
            "        self.ctx = ctx\n"
            f'        ctx.logger().info("{class_name} initialized")\n'
            "\n"
            "    def enable(self) -> None:\n"
            "        if self.ctx is None:\n"
            "            return\n"
            "        ctx = self.ctx\n"
            "\n"
            "        def bump_angle(_action_context: Any) -> None:\n"
            "            model = ctx.cubism().model().active()\n"
            "            if model is None:\n"
            "                return\n"
            '            parameter = model.parameters().find_by_id(ParameterId("ParamAngleX"))\n'
            "            if parameter is not None:\n"
            "                parameter.set_value(parameter.get_value() + 5.0)\n"
            "\n"
            "        self.registration = ctx.actions().register(\n"
            f'            "{action_id}",\n'
            f'            Action.of("{action_id}", "{action_label}", bump_angle),\n'
            "        )\n"
            "\n"
            "    def disable(self) -> None:\n"
            "        if self.registration is not None:\n"
            "            self.registration.close()\n"
            "            self.registration = None\n"
            "\n"
            "    def shutdown(self) -> None:\n"
            "        self.disable()\n"
            "        self.ctx = None\n"
        )
    return (
        '"""Starter full-lifecycle Turboism Python plugin."""\n'
        "\n"
        "from __future__ import annotations\n"
        "\n"
        "from typing import Any\n"
        "\n"
        "from turboism.action import Action\n"
        "from turboism.plugin import PluginContext\n"
        "\n"
        "\n"
        f"class {class_name}:\n"
        '    """Registers a sample action without requiring a Cubism Editor session."""\n'
        "\n"
        "    def __init__(self) -> None:\n"
        "        self.ctx: PluginContext | None = None\n"
        "        self.registration: Any = None\n"
        "\n"
        "    def init(self, ctx: PluginContext) -> None:\n"
        "        self.ctx = ctx\n"
        f'        ctx.logger().info("{class_name} initialized")\n'
        "\n"
        "    def enable(self) -> None:\n"
        "        if self.ctx is None:\n"
        "            return\n"
        "        ctx = self.ctx\n"
        "\n"
        "        def handle_ping(_action_context: Any) -> None:\n"
        f'            ctx.logger().info("{class_name} action invoked")\n'
        "\n"
        "        self.registration = ctx.actions().register(\n"
        f'            "{action_id}",\n'
        f'            Action.of("{action_id}", "{action_label}", handle_ping),\n'
        "        )\n"
        "\n"
        "    def disable(self) -> None:\n"
        "        if self.registration is not None:\n"
        "            self.registration.close()\n"
        "            self.registration = None\n"
        "\n"
        "    def shutdown(self) -> None:\n"
        "        self.disable()\n"
        "        self.ctx = None\n"
    )


def _render_unit_test(
    module_rel: str, class_name: str, plugin_id: str, requires_cubism: bool
) -> str:
    module_import = module_rel[:-3].replace("/", ".")
    action_id = f"{plugin_id}.bump-angle" if requires_cubism else f"{plugin_id}.ping"
    return (
        '"""Unit tests for the starter Turboism Python plugin lifecycle."""\n'
        "\n"
        "from __future__ import annotations\n"
        "\n"
        "import unittest\n"
        "from typing import Any\n"
        "from unittest.mock import patch\n"
        "\n"
        f"from {module_import} import {class_name}\n"
        "\n"
        "\n"
        "class _FakeRegistration:\n"
        "    def __init__(self) -> None:\n"
        "        self.closed = False\n"
        "\n"
        "    def close(self) -> None:\n"
        "        self.closed = True\n"
        "\n"
        "\n"
        "class _FakeLogger:\n"
        "    def __init__(self) -> None:\n"
        "        self.messages: list[str] = []\n"
        "\n"
        "    def info(self, message: str) -> None:\n"
        "        self.messages.append(message)\n"
        "\n"
        "\n"
        "class _FakeActions:\n"
        "    def __init__(self) -> None:\n"
        "        self.registered: dict[str, Any] = {}\n"
        "        self.registration = _FakeRegistration()\n"
        "\n"
        "    def register(self, action_id: str, action: Any) -> _FakeRegistration:\n"
        "        self.registered[action_id] = action\n"
        "        return self.registration\n"
        "\n"
        "\n"
        "class _FakeContext:\n"
        "    def __init__(self) -> None:\n"
        "        self._logger = _FakeLogger()\n"
        "        self._actions = _FakeActions()\n"
        "\n"
        "    def logger(self) -> _FakeLogger:\n"
        "        return self._logger\n"
        "\n"
        "    def actions(self) -> _FakeActions:\n"
        "        return self._actions\n"
        "\n"
        "\n"
        f"class {class_name}Tests(unittest.TestCase):\n"
        '    """Verifies init, enable, disable, and shutdown lifecycle transitions."""\n'
        "\n"
        "    def test_lifecycle_registers_and_closes_action(self) -> None:\n"
        "        ctx = _FakeContext()\n"
        f"        plugin = {class_name}()\n"
        "        plugin.init(ctx)  # type: ignore[arg-type]\n"
        f'        self.assertIn("{class_name} initialized", ctx.logger().messages)\n'
        "\n"
        f'        with patch("{module_import}.Action.of", side_effect=lambda aid, label, fn: (aid, label, fn)):\n'
        "            plugin.enable()\n"
        "\n"
        f'        self.assertIn("{action_id}", ctx.actions().registered)\n'
        "        plugin.disable()\n"
        "        self.assertTrue(ctx.actions().registration.closed)\n"
        "        plugin.shutdown()\n"
        "        self.assertIsNone(plugin.ctx)\n"
        "\n"
        "\n"
        'if __name__ == "__main__":\n'
        "    unittest.main()\n"
    )


def _render_pyproject_toml(plugin_id: str, requires_python: str) -> str:
    return (
        "[tool.mypy]\n"
        'python_version = "3.10"\n'
        "warn_unused_ignores = true\n"
        "check_untyped_defs = true\n"
        "disallow_untyped_defs = false\n"
        'exclude = ["^vendor/", "^dist/", "^\\.venv/"]\n'
        f"# Turboism plugin: {plugin_id} (requires-python {requires_python})\n"
    )


def _render_pyrightconfig_json() -> str:
    return (
        json.dumps(
            {
                "venvPath": ".",
                "venv": ".venv",
                "pythonVersion": "3.10",
                "typeCheckingMode": "basic",
                "exclude": ["**/__pycache__", ".venv", "dist", "vendor"],
            },
            indent=2,
        )
        + "\n"
    )


def _parse_version_csv(raw: str) -> list[str]:
    parts = [item.strip() for item in raw.split(",")]
    if not raw.strip() or any(not part for part in parts):
        raise ValueError(f"Expected comma-separated Cubism versions, got: {raw!r}")
    return parts


def init_project(
    target_dir: Path,
    *,
    plugin_id: str,
    name: str,
    description: str,
    module_path: str,
    class_name: str,
    author: str,
    license_name: str,
    requires_cubism: bool,
    ui: str,
    requires_python: str,
    vendor_dir: str,
    turboism_api: str,
    category: str,
    cubism_versions: list[str] | None = None,
    full_feature_versions: list[str] | None = None,
) -> Path:
    """Create or update a Turboism Python plugin project in ``target_dir``."""
    if not RE_PLUGIN_ID.fullmatch(plugin_id) or len(plugin_id) > 128:
        raise ValueError(
            f"Invalid plugin id '{plugin_id}': expected reverse-domain lowercase identifier"
        )
    if plugin_id in RESERVED_PLUGIN_IDS:
        raise ValueError(f"Plugin id '{plugin_id}' is reserved")
    if not name.strip() or len(name) > 120:
        raise ValueError("Plugin name must be 1-120 characters")
    if not RE_CLASS_NAME.fullmatch(class_name):
        raise ValueError(f"Invalid Python class name: {class_name!r}")
    norm_module = _normalize_module_path(module_path)
    py_err = validate_pep440_specifier(requires_python)
    if py_err is not None:
        raise ValueError(py_err)
    norm_vendor = _normalize_relative_path(vendor_dir)
    if norm_vendor is None:
        raise ValueError(f"Invalid vendorDir: {vendor_dir!r}")
    if not is_valid_version_range(turboism_api):
        raise ValueError(f"Invalid turboismApi range: {turboism_api!r}")
    if ui not in ALLOWED_ENV_UI:
        raise ValueError(
            f"Invalid environment.ui: {ui!r} (expected one of {sorted(ALLOWED_ENV_UI)})"
        )
    if category not in OFFICIAL_CATEGORIES:
        raise ValueError(
            f"Invalid category: {category!r} (expected one of {sorted(OFFICIAL_CATEGORIES)})"
        )
    if full_feature_versions is not None and not requires_cubism and cubism_versions is None:
        raise ValueError("--full-feature-versions requires --requires-cubism or --cubism-versions")

    sidecar_bytes: bytes | None = None
    if requires_cubism or cubism_versions is not None:
        supported_versions = (
            list(cubism_versions) if cubism_versions is not None else list(REVIEWED_CUBISM_VERSIONS)
        )
        sidecar_payload: dict[str, Any] = {
            "format": CUBISM_SIDECAR_FORMAT,
            "plugin": plugin_id,
            "supportedVersions": supported_versions,
        }
        if full_feature_versions is not None:
            sidecar_payload["fullFeatureVersions"] = list(full_feature_versions)
        sidecar_bytes = (json.dumps(sidecar_payload, indent=2) + "\n").encode("utf-8")
        sidecar_issues = validate_cubism_sidecar_bytes(sidecar_bytes, plugin_id)
        if sidecar_issues:
            formatted = "; ".join(f"[{i.code}] {i.message}" for i in sidecar_issues)
            raise ValueError(f"Invalid {CUBISM_SIDECAR_FILE} configuration: {formatted}")

    target_dir.mkdir(parents=True, exist_ok=True)
    manifest_path = target_dir / MANIFEST_FILE
    previous_entry_file: str | None = None
    if manifest_path.is_file():
        try:
            existing = json.loads(manifest_path.read_text(encoding="utf-8"))
            if isinstance(existing, dict) and isinstance(existing.get("entry"), str):
                split = _split_entry(existing["entry"])
                if split is not None:
                    previous_entry_file = _normalize_relative_path(split[0])
        except Exception:
            previous_entry_file = None

    permissions = [
        {
            "id": "turboism.action.register",
            "scope": "application",
            "reason": "Register starter plugin action.",
        }
    ]
    if requires_cubism:
        permissions = [
            {
                "id": "turboism.cubism.model.read",
                "scope": "application",
                "reason": "Inspect the active Cubism model.",
            },
            {
                "id": "turboism.cubism.model.write",
                "scope": "application",
                "reason": "Update parameter values on the active Cubism model.",
            },
            {
                "id": "turboism.cubism.parameter.read",
                "scope": "application",
                "reason": "Read parameter values before updating.",
            },
            *permissions,
        ]

    manifest = {
        "format": CANONICAL_FORMAT,
        "schemaVersion": 3,
        "id": plugin_id,
        "name": name,
        "version": "0.1.0",
        "description": description,
        "language": "py",
        "entry": f"{norm_module}:{class_name}",
        "turboismApi": turboism_api,
        "authors": [{"name": author}],
        "license": license_name,
        "category": category,
        "tags": ["python"],
        "permissions": permissions,
        "environment": {
            "requiresCubism": requires_cubism,
            "ui": ui,
        },
        "lifecycle": {
            "hotReload": True,
        },
        "python": {
            "requiresPython": requires_python,
            "vendorDir": norm_vendor,
        },
    }
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    if sidecar_bytes is not None:
        (target_dir / CUBISM_SIDECAR_FILE).write_bytes(sidecar_bytes)

    entry_target = target_dir / norm_module
    entry_target.parent.mkdir(parents=True, exist_ok=True)
    if previous_entry_file and previous_entry_file != norm_module:
        old_path = target_dir / previous_entry_file
        if old_path.is_file():
            old_path.unlink()
    entry_target.write_text(
        _render_starter_plugin(plugin_id, class_name, requires_cubism), encoding="utf-8"
    )

    tests_dir = target_dir / "tests"
    tests_dir.mkdir(parents=True, exist_ok=True)
    (tests_dir / "test_plugin.py").write_text(
        _render_unit_test(norm_module, class_name, plugin_id, requires_cubism),
        encoding="utf-8",
    )

    vendor_path = target_dir / norm_vendor
    vendor_path.mkdir(parents=True, exist_ok=True)

    req_path = target_dir / "requirements.txt"
    if not req_path.exists():
        req_path.write_text(
            "# Pure-Python dependencies vendored into vendor/ by `turboism-plugin package`.\n",
            encoding="utf-8",
        )

    pyproject_path = target_dir / "pyproject.toml"
    if not pyproject_path.exists():
        pyproject_path.write_text(
            _render_pyproject_toml(plugin_id, requires_python), encoding="utf-8"
        )

    pyright_path = target_dir / "pyrightconfig.json"
    if not pyright_path.exists():
        pyright_path.write_text(_render_pyrightconfig_json(), encoding="utf-8")

    return target_dir


def _cmd_init(args: argparse.Namespace) -> int:
    non_interactive = bool(args.yes or not sys.stdin.isatty())
    default_api = f"[{_base_semver(DEFAULT_SDK_VERSION)},)"

    plugin_id = args.id or _prompt_value(
        "Plugin ID", "com.example.my-python-plugin", non_interactive
    )
    name = args.name or _prompt_value("Plugin name", "My Python Plugin", non_interactive)
    description = args.description or _prompt_value(
        "Description", "Starter full-lifecycle Python plugin for Turboism.", non_interactive
    )
    module_path = args.module or _prompt_value("Entry module", "main.py", non_interactive)
    class_name = args.class_name or _prompt_value(
        "Entry class name", "StarterPlugin", non_interactive
    )
    author = args.author or _prompt_value("Author", "Your Name", non_interactive)
    license_name = args.license or _prompt_value("License", "MIT", non_interactive)
    if args.requires_cubism is not None:
        requires_cubism = args.requires_cubism
    else:
        raw_rc = _prompt_value("Requires Cubism Editor (true/false)", "true", non_interactive)
        requires_cubism = _parse_bool(raw_rc)
    ui = args.ui or ("swing" if requires_cubism else "none")
    requires_python = args.requires_python or _prompt_value(
        "Requires Python (PEP 440)", ">=3.10", non_interactive
    )
    vendor_dir = args.vendor_dir or "vendor"
    turboism_api = args.turboism_api or default_api
    category = args.category or "workflow"

    try:
        cubism_versions = (
            _parse_version_csv(args.cubism_versions) if args.cubism_versions is not None else None
        )
        full_feature_versions = (
            _parse_version_csv(args.full_feature_versions)
            if args.full_feature_versions is not None
            else None
        )
        out_dir = init_project(
            Path(args.dir).resolve(),
            plugin_id=plugin_id,
            name=name,
            description=description,
            module_path=module_path,
            class_name=class_name,
            author=author,
            license_name=license_name,
            requires_cubism=requires_cubism,
            ui=ui,
            requires_python=requires_python,
            vendor_dir=vendor_dir,
            turboism_api=turboism_api,
            category=category,
            cubism_versions=cubism_versions,
            full_feature_versions=full_feature_versions,
        )
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    print(f"Initialized Turboism Python plugin '{plugin_id}' in {out_dir}")
    return 0


def _cmd_validate(args: argparse.Namespace) -> int:
    target = Path(args.target).resolve()
    issues = validate_target(target)
    if args.json:
        payload = {
            "valid": len(issues) == 0,
            "target": str(target),
            "issues": [{"code": i.code, "path": i.path, "message": i.message} for i in issues],
        }
        print(json.dumps(payload, indent=2))
    elif issues:
        for issue in issues:
            print(f"FAIL [{issue.code}] {issue.path}: {issue.message}", file=sys.stderr)
    else:
        print(f"PASS {target}")
    return 0 if not issues else 1


def _cmd_package(args: argparse.Namespace) -> int:
    try:
        zip_path, digest = package_plugin(
            Path(args.source_dir),
            output=Path(args.output) if args.output else None,
            skip_vendor=bool(args.skip_vendor),
            write_sha256=not bool(args.no_sha256),
        )
    except (ValueError, OSError, subprocess.CalledProcessError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1

    size = zip_path.stat().st_size
    print(f"Built {zip_path} ({size} bytes, sha256={digest})")
    return 0


def build_parser() -> argparse.ArgumentParser:
    """Construct the ``turboism-plugin`` CLI argument parser."""
    parser = argparse.ArgumentParser(
        prog="turboism-plugin",
        description="Scaffold, validate, and package Turboism Python plugins.",
    )
    parser.add_argument(
        "--version", action="version", version=f"turboism-plugin {DEFAULT_SDK_VERSION}"
    )
    sub = parser.add_subparsers(dest="command", required=True)

    p_init = sub.add_parser("init", help="Initialize or re-identify a Python plugin project.")
    p_init.add_argument(
        "--dir", default=".", help="Target project directory (default: current directory)"
    )
    p_init.add_argument("--id", help="Reverse-domain plugin ID (e.g. com.example.my-plugin)")
    p_init.add_argument("--name", help="Human-readable plugin display name")
    p_init.add_argument("--description", help="Short plugin description")
    p_init.add_argument("--module", help="Entry Python module path (e.g. main.py)")
    p_init.add_argument("--class-name", help="Entry plugin class name (e.g. StarterPlugin)")
    p_init.add_argument("--author", help="Plugin author name")
    p_init.add_argument("--license", help="Plugin license identifier (e.g. MIT)")
    p_init.add_argument(
        "--requires-cubism",
        nargs="?",
        const=True,
        type=_parse_bool,
        default=None,
        help="Explicit environment.requiresCubism (true/false; omit value for true)",
    )
    p_init.add_argument(
        "--cubism-versions",
        help="Comma-separated supported Cubism Editor versions for cubism-versions.json",
    )
    p_init.add_argument(
        "--full-feature-versions",
        help="Comma-separated full-feature Cubism Editor versions (subset of --cubism-versions)",
    )
    p_init.add_argument(
        "--ui", choices=sorted(ALLOWED_ENV_UI), help="Explicit environment.ui (none/swing/embedded)"
    )
    p_init.add_argument(
        "--requires-python", help="PEP 440 Python version constraint (default: >=3.10)"
    )
    p_init.add_argument("--vendor-dir", help="Relative vendor directory path (default: vendor)")
    p_init.add_argument("--turboism-api", help="Turboism API version range (default: [<sdk>,))")
    p_init.add_argument(
        "--category", choices=sorted(OFFICIAL_CATEGORIES), help="Official plugin category"
    )
    p_init.add_argument(
        "-y",
        "--yes",
        "--non-interactive",
        dest="yes",
        action="store_true",
        help="Do not prompt interactively",
    )
    p_init.set_defaults(func=_cmd_init)

    p_val = sub.add_parser(
        "validate", help="Validate a plugin source directory or packaged .zip archive."
    )
    p_val.add_argument(
        "target", nargs="?", default=".", help="Plugin directory or .zip file (default: .)"
    )
    p_val.add_argument("--json", action="store_true", help="Emit validation results as JSON")
    p_val.set_defaults(func=_cmd_validate)

    p_pkg = sub.add_parser(
        "package", help="Validate and build a deterministic plugin .zip and .sha256 sidecar."
    )
    p_pkg.add_argument(
        "source_dir", nargs="?", default=".", help="Plugin source directory (default: .)"
    )
    p_pkg.add_argument("-o", "--output", help="Output .zip path (default: dist/<id>-<version>.zip)")
    p_pkg.add_argument(
        "--skip-vendor", action="store_true", help="Skip running pip install into vendorDir"
    )
    p_pkg.add_argument(
        "--no-sha256", action="store_true", help="Do not write a .sha256 sidecar file"
    )
    p_pkg.set_defaults(func=_cmd_package)

    return parser


def main(argv: list[str] | None = None) -> int:
    """Entry point for ``turboism-plugin`` and ``python -m turboism.plugin_cli``."""
    parser = build_parser()
    args = parser.parse_args(argv)
    return int(args.func(args))


if __name__ == "__main__":
    raise SystemExit(main())
