#!/usr/bin/env python3
"""Render the parameterized editor-command static evidence catalogs from verified sources.

Both ``compatibility/cubism/editor-commands/top-menu-parameterized-static-contract.tsv``
and ``sdk/api-contracts/editor-parameterized-static-evidence.tsv`` are derived from:

- ``compatibility/cubism/reviewed-releases.json`` — the 21 reviewed Cubism releases
  (``5.0.00`` through ``5.3.05``). Every version column group in both TSVs comes
  from this table, so adding a reviewed release updates the catalogs automatically.
- ``compatibility/cubism/version-boundaries.json`` — artifact-verified native
  command absences used to compute each verified command's ``ENABLED_<first>_<last>``
  production range.
- ``sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorParameterizedCommand.java`` —
  the authoritative ``availability()`` classification (``TYPED_CONTRACT_VERIFIED``
  vs ``EVIDENCE_REQUIRED``) so the TSVs cannot drift from live SDK and runtime
  admission.

Usage:
  generate_parameterized_catalog.py [--root REPO]
      Rewrite both TSV catalogs in place.
  generate_parameterized_catalog.py --check [--root REPO]
      Report any drift between the committed TSVs and generated output; write nothing.
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import re
import sys
from pathlib import Path

_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases

ROOT = Path(__file__).resolve().parents[1]
BOUNDARIES = Path("compatibility/cubism/version-boundaries.json")
ENUM_PATH = Path("sdk/src/main/java/dev/turboism/sdk/cubism/command/EditorParameterizedCommand.java")
CONTRACT_TSV = Path("compatibility/cubism/editor-commands/top-menu-parameterized-static-contract.tsv")
EVIDENCE_TSV = Path("sdk/api-contracts/editor-parameterized-static-evidence.tsv")

BOUNDARY_PREFIX = "command:"
VERSION_FIELDS = ("handler", "delegate_owner", "delegate_name", "delegate_descriptor")

ENUM_CONSTANT_RE = re.compile(r"^ {4}([A-Z][A-Z0-9_]*)\(.+\)[,;]$", re.M)
AVAILABILITY_BLOCK_RE = re.compile(
    r"public Availability availability\(\)\s*\{.*?case\s+(.*?)\s*->\s*Availability\.TYPED_CONTRACT_VERIFIED;",
    re.S,
)
IDENT_RE = re.compile(r"\b[A-Z][A-Z0-9_]+\b")

# Verified reasons for commands with TYPED_CONTRACT_VERIFIED runtime executors.
VERIFIED_REASONS: dict[str, str] = {
    "ADD_PARAMETER_FOR_ROTATION_DEFORMER": (
        "typed EditorAddParameterForRotationDeformerRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "AUTO_BLEND_4_CORNER": (
        "typed EditorAutoBlend4CornerRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "AUTO_CREATE_DEFORMERS": (
        "typed EditorAutoCreateDeformersRequest verified across Cubism 5.1.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "CHANGE_ALL_MESH_DRAW_ORDER": (
        "typed EditorChangeAllMeshDrawOrderRequest verified across Cubism 5.2.03-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "CHANGE_MESH_DRAW_ORDER": (
        "typed EditorChangeMeshDrawOrderRequest verified across Cubism 5.2.03-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "CREATE_SCENE_FROM_SOUNDS": (
        "typed EditorCreateSceneFromSoundsRequest verified across Cubism 5.0.00-5.3.05 "
        "via RuntimeEditorCommandService using active READ UserFileHandle grants"
    ),
    "EDIT_EXTENSION_INTERPOLATION": (
        "typed EditorEditExtensionInterpolationRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "EDIT_MULTIKEY": (
        "typed EditorEditMultiKeyRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "EDIT_MULTIKEY_FOR_ARTPATH": (
        "typed EditorEditMultiKeyForArtPathRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "EDIT_REVERSE_ALL_KEYS": (
        "typed EditorEditReverseAllKeysRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "EXPORT_MODEL_AS_PNG": (
        "typed EditorExportModelAsPngRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.export slice"
    ),
    "EXPORT_MODEL_AS_PSD": (
        "typed EditorExportModelAsPsdRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.export slice"
    ),
    "EXTERNAL_APP_SETTING": (
        "typed EditorExternalAppSettingsRequest verified across Cubism 5.1.00-5.3.05 "
        "via independent adapter.integration.external-app slice; connected state fails closed"
    ),
    "FADE_SETTING": (
        "typed EditorFadeSettingRequest verified across Cubism 5.3.00-5.3.05 "
        "via independent adapter.editor-command.animation slice"
    ),
    "GENERATE_MESH_IN_MESH_EDITOR_MODE": (
        "typed EditorGenerateMeshInMeshEditorModeRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "GENERATE_MESH_IN_MODELING_MODE": (
        "typed EditorGenerateMeshInModelingModeRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "GRID_SETTING": (
        "typed EditorGridSettingsRequest verified across Cubism 5.0.00-5.3.05 "
        "via VerifiedGridSettingsCommandExecutor with canvas repaint and UUConfig persistence"
    ),
    "INVERSION_OF_MOVEMENT": (
        "typed EditorInversionOfMovementRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "LIPSYNC": (
        "typed EditorLipSyncRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.animation slice"
    ),
    "MODEL_SETTING": (
        "typed EditorModelCanvasSizeRequest verified across Cubism 5.0.00-5.3.05 "
        "via VerifiedModelingCommandExecutor with native Undo/Redo round-trip"
    ),
    "MODELING_REFLECTION": (
        "typed EditorModelingReflectionRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "NEW_ANIMATION": (
        "typed EditorNewAnimationRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.animation slice"
    ),
    "PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG": (
        "typed EditorParamControllerDisplaySettingsRequest verified across Cubism 5.2.00-5.3.05 "
        "via VerifiedParamControllerDisplaySettingsCommandExecutor with canvas repaint and rollback"
    ),
    "REFLECT_FADE": (
        "typed EditorReflectFadeRequest verified across Cubism 5.3.00-5.3.05 "
        "via independent adapter.editor-command.animation slice"
    ),
    "RESIZE_ARTMESH_WITH_SCALE": (
        "typed EditorResizeArtMeshWithScaleRequest verified across Cubism 5.0.00-5.3.05 "
        "via independent adapter.editor-command.modeling slice"
    ),
    "RESIZE_MODEL_DOCUMENT": (
        "typed EditorResizeModelDocumentRequest verified across Cubism 5.0.00-5.3.05 "
        "via VerifiedModelingCommandExecutor with native Undo/Redo round-trip"
    ),
}

# Canonical SDK domain API mappings for commands already served by dedicated domain services
# rather than duplicated as top-menu parameterized command executors.
DOMAIN_SERVICE_REASONS: dict[str, str] = {
    "ADD_TIMELINE_MARKER": (
        "canonical domain API: AnimationScene#setMarker(int, String) and AnimationScene#removeMarker(int); "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "AUTO_CREATE_FACE_DEFORMER": (
        "canonical domain API: AutoFace#generateDeformers(AutoFaceDeformerRequest); "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "AUTO_MOVE_FACE_DEFORMER": (
        "canonical domain API: AutoFace#generateMotion(AutoFaceMotionRequest); "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "BAKE_MOTION_SYNC": (
        "canonical domain API: CubismModel#bakeMotionSync(MotionSyncSettings.BakeRequest); "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "BAKE_PHYSICS": (
        "canonical domain API: CubismModel#bakePhysics(PhysicsSettings.PhysicsBakeRequest); "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "EXPORT_SCENE_AS_ANIMATED_GIF": (
        "canonical domain API: EditorFileCommand#EXPORT_ANIMATED_GIF with EditorAnimatedGifExportOptions; "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "EXPORT_SCENE_AS_PNG": (
        "canonical domain API: EditorFileCommand#EXPORT_PNG_SEQUENCE with EditorPngSequenceExportOptions; "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "EXPORT_SCENE_AS_VIDEO": (
        "canonical domain API: EditorFileCommand#EXPORT_VIDEO with EditorVideoExportOptions; "
        "top-menu parameterized dispatch remains fail-closed"
    ),
    "PARAM_CTRL_CALC_ORDER_SETTING_DIALOG": (
        "canonical domain API: ParameterControllers#{calculationOrder,setCalculationOrder} on Cubism 5.2.00-5.3.05; "
        "top-menu parameterized dispatch remains fail-closed"
    ),
}

BLOCKED_REASONS: dict[str, str] = {
    "MODELING_STATISTICS": (
        "fail-closed UNAVAILABLE: statistics singleton appCtrlImpl.ar.e is private with no public accessor; "
        "removed from MCP discovery until a verified host accessor exists"
    ),
}

DEFAULT_UNAVAILABLE_REASON = "static dispatch is not typed parameter or real-host behavior evidence"


class ParameterizedCatalogError(Exception):
    """Raised when catalog inputs are incomplete or inconsistent."""


def version_prefix(version: str) -> str:
    return "v" + version.replace(".", "_")


def load_reviewed_versions(root: Path) -> list[str]:
    try:
        releases = load_releases(root / SOURCE_RELATIVE)
    except (OSError, ValueError) as failure:
        raise ParameterizedCatalogError(f"cannot read reviewed releases: {failure}") from failure
    versions = [release["version"] for release in releases]
    if not versions:
        raise ParameterizedCatalogError("reviewed release table is empty")
    return versions


def load_absent_versions(root: Path, versions: list[str]) -> dict[str, set[str]]:
    path = root / BOUNDARIES
    try:
        document = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as failure:
        raise ParameterizedCatalogError(f"cannot read {path}: {failure}") from failure
    admitted = set(versions)
    absent: dict[str, set[str]] = {}
    for boundary in document.get("boundaries", ()):
        identifier = boundary.get("id", "")
        if not identifier.startswith(BOUNDARY_PREFIX):
            continue
        name = identifier[len(BOUNDARY_PREFIX):]
        recorded = set(boundary.get("absentOn", ()))
        unknown = recorded - admitted
        if unknown:
            raise ParameterizedCatalogError(
                f"{identifier}: absentOn names unreviewed releases {sorted(unknown)}"
            )
        absent[name] = recorded
    return absent


def parse_parameterized_enum(root: Path) -> tuple[list[str], set[str]]:
    path = root / ENUM_PATH
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as failure:
        raise ParameterizedCatalogError(f"cannot read {path}: {failure}") from failure
    body = text[: text.index("private final Set<String>")]
    constants = ENUM_CONSTANT_RE.findall(body)
    if not constants:
        raise ParameterizedCatalogError(f"{path}: no enum constants found")
    match = AVAILABILITY_BLOCK_RE.search(text)
    if match is None:
        raise ParameterizedCatalogError(f"{path}: cannot parse availability() switch")
    verified = set(IDENT_RE.findall(match.group(1)))
    unknown = verified - set(constants)
    if unknown:
        raise ParameterizedCatalogError(f"{path}: unknown verified constants {sorted(unknown)}")
    return constants, verified


def compute_production_status(
    name: str, verified: set[str], versions: list[str], absent: dict[str, set[str]]
) -> str:
    if name not in verified:
        return "UNAVAILABLE"
    supported = [v for v in versions if v not in absent.get(name, set())]
    if not supported:
        raise ParameterizedCatalogError(f"{name}: verified command has no supported versions")
    return f"ENABLED_{supported[0]}_{supported[-1]}"


def read_existing_contract_rows(root: Path) -> dict[str, dict[str, str]]:
    path = root / CONTRACT_TSV
    try:
        content = path.read_text(encoding="utf-8")
    except OSError as failure:
        raise ParameterizedCatalogError(f"cannot read {path}: {failure}") from failure
    reader = csv.DictReader(io.StringIO(content), delimiter="\t")
    rows: dict[str, dict[str, str]] = {}
    for row in reader:
        semantic_id = row.get("semantic_id", "")
        if not semantic_id:
            raise ParameterizedCatalogError(f"{path}: row missing semantic_id")
        rows[semantic_id] = row
    return rows


def resolve_version_cells(
    name: str,
    version: str,
    index: int,
    versions: list[str],
    row: dict[str, str],
    absent: set[str],
) -> list[str]:
    prefix = version_prefix(version)
    handler_col = f"{prefix}_handler"
    if handler_col in row:
        return [row.get(f"{prefix}_{field}", "") for field in VERSION_FIELDS]
    if version in absent:
        return ["UNSUPPORTED", "", "", ""]
    # Carry forward verified static dispatch from the immediately preceding release in the table
    # when a patch release has identical dispatch classes (verified against the archived Cubism JAR).
    for prev_idx in range(index - 1, -1, -1):
        prev_prefix = version_prefix(versions[prev_idx])
        if f"{prev_prefix}_handler" in row:
            prev_vals = [row.get(f"{prev_prefix}_{field}", "") for field in VERSION_FIELDS]
            if prev_vals[0] and prev_vals[0] != "UNSUPPORTED":
                return prev_vals
            break
    return ["UNRESOLVED", "", "", ""]


def format_tsv(header: list[str], rows: list[list[str]]) -> str:
    lines = ["\t".join(header)]
    for row in rows:
        lines.append("\t".join(row))
    return "\n".join(lines) + "\n"


def render(root: Path) -> dict[str, str]:
    versions = load_reviewed_versions(root)
    absent = load_absent_versions(root, versions)
    constants, verified = parse_parameterized_enum(root)
    existing = read_existing_contract_rows(root)

    missing_rows = sorted(set(constants) - set(existing))
    if missing_rows:
        raise ParameterizedCatalogError(
            "existing contract TSV is missing enum constants: " + ", ".join(missing_rows)
        )
    extra_rows = sorted(set(existing) - set(constants))
    if extra_rows:
        raise ParameterizedCatalogError(
            "existing contract TSV contains unknown constants: " + ", ".join(extra_rows)
        )

    version_columns: list[str] = []
    for version in versions:
        prefix = version_prefix(version)
        for field in VERSION_FIELDS:
            version_columns.append(f"{prefix}_{field}")

    contract_header = [
        "semantic_id",
        "native_command",
        *version_columns,
        "delivery_wave",
        "contract_status",
        "production_status",
        "reason",
    ]
    evidence_header = [
        "semantic_id",
        "native_command",
        *version_columns,
        "contract_status",
        "production_status",
        "reason",
    ]

    contract_rows: list[list[str]] = []
    evidence_rows: list[list[str]] = []

    for name in sorted(constants):
        source = existing[name]
        native_command = source.get("native_command", f"CMD_{name}")
        delivery_wave = source.get("delivery_wave", "WAVE_3")
        cmd_absent = absent.get(name, set())

        dispatch_cells: list[str] = []
        for idx, version in enumerate(versions):
            dispatch_cells.extend(resolve_version_cells(name, version, idx, versions, source, cmd_absent))

        contract_status = "TYPED_CONTRACT_VERIFIED" if name in verified else "EVIDENCE_REQUIRED"
        production_status = compute_production_status(name, verified, versions, absent)
        if name in verified:
            reason = VERIFIED_REASONS.get(
                name,
                f"typed request verified across reviewed releases ({production_status})",
            )
        elif name in DOMAIN_SERVICE_REASONS:
            reason = DOMAIN_SERVICE_REASONS[name]
        elif name in BLOCKED_REASONS:
            reason = BLOCKED_REASONS[name]
        else:
            reason = DEFAULT_UNAVAILABLE_REASON

        contract_rows.append(
            [name, native_command, *dispatch_cells, delivery_wave, contract_status, production_status, reason]
        )
        evidence_rows.append(
            [name, native_command, *dispatch_cells, contract_status, production_status, reason]
        )

    return {
        CONTRACT_TSV.as_posix(): format_tsv(contract_header, contract_rows),
        EVIDENCE_TSV.as_posix(): format_tsv(evidence_header, evidence_rows),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument(
        "--check",
        action="store_true",
        help="report stale parameterized catalogs and write nothing",
    )
    args = parser.parse_args(argv)
    root = args.root.resolve()
    try:
        rendered = render(root)
    except ParameterizedCatalogError as failure:
        sys.stderr.write(f"generate_parameterized_catalog: {failure}\n")
        return 1

    stale = [
        relative
        for relative, text in sorted(rendered.items())
        if not (root / relative).is_file() or (root / relative).read_text(encoding="utf-8") != text
    ]
    if args.check:
        if stale:
            sys.stderr.write(
                "parameterized command catalogs are stale; regenerate with "
                "`python3 scripts/generate_parameterized_catalog.py`:\n"
            )
            for relative in stale:
                sys.stderr.write(f"  {relative}\n")
            return 1
        return 0

    for relative in stale:
        path = root / relative
        path.write_bytes(rendered[relative].encode("utf-8"))
    if stale:
        sys.stderr.write(f"wrote {len(stale)} files\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
