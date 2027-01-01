"""Auxiliary MCP and host-table sidecar checks for Cubism version coverage."""

from __future__ import annotations

import json
import re
from pathlib import Path

from cubism_command_coverage import EDITOR_FILE_COMMAND_RELATIVE
from derive_mcp_version_matrix import (
    OUTPUT_RELATIVE as MCP_VERSION_MATRIX_RELATIVE,
)
from derive_mcp_version_matrix import (
    check_mcp_version_matrix,
)
from derive_mcp_version_matrix import (
    derive_matrix as derive_mcp_version_matrix,
)
from turboism_dev.versions import cubism_version_key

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
MCP_REGISTERED_TOOL_RELATIVE = Path(
    "plugins/mcp/src/main/java/dev/turboism/plugin/mcp/transport/McpRegisteredTool.java"
)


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
    min_template_ver = cubism_version_key("5.1.00")
    template_service_14 = [v for v in ordered_versions if cubism_version_key(v) >= min_template_ver]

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
                    and row.get("supportedVersions") != template_service_14
                ):
                    failures.append(
                        f"{MCP_SDK_COVERAGE_RELATIVE.as_posix()}: {sm} must match "
                        f"ModelTemplateService 5.1.00+ boundary ({len(template_service_14)} versions)"
                    )

    # 3. Validate EditorFileCommand.MODELING_TEMPLATE declares ReviewedVersions.since("5.0.00")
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
        expected_since = ordered_versions[0] if ordered_versions else "5.0.00"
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


def _collect_value_variants_from_doc(
    mapping_root: Path, doc: dict, key: str, visiting: set[str]
) -> list[str]:
    """Collect all non-null string values declared for key across a document and its v3 includes."""
    found: list[str] = []
    includes = doc.get("includes")
    if isinstance(includes, list):
        for inc_path in includes:
            if not isinstance(inc_path, str) or inc_path in visiting:
                continue
            inc_file = mapping_root / inc_path
            if not inc_file.is_file():
                continue
            try:
                inc_doc = json.loads(inc_file.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError):
                continue
            if isinstance(inc_doc, dict):
                visiting.add(inc_path)
                try:
                    found.extend(
                        _collect_value_variants_from_doc(mapping_root, inc_doc, key, visiting)
                    )
                finally:
                    visiting.remove(inc_path)
    values_node = doc.get("values")
    if isinstance(values_node, dict):
        default_map = values_node.get("default")
        if isinstance(default_map, dict) and isinstance(default_map.get(key), str):
            found.append(default_map[key])
        overrides = values_node.get("overrides")
        if isinstance(overrides, dict):
            for patch in overrides.values():
                if isinstance(patch, dict) and isinstance(patch.get(key), str):
                    found.append(patch[key])
    return found


def _load_table_value_variants(root: Path, table_name: str, key: str) -> list[str]:
    """Collect all non-null string values declared for key in a host table (default + overrides + v3 includes)."""
    table_path = root / HOST_SYMBOLS_RELATIVE
    if table_name != HOST_SYMBOLS_RELATIVE.name:
        table_path = root / TARGET_CLASSES_RELATIVE / table_name
    if not table_path.is_file():
        return []
    try:
        doc = json.loads(table_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return []
    if not isinstance(doc, dict):
        return []
    mapping_root = root / HOST_SYMBOLS_RELATIVE.parent
    return _collect_value_variants_from_doc(mapping_root, doc, key, set())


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
