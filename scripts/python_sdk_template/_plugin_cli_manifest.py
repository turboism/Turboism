"""Plugin manifest and Cubism version sidecar validation for plugin_cli."""

from __future__ import annotations

import json
import urllib.parse
from typing import Any

from ._plugin_cli_contracts import (
    _MISPLACED_JAVA_CUBISM_SIDECAR_PATH,
    ALL_KNOWN_FIELDS,
    ALLOWED_DEPENDENCY_FIELDS,
    ALLOWED_DEPENDENCY_FIELDS_V2,
    ALLOWED_DEPENDENCY_ORDERINGS,
    ALLOWED_DEPENDENCY_TYPES,
    ALLOWED_ENV_UI,
    ALLOWED_ENVIRONMENT_FIELDS,
    ALLOWED_FIELDS_BY_SCHEMA,
    ALLOWED_I18N_FIELDS,
    ALLOWED_LANGUAGES,
    ALLOWED_LIFECYCLE_FIELDS,
    ALLOWED_PERMISSION_SCOPES,
    ALLOWED_PYTHON_FIELDS,
    ALLOWED_SCHEMA_VERSIONS,
    CANONICAL_FORMAT,
    CUBISM_SIDECAR_FILE,
    CUBISM_SIDECAR_FORMAT,
    KNOWN_PERMISSION_IDS,
    LEGACY_EVENT_FIELDS,
    MANIFEST_FILE,
    MAX_PERMISSIONS,
    MAX_PROPERTIES_BYTES,
    MAX_SIDECAR_BYTES,
    MAX_SIDECAR_VERSION_LENGTH,
    MAX_SIDECAR_VERSIONS,
    MAX_TAGS,
    OFFICIAL_CATEGORIES,
    PLUGIN_CUSTOM_EVENT_TYPE,
    RE_BINARY_TYPE,
    RE_CUBISM_VERSION,
    RE_EVENT_ID,
    RE_KEBAB_TOKEN,
    RE_LOCALE_ID,
    RE_PLUGIN_ID,
    RESERVED_PLUGIN_IDS,
    ValidationIssue,
    _facade_value,
    _i18n_catalog_path,
    _is_normalized_resource_base_name,
    _is_normalized_resource_root,
    _is_strict_int,
    _is_valid_semver,
    _normalize_relative_path,
    _split_entry,
    _top_level_ast_symbols,
    is_valid_version_range,
    validate_pep440_specifier,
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
            seen_permission_ids: set[str] = set()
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
                        known_permission_ids = _facade_value(
                            "KNOWN_PERMISSION_IDS", KNOWN_PERMISSION_IDS
                        )
                        if perm_id not in known_permission_ids:
                            issues.append(
                                ValidationIssue(
                                    "PLUGIN_META_UNKNOWN_PERMISSION",
                                    item_path,
                                    f"Unknown permission id '{perm_id}'",
                                )
                            )
                        elif perm_id in seen_permission_ids:
                            issues.append(
                                ValidationIssue(
                                    "PLUGIN_META_DUPLICATE_PERMISSION",
                                    item_path,
                                    f"Duplicate permission id '{perm_id}'",
                                )
                            )
                        else:
                            seen_permission_ids.add(perm_id)
                elif isinstance(item, dict):
                    raw_perm_id = item.get("id")
                    known_permission_ids = _facade_value(
                        "KNOWN_PERMISSION_IDS", KNOWN_PERMISSION_IDS
                    )
                    if (
                        not isinstance(raw_perm_id, str)
                        or raw_perm_id.strip() not in known_permission_ids
                    ):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_UNKNOWN_PERMISSION",
                                f"{item_path}.id",
                                f"Unknown permission id {raw_perm_id!r}",
                            )
                        )
                    else:
                        normalized_perm_id = raw_perm_id.strip()
                        if normalized_perm_id in seen_permission_ids:
                            issues.append(
                                ValidationIssue(
                                    "PLUGIN_META_DUPLICATE_PERMISSION",
                                    f"{item_path}.id",
                                    f"Duplicate permission id '{normalized_perm_id}'",
                                )
                            )
                        else:
                            seen_permission_ids.add(normalized_perm_id)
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

    declared_dep_ids: set[str] = set()
    dependencies = manifest.get("dependencies")
    if dependencies is not None:
        if not isinstance(dependencies, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_DEPENDENCIES",
                    "dependencies",
                    "dependencies must be an array",
                )
            )
        else:
            is_legacy_v2 = effective_schema == 2
            allowed_dep_fields = (
                ALLOWED_DEPENDENCY_FIELDS_V2 if is_legacy_v2 else ALLOWED_DEPENDENCY_FIELDS
            )
            for idx, item in enumerate(dependencies):
                item_path = f"dependencies[{idx}]"
                if not isinstance(item, dict):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            item_path,
                            "Dependency must be an object",
                        )
                    )
                    continue
                for key in item:
                    if key not in allowed_dep_fields and key not in ("versionRange", "optional"):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_DEPENDENCY",
                                f"{item_path}.{key}",
                                f"Unknown dependency field '{key}'",
                            )
                        )
                dep_id = item.get("id")
                if (
                    not isinstance(dep_id, str)
                    or not RE_PLUGIN_ID.fullmatch(dep_id)
                    or len(dep_id) > 128
                ):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.id",
                            "Dependency id must be a lowercase reverse-domain plugin id",
                        )
                    )
                else:
                    declared_dep_ids.add(dep_id)

                has_version = "version" in item and item["version"] is not None
                has_version_range = "versionRange" in item
                has_type = "type" in item and item["type"] is not None
                has_optional = "optional" in item

                if not is_legacy_v2 and has_version_range:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.versionRange",
                            "dependency.versionRange is only allowed in schemaVersion 2; use version in schemaVersion 3-5",
                        )
                    )
                    continue
                if not is_legacy_v2 and has_optional:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.optional",
                            "dependency.optional is only allowed in schemaVersion 2; use type in schemaVersion 3-5",
                        )
                    )
                    continue
                if has_version and has_version_range:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            item_path,
                            "Dependency cannot declare both version and versionRange",
                        )
                    )
                    continue
                if has_type and has_optional:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            item_path,
                            "Dependency cannot declare both type and optional",
                        )
                    )
                    continue
                if has_optional and not isinstance(item["optional"], bool):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.optional",
                            "Dependency optional must be boolean",
                        )
                    )
                    continue

                if has_version_range:
                    vr = item["versionRange"]
                    if vr is not None and (
                        not isinstance(vr, str)
                        or (vr.strip() and not is_valid_version_range(vr.strip()))
                    ):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_DEPENDENCY",
                                f"{item_path}.versionRange",
                                "Dependency versionRange must be a valid version range string",
                            )
                        )
                        continue
                elif has_version:
                    ver = item["version"]
                    if (
                        not isinstance(ver, str)
                        or not ver.strip()
                        or not is_valid_version_range(ver.strip())
                    ):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_DEPENDENCY",
                                f"{item_path}.version",
                                "Dependency version must be a valid version range string",
                            )
                        )
                        continue
                elif not is_legacy_v2:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.version",
                            "Dependency version must be a non-empty string",
                        )
                    )
                    continue

                if has_type and (
                    not isinstance(item["type"], str)
                    or item["type"] not in ALLOWED_DEPENDENCY_TYPES
                ):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.type",
                            f"Dependency type must be one of {sorted(ALLOWED_DEPENDENCY_TYPES)}",
                        )
                    )
                    continue

                ordering = item.get("ordering")
                if ordering is not None and (
                    not isinstance(ordering, str) or ordering not in ALLOWED_DEPENDENCY_ORDERINGS
                ):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_DEPENDENCY",
                            f"{item_path}.ordering",
                            f"Dependency ordering must be one of {sorted(ALLOWED_DEPENDENCY_ORDERINGS)}",
                        )
                    )
                    continue

                if "reason" in item:
                    dep_reason = item["reason"]
                    if not isinstance(dep_reason, str) or not dep_reason.strip():
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_DEPENDENCY",
                                f"{item_path}.reason",
                                "Dependency reason must be a non-empty string",
                            )
                        )
                        continue

    i18n = manifest.get("i18n")
    if i18n is not None:
        if not isinstance(i18n, dict):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_I18N", "i18n", "i18n must be an object when provided"
                )
            )
        else:
            for key in i18n:
                if key not in ALLOWED_I18N_FIELDS:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_UNKNOWN_I18N_FIELD",
                            f"i18n.{key}",
                            f"Unknown i18n field '{key}'",
                        )
                    )
            base_name = i18n.get("baseName")
            base_name_valid = _is_normalized_resource_base_name(base_name)
            if not base_name_valid:
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_BAD_I18N",
                        "i18n.baseName",
                        "i18n.baseName must be a normalized relative resource base name without .properties extension",
                    )
                )
            locales = i18n.get("locales")
            valid_locales: list[str] = []
            if not isinstance(locales, list):
                issues.append(
                    ValidationIssue(
                        "PLUGIN_META_BAD_I18N", "i18n.locales", "i18n.locales must be an array"
                    )
                )
            else:
                seen_locales: set[str] = set()
                for idx, locale in enumerate(locales):
                    if not isinstance(locale, str) or not RE_LOCALE_ID.fullmatch(locale):
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_I18N",
                                f"i18n.locales[{idx}]",
                                "Invalid locale catalog ID",
                            )
                        )
                    elif locale in seen_locales:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_I18N",
                                f"i18n.locales[{idx}]",
                                f'Duplicate locale catalog ID "{locale}"',
                            )
                        )
                    else:
                        seen_locales.add(locale)
                        valid_locales.append(locale)

            if base_name_valid:
                assert isinstance(base_name, str)
                expected_bundles: list[str] = [f"{base_name}.properties"]
                for locale in valid_locales:
                    cat_path = _i18n_catalog_path(base_name, locale)
                    if cat_path not in expected_bundles:
                        expected_bundles.append(cat_path)
                for bundle_path in expected_bundles:
                    bundle_bytes = relative_files.get(bundle_path)
                    if bundle_bytes is None:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_I18N_MISSING_BUNDLE",
                                bundle_path,
                                f"Missing i18n properties bundle: {bundle_path}",
                            )
                        )
                    elif len(bundle_bytes) > MAX_PROPERTIES_BYTES:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_I18N_INVALID_BUNDLE",
                                bundle_path,
                                f"i18n properties bundle exceeds {MAX_PROPERTIES_BYTES} bytes: {bundle_path}",
                            )
                        )
                    else:
                        try:
                            bundle_bytes.decode("utf-8")
                        except UnicodeDecodeError as exc:
                            issues.append(
                                ValidationIssue(
                                    "PLUGIN_I18N_INVALID_BUNDLE",
                                    bundle_path,
                                    f"i18n properties bundle is not valid UTF-8 ({bundle_path}): {exc}",
                                )
                            )

    resources = manifest.get("resources")
    if resources is not None:
        if not isinstance(resources, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_RESOURCES",
                    "resources",
                    "resources must be an array when provided",
                )
            )
        else:
            seen_resources: set[str] = set()
            for idx, res_root in enumerate(resources):
                res_path = f"resources[{idx}]"
                if not _is_normalized_resource_root(res_root):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_RESOURCE_ROOT",
                            res_path,
                            "Resource root must be a normalized relative prefix ending in '/' outside META-INF/turboism/",
                        )
                    )
                elif res_root in seen_resources:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_DUPLICATE_RESOURCE_ROOT",
                            res_path,
                            f"Duplicate resource root '{res_root}'",
                        )
                    )
                else:
                    seen_resources.add(res_root)

    if "eventExports" in manifest and "eventExports" in allowed_root_fields:
        event_exports = manifest["eventExports"]
        if not isinstance(event_exports, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_EVENT_EXPORTS",
                    "eventExports",
                    "eventExports must be an array",
                )
            )
        else:
            seen_export_ids: set[str] = set()
            seen_export_types: set[str] = set()
            req_export_keys = {"id", "contractVersion", "eventType"}
            for idx, item in enumerate(event_exports):
                item_path = f"eventExports[{idx}]"
                if not isinstance(item, dict):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            item_path,
                            "eventExports entry must be an object",
                        )
                    )
                    continue
                unknown_keys = sorted(set(item) - req_export_keys - LEGACY_EVENT_FIELDS)
                missing_keys = sorted(req_export_keys - set(item))
                if unknown_keys or missing_keys:
                    details = []
                    if missing_keys:
                        details.append("missing " + ", ".join(missing_keys))
                    if unknown_keys:
                        details.append("unknown " + ", ".join(unknown_keys))
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            item_path,
                            f"Invalid eventExports entry: {'; '.join(details)}",
                        )
                    )
                    continue
                ev_id = item.get("id")
                if not isinstance(ev_id, str) or not RE_EVENT_ID.fullmatch(ev_id):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            f"{item_path}.id",
                            f"Invalid exported event id: {ev_id!r}",
                        )
                    )
                elif ev_id in seen_export_ids:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            f"{item_path}.id",
                            f"Duplicate exported event id: {ev_id!r}",
                        )
                    )
                else:
                    seen_export_ids.add(ev_id)

                ev_ver = item.get("contractVersion")
                if not _is_valid_semver(ev_ver):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            f"{item_path}.contractVersion",
                            f"Invalid exported event contractVersion: {ev_ver!r}",
                        )
                    )

                ev_type = item.get("eventType")
                if not isinstance(ev_type, str) or not RE_BINARY_TYPE.fullmatch(ev_type):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            f"{item_path}.eventType",
                            f"Invalid exported eventType: {ev_type!r}",
                        )
                    )
                elif ev_type != PLUGIN_CUSTOM_EVENT_TYPE and ev_type in seen_export_types:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_EXPORTS",
                            f"{item_path}.eventType",
                            f"Duplicate exported eventType: {ev_type!r}",
                        )
                    )
                elif ev_type != PLUGIN_CUSTOM_EVENT_TYPE:
                    seen_export_types.add(ev_type)

    if "eventImports" in manifest and "eventImports" in allowed_root_fields:
        event_imports = manifest["eventImports"]
        if not isinstance(event_imports, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_EVENT_IMPORTS",
                    "eventImports",
                    "eventImports must be an array",
                )
            )
        else:
            seen_routes: set[tuple[str, str]] = set()
            req_import_keys = {"provider", "eventId", "contractVersion", "eventType"}
            opt_import_keys = {"required"} | LEGACY_EVENT_FIELDS
            for idx, item in enumerate(event_imports):
                item_path = f"eventImports[{idx}]"
                if not isinstance(item, dict):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            item_path,
                            "eventImports entry must be an object",
                        )
                    )
                    continue
                unknown_keys = sorted(set(item) - req_import_keys - opt_import_keys)
                missing_keys = sorted(req_import_keys - set(item))
                if unknown_keys or missing_keys:
                    details = []
                    if missing_keys:
                        details.append("missing " + ", ".join(missing_keys))
                    if unknown_keys:
                        details.append("unknown " + ", ".join(unknown_keys))
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            item_path,
                            f"Invalid eventImports entry: {'; '.join(details)}",
                        )
                    )
                    continue
                provider = item.get("provider")
                ev_id = item.get("eventId")
                provider_ok = (
                    isinstance(provider, str)
                    and bool(RE_PLUGIN_ID.fullmatch(provider))
                    and len(provider) <= 128
                )
                ev_id_ok = isinstance(ev_id, str) and bool(RE_EVENT_ID.fullmatch(ev_id))
                if not provider_ok:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.provider",
                            f"Invalid event import provider: {provider!r}",
                        )
                    )
                elif provider not in declared_dep_ids:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.provider",
                            f"Event import provider {provider!r} must be declared in dependencies",
                        )
                    )
                if not ev_id_ok:
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.eventId",
                            f"Invalid imported eventId: {ev_id!r}",
                        )
                    )
                if provider_ok and ev_id_ok:
                    route = (str(provider), str(ev_id))
                    if route in seen_routes:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_BAD_EVENT_IMPORTS",
                                item_path,
                                f"Duplicate imported event route {provider}:{ev_id}",
                            )
                        )
                    else:
                        seen_routes.add(route)

                cv = item.get("contractVersion")
                if not isinstance(cv, str) or not is_valid_version_range(cv):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.contractVersion",
                            f"Invalid imported event contractVersion range: {cv!r}",
                        )
                    )
                ev_type = item.get("eventType")
                if not isinstance(ev_type, str) or not RE_BINARY_TYPE.fullmatch(ev_type):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.eventType",
                            f"Invalid imported eventType: {ev_type!r}",
                        )
                    )
                if "required" in item and not isinstance(item["required"], bool):
                    issues.append(
                        ValidationIssue(
                            "PLUGIN_META_BAD_EVENT_IMPORTS",
                            f"{item_path}.required",
                            "eventImports.required must be a boolean",
                        )
                    )

    if "eventContracts" in manifest and "eventContracts" in allowed_root_fields:
        event_contracts = manifest["eventContracts"]
        if not isinstance(event_contracts, list):
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_EVENT_CONTRACTS",
                    "eventContracts",
                    "eventContracts must be an array",
                )
            )
        elif len(event_contracts) > 0:
            issues.append(
                ValidationIssue(
                    "PLUGIN_META_BAD_EVENT_CONTRACTS",
                    "eventContracts",
                    "Embedded public-event-contract artifacts are not supported; eventContracts must be empty",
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
    environment = manifest.get("environment") if isinstance(manifest, dict) else None
    requires_cubism = isinstance(environment, dict) and environment.get("requiresCubism") is True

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
