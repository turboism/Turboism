"""R4 host-validation task version derivation and manifest checks."""

from __future__ import annotations

import json
import sys
from pathlib import Path

from materialize_verification_records import render_records
from reviewed_releases.common import (
    HOST_TASKS,
    ROOT,
    admitted_versions,
    compact_to_dotted,
    facade_attr,
    parse_dotted,
)
from reviewed_releases.r2_monotonicity import r2_TARGET_CLASSES_DIR
from reviewed_releases.r3_literals import (
    r3_LITERAL_EXCEPTIONS,
    r3_load_literal_exceptions,
    r3_sort_versions,
    wrapper_versions,
)
from turboism_dev import class_pins
from turboism_dev.json_io import dump_json, read_json
from turboism_dev.paths import COMPATIBILITY_MATRIX
from turboism_dev.versions import dotted_to_compact

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "preview"))
from host_validation_static_gates import TASK_REQUIRED_CAPABILITIES

r4_ROOT = ROOT
# Generated build product: the Gradle generate task must run before this gate.
r4_MATRIX_PATH = COMPATIBILITY_MATRIX
r4_MANIFEST_PATH = HOST_TASKS

# Task -> explicit capability dependencies when taskGroupAliases/taskPluginAliases
# either do not cover the task or name a broader documentation group.
r4_TASK_EXPLICIT_CAPABILITIES: dict[str, tuple[str, ...]] = {
    "atlas-folders": (
        "cubism.texture-atlas.layout.write",
        "cubism.editor-model.read",
        "cubism.editor-model.write",
        "cubism.editor-model.texture.read",
    ),
    "atlas-image": ("cubism.texture-atlas.data-model-hook",),
    # The probe reads and restores ArtMesh geometry, reads texture pixels for the Alpha IoU,
    # and drives native Undo/Redo around one custom run.
    "automesh": (
        "cubism.editor-model.read",
        "cubism.editor-model.write",
        "cubism.editor-model.texture.read",
        "cubism.editor-history.read",
        "cubism.editor-history.move",
    ),
    "backup-interactive": (
        "cubism.autobackup.backup",
        "cubism.autobackup.settings",
    ),
    "bounding-box-overlay": (
        "cubism.editor-ui.bounding-box-overlay-button",
        "cubism.editor-model.read",
    ),
    "boundingbox-warp-mirror": (
        "cubism.editor-model.warp-mirror",
        "cubism.editor-ui.bounding-box-overlay-button",
    ),
    "cubism5-art-path": (
        "cubism.editor-model.art-path-inspector.write",
        "cubism.editor-model.art-path.authoring.write",
        "cubism.editor-model.art-path.parameter-bindings.write",
        "cubism.editor-model.art-path.parameter-interpolation.write",
    ),
    "dialog-automation": ("cubism.editor-model.read",),
    "edit-protocol": (
        "cubism.integration.edit-api-bridge.dispatch",
        "cubism.integration.external-app-settings.edit-toggle",
    ),
    "external-psd-edit": (
        "cubism.editor-model.psd.raw-image.export",
        "cubism.editor-model.psd.raw-image.replace",
        "cubism.editor-model.psd.snapshot.read",
    ),
    "external-psd-fixture-preparation": (
        "cubism.editor-model.psd.raw-image.export",
        "cubism.editor-model.psd.raw-image.replace",
        "cubism.editor-model.psd.snapshot.read",
    ),
    "host-locale": ("cubism.editor-model.read",),
    "mcp": (
        "cubism.editor-model.read",
        "cubism.editor-model.write",
        "cubism.editor-history.read",
        "cubism.editor-history.move",
        "cubism.workspace.control",
    ),
    "deformer-rename": (
        "cubism.editor-model.read",
        "cubism.editor-model.write",
        "ui.status.notify",
    ),
    "mesh-edit": ("cubism.mesh-tool.session",),
    "model-import-3d": (
        "cubism.editor-model.object-hierarchy.art-mesh.create",
        "cubism.editor-model.art-mesh.write",
        "cubism.editor-model.art-mesh.parameter-bindings.write",
        "cubism.editor-model.texture.register-bind",
        "cubism.editor-model.render.read",
    ),
    "model-import-3d-user-entry": (
        "cubism.editor-model.object-hierarchy.art-mesh.create",
        "cubism.editor-model.art-mesh.write",
    ),
    "official-core": ("cubism.core.owned-moc.read",),
    "official-viewer": ("cubism.core.owned-moc.read",),
    "plugin-management-chooser": ("cubism.editor-model.read",),
    "resource": ("turboism.performance.stats.read",),
    "semantic-history": (
        "cubism.editor-history.move",
        "cubism.editor-history.read",
        "cubism.editor-history.semantic-read",
    ),
    "semantic-history-native-ui": (
        "cubism.editor-history.move",
        "cubism.editor-history.read",
        "cubism.editor-history.semantic-read",
    ),
    "semantic-history-primary": (
        "cubism.editor-history.move",
        "cubism.editor-history.read",
        "cubism.editor-history.semantic-read",
    ),
    "separate-save-path": ("cubism.project.read",),
    "session-standard": (
        "cubism.editor-model.texture.read",
        "cubism.editor-model.psd.raw-image.export",
        "ui.status.notify",
        "cubism.editor-model.art-mesh-clip-mask.read",
        "cubism.project.read",
        "cubism.core.owned-moc.read",
    ),
    "settings-page": ("ui.status.notify",),
    "theme": (
        "cubism.editor-model.native-control-appearance.read",
        "cubism.editor-model.native-control-appearance.write",
    ),
    "update-check": (
        "cubism.startup.suppression",
        "ui.canvas.hint",
    ),
    "warp-deformer-alt-symmetry": ("cubism.editor-model.warp-mirror",),
}

# Task -> optimization/hook target-class table in compatibility-matrix.json.
r4_TASK_TARGET_CLASSES: dict[str, tuple[str, ...]] = {
    "boundingbox-warp-mirror": ("warp-alt-mirror",),
    "float-array": ("float-array-parse",),
    "image-archive": ("image-archive-reuse",),
    "incremental-update": ("incremental-update",),
    "mesh-edit": ("mesh-mirror",),
    "model-import-3d-user-entry": ("mesh-interpolation",),
    "model-update-skip": ("model-update-skip",),
    "startup-suppression": ("startup-suppression",),
    "texture-upload": ("texture-upload-preparation",),
    "warp-deformer-alt-symmetry": ("warp-alt-mirror",),
    "warp-position": ("warp-position-projection",),
}


def r4_derive_all_task_versions(
    root: Path = r4_ROOT,
) -> tuple[dict[str, list[str]], list[str]]:
    """Return ({task_name: [compact_versions, ...]}, problems)."""
    problems: list[str] = []
    matrix_rel = facade_attr("r4_MATRIX_PATH", r4_MATRIX_PATH)
    manifest_rel = facade_attr("r4_MANIFEST_PATH", r4_MANIFEST_PATH)
    explicit_caps = facade_attr("r4_TASK_EXPLICIT_CAPABILITIES", r4_TASK_EXPLICIT_CAPABILITIES)
    target_classes = facade_attr("r4_TASK_TARGET_CLASSES", r4_TASK_TARGET_CLASSES)
    active_render = facade_attr("render_records", render_records)
    matrix_file = root / matrix_rel
    manifest_file = root / manifest_rel
    try:
        matrix = read_json(matrix_file)
    except (OSError, ValueError) as exc:
        return {}, [
            (
                f"{matrix_rel}: cannot read the generated compatibility matrix: {exc}; "
                "run `python3 scripts/generate_compatibility_matrix.py` first"
            )
        ]
    try:
        manifest = read_json(manifest_file)
    except (OSError, ValueError) as exc:
        return {}, [f"{manifest_rel}: cannot read task manifest: {exc}"]

    reviewed = sorted(admitted_versions(root), key=parse_dotted)
    reviewed_set = set(reviewed)
    cap_admitted: dict[str, set[str]] = {}
    for raw in active_render(root).values():
        record = json.loads(raw)
        if record.get("status") != "VERIFIED_STATIC":
            continue
        for capability in record.get("capabilityIds", []):
            cap_admitted.setdefault(capability, set()).add(record["cubismVersion"])
    group_caps: dict[str, list[str]] = {
        row["id"]: list(row.get("capabilities", [])) for row in matrix.get("capabilityGroups", [])
    }
    plugin_supported: dict[str, set[str]] = {
        row["directory"]: set(row.get("supportedVersions", [])) for row in matrix.get("plugins", [])
    }
    pin_versions: dict[str, set[str]] = {}
    for path in (root / r2_TARGET_CLASSES_DIR).glob("*.json"):
        document = read_json(path)
        pin_versions[path.stem] = (
            set(class_pins.expand(document, reviewed))
            if class_pins.is_compact(document)
            else set(document)
        )
    task_plugin_aliases: dict[str, str] = dict(matrix.get("taskPluginAliases", {}))
    task_group_aliases: dict[str, str] = dict(matrix.get("taskGroupAliases", {}))

    derived: dict[str, list[str]] = {}
    for task_name in sorted(manifest.get("tasks", {})):
        admitted = set(reviewed_set)
        matched_source = False

        for cap in TASK_REQUIRED_CAPABILITIES.get(task_name, ()):
            if cap not in cap_admitted:
                problems.append(
                    f"task {task_name}: required capability {cap!r} missing from {r4_MATRIX_PATH}"
                )
            else:
                admitted &= cap_admitted[cap]
                matched_source = True

        if task_name in explicit_caps:
            for cap in explicit_caps[task_name]:
                if cap not in cap_admitted:
                    problems.append(
                        f"task {task_name}: capability {cap!r} missing from {matrix_rel}"
                    )
                else:
                    admitted &= cap_admitted[cap]
                    matched_source = True
        elif task_name in task_group_aliases:
            group = task_group_aliases[task_name]
            caps = group_caps.get(group, [])
            if not caps:
                problems.append(
                    f"task {task_name}: group {group!r} has no capabilities in {matrix_rel}"
                )
            for cap in caps:
                admitted &= cap_admitted.get(cap, set())
                matched_source = True

        if task_name in task_plugin_aliases:
            plugin_dir = task_plugin_aliases[task_name]
            if plugin_dir not in plugin_supported:
                problems.append(
                    f"task {task_name}: plugin {plugin_dir!r} missing from {matrix_rel}"
                )
            else:
                admitted &= plugin_supported[plugin_dir]
                matched_source = True

        for pin_name in target_classes.get(task_name, ()):
            if pin_name not in pin_versions:
                problems.append(
                    f"task {task_name}: classPin {pin_name!r} missing from {matrix_rel}"
                )
            else:
                admitted &= pin_versions[pin_name]
                matched_source = True

        if not matched_source:
            problems.append(
                f"task {task_name}: no capability, plugin, or classPin mapping declared"
            )

        ordered_dotted = sorted(admitted, key=parse_dotted)
        derived[task_name] = [dotted_to_compact(v) for v in ordered_dotted]

    return derived, problems


_ORIGINAL_RENDER_RECORDS = render_records
_R4_ROOT_DERIVED_CACHE: tuple[dict[str, list[str]], list[str]] | None = None


def r4_derive_task_versions(task_name: str, root: Path = r4_ROOT) -> tuple[str, ...]:
    """Return the derived compact version tuple for ``task_name``."""
    global _R4_ROOT_DERIVED_CACHE
    is_default = (
        facade_attr("render_records", render_records) is _ORIGINAL_RENDER_RECORDS
        and facade_attr("r4_MATRIX_PATH", r4_MATRIX_PATH) == r4_MATRIX_PATH
        and facade_attr("r4_MANIFEST_PATH", r4_MANIFEST_PATH) == r4_MANIFEST_PATH
        and facade_attr("r4_TASK_EXPLICIT_CAPABILITIES", r4_TASK_EXPLICIT_CAPABILITIES)
        is r4_TASK_EXPLICIT_CAPABILITIES
        and facade_attr("r4_TASK_TARGET_CLASSES", r4_TASK_TARGET_CLASSES) is r4_TASK_TARGET_CLASSES
    )
    if root == r4_ROOT and is_default:
        if _R4_ROOT_DERIVED_CACHE is None:
            _R4_ROOT_DERIVED_CACHE = r4_derive_all_task_versions(root)
        derived, problems = _R4_ROOT_DERIVED_CACHE
    else:
        derived, problems = r4_derive_all_task_versions(root)
    if problems:
        raise RuntimeError("; ".join(problems))
    return tuple(derived[task_name])


def r4_check(root: Path = r4_ROOT) -> list[str]:
    """Verify host-validation task versions and wrappers match R4 derived admitted versions."""
    failures: list[str] = []
    derived, problems = r4_derive_all_task_versions(root)
    failures.extend(problems)

    manifest_rel = facade_attr("r4_MANIFEST_PATH", r4_MANIFEST_PATH)
    manifest_file = root / manifest_rel
    try:
        manifest = read_json(manifest_file)
    except (OSError, ValueError) as exc:
        return [f"{manifest_rel}: cannot read task manifest: {exc}"]

    registry_entries: dict[tuple[str, str], dict] = {}
    if (root / r3_LITERAL_EXCEPTIONS).is_file():
        entries, reg_problems = r3_load_literal_exceptions(root)
        failures.extend(reg_problems)
        for entry in entries:
            registry_entries[(entry["kind"], entry["path"])] = entry

    for task_name, task_data in sorted(manifest.get("tasks", {}).items()):
        actual = list(task_data.get("versions", []))
        expected = derived.get(task_name, [])
        if actual != expected:
            reg_key = ("file", f"{r4_MANIFEST_PATH.as_posix()}#{task_name}")
            reg_entry = registry_entries.get(reg_key)
            expected_dotted = [compact_to_dotted(v) for v in actual]
            if reg_entry is None or reg_entry.get("versions") != expected_dotted:
                failures.append(
                    f"{r4_MANIFEST_PATH}: task {task_name!r} versions {actual} != "
                    f"derived admitted versions {expected}"
                )

    admitted = admitted_versions(root)
    for relative, found in wrapper_versions(root, admitted):
        if found:
            sorted_found = r3_sort_versions(found)
            reg_entry = registry_entries.get(("file", relative))
            if reg_entry is None or reg_entry.get("versions") != sorted_found:
                failures.append(
                    f"unregistered wrapper version enumeration at {relative}: "
                    f"{','.join(sorted_found)}; use host-validation-env.sh "
                    f"manifest helpers or document an evidence-backed exception in "
                    f"{r3_LITERAL_EXCEPTIONS}"
                )

    return failures


def r4_update(root: Path = r4_ROOT) -> int:
    """Rewrite ``host-validation-tasks.json`` with R4 derived task versions."""
    derived, problems = r4_derive_all_task_versions(root)
    if problems:
        for problem in problems:
            print(f"FAIL: {problem}", file=sys.stderr)
        return 2
    manifest_file = root / r4_MANIFEST_PATH
    manifest = read_json(manifest_file)
    for task_name, task_data in manifest.get("tasks", {}).items():
        if task_name in derived:
            task_data["versions"] = derived[task_name]
    manifest_file.write_text(
        dump_json(manifest, indent=2, ensure_ascii=False),
        encoding="utf-8",
    )
    print(f"updated {r4_MANIFEST_PATH} with {len(derived)} derived task(s)")
    return 0
