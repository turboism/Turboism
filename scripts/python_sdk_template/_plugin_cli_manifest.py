"""Plugin manifest and Cubism version sidecar validation for plugin_cli."""

from __future__ import annotations

import ast
import json
import time
from typing import Any

from ._plugin_cli_contracts import (
    _AST_SCAN_FILE_TIMEOUT_SECONDS,
    _MISPLACED_JAVA_CUBISM_SIDECAR_PATH,
    ALL_KNOWN_FIELDS,
    ALLOWED_ENV_UI,
    ALLOWED_ENVIRONMENT_FIELDS,
    ALLOWED_FIELDS_BY_SCHEMA,
    ALLOWED_LANGUAGES,
    ALLOWED_LIFECYCLE_FIELDS,
    ALLOWED_SCHEMA_VERSIONS,
    CANONICAL_FORMAT,
    CUBISM_SIDECAR_FILE,
    CUBISM_SIDECAR_FORMAT,
    MANIFEST_FILE,
    MAX_SIDECAR_BYTES,
    MAX_SIDECAR_VERSION_LENGTH,
    MAX_SIDECAR_VERSIONS,
    RE_CUBISM_VERSION,
    RE_PLUGIN_ID,
    RESERVED_PLUGIN_IDS,
    RETIRED_PLUGIN_IDS,
    ValidationIssue,
    _facade_value,
    _is_strict_int,
    _is_valid_semver,
    _normalize_relative_path,
    _parse_ast_with_deadline,
    _PythonAstTimeoutError,
    _split_entry,
    is_valid_version_range,
)
from ._plugin_cli_manifest_fields import (
    _validate_manifest_catalog_metadata,
    _validate_manifest_dependencies,
    _validate_manifest_event_exports,
    _validate_manifest_event_imports_and_contracts,
    _validate_manifest_i18n_and_resources,
    _validate_manifest_permissions,
    _validate_manifest_python_section,
)


def _top_level_ast_symbols(
    source_text: str, filename: str
) -> tuple[set[str] | None, str | None, bool]:
    try:
        tree = _parse_ast_with_deadline(
            source_text,
            filename,
            time.monotonic() + _AST_SCAN_FILE_TIMEOUT_SECONDS,
        )
    except (RecursionError, MemoryError, OverflowError, _PythonAstTimeoutError):
        return None, None, True
    except SyntaxError as exc:
        return None, f"SyntaxError in {filename} (line {exc.lineno}): {exc.msg}", False

    symbols: set[str] = set()
    if not isinstance(tree, ast.Module):
        return symbols, None, False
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
    return symbols, None, False


def _validate_manifest_core_metadata(
    manifest: dict[str, Any],
    issues: list[ValidationIssue],
) -> tuple[int, frozenset[str]]:
    schema_version = manifest.get("schemaVersion")
    valid_schema = _is_strict_int(schema_version) and schema_version in ALLOWED_SCHEMA_VERSIONS
    if not valid_schema:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_SCHEMA_VERSION",
                "schemaVersion",
                "schemaVersion must be an integer in 2..5",
            )
        )
        effective_schema = 3
    else:
        assert isinstance(schema_version, int)
        effective_schema = int(schema_version)

    allowed_root_fields = (
        ALLOWED_FIELDS_BY_SCHEMA.get(effective_schema, ALL_KNOWN_FIELDS)
        if valid_schema
        else ALL_KNOWN_FIELDS
    )
    for field in manifest:
        if field not in allowed_root_fields:
            if field == "entrypoints":
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_UNKNOWN_FIELD",
                        "entrypoints",
                        "Python plugin.json must declare 'entry' instead of 'entrypoints'",
                    )
                )
            elif field == "hotReload" and effective_schema >= 3:
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_UNKNOWN_FIELD",
                        "hotReload",
                        "Use lifecycle.hotReload instead of top-level hotReload in schemaVersion >= 3",
                    )
                )
            else:
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_UNKNOWN_FIELD",
                        field,
                        f"Unknown plugin.json field for schemaVersion {effective_schema}: {field}"
                        if valid_schema
                        else f"Unknown plugin.json field: {field}",
                    )
                )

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
    elif plugin_id in _facade_value("RETIRED_PLUGIN_IDS", RETIRED_PLUGIN_IDS):
        issues.append(
            ValidationIssue(
                "PLUGIN_RETIRED_ID",
                "id",
                f"Plugin id '{plugin_id}' is retired and cannot be used",
            )
        )

    name = manifest.get("name")
    if not isinstance(name, str) or not name.strip() or len(name) > 120:
        issues.append(
            ValidationIssue(
                "PLUGIN_META_BAD_NAME", "name", "name must be a non-empty string (1-120 chars)"
            )
        )

    version = manifest.get("version")
    if not _is_valid_semver(version):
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

    return effective_schema, allowed_root_fields


def _validate_manifest_entry_and_api(
    manifest: dict[str, Any],
    relative_files: dict[str, bytes],
    effective_schema: int,
    require_turboism_api: bool,
    issues: list[ValidationIssue],
) -> None:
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
                    symbols, syntax_err, ast_aborted = _top_level_ast_symbols(entry_text, rel_entry)
                    if syntax_err is not None:
                        issues.append(
                            ValidationIssue("PYTHON_PLUGIN_ENTRY_SYNTAX", "entry", syntax_err)
                        )
                    elif (
                        not ast_aborted
                        and symbol_part
                        and (symbols is None or symbol_part not in symbols)
                    ):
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


def _validate_manifest_environment_and_lifecycle(
    manifest: dict[str, Any],
    effective_schema: int,
    issues: list[ValidationIssue],
) -> None:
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

    if "hotReload" in manifest and "lifecycle" in manifest and effective_schema == 2:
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

    effective_schema, allowed_root_fields = _validate_manifest_core_metadata(manifest, issues)
    _validate_manifest_entry_and_api(
        manifest, relative_files, effective_schema, require_turboism_api, issues
    )
    _validate_manifest_environment_and_lifecycle(manifest, effective_schema, issues)
    _validate_manifest_permissions(manifest, effective_schema, issues)
    _validate_manifest_catalog_metadata(manifest, effective_schema, issues)
    _validate_manifest_python_section(manifest, relative_dirs, issues)
    declared_dep_ids = _validate_manifest_dependencies(manifest, effective_schema, issues)
    _validate_manifest_i18n_and_resources(manifest, relative_files, issues)
    _validate_manifest_event_exports(manifest, allowed_root_fields, issues)
    _validate_manifest_event_imports_and_contracts(
        manifest, allowed_root_fields, declared_dep_ids, issues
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


def _resolve_requires_cubism(manifest: Any) -> bool:
    if not isinstance(manifest, dict):
        return False
    environment = manifest.get("environment")
    if not isinstance(environment, dict):
        return True
    req_cubism = environment.get("requiresCubism")
    if isinstance(req_cubism, bool):
        return req_cubism
    schema_version = manifest.get("schemaVersion")
    return _is_strict_int(schema_version) and schema_version == 2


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
    requires_cubism = _resolve_requires_cubism(manifest)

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
        if (
            _MISPLACED_JAVA_CUBISM_SIDECAR_PATH in relative_files
            or _MISPLACED_JAVA_CUBISM_SIDECAR_PATH in relative_dirs
        ):
            return [
                ValidationIssue(
                    "CUBISM_SIDECAR_MISPLACED",
                    _MISPLACED_JAVA_CUBISM_SIDECAR_PATH,
                    f"Python plugins must place {CUBISM_SIDECAR_FILE} at the plugin root "
                    f"({CUBISM_SIDECAR_FILE}), not {_MISPLACED_JAVA_CUBISM_SIDECAR_PATH}; "
                    f"move {_MISPLACED_JAVA_CUBISM_SIDECAR_PATH} to {CUBISM_SIDECAR_FILE}",
                )
            ]
        if requires_cubism:
            return [
                ValidationIssue(
                    "CUBISM_SIDECAR_MISSING",
                    CUBISM_SIDECAR_FILE,
                    f"Missing {CUBISM_SIDECAR_FILE} when environment.requiresCubism is true",
                )
            ]
        return []
    return validate_cubism_sidecar_bytes(sidecar_bytes, expected_plugin_id)
