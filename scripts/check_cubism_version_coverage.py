#!/usr/bin/env python3
"""Enforce all-version Cubism verification coverage and static JAR selector verification.

Validates unconditionally (in PR CI, devCheck, and release-gates):
1. Every family in ``compatibility/cubism/verification-src/*.json`` covers all
   reviewed Cubism Editor releases declared in ``compatibility/cubism/reviewed-releases.json``
   (currently 21 releases, ``5.0.00`` through ``5.3.05``) with ``status == "VERIFIED_STATIC"``
   on every materialized record and every selector — unless omitted older versions are
   explicitly backed by ``scripts/cubism-version-coverage-boundaries.json`` and proven
   ``absentOn`` in ``compatibility/cubism/version-boundaries.json``. Stale or unbacked
   boundary entries fail closed.
2. Every ``compatibility/cubism/verification-src/<slice>.json`` is bound by at least one
   ``scripts/verification-sources/families/*.json`` family, and every family JSON's bound
   version set for each slice matches its ``verification-src`` coverage exactly.
3. Reverse consistency: a capability id that a ``VERIFIED_STATIC`` record claims on a
   reviewed release must not stay declared in ``absentOn`` for the same id in
   ``compatibility/cubism/version-boundaries.json``. Verified coverage and proven absence
   are mutually exclusive, so a stale boundary row fails closed. Ids that only name pure
   SDK symbols or command constants never appear in a record's ``capabilityIds`` and are
   therefore unaffected.

Validates additionally whenever Cubism host artifacts (``turboism/cubism-host-artifacts``)
are available via ``--cubism-ref``, ``TURBOISM_CUBISM_REF``, or ``<repo>/cubism-ref``
(or unconditionally when ``--require-jars`` is passed):
4. Every reviewed release's ``Live2D_Cubism.jar`` exists and matches its exact byte size
   and SHA-256 in ``compatibility/cubism/reviewed-releases.json``.
5. Every materialized verification record across all families and all reviewed versions
   matches its declared artifact JAR size/SHA-256 and every selector passes structural
   static verification (``VERIFIED_STATIC``) against the actual JAR bytecode.

Usage:
    check_cubism_version_coverage.py [repo-root] [--cubism-ref DIR] [--require-jars]
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import struct
import sys
import zipfile
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from derive_mcp_version_matrix import (
    OUTPUT_RELATIVE as MCP_VERSION_MATRIX_RELATIVE,
)
from derive_mcp_version_matrix import (
    check_mcp_version_matrix,
)
from derive_mcp_version_matrix import (
    derive_matrix as derive_mcp_version_matrix,
)
from materialize_verification_records import materialize_family, read_json
from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev.hashing import sha256_file_and_size as _sha256_and_size
from turboism_dev.versions import cubism_version_key

RELEASES_RELATIVE = Path(SOURCE_RELATIVE)
VERIFICATION_SRC_RELATIVE = Path("compatibility/cubism/verification-src")
SELECTOR_CONTRACTS_RELATIVE = Path("compatibility/cubism/selector-contracts.json")
VERSION_BOUNDARIES_RELATIVE = Path("compatibility/cubism/version-boundaries.json")
COVERAGE_BOUNDARIES_RELATIVE = Path("scripts/cubism-version-coverage-boundaries.json")
FAMILIES_RELATIVE = Path("scripts/verification-sources/families")
SIDECAR_BINDINGS_RELATIVE = Path("scripts/verification-sources/host-table-member-bindings.json")
HOST_SYMBOLS_RELATIVE = Path("runtime/src/main/resources/dev/turboism/mapping/host-symbols.json")
TARGET_CLASSES_RELATIVE = Path(
    "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
)
SIDECAR_BINDINGS_FORMAT = "turboism.host-table-member-bindings/v1"
ALLOWED_SIDECAR_KINDS = frozenset(
    {
        "member",
        "external_member",
        "class",
        "class_suffix",
        "descriptor_fragment",
        "literal",
        "non_host_descriptor",
        "prefix",
        "synthetic",
    }
)
ALLOWED_PREFIX_BINDINGS = frozenset(
    {
        ("off-canvas-background.json", "appearanceSettingsPackage"),
        ("parts-tree-custom-object.json", "buildTreeDescPrefix"),
    }
)
NON_OBFUSCATED_PACKAGE_SEGMENT_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]+$")
HOST_CLASS_PATH_PREFIXES = (
    "com.live2d.",
    "com/live2d/",
    "jp.live2d.",
    "jp/live2d/",
    "jp.noids.",
    "jp/noids/",
    "dev.turboism.",
    "dev/turboism/",
)
MCP_SDK_COVERAGE_RELATIVE = Path(
    "plugins/mcp/src/main/resources/META-INF/turboism/mcp-sdk-coverage.json"
)
EDITOR_FILE_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorFileCommand.java"
)
EDITOR_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorCommand.java"
)
EDITOR_PARAM_COMMAND_RELATIVE = Path(
    "sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorParameterizedCommand.java"
)
NATIVE_EDITOR_COMMAND_IDS_RELATIVE = Path(
    "runtime/src/main/resources/dev/turboism/adapter/cubism/command/native-editor-command-ids.json"
)
COMMAND_CONSTANTS_MANIFEST_RELATIVE = Path(
    "scripts/verification-sources/cubism-command-constants.json"
)
OFFICIAL_TIMELINE_RELATIVE = Path("compatibility/cubism/official-feature-timeline.json")
NATIVE_COMMAND_IDS_FORMAT = "turboism.native-editor-command-ids/v1"
COMMAND_CONSTANTS_FORMAT = "turboism.cubism-command-constants/v1"
ENUM_CONST_RE = re.compile(r"^ {4}([A-Z][A-Z0-9_]*)\(", re.M)
# Pre-existing parameterized command timeline entries that document a 5.3.00 extension,
# rename, or backport of a command whose SDK enum admits 5.0.00+.
TIMELINE_PARAM_COMMAND_EXCEPTIONS = frozenset(
    {
        ("model-statistics-offscreen-depth", "EditorParameterizedCommand.MODELING_STATISTICS"),
        ("fade-setting-copy-and-label-rename", "EditorParameterizedCommand.FADE_SETTING"),
        ("fade-setting-copy-and-label-rename", "EditorParameterizedCommand.REFLECT_FADE"),
        (
            "fade-setting-copy-and-label-rename",
            "EditorParameterizedCommand.SHOW_SHOW_LABEL_COPY_DIALOG",
        ),
    }
)
MCP_REGISTERED_TOOL_RELATIVE = Path(
    "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/transport/McpRegisteredTool.java"
)
RECORD_FILENAME_RE = re.compile(r"^cubism-(5\.\d+\.\d{2})-([a-z][a-z0-9-]*)\.json$")
BOUNDARY_FORMAT = "turboism.cubism-version-coverage-boundaries/v1"


def _load_bytecode_verifier():
    """Load scripts/dev/cubism_matrix/bytecode.py directly without triggering cubism_matrix.__init__."""
    bytecode_path = Path(__file__).resolve().parent / "dev" / "cubism_matrix" / "bytecode.py"
    spec = importlib.util.spec_from_file_location("_turboism_cubism_bytecode", bytecode_path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"unable to load bytecode verifier from {bytecode_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _load_selector_contracts_verifier():
    """Load scripts/dev/cubism_matrix/selector_contracts.py without triggering cubism_matrix.__init__."""
    matrix_dir = Path(__file__).resolve().parent / "dev" / "cubism_matrix"
    if str(matrix_dir) not in sys.path:
        sys.path.insert(0, str(matrix_dir))
    contracts_path = matrix_dir / "selector_contracts.py"
    spec = importlib.util.spec_from_file_location(
        "_turboism_cubism_selector_contracts", contracts_path
    )
    if spec is None or spec.loader is None:
        raise RuntimeError(f"unable to load selector contracts verifier from {contracts_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def resolve_cubism_ref_dir(root: Path, explicit: str | None = None) -> Path | None:
    """Locate the cubism-host-artifacts directory if configured or present locally."""
    if explicit:
        candidate = Path(explicit).expanduser().resolve()
        return candidate if candidate.is_dir() else None
    configured = os.environ.get("TURBOISM_CUBISM_REF")
    if configured:
        candidate = Path(configured).expanduser().resolve()
        return candidate if candidate.is_dir() else None
    local = root / "cubism-ref"
    if local.is_dir():
        return local
    return None


def _load_version_boundaries(root: Path) -> tuple[dict[str, set[str]], list[str]]:
    path = root / VERSION_BOUNDARIES_RELATIVE
    if not path.is_file():
        return {}, [f"missing {VERSION_BOUNDARIES_RELATIVE}"]
    try:
        doc = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return {}, [f"{VERSION_BOUNDARIES_RELATIVE}: invalid JSON: {exc}"]
    boundaries = doc.get("boundaries")
    if not isinstance(boundaries, list):
        return {}, [f"{VERSION_BOUNDARIES_RELATIVE}: 'boundaries' list is required"]
    result: dict[str, set[str]] = {}
    for entry in boundaries:
        if isinstance(entry, dict) and isinstance(entry.get("id"), str):
            absent = entry.get("absentOn")
            if isinstance(absent, list):
                result[entry["id"]] = {str(v) for v in absent}
    return result, []


def _load_coverage_boundaries(root: Path) -> tuple[dict[str, dict], list[str]]:
    path = root / COVERAGE_BOUNDARIES_RELATIVE
    if not path.is_file():
        return {}, []
    try:
        doc = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return {}, [f"{COVERAGE_BOUNDARIES_RELATIVE}: invalid JSON: {exc}"]
    if not isinstance(doc, dict) or doc.get("format") != BOUNDARY_FORMAT:
        return {}, [f"{COVERAGE_BOUNDARIES_RELATIVE}: format must be {BOUNDARY_FORMAT!r}"]
    families = doc.get("families")
    if not isinstance(families, dict):
        return {}, [f"{COVERAGE_BOUNDARIES_RELATIVE}: 'families' object is required"]
    errors: list[str] = []
    parsed: dict[str, dict] = {}
    for name, entry in families.items():
        if (
            not isinstance(name, str)
            or not name
            or not isinstance(entry, dict)
            or not isinstance(entry.get("introducedIn"), str)
            or not isinstance(entry.get("boundaryIds"), list)
            or not entry["boundaryIds"]
            or not all(isinstance(bid, str) and bid.strip() for bid in entry["boundaryIds"])
            or not isinstance(entry.get("rationale"), str)
            or not entry["rationale"].strip()
        ):
            errors.append(f"{COVERAGE_BOUNDARIES_RELATIVE}: malformed boundary entry for {name!r}")
            continue
        parsed[name] = entry
    return parsed, errors


def _collect_verified_capabilities(
    verified_capabilities: dict[str, dict[str, set[str]]],
    record: dict,
    family: str,
) -> None:
    """Record every capabilityId a VERIFIED_STATIC record admits on its cubismVersion."""
    version = record.get("cubismVersion")
    capability_ids = record.get("capabilityIds")
    if not isinstance(version, str) or not isinstance(capability_ids, list):
        return
    for capability_id in capability_ids:
        if isinstance(capability_id, str):
            families = verified_capabilities.setdefault(capability_id, {})
            families.setdefault(family, set()).add(version)


def _stale_capability_boundaries(
    verified_capabilities: dict[str, dict[str, set[str]]],
    version_boundaries: dict[str, set[str]],
) -> list[str]:
    """Report capability ids verified on a version their boundary still calls absent.

    ``verified_capabilities`` maps a capability id to the per-family version sets of the
    ``VERIFIED_STATIC`` records that claim it, so an id shared by several families is
    compared with the union of its verified versions. Boundaries that only name pure SDK
    symbols or command constants never reach this map and stay untouched.
    """
    failures: list[str] = []
    for capability_id in sorted(verified_capabilities):
        absent = version_boundaries.get(capability_id)
        if not absent:
            continue
        families = verified_capabilities[capability_id]
        verified = set().union(*families.values())
        conflicts = sorted(verified & absent, key=cubism_version_key)
        if not conflicts:
            continue
        owners = ", ".join(f"'{family}'" for family in sorted(families))
        failures.append(
            f"{VERSION_BOUNDARIES_RELATIVE}: capabilityId {capability_id!r} of "
            f"verification family {owners} is VERIFIED_STATIC on "
            f"{', '.join(conflicts)} but still declared 'absentOn' those versions"
        )
    return failures


def _check_mcp_four_way_consistency(
    root: Path,
    ordered_versions: list[str],
) -> list[str]:
    """Enforce four-way consistency across the MCP matrix, SDK coverage ledger, SDK commands, and tool registration."""
    if not (root / "plugins" / "mcp").is_dir():
        return []

    failures: list[str] = []
    reviewed_set = set(ordered_versions)

    # 1. Derived MCP version matrix must be present and up to date
    matrix_failures = check_mcp_version_matrix(root)
    failures.extend(matrix_failures)
    try:
        matrix = derive_mcp_version_matrix(root)
    except (OSError, ValueError, KeyError, json.JSONDecodeError) as exc:
        return failures + [f"{MCP_VERSION_MATRIX_RELATIVE.as_posix()}: derivation failed: {exc}"]

    matrix_path = root / MCP_VERSION_MATRIX_RELATIVE
    if matrix_path.is_file() and "com.live2d" in matrix_path.read_text(encoding="utf-8"):
        failures.append(f"{MCP_VERSION_MATRIX_RELATIVE.as_posix()}: must not contain 'com.live2d'")

    op_steps: dict[str, list[str]] = matrix["operationSteps"]  # type: ignore[assignment]
    capabilities: dict[str, list[str]] = matrix["capabilities"]  # type: ignore[assignment]
    template_14 = capabilities.get("cubism.editor-model.template.write", [])

    # 2. Validate mcp-sdk-coverage.json against reviewed versions & matrix boundaries
    ledger_path = root / MCP_SDK_COVERAGE_RELATIVE
    if not ledger_path.is_file():
        failures.append(f"missing {MCP_SDK_COVERAGE_RELATIVE.as_posix()}")
    else:
        raw_ledger = ledger_path.read_text(encoding="utf-8")
        if "com.live2d" in raw_ledger:
            failures.append(
                f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: must not contain 'com.live2d'"
            )
        try:
            ledger = json.loads(raw_ledger)
        except json.JSONDecodeError as exc:
            failures.append(f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: invalid JSON: {exc}")
            ledger = None

        if isinstance(ledger, dict):
            entries = ledger.get("entries") or []
            by_method: dict[str, dict] = {}
            for row in entries:
                if not isinstance(row, dict):
                    continue
                versions = row.get("supportedVersions") or []
                unknown = sorted(set(versions) - reviewed_set, key=cubism_version_key)
                if unknown:
                    failures.append(
                        f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: {row.get('sdkMethod') or row.get('semanticCapability')} "
                        f"declares unreviewed version(s): {', '.join(unknown)}"
                    )
                sm = row.get("sdkMethod")
                if isinstance(sm, str):
                    by_method[sm] = row

            expected_method_versions: dict[str, list[str]] = {
                "dev.turboism.sdk.cubism.command.EditorCommandService#available()Ljava/util/Set;": ordered_versions,
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorCommand;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;": ordered_versions,
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorParameterizedRequest;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;": ordered_versions,
                "dev.turboism.sdk.cubism.command.EditorCommandService#execute(Ldev/turboism/sdk/cubism/command/EditorFileCommandRequest;)Ldev/turboism/sdk/cubism/command/EditorCommandResult;": ordered_versions,
                "dev.turboism.sdk.cubism.owpreview.OwPreviewService#getCameraScale()Ldev/turboism/sdk/cubism/owpreview/OwPreviewService$CameraScaleReadResult;": op_steps[
                    "ow.preview.camera_scale_read"
                ],
                "dev.turboism.sdk.cubism.owpreview.OwPreviewService#showFullModel()Ldev/turboism/sdk/cubism/owpreview/OwPreviewService$PreviewActionResult;": op_steps[
                    "ow.preview.show_full_model"
                ],
                "dev.turboism.sdk.cubism.owpreview.OwPreviewService#setFps(I)Ldev/turboism/sdk/cubism/owpreview/OwPreviewService$PreviewActionResult;": op_steps[
                    "ow.preview.set_fps"
                ],
                "dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService#readRenderOrder()Ldev/turboism/sdk/cubism/owdiagnostics/OwDiagnosticsService$RenderOrderSnapshot;": op_steps[
                    "ow.diagnostics.render_order"
                ],
                "dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService#readTextureSettings()Ldev/turboism/sdk/cubism/owmodelsettings/OwModelSettingsService$TextureSettingsSnapshot;": op_steps[
                    "ow.model_settings.texture_settings"
                ],
                "dev.turboism.sdk.cubism.owmodelsettings.OwModelSettingsService#updateTextureSettings(Ldev/turboism/sdk/cubism/owmodelsettings/OwModelSettingsService$TextureSettingsUpdateRequest;)Ldev/turboism/sdk/cubism/owmodelsettings/OwModelSettingsService$TextureSettingsSnapshot;": op_steps[
                    "ow.model_settings.texture_settings"
                ],
                "dev.turboism.sdk.cubism.physics.PhysicsSimulatorService#resetCalculationFps()I": op_steps[
                    "physics.window.fps_apply"
                ],
                "dev.turboism.sdk.cubism.motionsync.MotionSyncService#owAnalyzedResult()Ljava/util/Optional;": op_steps[
                    "motionsync.ow_analyzed_result"
                ],
            }
            for sm, expected_vs in expected_method_versions.items():
                row = by_method.get(sm)
                if row is None:
                    failures.append(
                        f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: missing tracked method {sm}"
                    )
                elif row.get("supportedVersions") != expected_vs:
                    failures.append(
                        f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: {sm} supportedVersions mismatch "
                        f"(got {len(row.get('supportedVersions') or [])}, expected {len(expected_vs)})"
                    )

            for sm, row in by_method.items():
                if (
                    sm.startswith("dev.turboism.sdk.cubism.template.ModelTemplateService#")
                    and row.get("supportedVersions") != template_14
                ):
                    failures.append(
                        f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: {sm} must match "
                        f"cubism.editor-model.template.write ({len(template_14)} versions)"
                    )

    # 3. Validate EditorFileCommand.MODELING_TEMPLATE declares ReviewedVersions.since("5.1.00")
    efc_path = root / EDITOR_FILE_COMMAND_RELATIVE
    if not efc_path.is_file():
        failures.append(f"missing {EDITOR_FILE_COMMAND_RELATIVE.as_posix()}")
    else:
        efc_text = efc_path.read_text(encoding="utf-8")
        mt_match = re.search(
            r'MODELING_TEMPLATE\s*\([^;]*?ReviewedVersions\.since\("([^"]+)"\)',
            efc_text,
            re.DOTALL,
        )
        expected_since = template_14[0] if template_14 else "5.1.00"
        if mt_match is None or mt_match.group(1) != expected_since:
            got = mt_match.group(1) if mt_match else "<missing>"
            failures.append(
                f"{EDITOR_FILE_COMMAND_RELATIVE.as_posix()}: MODELING_TEMPLATE must declare "
                f"ReviewedVersions.since({expected_since!r}), got {got!r}"
            )

    # 4. Validate McpRegisteredTool has no default-unscoped typed(...) overload
    reg_path = root / MCP_REGISTERED_TOOL_RELATIVE
    if not reg_path.is_file():
        failures.append(f"missing {MCP_REGISTERED_TOOL_RELATIVE.as_posix()}")
    else:
        reg_text = reg_path.read_text(encoding="utf-8")
        for match in re.finditer(
            r"static\s+McpRegisteredTool\s+typed\s*\(([^)]*)\)", reg_text, re.DOTALL
        ):
            params = match.group(1)
            if "McpVersionSupport" not in params:
                failures.append(
                    f"{MCP_REGISTERED_TOOL_RELATIVE.as_posix()}: McpRegisteredTool.typed(...) overload "
                    "must require an explicit McpVersionSupport parameter"
                )

    return failures


def _extract_strict_prefix_package(value: str) -> str | None:
    """Return normalized internal package prefix for strict kind='prefix', else None."""
    if not value or not value.strip() or "$" in value:
        return None
    if value.startswith(HOST_CLASS_PATH_PREFIXES):
        if not value.endswith(("/", ".")):
            return None
        candidate = value.replace(".", "/")
    elif value.startswith(("(", "L", "[")) and value.endswith("/"):
        last_l = value.rfind("L")
        if last_l < 0 or last_l + 1 >= len(value):
            return None
        candidate = value[last_l + 1 :]
        if not candidate.startswith(HOST_CLASS_PATH_PREFIXES) or ";" in candidate:
            return None
    else:
        return None
    if not candidate.endswith("/"):
        return None
    segments = candidate[:-1].split("/")
    if len(segments) < 3:
        return None
    if not all(NON_OBFUSCATED_PACKAGE_SEGMENT_RE.match(seg) for seg in segments):
        return None
    return candidate


def _load_table_value_variants(root: Path, table_name: str, key: str) -> list[str]:
    """Collect all non-null string values declared for key in a host table (default + overrides)."""
    table_path = root / HOST_SYMBOLS_RELATIVE
    if table_name != HOST_SYMBOLS_RELATIVE.name:
        table_path = root / TARGET_CLASSES_RELATIVE / table_name
    if not table_path.is_file():
        return []
    try:
        doc = json.loads(table_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return []
    values_node = doc.get("values")
    if not isinstance(values_node, dict):
        return []
    found: list[str] = []
    default_map = values_node.get("default")
    if isinstance(default_map, dict) and isinstance(default_map.get(key), str):
        found.append(default_map[key])
    overrides = values_node.get("overrides")
    if isinstance(overrides, dict):
        for patch in overrides.values():
            if isinstance(patch, dict) and isinstance(patch.get(key), str):
                found.append(patch[key])
    return found


def _validate_sidecar_spec(
    root: Path,
    table_name: str,
    key: str,
    spec: object,
    *,
    context: str,
) -> list[str]:
    """Validate one sidecar binding spec or override patch."""
    if not isinstance(spec, dict):
        return [f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} must be a JSON object"]
    failures: list[str] = []
    kind = spec.get("kind")
    has_owner = (isinstance(spec.get("owner"), str) and bool(spec["owner"].strip())) or (
        isinstance(spec.get("owners"), list)
        and bool(spec["owners"])
        and all(isinstance(o, str) and bool(o.strip()) for o in spec["owners"])
    )
    if kind is None:
        if has_owner or isinstance(spec.get("memberKind"), str):
            kind = "member"
        else:
            return failures
    if not isinstance(kind, str) or kind not in ALLOWED_SIDECAR_KINDS:
        return [
            f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} has invalid sidecar kind {kind!r}"
        ]
    if kind == "class_suffix":
        base = spec.get("base")
        if not isinstance(base, str) or not base.strip():
            failures.append(
                f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} (kind='class_suffix') "
                "requires a non-blank 'base'"
            )
    elif kind == "descriptor_fragment":
        if not has_owner:
            failures.append(
                f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} (kind='descriptor_fragment') "
                "requires non-blank 'owner' or 'owners'"
            )
        member_kind = spec.get("memberKind")
        if member_kind is not None and member_kind not in ("field", "method"):
            failures.append(
                f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} (kind='descriptor_fragment') "
                f"has invalid memberKind {member_kind!r}"
            )
    elif kind == "prefix":
        if (table_name, key) not in ALLOWED_PREFIX_BINDINGS:
            failures.append(
                f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} uses forbidden kind='prefix' "
                "(only allowlisted non-obfuscated package/descriptor prefixes may use kind='prefix'; "
                "use 'class_suffix' or 'descriptor_fragment' for obfuscated fragments)"
            )
        for val in _load_table_value_variants(root, table_name, key):
            if _extract_strict_prefix_package(val) is None:
                failures.append(
                    f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: {context} (kind='prefix') "
                    f"binds invalid obfuscated or non-prefix value {val!r}"
                )
    return failures


def _check_host_table_sidecar_bindings(root: Path) -> list[str]:
    """Validate host-table-member-bindings.json structure and strict kind='prefix' allowlist."""
    sidecar_path = root / SIDECAR_BINDINGS_RELATIVE
    host_symbols_present = (root / HOST_SYMBOLS_RELATIVE).is_file()
    if not sidecar_path.is_file():
        if host_symbols_present:
            return [f"missing {SIDECAR_BINDINGS_RELATIVE.as_posix()}"]
        return []
    try:
        doc = json.loads(sidecar_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: invalid JSON: {exc}"]
    if not isinstance(doc, dict) or doc.get("format") != SIDECAR_BINDINGS_FORMAT:
        return [
            f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: format must be {SIDECAR_BINDINGS_FORMAT!r}"
        ]
    tables = doc.get("tables")
    if not isinstance(tables, dict) or not tables:
        return [f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: 'tables' must be a non-empty object"]

    failures: list[str] = []
    for table_name, bindings in sorted(tables.items()):
        if not isinstance(bindings, dict):
            failures.append(
                f"{SIDECAR_BINDINGS_RELATIVE.as_posix()}: table {table_name!r} must be an object"
            )
            continue
        for key, spec in sorted(bindings.items()):
            ctx = f"{table_name}#{key}"
            failures.extend(_validate_sidecar_spec(root, table_name, key, spec, context=ctx))
            if isinstance(spec, dict) and isinstance(spec.get("overrides"), dict):
                for ver_spec, patch in sorted(spec["overrides"].items()):
                    if patch is None or isinstance(patch, str):
                        continue
                    failures.extend(
                        _validate_sidecar_spec(
                            root,
                            table_name,
                            key,
                            patch,
                            context=f"{ctx}[overrides.{ver_spec}]",
                        )
                    )
    return failures


def verify_jars_against_records(
    cubism_ref: Path,
    releases: dict[str, dict],
    materialized_records: dict[str, bytes],
    *,
    selector_contracts: dict[str, dict] | None = None,
) -> tuple[list[str], int, int]:
    """Verify every reviewed JAR identity and every materialized record's selectors."""
    failures: list[str] = []
    bytecode = _load_bytecode_verifier()
    contracts_mod = _load_selector_contracts_verifier() if selector_contracts else None
    jar_indices: dict[Path, Any] = {}
    verified_jars: dict[Path, tuple[str, int]] = {}
    records_checked = 0
    selectors_checked = 0

    try:
        for version, release in sorted(
            releases.items(), key=lambda item: cubism_version_key(item[0])
        ):
            artifact = release.get("artifact") or {}
            jar_name = artifact.get("name", "Live2D_Cubism.jar")
            jar_path = cubism_ref / version / jar_name
            if not jar_path.is_file():
                failures.append(
                    f"missing host artifact JAR for reviewed release {version}: {jar_path}"
                )
            else:
                sha256, size = _sha256_and_size(jar_path)
                verified_jars[jar_path] = (sha256, size)
                if size != artifact.get("size") or sha256 != artifact.get("sha256"):
                    failures.append(
                        f"host artifact identity mismatch for {version}/{jar_name}: "
                        f"got size={size} sha256={sha256}, expected size={artifact.get('size')} "
                        f"sha256={artifact.get('sha256')}"
                    )

            for companion in release.get("companionArtifacts") or ():
                comp_name = companion.get("name")
                comp_path = cubism_ref / version / comp_name
                if not comp_path.is_file():
                    failures.append(
                        f"missing companion host artifact JAR for reviewed release {version}: "
                        f"{comp_path}"
                    )
                    continue
                comp_sha256, comp_size = _sha256_and_size(comp_path)
                verified_jars[comp_path] = (comp_sha256, comp_size)
                if comp_size != companion.get("size") or comp_sha256 != companion.get("sha256"):
                    failures.append(
                        f"companion host artifact identity mismatch for {version}/{comp_name}: "
                        f"got size={comp_size} sha256={comp_sha256}, "
                        f"expected size={companion.get('size')} sha256={companion.get('sha256')}"
                    )

        for filename, raw in sorted(materialized_records.items()):
            document = json.loads(raw.decode("utf-8"))
            version = document.get("cubismVersion")
            artifact = document.get("artifact") or {}
            jar_name = artifact.get("name")
            if not isinstance(version, str) or not isinstance(jar_name, str):
                failures.append(f"{filename}: missing cubismVersion or artifact.name")
                continue
            jar_path = cubism_ref / version / jar_name
            if not jar_path.is_file():
                failures.append(f"{filename}: missing referenced host JAR {jar_path}")
                continue
            if jar_path not in verified_jars:
                verified_jars[jar_path] = _sha256_and_size(jar_path)
            sha256, size = verified_jars[jar_path]
            if size != artifact.get("size") or sha256 != artifact.get("sha256"):
                failures.append(
                    f"{filename}: artifact mismatch for {version}/{jar_name} "
                    f"(got size={size} sha256={sha256}, expected size={artifact.get('size')} "
                    f"sha256={artifact.get('sha256')})"
                )
                continue
            jar_index = jar_indices.get(jar_path)
            if jar_index is None:
                jar_index = bytecode.JarIndex(jar_path)
                jar_indices[jar_path] = jar_index
            records_checked += 1
            for selector in document.get("selectors") or ():
                selectors_checked += 1
                status = bytecode.verify_selector(jar_index, selector)
                if status != "VERIFIED_STATIC":
                    failures.append(
                        f"{filename}: selector {selector.get('alias')!r} failed static JAR "
                        f"verification on {version}/{jar_name}: {status}"
                    )
            if filename.endswith("-editor-command-extended.json"):
                failures.extend(
                    _verify_id_converter_dispatch_semantics(
                        filename, version, jar_index, list(document.get("selectors") or ())
                    )
                )
            if contracts_mod is not None and selector_contracts:
                failures.extend(
                    contracts_mod.verify_record_selector_contracts(
                        jar_index,
                        document.get("selectors") or [],
                        selector_contracts,
                        context_label=f"{filename} ({version}/{jar_name})",
                    )
                )
    finally:
        for jar_index in jar_indices.values():
            jar_index.zf.close()

    return failures, records_checked, selectors_checked


_ID_CONVERTER_OWNER = "com/live2d/cubism/doc/model/io/IdConverter/CubismIdConverter"
_ID_CONVERTER_ENGINE_OWNER = "com/live2d/cubism/doc/model/io/IdConverter/d"
_ID_CONVERTER_DISPATCH_DESC = (
    "(Lcom/live2d/cubism/doc/model/io/IdConverter/"
    "CubismIdConverter$CubismIdConvertTarget;Ljava/lang/String;Z)Ljava/lang/String;"
)
_ID_CONVERTER_METHOD_DESC = "(Ljava/lang/String;Z)Ljava/lang/String;"
_ID_CONVERTER_ALIAS_BY_TARGET = {
    "To21": "cubism.editor-command.extended.id-converter.engine.convert-to-21",
    "To30": "cubism.editor-command.extended.id-converter.engine.convert-to-30",
}


def _extract_id_converter_dispatch_targets(
    jar_index,
) -> tuple[dict[str, tuple[str, str, str]], str | None]:
    """Parse CubismIdConverter dispatch bytecode to map To21/To30 -> (owner, method, desc)."""
    entry = _ID_CONVERTER_OWNER + ".class"
    if entry not in jar_index.names:
        return {}, f"missing {_ID_CONVERTER_OWNER}.class"
    data = jar_index.zf.read(entry)
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        return {}, f"invalid classfile header for {_ID_CONVERTER_OWNER}"
    pos = 8
    (cp_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    cp: list[Any] = [None] * cp_count
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            (ln,) = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[i] = ("utf8", data[pos : pos + ln].decode("utf-8", errors="replace"))
            pos += ln
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            (idx,) = struct.unpack_from(">H", data, pos)
            cp[i] = (tag, idx)
            pos += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            a, b = struct.unpack_from(">HH", data, pos)
            cp[i] = (tag, a, b)
            pos += 4
        elif tag == 15:
            pos += 3
        else:
            return {}, f"unsupported constant pool tag {tag} in {_ID_CONVERTER_OWNER}"
        i += 1

    def utf8(idx: int) -> str:
        return cp[idx][1]

    def cls_name(idx: int) -> str:
        return utf8(cp[idx][1])

    def member_ref(idx: int) -> tuple[str, str, str]:
        _, c_idx, nt_idx = cp[idx]
        _, n_idx, d_idx = cp[nt_idx]
        return cls_name(c_idx), utf8(n_idx), utf8(d_idx)

    pos += 6  # access, this, super
    (iface_count,) = struct.unpack_from(">H", data, pos)
    pos += 2 + iface_count * 2
    (field_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    for _ in range(field_count):
        pos += 6
        (ac,) = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(ac):
            pos += 2
            (ln,) = struct.unpack_from(">I", data, pos)
            pos += 4 + ln
    (method_count,) = struct.unpack_from(">H", data, pos)
    pos += 2
    code_bytes = None
    for _ in range(method_count):
        _, _n_idx, d_idx = struct.unpack_from(">HHH", data, pos)
        pos += 6
        (ac,) = struct.unpack_from(">H", data, pos)
        pos += 2
        is_target = utf8(d_idx) == _ID_CONVERTER_DISPATCH_DESC
        for _ in range(ac):
            (an_idx,) = struct.unpack_from(">H", data, pos)
            pos += 2
            (ln,) = struct.unpack_from(">I", data, pos)
            pos += 4
            if is_target and utf8(an_idx) == "Code":
                (code_len,) = struct.unpack_from(">I", data, pos + 4)
                code_bytes = data[pos + 8 : pos + 8 + code_len]
            pos += ln
    if code_bytes is None:
        return {}, f"missing dispatch method {_ID_CONVERTER_DISPATCH_DESC} in {_ID_CONVERTER_OWNER}"

    dispatches: dict[str, tuple[str, str, str]] = {}
    current_enum: str | None = None
    pc = 0
    while pc < len(code_bytes):
        op = code_bytes[pc]
        if op == 0xB2:  # getstatic
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            c, n, _d = member_ref(idx)
            if c.endswith("$CubismIdConvertTarget") and n in _ID_CONVERTER_ALIAS_BY_TARGET:
                current_enum = n
            pc += 3
        elif op == 0xB6:  # invokevirtual
            (idx,) = struct.unpack_from(">H", code_bytes, pc + 1)
            c, n, d = member_ref(idx)
            if (
                current_enum is not None
                and c == _ID_CONVERTER_ENGINE_OWNER
                and d == _ID_CONVERTER_METHOD_DESC
            ):
                dispatches[current_enum] = (c, n, d)
            pc += 3
        elif op in (0xA5, 0xA6, 0x99, 0x9A, 0xA7):  # if_acmpeq/ne, ifeq/ifne, goto
            pc += 3
        elif op in (0x15, 0x19):  # iload, aload
            pc += 2
        else:
            pc += 1
    return dispatches, None


def _verify_id_converter_dispatch_semantics(
    filename: str, version: str, jar_index, selectors: list[dict]
) -> list[str]:
    """Verify CubismIdConverter To21/To30 bytecode dispatch aligns with manifest selectors."""
    dispatches, error = _extract_id_converter_dispatch_targets(jar_index)
    if error is not None:
        return [f"{filename}: CubismIdConverter semantic check failed on {version}: {error}"]
    by_alias = {sel.get("alias"): sel for sel in selectors if isinstance(sel, dict)}
    failures: list[str] = []
    for target_enum, alias in _ID_CONVERTER_ALIAS_BY_TARGET.items():
        actual = dispatches.get(target_enum)
        if actual is None:
            failures.append(
                f"{filename}: CubismIdConverter on {version} did not dispatch {target_enum} to "
                f"{_ID_CONVERTER_ENGINE_OWNER}"
            )
            continue
        sel = by_alias.get(alias)
        if sel is None:
            failures.append(f"{filename}: missing required selector {alias!r} on {version}")
            continue
        declared = (sel.get("ownerInternalName"), sel.get("memberName"), sel.get("descriptor"))
        if declared != actual:
            failures.append(
                f"{filename}: selector {alias!r} on {version} declares {declared} but "
                f"CubismIdConverter.{target_enum} dispatches to {actual}"
            )
    return failures


HOST_BINDINGS_RELATIVE = "runtime/src/main/resources/dev/turboism/mapping/host-bindings"
HOST_TABLE_BINDINGS_GENERATOR_RELATIVE = "scripts/generate_host_table_bindings.py"


def _check_orphan_host_mapping_resources(root: Path) -> list[str]:
    """Fail closed when any target-classes/*.json or host-bindings/*.json has no production reference."""
    prod_java_dirs = [
        root / "runtime/src/main/java",
        root / "bootstrap/src/main/java",
    ]
    if not any(d.is_dir() for d in prod_java_dirs):
        return []

    java_chunks: list[str] = []
    for base in prod_java_dirs:
        if base.is_dir():
            for java_file in base.rglob("*.java"):
                java_chunks.append(java_file.read_text(encoding="utf-8", errors="replace"))
    java_corpus = "\n".join(java_chunks)

    gen_path = root / HOST_TABLE_BINDINGS_GENERATOR_RELATIVE
    gen_corpus = (
        gen_path.read_text(encoding="utf-8", errors="replace") if gen_path.is_file() else ""
    )
    target_classes_corpus = java_corpus + "\n" + gen_corpus

    failures: list[str] = []

    target_dir = root / TARGET_CLASSES_RELATIVE
    if target_dir.is_dir():
        for json_path in sorted(target_dir.glob("*.json")):
            stem = json_path.stem
            if (
                f'"{stem}"' not in target_classes_corpus
                and f'"{stem}.json"' not in target_classes_corpus
                and f"/{stem}.json" not in target_classes_corpus
            ):
                failures.append(
                    f"{TARGET_CLASSES_RELATIVE}/{json_path.name}: orphaned target-classes table "
                    "(not referenced by any production Java source or host-table binding generator)"
                )

    bindings_dir = root / HOST_BINDINGS_RELATIVE
    if bindings_dir.is_dir():
        for json_path in sorted(bindings_dir.glob("*.json")):
            stem = json_path.stem
            if (
                f'"{stem}"' not in java_corpus
                and f'"{stem}.json"' not in java_corpus
                and f"/{stem}.json" not in java_corpus
            ):
                failures.append(
                    f"{HOST_BINDINGS_RELATIVE}/{json_path.name}: orphaned host-bindings table "
                    "(not referenced by any production Java source)"
                )

    return failures


def _parse_enum_constants(path: Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    body = text[: text.rindex(";")] if ";" in text else text
    return ENUM_CONST_RE.findall(body)


def _extract_constant_pool_cmd_strings(class_bytes: bytes) -> set[str]:
    """Extract all CONSTANT_String entries starting with ``CMD_`` from a JVM classfile."""
    if len(class_bytes) < 10 or class_bytes[:4] != b"\xca\xfe\xba\xbe":
        return set()
    offset = 8
    cp_count = struct.unpack_from(">H", class_bytes, offset)[0]
    offset += 2
    cp: list[tuple[str | int, Any] | None] = [None] * cp_count
    idx = 1
    while idx < cp_count:
        tag = class_bytes[offset]
        offset += 1
        if tag == 1:
            length = struct.unpack_from(">H", class_bytes, offset)[0]
            offset += 2
            cp[idx] = ("utf8", class_bytes[offset : offset + length].decode("utf-8", "replace"))
            offset += length
        elif tag in (3, 4):
            offset += 4
        elif tag in (5, 6):
            offset += 8
            idx += 1
        elif tag in (7, 8, 16, 19, 20):
            ref = struct.unpack_from(">H", class_bytes, offset)[0]
            cp[idx] = (tag, ref)
            offset += 2
        elif tag in (9, 10, 11, 12, 17, 18):
            offset += 4
        elif tag == 15:
            offset += 3
        else:
            return set()
        idx += 1
    result: set[str] = set()
    for entry in cp:
        if entry is not None and entry[0] == 8:
            target = entry[1]
            if isinstance(target, int) and 0 <= target < cp_count:
                utf8_entry = cp[target]
                if (
                    utf8_entry is not None
                    and utf8_entry[0] == "utf8"
                    and isinstance(utf8_entry[1], str)
                    and utf8_entry[1].startswith("CMD_")
                ):
                    result.add(utf8_entry[1])
    return result


def _check_native_editor_command_catalog(
    root: Path,
    ordered_versions: list[str],
) -> list[str]:
    """Validate bidirectional consistency of native-editor-command-ids.json and cubism-command-constants.json."""
    editor_cmd_path = root / EDITOR_COMMAND_RELATIVE
    native_ids_path = root / NATIVE_EDITOR_COMMAND_IDS_RELATIVE
    manifest_path = root / COMMAND_CONSTANTS_MANIFEST_RELATIVE

    if not editor_cmd_path.is_file() and not native_ids_path.is_file():
        return []

    failures: list[str] = []
    if editor_cmd_path.is_file() and not native_ids_path.is_file():
        failures.append(
            f"missing {NATIVE_EDITOR_COMMAND_IDS_RELATIVE} required by {EDITOR_COMMAND_RELATIVE}"
        )
        return failures

    try:
        native_doc = json.loads(native_ids_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: invalid JSON: {exc}"]

    if (
        not isinstance(native_doc, dict)
        or native_doc.get("format") != NATIVE_COMMAND_IDS_FORMAT
        or native_doc.get("schemaVersion") != 1
        or not isinstance(native_doc.get("commands"), dict)
    ):
        return [
            f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: expected format "
            f"{NATIVE_COMMAND_IDS_FORMAT!r}, schemaVersion 1, and 'commands' object"
        ]

    commands_map: dict[str, str] = {}
    seen_native: dict[str, str] = {}
    for key, val in native_doc["commands"].items():
        if not isinstance(key, str) or not isinstance(val, str) or not val.startswith("CMD_"):
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: invalid mapping {key!r} -> {val!r}"
            )
            continue
        if val in seen_native:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: duplicate native id {val!r} "
                f"for {seen_native[val]!r} and {key!r}"
            )
        seen_native[val] = key
        commands_map[key] = val

    if editor_cmd_path.is_file():
        enum_consts = set(_parse_enum_constants(editor_cmd_path))
        json_consts = set(commands_map)
        missing_in_json = sorted(enum_consts - json_consts)
        extra_in_json = sorted(json_consts - enum_consts)
        if missing_in_json:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: missing EditorCommand constant(s): "
                f"{', '.join(missing_in_json)}"
            )
        if extra_in_json:
            failures.append(
                f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE}: unknown EditorCommand constant(s): "
                f"{', '.join(extra_in_json)}"
            )

    if not manifest_path.is_file():
        return failures

    try:
        manifest_doc = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        failures.append(f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: invalid JSON: {exc}")
        return failures

    if (
        not isinstance(manifest_doc, dict)
        or manifest_doc.get("format") != COMMAND_CONSTANTS_FORMAT
        or manifest_doc.get("schemaVersion") != 1
    ):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: expected format "
            f"{COMMAND_CONSTANTS_FORMAT!r} and schemaVersion 1"
        )
        return failures

    classes_by_ver = manifest_doc.get("commandConstantClassesByVersion")
    if not isinstance(classes_by_ver, dict):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: 'commandConstantClassesByVersion' must be an object"
        )
    else:
        reviewed_set = set(ordered_versions)
        missing_vers = sorted(reviewed_set - set(classes_by_ver), key=cubism_version_key)
        extra_vers = sorted(set(classes_by_ver) - reviewed_set, key=cubism_version_key)
        if missing_vers:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: missing reviewed version(s): "
                f"{', '.join(missing_vers)}"
            )
        if extra_vers:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: unknown version(s): {', '.join(extra_vers)}"
            )

    excluded = manifest_doc.get("excludedCommands")
    if not isinstance(excluded, dict):
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: 'excludedCommands' must be an object"
        )
    else:
        mapped_native = set(commands_map.values())
        param_path = root / EDITOR_PARAM_COMMAND_RELATIVE
        if param_path.is_file():
            mapped_native.update(f"CMD_{c}" for c in _parse_enum_constants(param_path))
        file_path = root / EDITOR_FILE_COMMAND_RELATIVE
        if file_path.is_file():
            mapped_native.update(f"CMD_{c}" for c in _parse_enum_constants(file_path))

        for cmd_name, meta in sorted(excluded.items()):
            if not isinstance(meta, dict) or not str(meta.get("reason", "")).strip():
                failures.append(
                    f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: excluded command {cmd_name!r} "
                    "must specify a non-empty 'reason'"
                )
            if cmd_name in mapped_native:
                failures.append(
                    f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: excluded command {cmd_name!r} "
                    "is already mapped in SDK command enums"
                )

    return failures


def _check_official_feature_timeline_command_versions(
    root: Path,
    ordered_versions: list[str],
    version_boundaries: dict[str, set[str]],
) -> list[str]:
    """Verify official-feature-timeline.json relatedCommands introducedIn matches version-boundaries.json."""
    timeline_path = root / OFFICIAL_TIMELINE_RELATIVE
    if not timeline_path.is_file():
        return []
    try:
        doc = json.loads(timeline_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{OFFICIAL_TIMELINE_RELATIVE}: invalid JSON: {exc}"]

    features = doc.get("features")
    if not isinstance(features, list):
        return [f"{OFFICIAL_TIMELINE_RELATIVE}: 'features' list is required"]

    failures: list[str] = []
    for feature in features:
        if not isinstance(feature, dict):
            continue
        feature_id = str(feature.get("id", "<unknown>"))
        introduced_in = str(feature.get("introducedIn", "")).strip()
        related_commands = feature.get("relatedCommands")
        if not isinstance(related_commands, list) or not related_commands:
            continue
        for ref in related_commands:
            if not isinstance(ref, str) or "." not in ref:
                continue
            enum_name, const_name = ref.split(".", 1)
            if enum_name not in ("EditorCommand", "EditorParameterizedCommand"):
                continue
            if (feature_id, ref) in TIMELINE_PARAM_COMMAND_EXCEPTIONS:
                continue
            absent = version_boundaries.get(f"command:{const_name}", set())
            present = [v for v in ordered_versions if v not in absent]
            if not present:
                failures.append(
                    f"{OFFICIAL_TIMELINE_RELATIVE}: feature {feature_id!r} references {ref} "
                    "which is absent on all reviewed releases"
                )
                continue
            first_present = present[0]
            if introduced_in != first_present:
                failures.append(
                    f"{OFFICIAL_TIMELINE_RELATIVE}: feature {feature_id!r} declares "
                    f"introducedIn={introduced_in!r} but {ref} first appears in {first_present!r} "
                    f"according to {VERSION_BOUNDARIES_RELATIVE}"
                )
    return failures


def _verify_command_constants_against_jars(
    root: Path,
    cubism_ref: Path,
    ordered_versions: list[str],
    version_boundaries: dict[str, set[str]],
) -> list[str]:
    """Verify all CMD_* constants across all reviewed Cubism JARs against externalized JSON manifests."""
    manifest_path = root / COMMAND_CONSTANTS_MANIFEST_RELATIVE
    native_ids_path = root / NATIVE_EDITOR_COMMAND_IDS_RELATIVE
    if not manifest_path.is_file() or not native_ids_path.is_file():
        return []

    manifest_doc = json.loads(manifest_path.read_text(encoding="utf-8"))
    native_doc = json.loads(native_ids_path.read_text(encoding="utf-8"))
    classes_by_ver: dict[str, str] = manifest_doc.get("commandConstantClassesByVersion", {})
    excluded_cmds: dict[str, Any] = manifest_doc.get("excludedCommands", {})
    legacy_aliases: dict[str, Any] = manifest_doc.get("legacyAliasCommands", {})
    native_commands: dict[str, str] = native_doc.get("commands", {})

    param_path = root / EDITOR_PARAM_COMMAND_RELATIVE
    file_path = root / EDITOR_FILE_COMMAND_RELATIVE
    param_native = (
        {f"CMD_{c}" for c in _parse_enum_constants(param_path)} if param_path.is_file() else set()
    )
    file_native = (
        {f"CMD_{c}" for c in _parse_enum_constants(file_path)} if file_path.is_file() else set()
    )
    mapped_all = set(native_commands.values()) | param_native | file_native

    failures: list[str] = []
    cmds_by_ver: dict[str, set[str]] = {}
    all_jar_cmds: set[str] = set()

    for ver in ordered_versions:
        root_cls = classes_by_ver.get(ver)
        if not root_cls:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: missing command constant class for {ver}"
            )
            continue
        jar_path = cubism_ref / ver / "Live2D_Cubism.jar"
        if not jar_path.is_file():
            continue
        exact_entry = f"{root_cls}.class"
        inner_prefix = f"{root_cls}$"
        found_root = False
        ver_cmds: set[str] = set()
        with zipfile.ZipFile(jar_path, "r") as zf:
            for entry_name in zf.namelist():
                if entry_name == exact_entry or (
                    entry_name.startswith(inner_prefix) and entry_name.endswith(".class")
                ):
                    if entry_name == exact_entry:
                        found_root = True
                    ver_cmds.update(_extract_constant_pool_cmd_strings(zf.read(entry_name)))
        if not found_root:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: declared command constant class "
                f"{root_cls!r} not found in {ver}/Live2D_Cubism.jar"
            )
        elif not ver_cmds:
            failures.append(
                f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: declared command constant class "
                f"{root_cls!r} yielded 0 CMD_* constants in {ver}/Live2D_Cubism.jar"
            )
        cmds_by_ver[ver] = ver_cmds
        all_jar_cmds.update(ver_cmds)

    # 1. Every CMD_* across all 21 JARs must be either mapped or explicitly excluded.
    unclassified = sorted(all_jar_cmds - mapped_all - set(excluded_cmds))
    if unclassified:
        failures.append(
            f"unclassified CMD_* constant(s) found across reviewed JARs (map in "
            f"{NATIVE_EDITOR_COMMAND_IDS_RELATIVE} / SDK enums or document in "
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE} excludedCommands): "
            f"{', '.join(unclassified)}"
        )

    # 2. No stale excludedCommands entries that appear in zero reviewed JARs.
    stale_excluded = sorted(set(excluded_cmds) - all_jar_cmds)
    if stale_excluded:
        failures.append(
            f"{COMMAND_CONSTANTS_MANIFEST_RELATIVE}: stale excludedCommands absent from all "
            f"reviewed JARs: {', '.join(stale_excluded)}"
        )

    # 3. Bidirectional absentOn verification for every EditorCommand in native-editor-command-ids.json.
    if len(cmds_by_ver) == len(ordered_versions):
        for const_name, native_id in sorted(native_commands.items()):
            if native_id in legacy_aliases:
                continue
            actual_absent = {v for v in ordered_versions if native_id not in cmds_by_ver[v]}
            recorded_absent = version_boundaries.get(f"command:{const_name}", set())
            if actual_absent != recorded_absent:
                failures.append(
                    f"{VERSION_BOUNDARIES_RELATIVE}: command:{const_name} ({native_id}) "
                    f"absentOn mismatch against reviewed JARs "
                    f"(recorded={sorted(recorded_absent, key=cubism_version_key)}, "
                    f"actual={sorted(actual_absent, key=cubism_version_key)})"
                )

    return failures


def check_cubism_version_coverage(
    root: Path,
    *,
    cubism_ref: Path | None = None,
    require_jars: bool = False,
) -> tuple[list[str], dict[str, object]]:
    """Run unconditional all-version coverage checks and optional/required JAR static checks."""
    failures: list[str] = []
    releases_path = root / RELEASES_RELATIVE
    try:
        release_list = load_releases(releases_path)
    except (OSError, ValueError) as exc:
        return [f"{RELEASES_RELATIVE}: {exc}"], {}

    ordered_versions = [r["version"] for r in release_list]
    reviewed_set = set(ordered_versions)
    releases_by_version = {r["version"]: r for r in release_list}

    version_boundaries, vb_errors = _load_version_boundaries(root)
    failures.extend(vb_errors)
    coverage_boundaries, cb_errors = _load_coverage_boundaries(root)
    failures.extend(cb_errors)

    ver_src_dir = root / VERIFICATION_SRC_RELATIVE
    if not ver_src_dir.is_dir():
        failures.append(f"missing {VERIFICATION_SRC_RELATIVE}")
        return failures, {}

    ver_src_files = sorted(ver_src_dir.glob("*.json"))
    if not ver_src_files:
        failures.append(f"{VERIFICATION_SRC_RELATIVE}: no verification-src family files found")
        return failures, {}

    slice_versions: dict[str, set[str]] = {}
    materialized_records: dict[str, bytes] = {}
    used_boundaries: set[str] = set()
    verified_capabilities: dict[str, dict[str, set[str]]] = {}

    for path in ver_src_files:
        try:
            source = read_json(path)
        except (OSError, ValueError, json.JSONDecodeError) as exc:
            failures.append(f"{path.relative_to(root).as_posix()}: invalid JSON: {exc}")
            continue
        family = source.get("family")
        if family != path.stem:
            failures.append(
                f"{path.relative_to(root).as_posix()}: family {family!r} does not match filename stem {path.stem!r}"
            )
            continue
        declared_releases = source.get("releases")
        if not isinstance(declared_releases, dict) or not declared_releases:
            failures.append(
                f"{VERIFICATION_SRC_RELATIVE}/{path.name}: missing or empty 'releases' map"
            )
            continue

        unknown_versions = sorted(set(declared_releases) - reviewed_set, key=cubism_version_key)
        if unknown_versions:
            failures.append(
                f"{VERIFICATION_SRC_RELATIVE}/{path.name}: unreviewed version(s) not in "
                f"{RELEASES_RELATIVE}: {', '.join(unknown_versions)}"
            )

        for ver, meta in sorted(
            declared_releases.items(), key=lambda item: cubism_version_key(item[0])
        ):
            if (
                not isinstance(meta, dict)
                or not isinstance(meta.get("verifiedAt"), str)
                or not meta["verifiedAt"].strip()
            ):
                failures.append(
                    f"{VERIFICATION_SRC_RELATIVE}/{path.name}: release {ver} is missing a verifiedAt timestamp"
                )

        covered = set(declared_releases) & reviewed_set
        slice_versions[family] = covered

        if family in coverage_boundaries:
            used_boundaries.add(family)
            entry = coverage_boundaries[family]
            introduced_in = entry["introducedIn"]
            if introduced_in not in reviewed_set:
                failures.append(
                    f"{COVERAGE_BOUNDARIES_RELATIVE}: family {family!r} introducedIn={introduced_in!r} "
                    f"is not in {RELEASES_RELATIVE}"
                )
                expected_versions = reviewed_set
            else:
                intro_key = cubism_version_key(introduced_in)
                omitted_by_boundary = {
                    v for v in ordered_versions if cubism_version_key(v) < intro_key
                }
                if not omitted_by_boundary:
                    failures.append(
                        f"{COVERAGE_BOUNDARIES_RELATIVE}: stale boundary for {family!r} "
                        f"(introducedIn={introduced_in!r} omits zero reviewed releases)"
                    )
                for bid in entry["boundaryIds"]:
                    absent = version_boundaries.get(bid)
                    if absent is None:
                        failures.append(
                            f"{COVERAGE_BOUNDARIES_RELATIVE}: family {family!r} references unknown "
                            f"boundaryId {bid!r} not in {VERSION_BOUNDARIES_RELATIVE}"
                        )
                    else:
                        unproven = sorted(omitted_by_boundary - absent, key=cubism_version_key)
                        if unproven:
                            failures.append(
                                f"{COVERAGE_BOUNDARIES_RELATIVE}: boundaryId {bid!r} in "
                                f"{VERSION_BOUNDARIES_RELATIVE} does not prove absence of {family!r} "
                                f"on {', '.join(unproven)}"
                            )
                covered_before_intro = sorted(covered & omitted_by_boundary, key=cubism_version_key)
                if covered_before_intro:
                    failures.append(
                        f"{COVERAGE_BOUNDARIES_RELATIVE}: stale boundary for {family!r}; "
                        f"verification-src already covers {', '.join(covered_before_intro)}"
                    )
                expected_versions = reviewed_set - omitted_by_boundary
        else:
            expected_versions = reviewed_set

        missing_versions = sorted(expected_versions - covered, key=cubism_version_key)
        if missing_versions:
            failures.append(
                f"{VERIFICATION_SRC_RELATIVE}/{path.name}: incomplete version coverage "
                f"({len(covered)}/{len(expected_versions)} required reviewed releases); "
                f"missing: {', '.join(missing_versions)}"
            )

        if not unknown_versions:
            try:
                records = materialize_family(source, releases_by_version)
            except (ValueError, KeyError, TypeError) as exc:
                failures.append(
                    f"{VERIFICATION_SRC_RELATIVE}/{path.name}: materialization failed: {exc}"
                )
                continue
            for rec_name, raw in records.items():
                materialized_records[rec_name] = raw
                doc = json.loads(raw.decode("utf-8"))
                if doc.get("status") != "VERIFIED_STATIC":
                    failures.append(
                        f"{rec_name}: record status must be 'VERIFIED_STATIC', got {doc.get('status')!r}"
                    )
                else:
                    _collect_verified_capabilities(verified_capabilities, doc, family)
                selectors = doc.get("selectors")
                if not isinstance(selectors, list) or not selectors:
                    failures.append(f"{rec_name}: record has no selectors")
                    continue
                for selector in selectors:
                    if selector.get("status") != "VERIFIED_STATIC":
                        failures.append(
                            f"{rec_name}: selector {selector.get('alias')!r} status must be "
                            f"'VERIFIED_STATIC', got {selector.get('status')!r}"
                        )

    for stale_family in sorted(set(coverage_boundaries) - used_boundaries):
        failures.append(
            f"{COVERAGE_BOUNDARIES_RELATIVE}: stale boundary entry for missing verification-src "
            f"family {stale_family!r}"
        )

    failures.extend(_stale_capability_boundaries(verified_capabilities, version_boundaries))

    families_dir = root / FAMILIES_RELATIVE
    if not families_dir.is_dir():
        failures.append(f"missing {FAMILIES_RELATIVE}")
    else:
        bound_slices: set[str] = set()
        for fam_path in sorted(families_dir.glob("*.json")):
            try:
                fam_doc = json.loads(fam_path.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError) as exc:
                failures.append(f"{FAMILIES_RELATIVE}/{fam_path.name}: invalid JSON: {exc}")
                continue
            by_slice: dict[str, set[str]] = {}
            for rec_name in fam_doc.get("records") or ():
                match = RECORD_FILENAME_RE.match(str(rec_name))
                if not match:
                    failures.append(
                        f"{FAMILIES_RELATIVE}/{fam_path.name}: invalid record filename {rec_name!r}"
                    )
                    continue
                ver, sl = match.groups()
                if ver not in reviewed_set:
                    failures.append(
                        f"{FAMILIES_RELATIVE}/{fam_path.name}: record {rec_name!r} references "
                        f"unreviewed version {ver!r}"
                    )
                by_slice.setdefault(sl, set()).add(ver)
            for sl, bound_vs in sorted(by_slice.items()):
                bound_slices.add(sl)
                expected_vs = slice_versions.get(sl)
                if expected_vs is None:
                    failures.append(
                        f"{FAMILIES_RELATIVE}/{fam_path.name}: binds unknown verification-src slice {sl!r}"
                    )
                    continue
                missing_bound = sorted(expected_vs - bound_vs, key=cubism_version_key)
                if missing_bound:
                    failures.append(
                        f"{FAMILIES_RELATIVE}/{fam_path.name}: slice {sl!r} is missing bound "
                        f"reviewed version(s): {', '.join(missing_bound)}"
                    )
                extra_bound = sorted(bound_vs - expected_vs, key=cubism_version_key)
                if extra_bound:
                    failures.append(
                        f"{FAMILIES_RELATIVE}/{fam_path.name}: slice {sl!r} binds unmaterialized "
                        f"version(s): {', '.join(extra_bound)}"
                    )

        unbound_slices = sorted(set(slice_versions) - bound_slices)
        for sl in unbound_slices:
            failures.append(
                f"{VERIFICATION_SRC_RELATIVE}/{sl}.json: verification-src slice is not bound by "
                f"any family in {FAMILIES_RELATIVE}"
            )

    failures.extend(_check_mcp_four_way_consistency(root, ordered_versions))
    failures.extend(_check_host_table_sidecar_bindings(root))
    failures.extend(_check_orphan_host_mapping_resources(root))
    failures.extend(_check_native_editor_command_catalog(root, ordered_versions))
    failures.extend(
        _check_official_feature_timeline_command_versions(
            root, ordered_versions, version_boundaries
        )
    )

    selector_contracts: dict[str, dict] = {}
    contracts_path = root / SELECTOR_CONTRACTS_RELATIVE
    if contracts_path.is_file():
        contracts_mod = _load_selector_contracts_verifier()
        selector_contracts, sc_errors = contracts_mod.load_selector_contracts(contracts_path)
        failures.extend(sc_errors)

    jar_summary = {"jarsVerified": False, "recordsChecked": 0, "selectorsChecked": 0}
    if cubism_ref is not None:
        jar_failures, rec_count, sel_count = verify_jars_against_records(
            cubism_ref,
            releases_by_version,
            materialized_records,
            selector_contracts=selector_contracts,
        )
        failures.extend(jar_failures)
        failures.extend(
            _verify_command_constants_against_jars(
                root, cubism_ref, ordered_versions, version_boundaries
            )
        )
        jar_summary = {
            "jarsVerified": True,
            "recordsChecked": rec_count,
            "selectorsChecked": sel_count,
        }
    elif require_jars:
        failures.append(
            "static JAR verification required (--require-jars) but cubism-host-artifacts "
            "directory was not found; pass --cubism-ref <dir> or set TURBOISM_CUBISM_REF"
        )

    summary: dict[str, object] = {
        "reviewedReleases": len(ordered_versions),
        "verificationSrcFamilies": len(slice_versions),
        "materializedRecords": len(materialized_records),
        **jar_summary,
    }
    return failures, summary


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument(
        "--cubism-ref",
        default=None,
        help="path to cubism-host-artifacts directory containing <version>/Live2D_Cubism.jar",
    )
    parser.add_argument(
        "--require-jars",
        action="store_true",
        help="fail closed if cubism-host-artifacts JARs are not available locally",
    )
    args = parser.parse_args()

    root = Path(args.root).resolve()
    cubism_ref = resolve_cubism_ref_dir(root, args.cubism_ref)
    if args.cubism_ref and cubism_ref is None:
        print(f"FAIL: --cubism-ref directory does not exist: {args.cubism_ref}", file=sys.stderr)
        return 2

    failures, summary = check_cubism_version_coverage(
        root,
        cubism_ref=cubism_ref,
        require_jars=args.require_jars,
    )
    if failures:
        for failure in failures:
            print(f"FAIL: {failure}")
        print(f"\n{len(failures)} cubism-version-coverage finding(s)")
        return 1

    if summary.get("jarsVerified"):
        print(
            f"PASS: all {summary['reviewedReleases']} reviewed Cubism releases covered across "
            f"{summary['verificationSrcFamilies']} verification families "
            f"({summary['materializedRecords']} records); static JAR verification passed for "
            f"{summary['recordsChecked']} records ({summary['selectorsChecked']} selectors)"
        )
    else:
        print(
            f"PASS: all {summary['reviewedReleases']} reviewed Cubism releases covered across "
            f"{summary['verificationSrcFamilies']} verification families "
            f"({summary['materializedRecords']} records); static JAR verification skipped "
            "(TURBOISM_CUBISM_REF not configured)"
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
