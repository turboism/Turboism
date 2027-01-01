#!/usr/bin/env python3
"""Derive the externalized MCP 21-version capability & operation-step matrix.

Reads the single-source-of-truth compatibility and host-table artifacts:
1. ``compatibility/cubism/reviewed-releases.json`` (21 reviewed Cubism Editor releases)
2. ``compatibility/cubism/verification-src/*.json`` (all verification families & capabilityIds)
3. ``compatibility/cubism/version-boundaries.json`` (proven feature-absence boundaries)
4. ``runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes/*.json``
   (host-table/v2 per-version value profiles for OW, Physics, MotionSync, etc.)

Outputs ``plugins/mcp/src/main/resources/META-INF/turboism/mcp-version-matrix.json``
without embedding any obfuscated host class/method names.

Usage:
    derive_mcp_version_matrix.py [repo-root] [--check]
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev.versions import cubism_version_key

FORMAT = "turboism.mcp-version-matrix/v1"
RELEASES_RELATIVE = Path(SOURCE_RELATIVE)
VERIFICATION_SRC_RELATIVE = Path("compatibility/cubism/verification-src")
VERSION_BOUNDARIES_RELATIVE = Path("compatibility/cubism/version-boundaries.json")
TARGET_CLASSES_RELATIVE = Path(
    "runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes"
)
OUTPUT_RELATIVE = Path("plugins/mcp/src/main/resources/META-INF/turboism/mcp-version-matrix.json")


def _matches_version_spec(version: str, spec: str, ordered_versions: list[str]) -> bool:
    idx = ordered_versions.index(version)
    for part in spec.split(","):
        token = part.strip()
        if not token:
            continue
        if ".." in token:
            lo, hi = token.split("..", 1)
            lo_idx = ordered_versions.index(lo) if lo else 0
            hi_idx = ordered_versions.index(hi) if hi else len(ordered_versions) - 1
            if lo_idx <= idx <= hi_idx:
                return True
        elif token == version:
            return True
    return False


def _resolve_host_table_values(
    path: Path, ordered_versions: list[str], *, _visiting: frozenset[Path] = frozenset()
) -> dict[str, dict[str, object]]:
    doc = json.loads(path.read_text(encoding="utf-8"))
    resolved: dict[str, dict[str, object]] = {v: {} for v in ordered_versions}
    includes = doc.get("includes")
    if isinstance(includes, list):
        # Resolve relative to runtime/src/main/resources/dev/turboism/mapping/
        mapping_root = path.parent
        while mapping_root.name != "turboism" and mapping_root.parent != mapping_root:
            mapping_root = mapping_root.parent
        mapping_dir = mapping_root / "mapping"
        next_visiting = _visiting | {path.resolve()}
        for inc in includes:
            if not isinstance(inc, str):
                continue
            inc_path = (mapping_dir / inc).resolve()
            if inc_path in next_visiting or not inc_path.is_file():
                continue
            inc_resolved = _resolve_host_table_values(
                inc_path, ordered_versions, _visiting=next_visiting
            )
            for ver in ordered_versions:
                resolved[ver].update(inc_resolved[ver])
    values = doc.get("values")
    if not isinstance(values, dict):
        return resolved
    default = values.get("default")
    default_map = default if isinstance(default, dict) else {}
    overrides = values.get("overrides")
    override_map = overrides if isinstance(overrides, dict) else {}
    supported_since = doc.get("supportedSince")
    min_idx = (
        ordered_versions.index(supported_since)
        if isinstance(supported_since, str) and supported_since in ordered_versions
        else 0
    )
    for idx, ver in enumerate(ordered_versions):
        if idx < min_idx:
            resolved[ver] = {}
            continue
        row = dict(resolved[ver])
        row.update(default_map)
        for spec, patch in override_map.items():
            if isinstance(patch, dict) and _matches_version_spec(ver, spec, ordered_versions):
                for key, val in patch.items():
                    if val is None:
                        row.pop(key, None)
                    else:
                        row[key] = val
        resolved[ver] = row
    return resolved


def _present(row: dict[str, object], key: str) -> bool:
    val = row.get(key)
    return val is not None and val != "" and val != "false" and val is not False


def _flag_true(row: dict[str, object], key: str) -> bool:
    val = row.get(key)
    return val is True or val == "true"


def _versions_where(
    resolved: dict[str, dict[str, object]],
    ordered_versions: list[str],
    predicate,
) -> list[str]:
    return [v for v in ordered_versions if predicate(resolved[v])]


def _derive_operation_steps(root: Path, ordered_versions: list[str]) -> dict[str, list[str]]:
    """Derive per-operation version steps from target-classes profiles."""
    tc_dir = root / TARGET_CLASSES_RELATIVE
    ow_preview = _resolve_host_table_values(
        tc_dir / "ow-preview-diagnostics.json", ordered_versions
    )
    ow_model_settings = _resolve_host_table_values(
        tc_dir / "ow-model-settings.json", ordered_versions
    )
    physics_viewer = _resolve_host_table_values(tc_dir / "physics-viewer.json", ordered_versions)
    ow_motion = _resolve_host_table_values(tc_dir / "ow-motion.json", ordered_versions)
    ow_expr_pose = _resolve_host_table_values(tc_dir / "ow-expression-pose.json", ordered_versions)
    ow_userdata = _resolve_host_table_values(tc_dir / "ow-userdata.json", ordered_versions)
    motionsync_ow = _resolve_host_table_values(
        tc_dir / "motionsync-presets-ow.json", ordered_versions
    )
    host_symbols_path = root / "runtime/src/main/resources/dev/turboism/mapping/host-symbols.json"
    host_symbols = _resolve_host_table_values(host_symbols_path, ordered_versions)
    tab_since_values = {
        val.strip()
        for row in host_symbols.values()
        if isinstance(val := row.get("modelTabOperations.supportedSince"), str) and val.strip()
    }
    tab_since = min(tab_since_values, key=cubism_version_key) if tab_since_values else "5.3.00"
    tab_since_key = cubism_version_key(tab_since)

    return {
        # host-symbols.json
        "documents.tab_control": [
            v for v in ordered_versions if cubism_version_key(v) >= tab_since_key
        ],
        # ow-preview-diagnostics.json
        "ow.preview.camera_scale_read": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: (
                _flag_true(r, "cameraScaleReadSupported")
                and _present(r, "previewGetCameraScaleMethod")
            ),
        ),
        "ow.preview.camera_scale_write": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "cameraScaleWriteSupported"),
        ),
        "ow.preview.camera_scale_direct_method": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _present(r, "previewSetCameraScaleMethod"),
        ),
        "ow.preview.show_full_model": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: (
                _flag_true(r, "showFullModelSupported")
                and _present(r, "previewShowFullModelMethod")
            ),
        ),
        "ow.preview.center_camera": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "centerCameraSupported"),
        ),
        "ow.preview.clear_mouse_motion": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "clearMouseMotionSupported"),
        ),
        "ow.preview.background_color": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "backgroundColorSupported"),
        ),
        "ow.preview.translucent_background_color": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "translucentBackgroundColorSupported"),
        ),
        "ow.preview.translucent_mode": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "translucentModeSupported"),
        ),
        "ow.preview.set_fps": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "fpsSupported") and _present(r, "previewSetFpsMethod"),
        ),
        "ow.preview.camera_scale_listener": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: (
                _flag_true(r, "cameraScaleListenerSupported")
                and _present(r, "previewSetOnCameraScaleChangedMethod")
            ),
        ),
        "ow.diagnostics.statistics": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: _flag_true(r, "statisticsSupported") and _present(r, "statisticsWidgetClass"),
        ),
        "ow.diagnostics.offscreen_depth": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: (
                _flag_true(r, "offscreenDepthSupported")
                and _present(r, "statisticsGetOffscreenDepthMethod")
                and _present(r, "coreModelGetOffscreenViewsMethod")
            ),
        ),
        "ow.diagnostics.render_order": _versions_where(
            ow_preview,
            ordered_versions,
            lambda r: (
                _flag_true(r, "renderOrderSupported")
                and _present(r, "renderOrderWidgetClass")
                and _present(r, "coreModelGetRenderOrdersMethod")
            ),
        ),
        # ow-model-settings.json
        "ow.model_settings.model": _versions_where(
            ow_model_settings,
            ordered_versions,
            lambda r: _present(r, "modelSettingClass"),
        ),
        "ow.model_settings.physics": _versions_where(
            ow_model_settings,
            ordered_versions,
            lambda r: (
                _present(r, "v1ProjectPhysicsGetter")
                or _present(r, "appProjectPhysicsHolderGetter")
            ),
        ),
        "ow.model_settings.texture_settings": _versions_where(
            ow_model_settings,
            ordered_versions,
            lambda r: (
                _flag_true(r, "textureSettingsSupported")
                and _present(r, "textureSettingWidgetClass")
            ),
        ),
        "ow.model_settings.edge_color_extension": _versions_where(
            ow_model_settings,
            ordered_versions,
            lambda r: (
                _flag_true(r, "edgeColorExtensionSupported")
                and _present(r, "edgeColorHelperClass")
                and _present(r, "edgeColorExtendMethod")
            ),
        ),
        # physics-viewer.json
        "physics.window.fps_apply": _versions_where(
            physics_viewer,
            ordered_versions,
            lambda r: _present(r, "fpsApplyMethod"),
        ),
        # ow-motion.json
        "ow.motion.core": _versions_where(
            ow_motion,
            ordered_versions,
            lambda r: (
                _present(r, "v1ProjectMotionsGetter") or _present(r, "appProjectMotionStoreGetter")
            ),
        ),
        "ow.motion.preview_play": _versions_where(
            ow_motion,
            ordered_versions,
            lambda r: (
                _present(r, "previewWidgetStartMotionMethod")
                or _present(r, "previewControllerStartMotionMethod")
                or _present(r, "motionManagerStopMethod")
            ),
        ),
        "ow.motion.events": _versions_where(
            ow_motion,
            ordered_versions,
            lambda r: (
                _present(r, "previewWidgetHintBoardGetter")
                or _present(r, "motionEntryEventsGetter")
            ),
        ),
        # ow-expression-pose.json
        "ow.expression_pose.core": _versions_where(
            ow_expr_pose,
            ordered_versions,
            lambda r: _present(r, "exprInitMethod") or _present(r, "exprCreateMethod"),
        ),
        "ow.expression_pose.preview_controller_v2": _versions_where(
            ow_expr_pose,
            ordered_versions,
            lambda r: _present(r, "previewControllerSetExpr"),
        ),
        # ow-userdata.json
        "ow.userdata.core": _versions_where(
            ow_userdata,
            ordered_versions,
            lambda r: (
                _present(r, "v1ProjectUserDataGetter")
                or _present(r, "appProjectUserDataHolderGetter")
            ),
        ),
        # motionsync-presets-ow.json
        "motionsync.ow_analyzed_result": _versions_where(
            motionsync_ow,
            ordered_versions,
            lambda r: (
                _flag_true(r, "analyzedResultSupported") and _present(r, "owAnalyzedResultClass")
            ),
        ),
    }


def derive_matrix(root: Path) -> dict[str, Any]:
    """Derive matrix."""
    releases = load_releases(root / RELEASES_RELATIVE)
    ordered_versions = sorted((r["version"] for r in releases), key=cubism_version_key)
    reviewed_set = set(ordered_versions)

    # 1. Load proven version boundaries for cross-check & boundary-backed capabilities.
    boundaries_doc = json.loads((root / VERSION_BOUNDARIES_RELATIVE).read_text(encoding="utf-8"))
    absent_by_id: dict[str, set[str]] = {}
    for entry in boundaries_doc.get("boundaries") or ():
        if isinstance(entry, dict) and isinstance(entry.get("id"), str):
            absent = entry.get("absentOn")
            if isinstance(absent, list):
                absent_by_id[entry["id"]] = {str(v) for v in absent} & reviewed_set

    # 2. Derive capabilityId -> verified versions from all verification-src/*.json families.
    cap_versions: dict[str, set[str]] = {}
    ver_src_dir = root / VERIFICATION_SRC_RELATIVE
    for path in sorted(ver_src_dir.glob("*.json")):
        doc = json.loads(path.read_text(encoding="utf-8"))
        base = doc.get("base") or {}
        if base.get("status") != "VERIFIED_STATIC":
            continue
        rel_versions = set(doc.get("releases") or ()) & reviewed_set
        for cap_id in base.get("capabilityIds") or ():
            if isinstance(cap_id, str) and cap_id.strip():
                cap_versions.setdefault(cap_id, set()).update(rel_versions)

    capabilities: dict[str, list[str]] = {}
    for cap_id in sorted(cap_versions):
        vers = sorted(cap_versions[cap_id], key=cubism_version_key)
        # Ensure consistency with version-boundaries.json (verified and absent are disjoint).
        absent = absent_by_id.get(cap_id, set())
        overlap = set(vers) & absent
        if overlap:
            raise ValueError(
                f"capability {cap_id!r} overlaps version-boundaries absentOn: {sorted(overlap)}"
            )
        capabilities[cap_id] = vers

    # 3. Derive per-operation version steps from target-classes/*.json profiles.
    operation_steps = _derive_operation_steps(root, ordered_versions)

    return {
        "format": FORMAT,
        "schemaVersion": 1,
        "reviewedVersions": ordered_versions,
        "capabilities": capabilities,
        "operationSteps": {k: operation_steps[k] for k in sorted(operation_steps)},
    }


def render_matrix(matrix: dict[str, object]) -> str:
    """Render matrix."""
    return json.dumps(matrix, indent=2, ensure_ascii=False) + "\n"


def check_mcp_version_matrix(root: Path) -> list[str]:
    """Check mcp version matrix."""
    output_path = root / OUTPUT_RELATIVE
    if not output_path.is_file():
        return [
            (
                f"missing derived MCP version matrix: {OUTPUT_RELATIVE.as_posix()} "
                "(run scripts/derive_mcp_version_matrix.py)"
            )
        ]
    expected = derive_matrix(root)
    try:
        actual = json.loads(output_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{OUTPUT_RELATIVE.as_posix()}: invalid JSON: {exc}"]
    if actual != expected:
        return [
            (
                f"{OUTPUT_RELATIVE.as_posix()} is out of sync with reviewed-releases, "
                "verification-src, version-boundaries, and target-classes "
                "(run scripts/derive_mcp_version_matrix.py)"
            )
        ]
    return []


def main() -> int:
    """CLI entry point for derive_mcp_version_matrix.py."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=".")
    parser.add_argument(
        "--check",
        action="store_true",
        help="fail if mcp-version-matrix.json differs from the freshly derived matrix",
    )
    args = parser.parse_args()
    root = Path(args.root).resolve()

    if args.check:
        failures = check_mcp_version_matrix(root)
        if failures:
            for f in failures:
                print(f"FAIL: {f}", file=sys.stderr)
            return 1
        print(f"PASS: {OUTPUT_RELATIVE.as_posix()} matches derived 21-version matrix")
        return 0

    matrix = derive_matrix(root)
    output_path = root / OUTPUT_RELATIVE
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(render_matrix(matrix), encoding="utf-8")
    print(
        f"WROTE {OUTPUT_RELATIVE.as_posix()}: "
        f"{len(matrix['reviewedVersions'])} reviewed versions, "
        f"{len(matrix['capabilities'])} capabilities, "
        f"{len(matrix['operationSteps'])} operation steps"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
