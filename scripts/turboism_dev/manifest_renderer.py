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

__all__ = [
    "ManifestRenderError",
    "RECORD_FILE_RE",
    "SLICE_CATALOG_FORMAT",
    "SLICE_CATALOG_RELPATH",
    "VALID_HOOK_CONTRACT_KINDS",
    "VERIFICATION_PACKAGE_DIR",
    "manifest_relpath",
    "render_manifest",
    "render_slice_catalog",
]


def render_manifest(family: dict[str, Any], records: dict[str, dict[str, Any]]) -> str:
    """Dispatch a family's declarative ``manifest`` block to the appropriate renderer."""
    spec = family.get("manifest")
    if not isinstance(spec, dict):
        raise ManifestRenderError(f"{family.get('path', '<family>')}: missing 'manifest' object")
    style = _require_str(spec, "style", family.get("path", "manifest"))
    if style == "record":
        return _render_record_manifest(family, spec, records)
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
    raise ManifestRenderError(
        f"{family.get('path', '<family>')}: unsupported manifest style {style!r}"
    )
