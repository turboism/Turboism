"""Shared constants, contract loaders, validation models, and version/path helpers for plugin_cli."""

from __future__ import annotations

import ast
import json
import keyword
import re
import signal
import threading
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

_FACADE_GLOBALS: dict[str, Any] | None = None


def _bind_facade_globals(facade_globals: dict[str, Any]) -> None:
    """Bind the ``plugin_cli`` facade globals dict so monkeypatches on the facade take effect."""
    global _FACADE_GLOBALS
    _FACADE_GLOBALS = facade_globals


def _facade_value(name: str, default: Any) -> Any:
    """Return an attribute from the ``plugin_cli`` facade when bound, otherwise ``default``."""
    if _FACADE_GLOBALS is not None and name in _FACADE_GLOBALS:
        return _FACADE_GLOBALS[name]
    return default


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
    "filesystemModules",
    "networkModules",
    "nativeUnsafeModules",
    "dynamicModules",
    "dynamicBuiltins",
    "reflectionBuiltins",
    "namespaceReflectionBuiltins",
    "allowedPep263Encodings",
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
        "turboism.cubism.archive.read",
        "turboism.cubism.archive.write",
        "turboism.cubism.archive.intercept",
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
        "turboism.cubism.ow-viewer.intercept",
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


_FALLBACK_SDK_VERSION: str = "0.70.20"
_FRAMEWORK_VERSION_RE = re.compile(
    r'turboismFrameworkVersion"\]\s*=\s*"((?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*))"'
)


def _load_fallback_sdk_version(gradle_path: Path | None = None) -> str:
    candidate: Path | None = gradle_path
    if candidate is None:
        parents = Path(__file__).resolve().parents
        if len(parents) > 2:
            candidate = parents[2] / "gradle" / "common-java.gradle.kts"
    if candidate is not None and candidate.is_file():
        try:
            text = candidate.read_text(encoding="utf-8")
        except (OSError, UnicodeDecodeError):
            return _FALLBACK_SDK_VERSION
        match = _FRAMEWORK_VERSION_RE.search(text)
        if match is not None:
            return match.group(1)
    return _FALLBACK_SDK_VERSION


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
    DEFAULT_SDK_VERSION = _load_fallback_sdk_version()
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
_FILESYSTEM_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["filesystemModules"])
_NETWORK_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["networkModules"])
_NATIVE_UNSAFE_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["nativeUnsafeModules"])
_DYNAMIC_MODULES: frozenset[str] = frozenset(_AST_RULE_SETS["dynamicModules"])
_DYNAMIC_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["dynamicBuiltins"])
_REFLECTION_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["reflectionBuiltins"])
_NAMESPACE_REFLECTION_BUILTINS: frozenset[str] = frozenset(
    _AST_RULE_SETS["namespaceReflectionBuiltins"]
)
_ALLOWED_PEP263_ENCODINGS: frozenset[str] = frozenset(
    str(enc).strip().lower() for enc in _AST_RULE_SETS["allowedPep263Encodings"]
)
_SENSITIVE_DUNDER_ATTRS: frozenset[str] = frozenset(_AST_RULE_SETS["sensitiveDunderAttrs"])
_EXTRA_SENSITIVE_BUILTINS: frozenset[str] = frozenset(_AST_RULE_SETS["extraSensitiveBuiltins"])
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
