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
import io
import json
import keyword
import re
import shutil
import signal
import stat
import subprocess
import sys
import threading
import time
import tokenize
import unicodedata
import urllib.parse
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any

MANIFEST_FILE = "plugin.json"
CANONICAL_FORMAT = "turboism.plugin.meta"
CUBISM_SIDECAR_FILE = "cubism-versions.json"
CUBISM_SIDECAR_FORMAT = "turboism.plugin-cubism-versions/v1"
MAX_SIDECAR_BYTES = 64 * 1024
MAX_SIDECAR_VERSION_LENGTH = 32
MAX_PROPERTIES_BYTES = 256 * 1024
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

# Deprecated public constants retained solely for Python SDK API backward
# compatibility; contract loading strictly requires every key from
# _plugin_cli_data / publish-contract.json and never falls back to these.
DEFAULT_MAX_SIDECAR_VERSIONS: int = 100
DEFAULT_MAX_COMPRESSION_RATIO: float = 100.0
DEFAULT_CUBISM_SIDECAR_FALLBACK_PATH: str = "META-INF/turboism/cubism-versions.json"
DEFAULT_DISALLOWED_ARCHIVE_EXTENSIONS: frozenset[str] = frozenset({".pyc", ".pyo", ".whl", ".egg"})
DEFAULT_NATIVE_EXTENSION_SUFFIXES: tuple[str, ...] = (".so", ".pyd", ".dll", ".dylib")

_MISPLACED_JAVA_CUBISM_SIDECAR_PATH: str = "META-INF/turboism/cubism-versions.json"

JAVA_MAX_INT = 2_147_483_647
PLUGIN_CUSTOM_EVENT_TYPE = "dev.turboism.sdk.event.PluginCustomEvent"
RESERVED_RESOURCE_PREFIX = "meta-inf/turboism/"

_REQUIRED_PYTHON_CONTRACT_KEYS = (
    "maxDescriptorBytes",
    "maxCompressedBytes",
    "maxUncompressedBytes",
    "maxEntries",
    "maxPermissions",
    "maxCubismVersions",
    "maxCompressionRatio",
    "disallowedArchiveExtensions",
    "nativeExtensionSuffixes",
    "admittedSchemaVersions",
    "allowedLanguages",
)
_AST_RULES_FORMAT = "turboism.python.ast-rules"
_AST_RULES_SCHEMA_VERSION = 1
_REQUIRED_AST_QUOTA_KEYS = (
    "maxPythonFileBytes",
    "maxTotalPythonBytes",
    "maxPythonFiles",
    "maxVendoredPythonFiles",
    "maxTotalVendoredPythonBytes",
    "maxAstDepth",
    "defaultVendorDir",
    "pythonSourceExtensions",
)
_REQUIRED_AST_QUOTA_INT_KEYS = (
    "maxPythonFileBytes",
    "maxTotalPythonBytes",
    "maxPythonFiles",
    "maxVendoredPythonFiles",
    "maxTotalVendoredPythonBytes",
    "maxAstDepth",
)
_REQUIRED_AST_CAPABILITY_KEYS = (
    "categories",
    "riskLevels",
    "highRiskCategories",
    "undeclaredHighRiskCategories",
    "undeclaredHighRiskCountThreshold",
    "permissions",
    "recommendedPermissionsByCategory",
)
_REQUIRED_AST_CATEGORY_KEYS = (
    "processExecution",
    "networkIo",
    "filesystemIo",
    "nativeOrUnsafe",
    "dynamicLoadingOrReflection",
)
_REQUIRED_AST_RISK_LEVEL_KEYS = ("low", "medium", "high")
_REQUIRED_AST_PERMISSION_KEYS = (
    "processRun",
    "networkFetch",
    "fileRead",
    "fileWrite",
    "hostUnsafe",
)
_REQUIRED_AST_RULE_KEYS = (
    "processModules",
    "osLikeModules",
    "ioLikeModules",
    "ioOpenAttrs",
    "asyncioProcessAttrs",
    "tempfileWriteAttrs",
    "osProcessAttrs",
    "networkModules",
    "nativeUnsafeModules",
    "dynamicModules",
    "dynamicBuiltins",
    "reflectionBuiltins",
    "sensitiveDunderAttrs",
    "extraSensitiveBuiltins",
    "osWriteAttrs",
    "osReadAttrs",
    "shutilWriteAttrs",
    "pathlibWriteMethods",
    "pathlibReadMethods",
    "sensitiveWildcardExtraModules",
    "maxAliasPasses",
    "maxAliasHops",
)
_REQUIRED_AST_RULE_INT_KEYS = ("maxAliasPasses", "maxAliasHops")
_REQUIRED_AST_RULE_LIST_KEYS = tuple(
    key for key in _REQUIRED_AST_RULE_KEYS if key not in _REQUIRED_AST_RULE_INT_KEYS
)

PYTHON_BASE_FIELDS = frozenset(
    {
        "format",
        "schemaVersion",
        "id",
        "name",
        "version",
        "description",
        "turboismApi",
        "language",
        "entry",
        "authors",
        "license",
        "website",
        "permissions",
        "dependencies",
        "environment",
        "lifecycle",
        "python",
        "i18n",
        "capabilities",
        "resources",
    }
)
ALLOWED_FIELDS_BY_SCHEMA: dict[int, frozenset[str]] = {
    2: PYTHON_BASE_FIELDS | {"hotReload"},
    3: PYTHON_BASE_FIELDS | {"category", "tags"},
    4: PYTHON_BASE_FIELDS | {"category", "tags", "eventExports", "eventImports"},
    5: PYTHON_BASE_FIELDS | {"category", "tags", "eventExports", "eventImports", "eventContracts"},
}
ALL_KNOWN_FIELDS = ALLOWED_FIELDS_BY_SCHEMA[5] | {"hotReload"}
ALLOWED_PYTHON_FIELDS = frozenset({"requiresPython", "vendorDir"})
ALLOWED_ENVIRONMENT_FIELDS = frozenset({"requiresCubism", "ui"})
ALLOWED_ENV_UI = frozenset({"none", "swing", "embedded"})
ALLOWED_LIFECYCLE_FIELDS = frozenset({"hotReload"})
ALLOWED_I18N_FIELDS = frozenset({"baseName", "locales"})
ALLOWED_PERMISSION_SCOPES = frozenset({"application", "user"})
ALLOWED_DEPENDENCY_FIELDS = frozenset({"id", "version", "type", "ordering", "reason"})
ALLOWED_DEPENDENCY_FIELDS_V2 = ALLOWED_DEPENDENCY_FIELDS | {"versionRange", "optional"}
ALLOWED_DEPENDENCY_TYPES = frozenset({"required", "optional"})
ALLOWED_DEPENDENCY_ORDERINGS = frozenset({"none", "before", "after"})
LEGACY_EVENT_FIELDS = frozenset({"abiSha256"})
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
        "turboism.cubism.project.intercept",
        "turboism.cubism.editor.intercept",
        "turboism.cubism.model.read",
        "turboism.cubism.model.write",
        "turboism.cubism.edit",
        "turboism.cubism.parameter.read",
        "turboism.cubism.mesh.read",
        "turboism.cubism.mesh.automesh.contribute",
        "turboism.cubism.model.observe",
        "turboism.cubism.model.intercept",
        "turboism.cubism.history.intercept",
        "turboism.cubism.clipboard.intercept",
        "turboism.cubism.texture-atlas.intercept",
        "turboism.cubism.edit-session.intercept",
        "turboism.cubism.temporary-deform.intercept",
        "turboism.cubism.model-object.intercept",
        "turboism.cubism.authoring-transaction.intercept",
        "turboism.cubism.physics-settings.intercept",
        "turboism.cubism.physics-bake.intercept",
        "turboism.cubism.model-template.intercept",
        "turboism.cubism.mesh-edit.intercept",
        "turboism.cubism.psd-replace.intercept",
        "turboism.cubism.animation-resource.intercept",
        "turboism.cubism.parameter-structure.intercept",
        "turboism.cubism.shape-copy-paste.intercept",
        "turboism.cubism.animation-parameter-bookmark.intercept",
        "turboism.cubism.mirror-relation.intercept",
        "turboism.cubism.backup.observe",
        "turboism.cubism.backup.intercept",
        "turboism.cubism.export.observe",
        "turboism.cubism.export.intercept",
        "turboism.cubism.external-app-link.intercept",
        "turboism.cubism.selection.observe",
        "turboism.ui.scene-table.observe",
        "turboism.cubism.log.observe",
        "turboism.performance.sample.observe",
        "turboism.action.invocation.observe",
        "turboism.action.invocation.intercept",
        "turboism.plugin.lifecycle.observe",
        "turboism.plugin.catalog.read",
        "turboism.plugin.package.inspect",
        "turboism.plugin.dev.reload",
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


def _load_fallback_permission_ids() -> frozenset[str]:
    parents = Path(__file__).resolve().parents
    if len(parents) > 2:
        candidate = (
            parents[2]
            / "sdk"
            / "src"
            / "main"
            / "resources"
            / "dev"
            / "turboism"
            / "sdk"
            / "permission"
            / "permission-ids.txt"
        )
        if candidate.is_file():
            loaded = {
                line.strip()
                for line in candidate.read_text(encoding="utf-8").splitlines()
                if line.strip() and not line.strip().startswith("#")
            }
            if loaded:
                return frozenset(loaded)
    return _FALLBACK_PERMISSION_IDS


def _load_python_publish_contract(contract_path: Path | None = None) -> dict[str, Any]:
    candidate = (
        contract_path
        if contract_path is not None
        else Path(__file__).resolve().parent / "publish-contract.json"
    )
    if not candidate.is_file():
        raise FileNotFoundError(f"Missing shared publish contract: {candidate}")
    data = json.loads(candidate.read_text(encoding="utf-8"))
    artifacts = data.get("artifacts") if isinstance(data, dict) else None
    python_contract = artifacts.get("python") if isinstance(artifacts, dict) else None
    if not isinstance(python_contract, dict):
        raise ValueError(
            f"Malformed publish contract (missing artifacts.python object): {candidate}"
        )
    missing_keys = [key for key in _REQUIRED_PYTHON_CONTRACT_KEYS if key not in python_contract]
    if missing_keys:
        raise ValueError(
            f"Malformed publish contract ({candidate}): "
            f"missing artifacts.python keys {', '.join(missing_keys)}"
        )
    return python_contract


def _load_python_ast_rules(rules_path: Path | None = None) -> dict[str, Any]:
    candidate = (
        rules_path
        if rules_path is not None
        else Path(__file__).resolve().parent / "python-ast-rules.json"
    )
    if not candidate.is_file():
        raise FileNotFoundError(f"Missing shared Python AST rules: {candidate}")
    data = json.loads(candidate.read_text(encoding="utf-8"))
    return _validate_python_ast_rules_doc(data, str(candidate))


def _validate_python_ast_rules_doc(data: Any, source_label: str) -> dict[str, Any]:
    if not isinstance(data, dict):
        raise ValueError(f"Malformed Python AST rules ({source_label}): root must be an object")
    if data.get("format") != _AST_RULES_FORMAT:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): expected format {_AST_RULES_FORMAT!r}"
        )
    if data.get("schemaVersion") != _AST_RULES_SCHEMA_VERSION:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"expected schemaVersion {_AST_RULES_SCHEMA_VERSION}"
        )
    quotas = data.get("quotas")
    capabilities = data.get("capabilities")
    rules = data.get("rules")
    if not isinstance(quotas, dict):
        raise ValueError(f"Malformed Python AST rules ({source_label}): missing quotas object")
    if not isinstance(capabilities, dict):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): missing capabilities object"
        )
    if not isinstance(rules, dict):
        raise ValueError(f"Malformed Python AST rules ({source_label}): missing rules object")
    missing_quotas = [k for k in _REQUIRED_AST_QUOTA_KEYS if k not in quotas]
    if missing_quotas:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing quotas keys {', '.join(missing_quotas)}"
        )
    missing_caps = [k for k in _REQUIRED_AST_CAPABILITY_KEYS if k not in capabilities]
    if missing_caps:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing capabilities keys {', '.join(missing_caps)}"
        )
    missing_rules = [k for k in _REQUIRED_AST_RULE_KEYS if k not in rules]
    if missing_rules:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing rules keys {', '.join(missing_rules)}"
        )

    def _is_positive_int(val: Any) -> bool:
        return isinstance(val, int) and not isinstance(val, bool) and val > 0

    def _is_str_list(val: Any, *, non_empty: bool = False) -> bool:
        return (
            isinstance(val, list)
            and (not non_empty or len(val) > 0)
            and all(isinstance(item, str) and bool(item) for item in val)
        )

    for key in _REQUIRED_AST_QUOTA_INT_KEYS:
        if not _is_positive_int(quotas[key]):
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): quotas.{key} must be a positive integer"
            )
    if not isinstance(quotas["defaultVendorDir"], str) or not quotas["defaultVendorDir"].strip():
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): quotas.defaultVendorDir must be a non-empty string"
        )
    if not _is_str_list(quotas["pythonSourceExtensions"], non_empty=True):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): quotas.pythonSourceExtensions must be a non-empty list of strings"
        )

    categories = capabilities["categories"]
    if not isinstance(categories, dict):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.categories must be an object"
        )
    missing_cat_keys = [k for k in _REQUIRED_AST_CATEGORY_KEYS if k not in categories]
    if missing_cat_keys:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing capabilities.categories keys {', '.join(missing_cat_keys)}"
        )
    for key in _REQUIRED_AST_CATEGORY_KEYS:
        if not isinstance(categories[key], str) or not categories[key]:
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): capabilities.categories.{key} must be a non-empty string"
            )

    risk_levels = capabilities["riskLevels"]
    if not isinstance(risk_levels, dict):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.riskLevels must be an object"
        )
    missing_risk_keys = [k for k in _REQUIRED_AST_RISK_LEVEL_KEYS if k not in risk_levels]
    if missing_risk_keys:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing capabilities.riskLevels keys {', '.join(missing_risk_keys)}"
        )
    for key in _REQUIRED_AST_RISK_LEVEL_KEYS:
        if not isinstance(risk_levels[key], str) or not risk_levels[key]:
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): capabilities.riskLevels.{key} must be a non-empty string"
            )

    if not _is_str_list(capabilities["highRiskCategories"]):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.highRiskCategories must be a list of strings"
        )
    if not _is_str_list(capabilities["undeclaredHighRiskCategories"]):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.undeclaredHighRiskCategories must be a list of strings"
        )
    if not _is_positive_int(capabilities["undeclaredHighRiskCountThreshold"]):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.undeclaredHighRiskCountThreshold must be a positive integer"
        )

    permissions = capabilities["permissions"]
    if not isinstance(permissions, dict):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.permissions must be an object"
        )
    missing_perm_keys = [k for k in _REQUIRED_AST_PERMISSION_KEYS if k not in permissions]
    if missing_perm_keys:
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): "
            f"missing capabilities.permissions keys {', '.join(missing_perm_keys)}"
        )
    for key in _REQUIRED_AST_PERMISSION_KEYS:
        if not isinstance(permissions[key], str) or not permissions[key]:
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): capabilities.permissions.{key} must be a non-empty string"
            )

    rec_perms = capabilities["recommendedPermissionsByCategory"]
    if not isinstance(rec_perms, dict):
        raise ValueError(
            f"Malformed Python AST rules ({source_label}): capabilities.recommendedPermissionsByCategory must be an object"
        )
    for cat_key, perm_list in rec_perms.items():
        if not isinstance(cat_key, str) or not _is_str_list(perm_list):
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): capabilities.recommendedPermissionsByCategory[{cat_key!r}] must be a list of strings"
            )

    for key in _REQUIRED_AST_RULE_LIST_KEYS:
        if not _is_str_list(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): rules.{key} must be a list of strings"
            )
    for key in _REQUIRED_AST_RULE_INT_KEYS:
        if not _is_positive_int(rules[key]):
            raise ValueError(
                f"Malformed Python AST rules ({source_label}): rules.{key} must be a positive integer"
            )
    return data


def _load_fallback_reviewed_cubism_versions() -> tuple[str, ...]:
    parents = Path(__file__).resolve().parents
    if len(parents) > 2:
        candidate = parents[2] / "compatibility" / "cubism" / "reviewed-releases.json"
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
    return ("5.3.05",)


try:
    from . import _plugin_cli_data as _cli_data  # type: ignore[attr-defined]

    DEFAULT_SDK_VERSION: str = str(_cli_data.SDK_VERSION)
    KNOWN_PERMISSION_IDS: frozenset[str] = frozenset(_cli_data.KNOWN_PERMISSION_IDS)
    REVIEWED_CUBISM_VERSIONS: tuple[str, ...] = tuple(_cli_data.REVIEWED_CUBISM_VERSIONS)
    MAX_MANIFEST_BYTES: int = int(_cli_data.MAX_MANIFEST_BYTES)
    MAX_ZIP_BYTES: int = int(_cli_data.MAX_ZIP_BYTES)
    MAX_UNCOMPRESSED_BYTES: int = int(_cli_data.MAX_UNCOMPRESSED_BYTES)
    MAX_ENTRIES: int = int(_cli_data.MAX_ENTRIES)
    ALLOWED_SCHEMA_VERSIONS: frozenset[int] = frozenset(
        int(ver) for ver in _cli_data.ALLOWED_SCHEMA_VERSIONS
    )
    ALLOWED_LANGUAGES: frozenset[str] = frozenset(
        str(lang).lower() for lang in _cli_data.ALLOWED_LANGUAGES
    )
    _MAX_PERMISSIONS: int = int(_cli_data.MAX_PERMISSIONS)
    MAX_SIDECAR_VERSIONS: int = int(_cli_data.MAX_SIDECAR_VERSIONS)
    MAX_COMPRESSION_RATIO: float = float(_cli_data.MAX_COMPRESSION_RATIO)
    DISALLOWED_ARCHIVE_EXTENSIONS: frozenset[str] = frozenset(
        str(ext).lower() for ext in _cli_data.DISALLOWED_ARCHIVE_EXTENSIONS
    )
    NATIVE_EXTENSION_SUFFIXES: tuple[str, ...] = tuple(
        str(ext).lower() for ext in _cli_data.NATIVE_EXTENSION_SUFFIXES
    )
    _RAW_AST_RULES = getattr(_cli_data, "PYTHON_AST_RULES", None)
    _PYTHON_AST_RULES: dict[str, Any] = (
        _validate_python_ast_rules_doc(_RAW_AST_RULES, "_plugin_cli_data.PYTHON_AST_RULES")
        if _RAW_AST_RULES is not None
        else _load_python_ast_rules()
    )
except ImportError:
    _contract = _load_python_publish_contract()
    _PYTHON_AST_RULES = _load_python_ast_rules()
    DEFAULT_SDK_VERSION = "0.70.17"
    KNOWN_PERMISSION_IDS = _load_fallback_permission_ids()
    REVIEWED_CUBISM_VERSIONS = _load_fallback_reviewed_cubism_versions()
    MAX_MANIFEST_BYTES = int(_contract["maxDescriptorBytes"])
    MAX_ZIP_BYTES = int(_contract["maxCompressedBytes"])
    MAX_UNCOMPRESSED_BYTES = int(_contract["maxUncompressedBytes"])
    MAX_ENTRIES = int(_contract["maxEntries"])
    ALLOWED_SCHEMA_VERSIONS = frozenset(int(ver) for ver in _contract["admittedSchemaVersions"])
    ALLOWED_LANGUAGES = frozenset(str(lang).lower() for lang in _contract["allowedLanguages"])
    _MAX_PERMISSIONS = int(_contract["maxPermissions"])
    MAX_SIDECAR_VERSIONS = int(_contract["maxCubismVersions"])
    MAX_COMPRESSION_RATIO = float(_contract["maxCompressionRatio"])
    DISALLOWED_ARCHIVE_EXTENSIONS = frozenset(
        str(ext).lower() for ext in _contract["disallowedArchiveExtensions"]
    )
    NATIVE_EXTENSION_SUFFIXES = tuple(
        str(ext).lower() for ext in _contract["nativeExtensionSuffixes"]
    )

MAX_PERMISSIONS: int = _MAX_PERMISSIONS

_AST_QUOTAS = _PYTHON_AST_RULES["quotas"]
_AST_CAPABILITIES = _PYTHON_AST_RULES["capabilities"]
_AST_RULE_SETS = _PYTHON_AST_RULES["rules"]

_MAX_PYTHON_FILE_BYTES: int = int(_AST_QUOTAS["maxPythonFileBytes"])
_MAX_TOTAL_PYTHON_BYTES: int = int(_AST_QUOTAS["maxTotalPythonBytes"])
_MAX_PYTHON_FILES: int = int(_AST_QUOTAS["maxPythonFiles"])
_MAX_VENDORED_PYTHON_FILES: int = int(_AST_QUOTAS["maxVendoredPythonFiles"])
_MAX_TOTAL_VENDORED_PYTHON_BYTES: int = int(_AST_QUOTAS["maxTotalVendoredPythonBytes"])
_MAX_AST_DEPTH: int = int(_AST_QUOTAS["maxAstDepth"])
_DEFAULT_VENDOR_DIR: str = str(_AST_QUOTAS["defaultVendorDir"])
_PYTHON_SOURCE_EXTENSIONS: tuple[str, ...] = tuple(
    str(ext).lower() for ext in _AST_QUOTAS["pythonSourceExtensions"]
)

_CAT_PROCESS_EXECUTION: str = str(_AST_CAPABILITIES["categories"]["processExecution"])
_CAT_NETWORK_IO: str = str(_AST_CAPABILITIES["categories"]["networkIo"])
_CAT_FILESYSTEM_IO: str = str(_AST_CAPABILITIES["categories"]["filesystemIo"])
_CAT_NATIVE_OR_UNSAFE: str = str(_AST_CAPABILITIES["categories"]["nativeOrUnsafe"])
_CAT_DYNAMIC_REFLECTION: str = str(_AST_CAPABILITIES["categories"]["dynamicLoadingOrReflection"])

_RISK_LOW: str = str(_AST_CAPABILITIES["riskLevels"]["low"])
_RISK_MEDIUM: str = str(_AST_CAPABILITIES["riskLevels"]["medium"])
_RISK_HIGH: str = str(_AST_CAPABILITIES["riskLevels"]["high"])
_HIGH_RISK_CATEGORIES: frozenset[str] = frozenset(
    str(cat) for cat in _AST_CAPABILITIES["highRiskCategories"]
)
_UNDECLARED_HIGH_RISK_CATEGORIES: frozenset[str] = frozenset(
    str(cat) for cat in _AST_CAPABILITIES["undeclaredHighRiskCategories"]
)
_UNDECLARED_HIGH_RISK_THRESHOLD: int = int(_AST_CAPABILITIES["undeclaredHighRiskCountThreshold"])

_PERM_PROCESS_RUN: str = str(_AST_CAPABILITIES["permissions"]["processRun"])
_PERM_NETWORK_FETCH: str = str(_AST_CAPABILITIES["permissions"]["networkFetch"])
_PERM_FILE_READ: str = str(_AST_CAPABILITIES["permissions"]["fileRead"])
_PERM_FILE_WRITE: str = str(_AST_CAPABILITIES["permissions"]["fileWrite"])
_PERM_HOST_UNSAFE: str = str(_AST_CAPABILITIES["permissions"]["hostUnsafe"])
_RECOMMENDED_PERMS_BY_CATEGORY: dict[str, tuple[str, ...]] = {
    str(cat): tuple(str(p) for p in perms)
    for cat, perms in _AST_CAPABILITIES["recommendedPermissionsByCategory"].items()
}

_PROCESS_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["processModules"])
_OS_LIKE_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["osLikeModules"])
_IO_LIKE_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["ioLikeModules"])
_IO_OPEN_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["ioOpenAttrs"])
_ASYNCIO_PROCESS_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["asyncioProcessAttrs"])
_TEMPFILE_WRITE_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["tempfileWriteAttrs"])
_OS_PROCESS_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["osProcessAttrs"])
_NETWORK_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["networkModules"])
_NATIVE_UNSAFE_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["nativeUnsafeModules"])
_DYNAMIC_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["dynamicModules"])
_DYNAMIC_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["dynamicBuiltins"])
_REFLECTION_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["reflectionBuiltins"])
_SENSITIVE_DUNDER_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["sensitiveDunderAttrs"])
_EXTRA_SENSITIVE_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["extraSensitiveBuiltins"])
_REFLECTION_EXTRA_BUILTINS: frozenset[str] = _EXTRA_SENSITIVE_BUILTINS - frozenset({"open"})
_PATHLIB_PATH_CLASSES: frozenset[str] = frozenset(
    {
        "pathlib.Path",
        "Path",
        "pathlib.PosixPath",
        "PosixPath",
        "pathlib.WindowsPath",
        "WindowsPath",
    }
)
_AST_SCAN_TOTAL_TIMEOUT_SECONDS: float = 30.0
_AST_SCAN_FILE_TIMEOUT_SECONDS: float = 5.0
_OS_WRITE_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["osWriteAttrs"])
_OS_READ_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["osReadAttrs"])
_SHUTIL_WRITE_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["shutilWriteAttrs"])
_PATHLIB_WRITE_METHODS: frozenset[str] = frozenset(_AST_RULE_SETS["pathlibWriteMethods"])
_PATHLIB_READ_METHODS: frozenset[str] = frozenset(_AST_RULE_SETS["pathlibReadMethods"])
_SENSITIVE_WILDCARD_EXTRA_MODULES: frozenset[str] = frozenset(
    _AST_RULE_SETS["sensitiveWildcardExtraModules"]
)
_MAX_ALIAS_PASSES: int = int(_AST_RULE_SETS["maxAliasPasses"])
_MAX_ALIAS_HOPS: int = int(_AST_RULE_SETS["maxAliasHops"])
_PYTHON_KEYWORDS: frozenset[str] = frozenset(keyword.kwlist) | frozenset({"match", "case"})
EXCLUDED_FILE_SUFFIXES = DISALLOWED_ARCHIVE_EXTENSIONS

RE_PLUGIN_ID = re.compile(r"^[a-z][a-z0-9-]*(?:\.[a-z][a-z0-9-]*)+$")
RE_SEMVER = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$")
RE_CUBISM_VERSION = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")
RE_VERSION_RANGE_INTERVAL = re.compile(
    r"^\[((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)),"
    r"((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))?\)$"
)
RE_EVENT_ID = re.compile(r"^[a-z][a-z0-9]*(?:[.-][a-z][a-z0-9-]*)*$")
RE_BINARY_TYPE = re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)+$")
RE_LOCALE_ID = re.compile(r"^[A-Za-z]{2,8}(?:[-_][A-Za-z0-9]{1,8})*$")
RE_VERSIONED_SO = re.compile(r"\.so\.\d+(?:\.\d+)*$")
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
    severity: str = "error"


def is_blocking_issue(issue: ValidationIssue) -> bool:
    """Return True when a validation finding blocks validation/packaging."""
    return issue.severity != "warning"


def _match_disallowed_archive_extension(entry_name: str) -> str | None:
    lower = entry_name.lower()
    for ext in sorted(DISALLOWED_ARCHIVE_EXTENSIONS):
        if lower.endswith(ext):
            return ext
    return None


def _match_native_extension_suffix(entry_name: str) -> str | None:
    lower = entry_name.lower()
    for suffix in NATIVE_EXTENSION_SUFFIXES:
        if lower.endswith(suffix):
            return suffix
    if RE_VERSIONED_SO.search(lower):
        return ".so"
    return None


def _is_normalized_resource_root(value: Any) -> bool:
    if not isinstance(value, str):
        return False
    if (
        not value.strip()
        or value.startswith("/")
        or "\\" in value
        or "\x00" in value
        or not value.endswith("/")
        or value.lower().startswith(RESERVED_RESOURCE_PREFIX)
    ):
        return False
    parts = value.split("/")
    for idx, part in enumerate(parts):
        if part == "" and idx == len(parts) - 1:
            continue
        if part in ("", ".", ".."):
            return False
    return True


def _is_normalized_resource_base_name(value: Any) -> bool:
    if not isinstance(value, str):
        return False
    if (
        not value.strip()
        or value.startswith("/")
        or "\\" in value
        or "\x00" in value
        or value.endswith(".properties")
        or value.endswith("/")
    ):
        return False
    return all(part not in ("", ".", "..") for part in value.split("/"))


def _i18n_catalog_path(base_name: str, locale: str) -> str:
    if locale == "base":
        return f"{base_name}.properties"
    return f"{base_name}_{locale.replace('-', '_')}.properties"


def _base_semver(version: str) -> str:
    """Extract the leading ``MAJOR.MINOR.PATCH`` core from a release version string."""
    match = re.match(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", version.strip())
    return match.group(0) if match else "0.70.17"


def _is_strict_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _parse_semver_tuple(value: Any) -> tuple[int, int, int] | None:
    """Parse strict ``MAJOR.MINOR.PATCH`` with Java 32-bit signed int bounds."""
    if not isinstance(value, str) or not RE_SEMVER.fullmatch(value):
        return None
    parts = tuple(int(part) for part in value.split("."))
    if any(part > JAVA_MAX_INT for part in parts):
        return None
    return parts[0], parts[1], parts[2]


def _is_valid_semver(value: Any) -> bool:
    return _parse_semver_tuple(value) is not None


def is_valid_version_range(value: str) -> bool:
    """Return True when ``value`` is a valid exact version or half-open interval."""
    if not isinstance(value, str) or not value:
        return False
    if _parse_semver_tuple(value) is not None:
        return True
    match = RE_VERSION_RANGE_INTERVAL.fullmatch(value)
    if not match:
        return False
    lower = _parse_semver_tuple(match.group(1))
    if lower is None:
        return False
    upper_text = match.group(2)
    if upper_text is None:
        return True
    upper = _parse_semver_tuple(upper_text)
    if upper is None:
        return False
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


def _top_level_ast_symbols(
    source_text: str, filename: str
) -> tuple[set[str] | None, str | None, bool]:
    try:
        tree = _parse_ast_with_deadline(
            source_text,
            filename,
            time.monotonic() + _AST_SCAN_FILE_TIMEOUT_SECONDS,
        )
    except (RecursionError, MemoryError, OverflowError):
        return None, None, True
    except _PythonAstTimeoutError:
        return None, None, True
    except SyntaxError as exc:
        return None, f"SyntaxError in {filename} (line {exc.lineno}): {exc.msg}", False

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
    return symbols, None, False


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
                        if perm_id not in KNOWN_PERMISSION_IDS:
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
                    perm_id = item.get("id")
                    if not isinstance(perm_id, str) or perm_id.strip() not in KNOWN_PERMISSION_IDS:
                        issues.append(
                            ValidationIssue(
                                "PLUGIN_META_UNKNOWN_PERMISSION",
                                f"{item_path}.id",
                                f"Unknown permission id {perm_id!r}",
                            )
                        )
                    else:
                        normalized_perm_id = perm_id.strip()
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


_RE_OPEN_WRITE_MODE = re.compile(r"[wax+]")
_RE_SYS_MODULES_SUBSCRIPT = re.compile(r'^sys\.modules\["([^"]+)"\](?:\.(.+))?$')


def _normalize_declared_permissions(declared_permissions: Any) -> frozenset[str]:
    result: set[str] = set()
    if not isinstance(declared_permissions, list):
        return frozenset()
    for item in declared_permissions:
        if isinstance(item, str):
            trimmed = item.strip()
            if trimmed:
                result.add(trimmed)
        elif isinstance(item, dict) and isinstance(item.get("id"), str):
            trimmed = item["id"].strip()
            if trimmed:
                result.add(trimmed)
    return frozenset(result)


def _normalize_vendor_dir_for_audit(manifest: Any) -> str:
    raw_vendor: Any = None
    if isinstance(manifest, dict):
        python_cfg = manifest.get("python")
        if isinstance(python_cfg, dict) and isinstance(python_cfg.get("vendorDir"), str):
            raw_vendor = python_cfg["vendorDir"]
    if not isinstance(raw_vendor, str):
        return _DEFAULT_VENDOR_DIR
    norm = _normalize_relative_path(raw_vendor.strip())
    return norm if norm is not None else _DEFAULT_VENDOR_DIR


def _is_python_source_path(rel_path: str) -> bool:
    lower = rel_path.lower()
    return any(lower.endswith(ext) for ext in _PYTHON_SOURCE_EXTENSIONS)


def _classify_module_name(module_name: str) -> tuple[str, tuple[str, ...]] | None:
    if not module_name:
        return None
    clean_name = re.split(r"[([]", module_name, maxsplit=1)[0]
    if not clean_name:
        return None
    parts = clean_name.split(".")
    for length in range(len(parts), 0, -1):
        prefix = ".".join(parts[:length])
        if prefix in _PROCESS_MODULES:
            return _CAT_PROCESS_EXECUTION, (_PERM_PROCESS_RUN,)
        if prefix in _NATIVE_UNSAFE_MODULES:
            return _CAT_NATIVE_OR_UNSAFE, (_PERM_HOST_UNSAFE,)
        if prefix in _DYNAMIC_MODULES:
            return _CAT_DYNAMIC_REFLECTION, (_PERM_HOST_UNSAFE,)
        if prefix in _NETWORK_MODULES:
            return _CAT_NETWORK_IO, (_PERM_NETWORK_FETCH,)
    return None


def _is_sensitive_wildcard_module(mod: str) -> bool:
    if not mod:
        return False
    if _classify_module_name(mod) is not None:
        return True
    return (
        mod in _OS_LIKE_MODULES
        or mod in _IO_LIKE_MODULES
        or mod in _SENSITIVE_WILDCARD_EXTRA_MODULES
    )


def _is_sensitive_normalized_identifier(name: str) -> bool:
    if not name:
        return False
    if name in _PYTHON_KEYWORDS:
        return True
    if (
        name in _DYNAMIC_BUILTINS
        or name in _REFLECTION_BUILTINS
        or name in _EXTRA_SENSITIVE_BUILTINS
    ):
        return True
    if (
        _classify_module_name(name) is not None
        or name in _OS_LIKE_MODULES
        or name in _IO_LIKE_MODULES
        or name in _SENSITIVE_WILDCARD_EXTRA_MODULES
        or name in ("pathlib", "urllib")
    ):
        return True
    return name.startswith("__") and name.endswith("__") and len(name) > 4


def _is_sensitive_alias_source(canonical: str) -> bool:
    if not canonical:
        return False
    clean_root = re.split(r"[.([]", canonical, maxsplit=1)[0]
    if not clean_root:
        return False
    if _classify_module_name(canonical) is not None:
        return True
    return (
        clean_root in _OS_LIKE_MODULES
        or clean_root in _IO_LIKE_MODULES
        or clean_root in _DYNAMIC_BUILTINS
        or clean_root in _REFLECTION_BUILTINS
        or clean_root in _EXTRA_SENSITIVE_BUILTINS
        or clean_root in _SENSITIVE_WILDCARD_EXTRA_MODULES
        or clean_root
        in (
            "open",
            "builtins",
            "__builtins__",
            "pathlib",
            "Path",
            "PosixPath",
            "WindowsPath",
            "urllib",
        )
    )


def _extract_sensitive_dunder_attr(canonical: str) -> str | None:
    if not canonical or "__" not in canonical:
        return None
    segments = canonical.split(".")
    for seg in segments[1:]:
        clean = re.split(r"[([]", seg, maxsplit=1)[0]
        if clean in _SENSITIVE_DUNDER_ATTRS:
            return clean
    return None


def _resolve_canonical_target(
    target: str,
    alias_map: dict[str, str],
    visited: frozenset[str] = frozenset(),
    hops: int = 0,
) -> str:
    if hops >= _MAX_ALIAS_HOPS:
        return target
    paren_idx = target.find("()")
    if paren_idx != -1:
        head = target[:paren_idx]
        tail = target[paren_idx:]
        resolved_head = _resolve_canonical_target(head, alias_map, visited, hops + 1)
        return f"{resolved_head}{tail}"
    bracket_idx = target.find("[")
    if bracket_idx != -1:
        head = target[:bracket_idx]
        tail = target[bracket_idx:]
        return f"{_resolve_canonical_target(head, alias_map, visited, hops + 1)}{tail}"
    parts = target.split(".")
    if parts[0] in alias_map and parts[0] not in visited:
        next_visited = visited | {parts[0]}
        mapped = alias_map[parts[0]]
        expanded = mapped if len(parts) == 1 else f"{mapped}.{'.'.join(parts[1:])}"
        if expanded != target:
            return _resolve_canonical_target(expanded, alias_map, next_visited, hops + 1)
        return expanded
    return target


def _ast_expr_to_target(node: ast.AST) -> str:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        base = _ast_expr_to_target(node.value)
        return f"{base}.{node.attr}" if base else f"<expr>.{node.attr}"
    if isinstance(node, ast.Subscript):
        base = _ast_expr_to_target(node.value) or "<expr>"
        slc = node.slice
        if isinstance(slc, ast.Constant) and isinstance(slc.value, str):
            return f'{base}["{slc.value}"]'
        return f"{base}[...]"
    if isinstance(node, ast.Call):
        func_target = _ast_expr_to_target(node.func) or "<expr>"
        return f"{func_target}()"
    if isinstance(node, ast.BinOp) and isinstance(node.op, ast.Div):
        left = _ast_expr_to_target(node.left)
        if left != "<expr>":
            return left
    return "<expr>"


def _extract_dotted_ident(node: ast.AST) -> str | None:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        base = _extract_dotted_ident(node.value)
        if base is not None:
            return f"{base}.{node.attr}"
    return None


def _expr_has_call_or_subscript(node: ast.AST) -> bool:
    stack: list[ast.AST] = [node]
    while stack:
        current = stack.pop()
        if isinstance(current, (ast.Call, ast.Subscript)):
            return True
        stack.extend(ast.iter_child_nodes(current))
    return False


def _extract_call_arg_info(call: ast.Call) -> list[dict[str, Any]]:
    arg_infos: list[dict[str, Any]] = []
    for arg in call.args:
        arg_infos.append(
            {
                "keyword": None,
                "isStarred": isinstance(arg, ast.Starred),
                "isKwargs": False,
                "stringValue": arg.value
                if isinstance(arg, ast.Constant) and isinstance(arg.value, str)
                else None,
                "identValue": _extract_dotted_ident(arg),
                "hasCallOrSubscript": _expr_has_call_or_subscript(arg),
            }
        )
    for kw in call.keywords:
        val = kw.value
        arg_infos.append(
            {
                "keyword": kw.arg,
                "isStarred": False,
                "isKwargs": kw.arg is None,
                "stringValue": val.value
                if isinstance(val, ast.Constant) and isinstance(val.value, str)
                else None,
                "identValue": _extract_dotted_ident(val),
                "hasCallOrSubscript": _expr_has_call_or_subscript(val),
            }
        )
    return arg_infos


def _resolve_open_permissions(
    args: list[dict[str, Any]], *, mode_arg_index: int = 1
) -> tuple[str, ...]:
    mode: str | None = None
    has_unknown_mode = False
    for arg in args:
        if arg.get("keyword") == "mode":
            if isinstance(arg.get("stringValue"), str):
                mode = arg["stringValue"]
            else:
                has_unknown_mode = True
            break
        if arg.get("isStarred"):
            has_unknown_mode = True
    if mode is None and not has_unknown_mode:
        if (
            len(args) > mode_arg_index
            and args[mode_arg_index].get("keyword") is None
            and not args[mode_arg_index].get("isKwargs")
        ):
            val = args[mode_arg_index].get("stringValue")
            if isinstance(val, str):
                mode = val
            else:
                has_unknown_mode = True
        elif any(arg.get("isKwargs") for arg in args):
            has_unknown_mode = True
    if mode is None:
        if has_unknown_mode or (mode_arg_index == 1 and len(args) >= 2):
            return (_PERM_FILE_READ, _PERM_FILE_WRITE)
        return (_PERM_FILE_READ,)
    if _RE_OPEN_WRITE_MODE.search(mode):
        return (_PERM_FILE_WRITE,)
    return (_PERM_FILE_READ,)


class _PythonAstTimeoutError(TimeoutError):
    """Raised when static Python AST scanning exceeds its time budget."""


def _check_ast_deadline(deadline: float | None, entry_name: str) -> None:
    if deadline is not None and time.monotonic() > deadline:
        raise _PythonAstTimeoutError(f"Python AST scan timed out while scanning {entry_name}")


def _parse_ast_with_deadline(source_text: str, entry_name: str, deadline: float | None) -> ast.AST:
    _check_ast_deadline(deadline, entry_name)
    use_alarm = (
        deadline is not None
        and hasattr(signal, "SIGALRM")
        and hasattr(signal, "setitimer")
        and threading.current_thread() is threading.main_thread()
    )
    if not use_alarm:
        tree = ast.parse(source_text, filename=entry_name)
        _check_ast_deadline(deadline, entry_name)
        return tree

    assert deadline is not None
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise _PythonAstTimeoutError(f"Python AST scan timed out while scanning {entry_name}")

    def _on_alarm(_signum: int, _frame: Any) -> None:
        raise _PythonAstTimeoutError(f"Python AST scan timed out while scanning {entry_name}")

    prev_handler = signal.getsignal(signal.SIGALRM)
    prev_timer = signal.getitimer(signal.ITIMER_REAL)
    try:
        signal.signal(signal.SIGALRM, _on_alarm)
        signal.setitimer(signal.ITIMER_REAL, max(0.001, remaining))
        tree = ast.parse(source_text, filename=entry_name)
    finally:
        signal.setitimer(signal.ITIMER_REAL, prev_timer[0], prev_timer[1])
        signal.signal(signal.SIGALRM, prev_handler)
    _check_ast_deadline(deadline, entry_name)
    return tree


def _max_ast_tree_depth(
    tree: ast.AST, *, deadline: float | None = None, entry_name: str = "<source>"
) -> int:
    max_depth = 0
    steps = 0
    stack: list[tuple[ast.AST, int]] = [(tree, 0)]
    while stack:
        steps += 1
        if (steps & 4095) == 0:
            _check_ast_deadline(deadline, entry_name)
        node, depth = stack.pop()
        if depth > max_depth:
            max_depth = depth
        if max_depth > _MAX_AST_DEPTH:
            return max_depth
        for child in ast.iter_child_nodes(node):
            if isinstance(child, (ast.Load, ast.Store, ast.Del)):
                continue
            stack.append((child, depth + 1))
    return max_depth


def _scan_tokens_for_depth_and_unicode(
    source_text: str, *, deadline: float | None = None, entry_name: str = "<source>"
) -> tuple[int, list[str]]:
    max_delim_depth = 0
    delim_depth = 0
    unicode_sensitive: list[str] = []
    steps = 0
    try:
        for tok in tokenize.generate_tokens(io.StringIO(source_text).readline):
            steps += 1
            if (steps & 4095) == 0:
                _check_ast_deadline(deadline, entry_name)
            if tok.type == tokenize.OP:
                if tok.string in ("(", "[", "{"):
                    delim_depth += 1
                    if delim_depth > max_delim_depth:
                        max_delim_depth = delim_depth
                elif tok.string in (")", "]", "}"):
                    delim_depth = max(0, delim_depth - 1)
            elif tok.type == tokenize.NAME and not tok.string.isascii():
                normalized = unicodedata.normalize("NFKC", tok.string)
                if _is_sensitive_normalized_identifier(normalized):
                    unicode_sensitive.append(normalized)
    except (tokenize.TokenError, IndentationError):
        pass
    except (RecursionError, MemoryError, OverflowError):
        return _MAX_AST_DEPTH + 1, unicode_sensitive
    return max_delim_depth, unicode_sensitive


class _PythonAstCapabilityVisitor(ast.NodeVisitor):
    """Read-only static AST visitor collecting imports, aliases, calls, and attributes."""

    def __init__(self, *, deadline: float | None = None, entry_name: str = "<source>") -> None:
        self.imports: list[ast.Import | ast.ImportFrom] = []
        self.assignments: list[tuple[str, str]] = []
        self.calls: list[tuple[str, list[dict[str, Any]]]] = []
        self.attributes: list[str] = []
        self.bare_dynamic_names: list[str] = []
        self.bare_open_names: list[str] = []
        self._call_func_nodes: set[int] = set()
        self._deadline = deadline
        self._entry_name = entry_name
        self._visit_steps = 0

    def visit(self, node: ast.AST) -> Any:
        self._visit_steps += 1
        if (self._visit_steps & 4095) == 0:
            _check_ast_deadline(self._deadline, self._entry_name)
        return super().visit(node)

    def visit_Import(self, node: ast.Import) -> None:
        self.imports.append(node)

    def visit_ImportFrom(self, node: ast.ImportFrom) -> None:
        self.imports.append(node)

    def visit_Assign(self, node: ast.Assign) -> None:
        source_target = _ast_expr_to_target(node.value)
        if source_target != "<expr>":
            for target in node.targets:
                if isinstance(target, ast.Name):
                    self.assignments.append((target.id, source_target))
        self.generic_visit(node)

    def visit_AnnAssign(self, node: ast.AnnAssign) -> None:
        if isinstance(node.target, ast.Name) and node.value is not None:
            source_target = _ast_expr_to_target(node.value)
            if source_target != "<expr>":
                self.assignments.append((node.target.id, source_target))
        self.generic_visit(node)

    def visit_Call(self, node: ast.Call) -> None:
        self._call_func_nodes.add(id(node.func))
        target = _ast_expr_to_target(node.func)
        if target != "<expr>":
            self.calls.append((target, _extract_call_arg_info(node)))
        self.generic_visit(node)

    def visit_Attribute(self, node: ast.Attribute) -> None:
        if id(node) not in self._call_func_nodes:
            target = _ast_expr_to_target(node)
            if target != "<expr>":
                self.attributes.append(target)
        self.generic_visit(node)

    def visit_Subscript(self, node: ast.Subscript) -> None:
        if id(node) not in self._call_func_nodes:
            target = _ast_expr_to_target(node)
            if target != "<expr>":
                self.attributes.append(target)
        self.generic_visit(node)

    def visit_Name(self, node: ast.Name) -> None:
        if node.id in _DYNAMIC_BUILTINS or node.id in _REFLECTION_EXTRA_BUILTINS:
            self.bare_dynamic_names.append(node.id)
        elif node.id == "open" and id(node) not in self._call_func_nodes:
            self.bare_open_names.append(node.id)
        self.generic_visit(node)


def _scan_python_source_ast(
    source_text: str,
    entry_name: str,
    declared_permissions: frozenset[str],
    *,
    deadline: float | None = None,
) -> tuple[list[dict[str, Any]], str | None, str | None, str | None]:
    findings: list[dict[str, Any]] = []
    findings_by_key: dict[tuple[str, str, str], dict[str, Any]] = {}

    def add_finding(category: str, symbol: str, required_permissions: tuple[str, ...]) -> None:
        key = (category, entry_name, symbol)
        existing = findings_by_key.get(key)
        if existing is not None:
            merged_perms = list(existing["requiredPermissions"])
            changed = False
            for perm in required_permissions:
                if perm not in merged_perms:
                    merged_perms.append(perm)
                    changed = True
            if changed:
                existing["requiredPermissions"] = merged_perms
                existing["declaredPermissionMatched"] = bool(merged_perms) and all(
                    perm in declared_permissions for perm in merged_perms
                )
            return
        declared_matched = bool(required_permissions) and all(
            perm in declared_permissions for perm in required_permissions
        )
        entry = {
            "category": category,
            "className": entry_name,
            "symbol": symbol,
            "declaredPermissionMatched": declared_matched,
            "requiredPermissions": list(required_permissions),
        }
        findings_by_key[key] = entry
        findings.append(entry)

    try:
        delim_depth, unicode_sensitive = _scan_tokens_for_depth_and_unicode(
            source_text, deadline=deadline, entry_name=entry_name
        )
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason

    for ident in unicode_sensitive:
        add_finding(_CAT_DYNAMIC_REFLECTION, f"unicode {ident}", (_PERM_HOST_UNSAFE,))

    if delim_depth > _MAX_AST_DEPTH:
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None

    try:
        tree = _parse_ast_with_deadline(source_text, entry_name, deadline)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None
    except SyntaxError as exc:
        reason = f"SyntaxError in {entry_name} (line {exc.lineno}): {exc.msg}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, None, reason, None

    try:
        if _max_ast_tree_depth(tree, deadline=deadline, entry_name=entry_name) > _MAX_AST_DEPTH:
            reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
            add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
            return findings, reason, None, None

        visitor = _PythonAstCapabilityVisitor(deadline=deadline, entry_name=entry_name)
        visitor.visit(tree)
    except _PythonAstTimeoutError as exc:
        reason = str(exc)
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-scan-timeout ({reason})", ())
        return findings, None, None, reason
    except (RecursionError, MemoryError, OverflowError):
        reason = f"Python AST exceeds maximum nesting depth of {_MAX_AST_DEPTH}"
        add_finding(_CAT_DYNAMIC_REFLECTION, f"ast-parse-error ({reason})", ())
        return findings, reason, None, None

    alias_map: dict[str, str] = {}
    wildcard_imports: set[str] = set()
    imported_os_like_modules: set[str] = set()

    for imp in visitor.imports:
        if isinstance(imp, ast.Import):
            for alias in imp.names:
                root_mod = alias.name.split(".", 1)[0]
                if root_mod in _OS_LIKE_MODULES:
                    imported_os_like_modules.add(root_mod)
                local_name = alias.asname or root_mod
                alias_map[local_name] = alias.name if alias.asname else root_mod
                match = _classify_module_name(alias.name)
                if match is not None:
                    add_finding(match[0], f"import {alias.name}", match[1])
        elif isinstance(imp, ast.ImportFrom):
            if imp.level > 0:
                continue
            mod = imp.module or ""
            if mod in _OS_LIKE_MODULES:
                imported_os_like_modules.add(mod)
            mod_match = _classify_module_name(mod)
            for alias in imp.names:
                full_name = f"{mod}.{alias.name}" if mod else alias.name
                if alias.name == "*":
                    if mod:
                        wildcard_imports.add(mod)
                        if _is_sensitive_wildcard_module(mod):
                            add_finding(
                                _CAT_DYNAMIC_REFLECTION,
                                f"from {mod} import *",
                                (_PERM_HOST_UNSAFE,),
                            )
                    if mod_match is not None:
                        add_finding(mod_match[0], full_name, mod_match[1])
                    continue
                local_name = alias.asname or alias.name
                alias_map[local_name] = full_name
                full_match = _classify_module_name(full_name)
                if full_match is not None:
                    add_finding(full_match[0], full_name, full_match[1])
                elif mod_match is not None:
                    add_finding(mod_match[0], full_name, mod_match[1])
                elif mod in _OS_LIKE_MODULES:
                    if alias.name in _OS_PROCESS_ATTRS:
                        add_finding(_CAT_PROCESS_EXECUTION, full_name, (_PERM_PROCESS_RUN,))
                    elif alias.name in _OS_WRITE_ATTRS:
                        add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                    elif alias.name in _OS_READ_ATTRS:
                        add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ,))
                elif mod == "shutil" and alias.name in _SHUTIL_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_WRITE,))
                elif mod in _IO_LIKE_MODULES and alias.name in _IO_OPEN_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, full_name, (_PERM_FILE_READ, _PERM_FILE_WRITE))

    if visitor.assignments:
        for _ in range(_MAX_ALIAS_PASSES):
            changed = False
            for target_name, source_expr in visitor.assignments:
                if target_name in alias_map:
                    continue
                resolved = _resolve_canonical_target(source_expr, alias_map)
                if resolved == target_name:
                    continue
                if _is_sensitive_alias_source(resolved):
                    alias_map[target_name] = resolved
                    changed = True
            if not changed:
                break

    def is_suspicious_reflection_call(args: list[dict[str, Any]] | None) -> bool:
        if not isinstance(args, list) or len(args) < 2:
            return True
        target_arg = args[0]
        attr_arg = args[1]
        if target_arg.get("hasCallOrSubscript"):
            return True
        ident_value = target_arg.get("identValue")
        if isinstance(ident_value, str):
            target_root = ident_value.split(".", 1)[0]
            if (
                target_root in ("__builtins__", "builtins")
                or target_root in alias_map
                or target_root in _OS_LIKE_MODULES
                or target_root in _IO_LIKE_MODULES
                or _classify_module_name(ident_value) is not None
            ):
                return True
        attr_str = attr_arg.get("stringValue")
        if not isinstance(attr_str, str):
            return True
        return (
            attr_str.startswith("__")
            or attr_str in _DYNAMIC_BUILTINS
            or attr_str in _OS_PROCESS_ATTRS
        )

    def inspect_symbol(canonical: str, args: list[dict[str, Any]] | None) -> None:
        sensitive_dunder = _extract_sensitive_dunder_attr(canonical)
        if sensitive_dunder is not None:
            add_finding(_CAT_DYNAMIC_REFLECTION, f".{sensitive_dunder}", (_PERM_HOST_UNSAFE,))

        if canonical.startswith("sys.modules["):
            add_finding(_CAT_DYNAMIC_REFLECTION, "sys.modules", (_PERM_HOST_UNSAFE,))
            mod_match_re = _RE_SYS_MODULES_SUBSCRIPT.match(canonical)
            if mod_match_re:
                mod_name = mod_match_re.group(1)
                attr_tail = mod_match_re.group(2)
                if attr_tail:
                    inspect_symbol(f"{mod_name}.{attr_tail}", args)
                else:
                    mod_cls = _classify_module_name(mod_name)
                    if mod_cls is not None:
                        add_finding(mod_cls[0], f'sys.modules["{mod_name}"]', mod_cls[1])
            return

        if canonical in _DYNAMIC_BUILTINS:
            add_finding(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
            return

        root_ident = re.split(r"[.([]", canonical, maxsplit=1)[0]
        if root_ident in _REFLECTION_EXTRA_BUILTINS or (
            canonical.startswith("builtins.")
            and re.split(r"[.([]", canonical[9:], maxsplit=1)[0] in _REFLECTION_EXTRA_BUILTINS
        ):
            add_finding(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
            return

        if canonical in _REFLECTION_BUILTINS or (
            canonical.startswith("builtins.") and canonical[9:] in _REFLECTION_BUILTINS
        ):
            if is_suspicious_reflection_call(args):
                add_finding(_CAT_DYNAMIC_REFLECTION, canonical, (_PERM_HOST_UNSAFE,))
                if (
                    isinstance(args, list)
                    and len(args) >= 2
                    and isinstance(args[0].get("identValue"), str)
                    and isinstance(args[1].get("stringValue"), str)
                ):
                    resolved_target = _resolve_canonical_target(args[0]["identValue"], alias_map)
                    inspect_symbol(f"{resolved_target}.{args[1]['stringValue']}", None)
            return

        if canonical in ("open", "io.open", "_io.open", "builtins.open"):
            perms = (
                _resolve_open_permissions(args)
                if args is not None
                else (_PERM_FILE_READ, _PERM_FILE_WRITE)
            )
            add_finding(_CAT_FILESYSTEM_IO, canonical, perms)
            return

        chain_idx = canonical.find("().")
        if chain_idx != -1:
            receiver = canonical[:chain_idx]
            method = re.split(r"[([]", canonical.rsplit(".", 1)[1], maxsplit=1)[0]
            if receiver in _PATHLIB_PATH_CLASSES:
                if method == "open":
                    perms = (
                        _resolve_open_permissions(args, mode_arg_index=0)
                        if args is not None
                        else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                    )
                    add_finding(_CAT_FILESYSTEM_IO, "pathlib.Path.open", perms)
                    return
                if method in _PATHLIB_WRITE_METHODS:
                    add_finding(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_WRITE,))
                    return
                if method in _PATHLIB_READ_METHODS:
                    add_finding(_CAT_FILESYSTEM_IO, f"pathlib.Path.{method}", (_PERM_FILE_READ,))
                    return

        dot_idx = canonical.find(".")
        if dot_idx == -1 and wildcard_imports:
            for wildcard_mod in sorted(wildcard_imports):
                if wildcard_mod in _OS_LIKE_MODULES:
                    if canonical in _OS_PROCESS_ATTRS:
                        add_finding(
                            _CAT_PROCESS_EXECUTION,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_PROCESS_RUN,),
                        )
                        return
                    if canonical in _OS_WRITE_ATTRS:
                        add_finding(
                            _CAT_FILESYSTEM_IO,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_FILE_WRITE,),
                        )
                        return
                    if canonical in _OS_READ_ATTRS:
                        add_finding(
                            _CAT_FILESYSTEM_IO,
                            f"{wildcard_mod}.{canonical}",
                            (_PERM_FILE_READ,),
                        )
                        return
                if wildcard_mod == "shutil" and canonical in _SHUTIL_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"shutil.{canonical}", (_PERM_FILE_WRITE,))
                    return
                if wildcard_mod in _IO_LIKE_MODULES and canonical in _IO_OPEN_ATTRS:
                    perms = (
                        _resolve_open_permissions(args)
                        if args is not None
                        else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                    )
                    add_finding(_CAT_FILESYSTEM_IO, f"{wildcard_mod}.{canonical}", perms)
                    return
                if wildcard_mod == "tempfile" and canonical in _TEMPFILE_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"tempfile.{canonical}", (_PERM_FILE_WRITE,))
                    return
                if wildcard_mod == "asyncio" and canonical in _ASYNCIO_PROCESS_ATTRS:
                    add_finding(
                        _CAT_PROCESS_EXECUTION, f"asyncio.{canonical}", (_PERM_PROCESS_RUN,)
                    )
                    return
                if wildcard_mod == "operator" and canonical == "attrgetter":
                    add_finding(
                        _CAT_DYNAMIC_REFLECTION, "operator.attrgetter", (_PERM_HOST_UNSAFE,)
                    )
                    return
                if wildcard_mod == "sys" and canonical == "modules":
                    add_finding(_CAT_DYNAMIC_REFLECTION, "sys.modules", (_PERM_HOST_UNSAFE,))
                    return

        if dot_idx != -1:
            mod = canonical[:dot_idx]
            attr = re.split(r"[.([]", canonical[dot_idx + 1 :], maxsplit=1)[0]
            if mod in _OS_LIKE_MODULES:
                if attr in _OS_PROCESS_ATTRS:
                    add_finding(_CAT_PROCESS_EXECUTION, f"{mod}.{attr}", (_PERM_PROCESS_RUN,))
                    return
                if attr in _OS_WRITE_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_WRITE,))
                    return
                if attr in _OS_READ_ATTRS:
                    add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", (_PERM_FILE_READ,))
                    return
            if mod in _IO_LIKE_MODULES and attr in _IO_OPEN_ATTRS:
                perms = (
                    _resolve_open_permissions(args)
                    if args is not None
                    else (_PERM_FILE_READ, _PERM_FILE_WRITE)
                )
                add_finding(_CAT_FILESYSTEM_IO, f"{mod}.{attr}", perms)
                return
            if mod == "shutil" and attr in _SHUTIL_WRITE_ATTRS:
                add_finding(_CAT_FILESYSTEM_IO, f"shutil.{attr}", (_PERM_FILE_WRITE,))
                return
            if mod == "tempfile":
                add_finding(_CAT_FILESYSTEM_IO, f"tempfile.{attr}", (_PERM_FILE_WRITE,))
                return
            if mod == "builtins" and attr in _DYNAMIC_BUILTINS:
                add_finding(_CAT_DYNAMIC_REFLECTION, f"builtins.{attr}", (_PERM_HOST_UNSAFE,))
                return
            mod_cls = _classify_module_name(canonical)
            if mod_cls is not None:
                add_finding(mod_cls[0], canonical, mod_cls[1])
                return

        if dot_idx != -1 and args is not None:
            method_name = canonical.rsplit(".", 1)[1]
            if imported_os_like_modules and method_name in _OS_PROCESS_ATTRS:
                add_finding(_CAT_PROCESS_EXECUTION, f"*.{method_name}", (_PERM_PROCESS_RUN,))
            elif method_name in _PATHLIB_WRITE_METHODS:
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_WRITE,))
            elif method_name in ("read_text", "read_bytes"):
                add_finding(_CAT_FILESYSTEM_IO, f"*.{method_name}", (_PERM_FILE_READ,))

    for bare_name in visitor.bare_dynamic_names:
        add_finding(_CAT_DYNAMIC_REFLECTION, f"token {bare_name}", (_PERM_HOST_UNSAFE,))

    for _bare_open in visitor.bare_open_names:
        add_finding(_CAT_FILESYSTEM_IO, "open", (_PERM_FILE_READ, _PERM_FILE_WRITE))

    for call_target, call_args in visitor.calls:
        canonical = _resolve_canonical_target(call_target, alias_map)
        inspect_symbol(canonical, call_args)

    for attr_target in visitor.attributes:
        canonical = _resolve_canonical_target(attr_target, alias_map)
        inspect_symbol(canonical, None)

    return findings, None, None, None


def _compute_risk_level(findings: list[dict[str, Any]], undeclared_capabilities: list[str]) -> str:
    if not findings:
        return _RISK_LOW
    if any(f["category"] in _HIGH_RISK_CATEGORIES for f in findings):
        return _RISK_HIGH
    if (
        any(cat in _UNDECLARED_HIGH_RISK_CATEGORIES for cat in undeclared_capabilities)
        or len(undeclared_capabilities) >= _UNDECLARED_HIGH_RISK_THRESHOLD
    ):
        return _RISK_HIGH
    return _RISK_MEDIUM


def _finalize_capability_findings(findings: list[dict[str, Any]]) -> dict[str, Any]:
    sorted_findings = sorted(
        findings,
        key=lambda f: (str(f["category"]), str(f["className"]), str(f["symbol"])),
    )
    undeclared_capabilities = sorted(
        {str(f["category"]) for f in sorted_findings if not f.get("declaredPermissionMatched")}
    )
    risk_level = _compute_risk_level(sorted_findings, undeclared_capabilities)
    return {
        "findings": sorted_findings,
        "undeclaredCapabilities": undeclared_capabilities,
        "riskLevel": risk_level,
    }


def _format_undeclared_capability_message(finding: dict[str, Any], risk_level: str) -> str:
    category = str(finding["category"])
    symbol = str(finding["symbol"])
    required = finding.get("requiredPermissions")
    if isinstance(required, list) and required:
        recommended = [str(p) for p in required]
    else:
        recommended = list(_RECOMMENDED_PERMS_BY_CATEGORY.get(category, ()))
    if recommended:
        perm_hint = f"Declare {', '.join(repr(p) for p in recommended)} in plugin.json permissions"
    else:
        perm_hint = "Resolve the static analysis error before submitting"
    review_note = (
        f"; '{category}' also triggers manual maintainer security review in turboism-plugin-directory"
        if category in _HIGH_RISK_CATEGORIES
        else ""
    )
    return (
        f"Undeclared capability '{category}' via '{symbol}' (risk={risk_level}). "
        f"{perm_hint}{review_note}."
    )


def _audit_python_sources(
    manifest: Any,
    relative_files: dict[str, bytes],
    *,
    strict_preflight: bool = False,
    skip_entry_paths: set[str] | None = None,
    max_scan_seconds: float | None = None,
    max_file_scan_seconds: float | None = None,
) -> tuple[list[ValidationIssue], dict[str, Any]]:
    issues: list[ValidationIssue] = []
    declared_permissions = _normalize_declared_permissions(
        manifest.get("permissions") if isinstance(manifest, dict) else None
    )
    vendor_dir = _normalize_vendor_dir_for_audit(manifest)
    vendor_prefix = f"{vendor_dir}/"

    total_budget = (
        _AST_SCAN_TOTAL_TIMEOUT_SECONDS if max_scan_seconds is None else float(max_scan_seconds)
    )
    file_budget = (
        _AST_SCAN_FILE_TIMEOUT_SECONDS
        if max_file_scan_seconds is None
        else float(max_file_scan_seconds)
    )
    total_deadline = time.monotonic() + total_budget

    first_party_files = 0
    first_party_bytes = 0
    vendored_files = 0
    vendored_bytes = 0
    reported_first_party_count = False
    reported_first_party_bytes = False
    reported_vendored_count = False
    reported_vendored_bytes = False

    native_extension_files: list[str] = []
    all_findings: list[dict[str, Any]] = []
    skip_entry_paths = skip_entry_paths or set()

    for rel_path in sorted(relative_files):
        raw_bytes = relative_files[rel_path]
        native_suffix = _match_native_extension_suffix(rel_path)
        if native_suffix is not None:
            native_extension_files.append(rel_path)
            all_findings.append(
                {
                    "category": _CAT_NATIVE_OR_UNSAFE,
                    "className": rel_path,
                    "symbol": f"native extension ({native_suffix})",
                    "declaredPermissionMatched": _PERM_HOST_UNSAFE in declared_permissions,
                    "requiredPermissions": [_PERM_HOST_UNSAFE],
                }
            )
            continue

        if not _is_python_source_path(rel_path):
            continue

        file_size = len(raw_bytes)
        is_vendored = rel_path.startswith(vendor_prefix)
        if file_size > _MAX_PYTHON_FILE_BYTES:
            issues.append(
                ValidationIssue(
                    "PYTHON_SOURCE_FILE_TOO_LARGE",
                    rel_path,
                    f'Python source entry "{rel_path}" ({file_size} bytes) exceeds {_MAX_PYTHON_FILE_BYTES} bytes.',
                )
            )
            continue

        if is_vendored:
            vendored_files += 1
            vendored_bytes += file_size
            if vendored_files > _MAX_VENDORED_PYTHON_FILES and not reported_vendored_count:
                reported_vendored_count = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_VENDORED_TOO_MANY_FILES",
                        vendor_dir,
                        f"Vendored Python directory '{vendor_dir}' contains more than {_MAX_VENDORED_PYTHON_FILES} Python source files.",
                    )
                )
            if vendored_bytes > _MAX_TOTAL_VENDORED_PYTHON_BYTES and not reported_vendored_bytes:
                reported_vendored_bytes = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_VENDORED_TOO_LARGE",
                        vendor_dir,
                        f"Total vendored Python source bytes ({vendored_bytes} bytes) exceed {_MAX_TOTAL_VENDORED_PYTHON_BYTES} bytes.",
                    )
                )
        else:
            first_party_files += 1
            first_party_bytes += file_size
            if first_party_files > _MAX_PYTHON_FILES and not reported_first_party_count:
                reported_first_party_count = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_TOO_MANY_FILES",
                        ".",
                        f"Plugin contains more than {_MAX_PYTHON_FILES} first-party Python source files.",
                    )
                )
            if first_party_bytes > _MAX_TOTAL_PYTHON_BYTES and not reported_first_party_bytes:
                reported_first_party_bytes = True
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_TOO_LARGE",
                        ".",
                        f"Total first-party Python source bytes ({first_party_bytes} bytes) exceed {_MAX_TOTAL_PYTHON_BYTES} bytes.",
                    )
                )

        try:
            source_text = raw_bytes.decode("utf-8")
        except UnicodeDecodeError:
            if rel_path not in skip_entry_paths:
                issues.append(
                    ValidationIssue(
                        "PYTHON_SOURCE_INVALID_UTF8",
                        rel_path,
                        f'Python source entry "{rel_path}" is not valid UTF-8.',
                    )
                )
            continue

        now = time.monotonic()
        if now > total_deadline:
            reason = f"Python AST scan exceeded total time budget of {total_budget:.2f}s"
            all_findings.append(
                {
                    "category": _CAT_DYNAMIC_REFLECTION,
                    "className": rel_path,
                    "symbol": f"ast-scan-timeout ({reason})",
                    "declaredPermissionMatched": False,
                    "requiredPermissions": [],
                }
            )
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_TIMEOUT",
                    rel_path,
                    f'Python source entry "{rel_path}": {reason}.',
                )
            )
            break

        file_deadline = min(total_deadline, now + file_budget)
        file_findings, depth_error, syntax_error, timeout_error = _scan_python_source_ast(
            source_text, rel_path, declared_permissions, deadline=file_deadline
        )
        all_findings.extend(file_findings)
        if timeout_error is not None:
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_TIMEOUT",
                    rel_path,
                    f'Python source entry "{rel_path}": {timeout_error}.',
                )
            )
            if time.monotonic() > total_deadline:
                break
        elif depth_error is not None:
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_DEPTH_EXCEEDED",
                    rel_path,
                    f'Python source entry "{rel_path}": {depth_error}.',
                )
            )
        elif syntax_error is not None and rel_path not in skip_entry_paths:
            issues.append(
                ValidationIssue(
                    "PYTHON_SOURCE_SYNTAX_ERROR",
                    rel_path,
                    syntax_error,
                )
            )

    finalized = _finalize_capability_findings(all_findings)
    risk_level = finalized["riskLevel"]
    undeclared_severity = "error" if strict_preflight else "warning"
    for finding in finalized["findings"]:
        if not finding["declaredPermissionMatched"]:
            if not strict_preflight and str(finding["symbol"]).startswith("native extension ("):
                continue
            issues.append(
                ValidationIssue(
                    "PYTHON_AST_UNDECLARED_CAPABILITY",
                    str(finding["className"]),
                    _format_undeclared_capability_message(finding, risk_level),
                    severity=undeclared_severity,
                )
            )

    report: dict[str, Any] = {
        "status": "python-ast",
        "scannedFileCount": first_party_files + vendored_files,
        "firstPartyFileCount": first_party_files,
        "vendoredFileCount": vendored_files,
        "firstPartyBytes": first_party_bytes,
        "vendoredBytes": vendored_bytes,
        "nativeExtensionFiles": sorted(native_extension_files),
        "riskLevel": risk_level,
        "undeclaredCapabilities": finalized["undeclaredCapabilities"],
        "findings": [
            {
                "category": f["category"],
                "className": f["className"],
                "symbol": f["symbol"],
                "declaredPermissionMatched": f["declaredPermissionMatched"],
            }
            for f in finalized["findings"]
        ],
    }
    return issues, report


def _entry_relative_path(manifest: Any) -> set[str]:
    if not isinstance(manifest, dict) or not isinstance(manifest.get("entry"), str):
        return set()
    split = _split_entry(manifest["entry"].strip())
    if split is None:
        return set()
    rel = _normalize_relative_path(split[0])
    return {rel} if rel is not None else set()


def _validate_directory_with_audit(
    plugin_dir: Path,
    *,
    require_turboism_api: bool = False,
    allow_excluded_package_files: bool = False,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    """Validate an unpacked Python plugin source directory and return issues plus AST audit report."""
    if not plugin_dir.exists() or not plugin_dir.is_dir():
        return [
            ValidationIssue(
                "PLUGIN_DIR_MISSING", str(plugin_dir), f"Plugin directory not found: {plugin_dir}"
            )
        ], None
    if plugin_dir.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_DIR_SYMLINK", str(plugin_dir), "Plugin directory must not be a symlink"
            )
        ], None

    manifest_path = plugin_dir / MANIFEST_FILE
    if not manifest_path.exists() or not manifest_path.is_file() or manifest_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_META_MISSING", MANIFEST_FILE, f"Missing regular {MANIFEST_FILE}"
            )
        ], None

    manifest_bytes = manifest_path.read_bytes()
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ], None

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ], None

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
            disallowed_ext = _match_disallowed_archive_extension(name)
            if disallowed_ext is not None:
                if not allow_excluded_package_files:
                    issues.append(
                        ValidationIssue(
                            "ARCHIVE_DISALLOWED_EXTENSION",
                            name,
                            f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {name}",
                        )
                    )
                continue
            native_suffix = _match_native_extension_suffix(name)
            if native_suffix is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_NATIVE_EXTENSION",
                        name,
                        f"Native extension binary ({native_suffix}) detected at '{name}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                        severity="warning",
                    )
                )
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
                    disallowed_ext = _match_disallowed_archive_extension(rel)
                    if disallowed_ext is not None:
                        if not allow_excluded_package_files:
                            issues.append(
                                ValidationIssue(
                                    "ARCHIVE_DISALLOWED_EXTENSION",
                                    rel,
                                    f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {rel}",
                                )
                            )
                        continue
                    native_suffix = _match_native_extension_suffix(rel)
                    if native_suffix is not None:
                        issues.append(
                            ValidationIssue(
                                "ARCHIVE_NATIVE_EXTENSION",
                                rel,
                                f"Native extension binary ({native_suffix}) detected at '{rel}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                                severity="warning",
                            )
                        )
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
    ast_issues, ast_report = _audit_python_sources(
        manifest,
        relative_files,
        strict_preflight=strict_preflight,
        skip_entry_paths=_entry_relative_path(manifest),
    )
    issues.extend(ast_issues)
    return issues, ast_report


def validate_directory(
    plugin_dir: Path,
    *,
    require_turboism_api: bool = False,
    allow_excluded_package_files: bool = False,
    strict_preflight: bool = False,
) -> list[ValidationIssue]:
    """Validate an unpacked Python plugin source directory."""
    issues, _ = _validate_directory_with_audit(
        plugin_dir,
        require_turboism_api=require_turboism_api,
        allow_excluded_package_files=allow_excluded_package_files,
        strict_preflight=strict_preflight,
    )
    return issues


def _validate_zip_with_audit(
    zip_path: Path,
    *,
    require_turboism_api: bool = False,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    """Validate a packaged Python plugin ``.zip`` archive and return issues plus AST audit report."""
    if not zip_path.exists() or not zip_path.is_file() or zip_path.is_symlink():
        return [
            ValidationIssue(
                "PLUGIN_ZIP_UNREADABLE",
                str(zip_path),
                f"ZIP file is missing or unreadable: {zip_path}",
            )
        ], None

    zip_size = zip_path.stat().st_size
    if zip_size <= 0 or zip_size > MAX_ZIP_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_ZIP_TOO_LARGE",
                str(zip_path),
                f"Python plugin ZIP must be between 1 byte and {MAX_ZIP_BYTES} bytes",
            )
        ], None

    issues: list[ValidationIssue] = []
    try:
        zf_ctx = zipfile.ZipFile(zip_path, "r")
    except zipfile.BadZipFile as exc:
        return [
            ValidationIssue(
                "PYTHON_PLUGIN_ZIP_INVALID", str(zip_path), f"Invalid ZIP archive: {exc}"
            )
        ], None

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

            disallowed_ext = _match_disallowed_archive_extension(normalized)
            if disallowed_ext is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_DISALLOWED_EXTENSION",
                        name,
                        f"Python plugin archive must not contain disallowed file ({disallowed_ext}): {name}",
                    )
                )
                continue

            native_suffix = _match_native_extension_suffix(normalized)
            if native_suffix is not None:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_NATIVE_EXTENSION",
                        name,
                        f"Native extension binary ({native_suffix}) detected at '{name}'; submitting to turboism-plugin-directory will flag NATIVE_OR_UNSAFE and require maintainer manual security review",
                        severity="warning",
                    )
                )

            total_uncompressed += info.file_size
            if total_uncompressed > MAX_UNCOMPRESSED_BYTES:
                issues.append(
                    ValidationIssue(
                        "ARCHIVE_TOO_LARGE",
                        name,
                        f"Uncompressed ZIP size exceeds {MAX_UNCOMPRESSED_BYTES} bytes",
                    )
                )
                return issues, None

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
                return issues, None
            file_bytes_raw[normalized] = payload
            parent = normalized.rsplit("/", 1)[0] if "/" in normalized else ""
            while parent:
                dir_paths_raw.add(parent)
                parent = parent.rsplit("/", 1)[0] if "/" in parent else ""

    if any(is_blocking_issue(i) for i in issues):
        return issues, None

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
                ], None
        else:
            return [
                ValidationIssue(
                    "PLUGIN_META_MISSING",
                    MANIFEST_FILE,
                    "ZIP archive must contain plugin.json at root or inside a single folder",
                )
            ], None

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
        ], None
    if len(manifest_bytes) > MAX_MANIFEST_BYTES:
        return [
            ValidationIssue(
                "PLUGIN_META_TOO_LARGE",
                MANIFEST_FILE,
                f"plugin.json exceeds {MAX_MANIFEST_BYTES} bytes",
            )
        ], None

    try:
        manifest = json.loads(manifest_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        return [
            ValidationIssue("PLUGIN_META_INVALID_JSON", MANIFEST_FILE, f"Invalid UTF-8 JSON: {exc}")
        ], None

    issues.extend(
        _validate_manifest_dict(
            manifest,
            relative_files,
            relative_dirs,
            require_turboism_api=require_turboism_api,
        )
    )
    issues.extend(_validate_optional_cubism_sidecar(manifest, relative_files, relative_dirs))
    ast_issues, ast_report = _audit_python_sources(
        manifest,
        relative_files,
        strict_preflight=strict_preflight,
        skip_entry_paths=_entry_relative_path(manifest),
    )
    issues.extend(ast_issues)
    return issues, ast_report


def validate_zip(
    zip_path: Path,
    *,
    require_turboism_api: bool = False,
    strict_preflight: bool = False,
) -> list[ValidationIssue]:
    """Validate a packaged Python plugin ``.zip`` archive."""
    issues, _ = _validate_zip_with_audit(
        zip_path,
        require_turboism_api=require_turboism_api,
        strict_preflight=strict_preflight,
    )
    return issues


def _validate_target_with_audit(
    target: Path,
    *,
    strict_preflight: bool = False,
) -> tuple[list[ValidationIssue], dict[str, Any] | None]:
    if target.is_file() and target.suffix.lower() == ".zip":
        return _validate_zip_with_audit(target, strict_preflight=strict_preflight)
    return _validate_directory_with_audit(target, strict_preflight=strict_preflight)


def validate_target(target: Path, *, strict_preflight: bool = False) -> list[ValidationIssue]:
    """Validate either a plugin source directory or a ``.zip`` archive."""
    issues, _ = _validate_target_with_audit(target, strict_preflight=strict_preflight)
    return issues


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
            if child.suffix.lower() in EXCLUDED_FILE_SUFFIXES:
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
                    if item.suffix.lower() in EXCLUDED_FILE_SUFFIXES:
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
    strict_preflight: bool = False,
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

    issues = validate_directory(
        project_root,
        require_turboism_api=True,
        allow_excluded_package_files=True,
        strict_preflight=strict_preflight,
    )
    blocking_issues = [i for i in issues if is_blocking_issue(i)]
    if blocking_issues:
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in blocking_issues)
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

    zip_issues = validate_zip(
        tmp_path, require_turboism_api=True, strict_preflight=strict_preflight
    )
    blocking_zip_issues = [i for i in zip_issues if is_blocking_issue(i)]
    if blocking_zip_issues:
        tmp_path.unlink(missing_ok=True)
        formatted = "\n".join(f"  [{i.code}] {i.path}: {i.message}" for i in blocking_zip_issues)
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
    strict_preflight = bool(getattr(args, "strict_preflight", False))
    findings, ast_audit = _validate_target_with_audit(target, strict_preflight=strict_preflight)
    errors = [i for i in findings if is_blocking_issue(i)]
    warnings = [i for i in findings if not is_blocking_issue(i)]
    if args.json:
        payload: dict[str, Any] = {
            "valid": len(errors) == 0,
            "target": str(target),
            "issues": [
                {"code": i.code, "path": i.path, "message": i.message, "severity": i.severity}
                for i in errors
            ],
            "warnings": [
                {"code": w.code, "path": w.path, "message": w.message, "severity": w.severity}
                for w in warnings
            ],
        }
        if ast_audit is not None:
            payload["astAudit"] = ast_audit
        print(json.dumps(payload, indent=2))
    else:
        for warning in warnings:
            print(
                f"WARN [{warning.code}] {warning.path}: {warning.message}",
                file=sys.stderr,
            )
        if errors:
            for issue in errors:
                print(f"FAIL [{issue.code}] {issue.path}: {issue.message}", file=sys.stderr)
        else:
            print(f"PASS {target}")
    return 0 if not errors else 1


def _cmd_package(args: argparse.Namespace) -> int:
    try:
        zip_path, digest = package_plugin(
            Path(args.source_dir),
            output=Path(args.output) if args.output else None,
            skip_vendor=bool(args.skip_vendor),
            write_sha256=not bool(args.no_sha256),
            strict_preflight=bool(getattr(args, "strict_preflight", False)),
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
    p_val.add_argument(
        "--strict-preflight",
        action="store_true",
        help="Treat undeclared AST capability findings as blocking errors (exit non-zero)",
    )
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
    p_pkg.add_argument(
        "--strict-preflight",
        action="store_true",
        help="Block packaging when undeclared AST capability findings are detected",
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
