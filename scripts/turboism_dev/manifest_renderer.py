"""Template-free Java source renderers for CubismSliceCatalog and verification manifests.

Replaces the 13 version-matrix-rewritten Java templates with data-driven code
generation backed by declarative JSON descriptors and materialized verification
records under ``build/generated/verification/``.
"""

from __future__ import annotations

from typing import Any

from turboism_dev.arm_manifest_renderer import (
    render_arm_manifest as _render_arm_manifest,
)
from turboism_dev.autobackup_manifest_renderer import (
    render_autobackup_manifest as _render_autobackup_manifest,
)
from turboism_dev.bounding_box_manifest_renderer import (
    render_bounding_box_manifest as _render_bounding_box_manifest,
)
from turboism_dev.editor_model_manifest_renderer import (
    render_editor_model_manifest as _render_editor_model_manifest,
)
from turboism_dev.manifest_render_support import (
    RECORD_FILE_RE,
    SLICE_CATALOG_RELPATH,
    VERIFICATION_PACKAGE_DIR,
    ManifestRenderError,
    manifest_relpath,
    manifest_relpaths,
    manifest_specs,
)
from turboism_dev.manifest_render_support import (
    require_str as _require_str,
)
from turboism_dev.protected_export_manifest_renderer import (
    render_protected_export_manifest as _render_protected_export_manifest,
)
from turboism_dev.record_manifest_renderer import (
    render_record_manifest as _render_record_manifest,
)
from turboism_dev.slice_catalog_renderer import (
    SLICE_CATALOG_FORMAT,
    VALID_HOOK_CONTRACT_KINDS,
    render_slice_catalog,
)
from turboism_dev.special_manifest_renderer import (
    render_context_menu_manifest as _render_context_menu_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_core_public_api_manifest as _render_core_public_api_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_dual_resolver_manifest as _render_dual_resolver_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_runtime_scope_manifest as _render_runtime_scope_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_texture_atlas_validation_lane_manifest as _render_texture_atlas_validation_lane_manifest,
)
from turboism_dev.special_manifest_renderer import (
    render_validation_lane_manifest as _render_validation_lane_manifest,
)
from turboism_dev.tiered_manifest_renderer import (
    render_tiered_record_manifest as _render_tiered_record_manifest,
)

__all__ = [
    "ManifestRenderError",
    "RECORD_FILE_RE",
    "SLICE_CATALOG_FORMAT",
    "SLICE_CATALOG_RELPATH",
    "VALID_HOOK_CONTRACT_KINDS",
    "VERIFICATION_PACKAGE_DIR",
    "manifest_relpath",
    "manifest_relpaths",
    "manifest_specs",
    "render_manifest",
    "render_slice_catalog",
]


def render_manifest_spec(
    family: dict[str, Any],
    spec: dict[str, Any],
    records: dict[str, dict[str, Any]],
) -> str:
    """Dispatch a single declarative manifest spec to the appropriate renderer."""
    context = family.get("path", "<family>")
    style = _require_str(spec, "style", context)
    if style == "record":
        return _render_record_manifest(family, spec, records)
    if style == "tiered-record":
        return _render_tiered_record_manifest(family, spec, records)
    if style == "arm":
        return _render_arm_manifest(family, spec, records)
    if style == "autobackup":
        return _render_autobackup_manifest(family, spec, records)
    if style == "bounding-box":
        return _render_bounding_box_manifest(family, spec, records)
    if style == "protected-export":
        return _render_protected_export_manifest(family, spec, records)
    if style == "editor-model":
        return _render_editor_model_manifest(family, spec, records)
    if style == "core-public-api":
        return _render_core_public_api_manifest(family, spec, records)
    if style == "context-menu":
        return _render_context_menu_manifest(spec)
    if style == "dual-resolver":
        return _render_dual_resolver_manifest(spec)
    if style == "runtime-scope":
        return _render_runtime_scope_manifest(family, spec)
    if style == "validation-lane":
        return _render_validation_lane_manifest(family, spec)
    if style == "texture-atlas-validation-lane":
        return _render_texture_atlas_validation_lane_manifest(family, spec)
    raise ManifestRenderError(f"{context}: unsupported manifest style {style!r}")


def render_manifest(
    family: dict[str, Any],
    records: dict[str, dict[str, Any]],
    *,
    relpath: str | None = None,
) -> str:
    """Dispatch a family's declarative ``manifest`` or ``manifests`` block to the renderer."""
    specs_by_path = manifest_relpaths(family)
    if not specs_by_path:
        raise ManifestRenderError(
            f"{family.get('path', '<family>')}: missing 'manifest' or 'manifests' declaration"
        )
    if relpath is not None:
        spec = specs_by_path.get(relpath)
        if spec is None:
            raise ManifestRenderError(
                f"{family.get('path', '<family>')}: no manifest spec declared for {relpath}"
            )
        return render_manifest_spec(family, spec, records)
    if len(specs_by_path) != 1:
        raise ManifestRenderError(
            f"{family.get('path', '<family>')}: multiple manifests declared; pass relpath"
        )
    spec = next(iter(specs_by_path.values()))
    return render_manifest_spec(family, spec, records)
