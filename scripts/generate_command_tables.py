#!/usr/bin/env python3
"""Render the SDK command enums' reviewed-version tables from verified evidence.

The SDK enums ``EditorCommand``, ``EditorParameterizedCommand`` and
``EditorFileCommand`` are the admission authority
``VerifiedEditorCommandAdapter`` consults, so a hand-written version set in
those files is a second copy of reviewed-release knowledge. This generator
renders every set from data that already gates a host:

- ``compatibility/cubism/reviewed-releases.json`` — the reviewed release list.
  Every rendered set is a subset of it, and the newest release is never named
  literally.
- ``compatibility/cubism/version-boundaries.json`` — the artifact-verified
  feature-presence table. A ``command:<CONSTANT>`` entry lists the releases
  whose jar lacks the native command id, so a menu command is admitted on
  every reviewed release except the recorded absences. Validation proves the
  absence against the reviewed jar before the entry lands, so the generator
  never re-judges host evidence.
- ``compatibility/cubism/verification-src/editor-file-commands.json`` — the
  file-command selector records. A typed file command is admitted only on the
  releases whose record resolves every selector the runtime replays for it.
  The remaining file commands have no runtime operation and stay unadvertised.

The enum names, their order, their comments and their non-version arguments
stay hand-written. Only the version-set argument is generated, so an author
adds a constant as usual and the generator refuses to run until the evidence
covers it.

Usage:
  generate_command_tables.py [--root REPO]
      Rewrite the enum version sets in place (developer regeneration).
  generate_command_tables.py --check [--root REPO]
      Report every stale or unrenderable version set; write nothing.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

from materialize_verification_records import expand_ranges
from preview.reviewed_host_artifacts import SOURCE_RELATIVE, load_releases
from turboism_dev.json_io import read_json as _read_json

_SCRIPTS_DIR = Path(__file__).resolve().parent
if str(_SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPTS_DIR))

_ROOT_CANDIDATE = next(
    (
        p
        for p in Path(__file__).resolve().parents
        if (p / "gradle/common-java.gradle.kts").is_file()
        or ((p / "settings.gradle.kts").is_file() and (p / "scripts").is_dir())
    ),
    None,
)
if _ROOT_CANDIDATE is None:
    raise ValueError(f"no Turboism repository root above {Path(__file__).resolve()}")
ROOT: Path = _ROOT_CANDIDATE
BOUNDARIES = Path("compatibility/cubism/version-boundaries.json")
FILE_COMMAND_RECORD = Path("compatibility/cubism/verification-src/editor-file-commands.json")
MODEL_TEMPLATE_RECORD = Path("compatibility/cubism/verification-src/editor-model-template.json")
FILE_COMMAND_RECORDS = (FILE_COMMAND_RECORD, MODEL_TEMPLATE_RECORD)
ENUM_DIR = Path("sdk/src/main/java/dev/turboism/sdk/cubism/command")

BOUNDARY_PREFIX = "command:"
MENU_ENUMS = ("EditorCommand", "EditorParameterizedCommand")
FILE_COMMAND_ENUM = "EditorFileCommand"
ENUMS = (*MENU_ENUMS, FILE_COMMAND_ENUM)

# Selectors the typed dispatcher replays for one file command. The runtime
# refuses the command when any of them is unresolved, so the admitted releases
# are the intersection of their record spans. Add a row here when a typed
# operation starts replaying a command; an unlisted command stays unadvertised.
FILE_COMMAND_ALIASES = {
    "OPEN": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.file.open-model",
    ),
    "SAVE_AS": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.save-model",
        "cubism.editor-command.file.save-scene",
    ),
    "CSV_IMPORT_MODEL_IDS": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.model.all-objects",
        "cubism.editor-command.file.object.get-id",
        "cubism.editor-command.file.object.get-guid",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.csv.instance",
        "cubism.editor-command.file.csv.object-header",
        "cubism.editor-command.file.csv.type-handlers",
        "cubism.editor-command.file.csv.parse-object-row",
        "cubism.editor-command.file.csv.object-row.guid",
        "cubism.editor-command.file.csv.object-row.type",
        "cubism.editor-command.file.csv.object-row.id",
        "cubism.editor-command.file.csv.object-row.name",
        "cubism.editor-command.file.csv.handler.apply",
        "cubism.editor-command.file.csv.refresh-document",
        "cubism.editor-command.file.model.handler",
        "cubism.editor-command.file.model-handler.id-table",
        "cubism.editor-command.file.id-table.all-ids",
        "cubism.editor-command.file.id-validator.instance",
        "cubism.editor-command.file.id-validator.is-valid",
        "cubism.editor-command.file.modeling-doc.edit-mode",
        "cubism.editor-command.file.scene-edit-mode.is-editing",
        "cubism.editor-command.file.scene-edit-mode.begin-edit",
        "cubism.editor-command.file.scene-edit-mode.end-edit",
        "cubism.editor-command.file.group-undo.undo",
    ),
    "CSV_IMPORT_MODEL_IDS_PARAMETER": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.csv.instance",
        "cubism.editor-command.file.csv.param-header",
        "cubism.editor-command.file.csv.parse-param-row",
        "cubism.editor-command.file.csv.apply-param-group",
        "cubism.editor-command.file.csv.apply-param",
        "cubism.editor-command.file.csv.param-row.guid",
        "cubism.editor-command.file.csv.param-row.type",
        "cubism.editor-command.file.csv.param-row.id",
        "cubism.editor-command.file.csv.param-row.name",
        "cubism.editor-command.file.csv.param-row.min",
        "cubism.editor-command.file.csv.param-row.default",
        "cubism.editor-command.file.csv.param-row.max",
        "cubism.editor-command.file.csv.refresh-document",
        "cubism.editor-command.file.model.handler",
        "cubism.editor-command.file.model-handler.id-table",
        "cubism.editor-command.file.model-handler.remove-param",
        "cubism.editor-command.file.modeling-view.model",
        "cubism.editor-command.file.model.parameter-set",
        "cubism.editor-command.file.id-table.all-ids",
        "cubism.editor-command.file.id-validator.instance",
        "cubism.editor-command.file.id-validator.is-valid",
        "cubism.editor-command.file.param-set.companion",
        "cubism.editor-command.file.param-set.groups",
        "cubism.editor-command.file.param-set.params",
        "cubism.editor-command.file.param-group-guid.companion",
        "cubism.editor-command.file.param-group-guid.root",
        "cubism.editor-command.file.param-group.guid",
        "cubism.editor-command.file.param-group.id",
        "cubism.editor-command.file.param-group.parent-group",
        "cubism.editor-command.file.param-group.handler",
        "cubism.editor-command.file.param-group-handler.remove-group",
        "cubism.editor-command.file.param-group-id.id-string",
        "cubism.editor-command.file.param.guid",
        "cubism.editor-command.file.param.get-id",
        "cubism.editor-command.file.param-id.id-string",
        "cubism.editor-command.file.modeling-doc.edit-mode",
        "cubism.editor-command.file.modeling-doc.complete-pack",
        "cubism.editor-command.file.complete-pack.update-parameter",
        "cubism.editor-command.file.scene-edit-mode.is-editing",
        "cubism.editor-command.file.scene-edit-mode.begin-edit",
        "cubism.editor-command.file.scene-edit-mode.end-edit",
        "cubism.editor-command.file.group-undo.add-edit",
        "cubism.editor-command.file.group-undo.undo",
    ),
    "CSV_EXPORT_MODEL_IDS": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.model.root-part",
        "cubism.editor-command.file.part.children",
        "cubism.editor-command.file.csv.object-header",
        "cubism.editor-command.file.csv.collect-object-rows",
    ),
    "CSV_EXPORT_MODEL_IDS_PARAMETER": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.csv.param-header",
        "cubism.editor-command.file.param-set.companion",
        "cubism.editor-command.file.param-set.groups",
        "cubism.editor-command.file.param-set.params",
        "cubism.editor-command.file.param-group-guid.companion",
        "cubism.editor-command.file.param-group-guid.root",
        "cubism.editor-command.file.param-group.guid",
        "cubism.editor-command.file.param-group.id",
        "cubism.editor-command.file.param-group.name",
        "cubism.editor-command.file.param-group.label-color",
        "cubism.editor-command.file.param-group.visibility-color",
        "cubism.editor-command.file.label-color.type",
        "cubism.editor-command.file.param-group-id.id-string",
        "cubism.editor-command.file.param.guid",
        "cubism.editor-command.file.param.get-id",
        "cubism.editor-command.file.param-id.id-string",
        "cubism.editor-command.file.param.get-name",
        "cubism.editor-command.file.param.parent-group",
        "cubism.editor-command.file.param.get-min",
        "cubism.editor-command.file.param.get-default",
        "cubism.editor-command.file.param.get-max",
        "cubism.editor-command.file.param.is-repeat",
        "cubism.editor-command.file.param.get-description",
    ),
    "IMPORT_SCENE_FROM_ANIMATION": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.serialize.instance",
        "cubism.editor-command.file.serialize.get-xml-from-file",
        "cubism.editor-command.file.serialize.read-xml",
        "cubism.editor-command.file.animation.class",
        "cubism.editor-command.file.animation.scenes",
        "cubism.editor-command.file.import-scene.instance",
        "cubism.editor-command.file.import-scene.rebind-resources",
        "cubism.editor-command.file.copy-param.mode-new-guid",
        "cubism.editor-command.file.copy-param.create",
        "cubism.editor-command.file.copy-param.drive",
        "cubism.editor-command.file.scene-source.deep-copy",
        "cubism.editor-command.file.animation-content.add-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.animation-content.delete-scene",
        "cubism.editor-command.file.animation-content.complete-pack",
        "cubism.editor-command.file.complete-pack.update-manager",
        "cubism.editor-command.file.update-manager.update-scene",
        "cubism.editor-command.file.animation-content.update-last-modified",
        "cubism.editor-command.file.scene-source.scene-name",
        "cubism.editor-command.file.scene-source.guid",
        "cubism.editor-command.file.scene-source.tag",
        "cubism.editor-command.file.scene-source.set-tag",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.scene-doc.edit-mode",
        "cubism.editor-command.file.scene-edit-mode.is-editing",
        "cubism.editor-command.file.scene-edit-mode.begin-edit",
        "cubism.editor-command.file.scene-edit-mode.end-edit",
        "cubism.editor-command.file.group-undo.add-edit",
        "cubism.editor-command.file.undo-factory.instance",
        "cubism.editor-command.file.undo-factory.create",
    ),
    "EXPORT_AS_TEMPLATE": (
        "cubism.editor-model.template.chooser-view.companion",
        "cubism.editor-model.template.chooser-view.local-directory",
    ),
    "EXPORT_EMBEDDED_MODEL": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
    ),
    "EXPORT_MOTION": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.scene-doc.scene-source",
        "cubism.editor-command.file.scene-source.is-export-motion-file",
        "cubism.editor-command.file.scene-source.scene-name",
        "cubism.editor-command.file.scene-source.guid",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.scene.all-tracks",
        "cubism.editor-command.file.track.motion-exportable",
        "cubism.editor-command.file.motion.exporter-create",
        "cubism.editor-command.file.motion.export-json",
    ),
    "IMPORT_MOTION": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.scene.all-tracks",
        "cubism.editor-command.file.scene.movie-info",
        "cubism.editor-command.file.movie-info.set-bezier-restricted",
        "cubism.editor-command.file.track.motion-exportable",
        "cubism.editor-command.file.motion.importer-instance",
        "cubism.editor-command.file.motion.import-result-duration",
        "cubism.editor-command.file.motion.import-result-bezier-restricted",
    ),
    "EXPORT_PHYSICS_SETTINGS": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.physics.settings-set",
        "cubism.editor-command.file.physics.verified-set",
        "cubism.editor-command.file.physics.exporter-create",
        "cubism.editor-command.file.physics.export-json",
    ),
    "MODELING_TEMPLATE": (
        "cubism.editor-model.template.session.class",
        "cubism.editor-model.template.apply-engine.singleton",
        "cubism.editor-model.template.apply-engine.apply",
    ),
    "REPLACE_MODEL": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation.resource-manager",
        "cubism.editor-command.file.resource-manager.get-resource-for",
        "cubism.editor-command.file.resource-manager.root-group",
        "cubism.editor-command.file.resource-manager.update-map",
        "cubism.editor-command.file.resource-group.add",
        "cubism.editor-command.file.scene.all-tracks",
        "cubism.editor-command.file.track.live2d-model",
        "cubism.editor-command.file.track.reset-model",
        "cubism.editor-command.file.track.resource-ref",
        "cubism.editor-command.file.resource.linked-model",
        "cubism.editor-command.file.resource.linked-model-create",
        "cubism.editor-command.file.resource.linked-model-reload",
        "cubism.editor-command.file.resource-ref.reload",
        "cubism.editor-command.file.resource.reload-context-companion",
        "cubism.editor-command.file.resource.reload-context-create",
    ),
    "REPLACE_MODEL_RESOURCE": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation.resource-manager",
        "cubism.editor-command.file.resource-manager.update-map",
        "cubism.editor-command.file.scene.all-tracks",
        "cubism.editor-command.file.track.live2d-model",
        "cubism.editor-command.file.track.resource-ref",
        "cubism.editor-command.file.resource.file-base",
        "cubism.editor-command.file.resource.set-src-file",
        "cubism.editor-command.file.resource-ref.reload",
        "cubism.editor-command.file.resource.linked-model-reload",
        "cubism.editor-command.file.resource.reload-context-companion",
        "cubism.editor-command.file.resource.reload-context-create",
    ),
    "REIMPORT_PSD": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
    ),
    "EXPORT_MODEL_PART_PACKAGE": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.model.all-parts",
        "cubism.editor-command.file.object.get-id",
        "cubism.editor-command.file.part-package.constants-instance",
        "cubism.editor-command.file.part-package.file-extension",
        "cubism.editor-command.file.part-package.format-version",
        "cubism.editor-command.file.part-package.app-current-edit-mode",
        "cubism.editor-command.file.part-package.edit-mode-main",
        "cubism.editor-command.file.part-package.part-source",
        "cubism.editor-command.file.part-package.part-all-descendants",
        "cubism.editor-command.file.part-package.data-companion",
        "cubism.editor-command.file.part-package.companion-export",
        "cubism.editor-command.file.part-package.serializer-instance",
        "cubism.editor-command.file.part-package.serializer-compress-fast",
        "cubism.editor-command.file.part-package.serializer-write-file",
    ),
    "IMPORT_MODEL_PART_PACKAGE": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.modeling-view",
        "cubism.editor-command.canvas.modeling-doc",
        "cubism.editor-command.canvas.model-source",
        "cubism.editor-command.file.model.all-parts",
        "cubism.editor-command.file.model.all-parameters",
        "cubism.editor-command.file.object.get-id",
        "cubism.editor-command.file.param.get-id",
        "cubism.editor-command.file.part-package.constants-instance",
        "cubism.editor-command.file.part-package.file-extension",
        "cubism.editor-command.file.part-package.format-version",
        "cubism.editor-command.file.part-package.app-current-edit-mode",
        "cubism.editor-command.file.part-package.app-reset-texture-input",
        "cubism.editor-command.file.part-package.edit-mode-main",
        "cubism.editor-command.file.part-package.edit-mode-selector",
        "cubism.editor-command.file.part-package.selector-selected-objects",
        "cubism.editor-command.file.part-package.selector-clear",
        "cubism.editor-command.file.part-package.selector-add",
        "cubism.editor-command.file.part-package.part-source",
        "cubism.editor-command.file.part-package.data-class",
        "cubism.editor-command.file.part-package.data-companion",
        "cubism.editor-command.file.part-package.data-copy-objects",
        "cubism.editor-command.file.part-package.data-params-copied",
        "cubism.editor-command.file.part-package.data-target-deformers",
        "cubism.editor-command.file.part-package.data-params-deformers",
        "cubism.editor-command.file.part-package.data-model-images",
        "cubism.editor-command.file.part-package.data-raw-images",
        "cubism.editor-command.file.part-package.data-texture-atlases",
        "cubism.editor-command.file.part-package.data-brushes",
        "cubism.editor-command.file.part-package.companion-import",
        "cubism.editor-command.file.part-package.clipboard-context-create",
        "cubism.editor-command.file.part-package.serializer-instance",
        "cubism.editor-command.file.part-package.serializer-read-file",
        "cubism.editor-command.file.part-package.archive-reader-create",
        "cubism.editor-command.file.part-package.archive-reader-first-by-tag",
        "cubism.editor-command.file.part-package.archive-reader-close",
        "cubism.editor-command.file.part-package.archive-format-instance",
        "cubism.editor-command.file.part-package.archive-format-tag-main-xml",
        "cubism.editor-command.file.part-package.serialize-def-instance",
        "cubism.editor-command.file.part-package.serialize-def-version-key",
    ),
    "EXPORT_VIDEO": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.scene-doc.scene-source",
        "cubism.editor-command.file.scene-source.is-export-motion-file",
        "cubism.editor-command.file.scene-source.scene-name",
        "cubism.editor-command.file.scene-source.guid",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.media.scene-width",
        "cubism.editor-command.file.media.scene-height",
        "cubism.editor-command.file.media.frame-time-create",
        "cubism.editor-command.file.media.frame-time-set",
        "cubism.editor-command.file.media.render-ctx-create",
        "cubism.editor-command.file.media.render-ctx-dispose",
        "cubism.editor-command.file.media.render-ctx-render-frame",
        "cubism.editor-command.file.media.writable-image.buffered-image",
        "cubism.editor-command.file.media.image-unpremultiply.instance",
        "cubism.editor-command.file.media.image-unpremultiply.apply",
        "cubism.editor-command.file.media.writable-image.write-image",
    ),
    "EXPORT_ANIMATED_GIF": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.scene-doc.scene-source",
        "cubism.editor-command.file.scene-source.is-export-motion-file",
        "cubism.editor-command.file.scene-source.scene-name",
        "cubism.editor-command.file.scene-source.guid",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.media.app-ctrl-instance",
        "cubism.editor-command.file.media.scene-width",
        "cubism.editor-command.file.media.scene-height",
        "cubism.editor-command.file.media.canvas-create",
        "cubism.editor-command.file.media.array-list-create",
        "cubism.editor-command.file.media.progress-monitor.default",
        "cubism.editor-command.file.media.export-gif",
    ),
    "EXPORT_PNG_SEQUENCE": (
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.scene-doc.scene-source",
        "cubism.editor-command.file.scene-source.is-export-motion-file",
        "cubism.editor-command.file.scene-source.scene-name",
        "cubism.editor-command.file.scene-source.guid",
        "cubism.editor-command.file.guid.value",
        "cubism.editor-command.file.media.scene-width",
        "cubism.editor-command.file.media.scene-height",
        "cubism.editor-command.file.media.frame-time-create",
        "cubism.editor-command.file.media.frame-time-set",
        "cubism.editor-command.file.media.render-ctx-create",
        "cubism.editor-command.file.media.render-ctx-dispose",
        "cubism.editor-command.file.media.render-ctx-render-frame",
        "cubism.editor-command.file.media.writable-image.buffered-image",
        "cubism.editor-command.file.media.image-unpremultiply.instance",
        "cubism.editor-command.file.media.image-unpremultiply.apply",
        "cubism.editor-command.file.media.writable-image.write-image",
    ),
    "EXPORT_COLLECTED_ANIMATION": (
        "cubism.editor-command.file.app-controller.instance",
        "cubism.editor-command.canvas.current-view-context",
        "cubism.editor-command.canvas.scene-view",
        "cubism.editor-command.canvas.scene-doc",
        "cubism.editor-command.file.scene-document",
        "cubism.editor-command.file.scene-content",
        "cubism.editor-command.file.scene.animation",
        "cubism.editor-command.file.animation.resource-manager",
        "cubism.editor-command.file.animation.save-animation",
        "cubism.editor-command.file.animation.name",
        "cubism.editor-command.file.animation.file",
        "cubism.editor-command.file.resource-manager.ref-list",
        "cubism.editor-command.file.resource-data.ref",
        "cubism.editor-command.file.resource.file-base",
        "cubism.editor-command.file.resource.get-src-file",
        "cubism.editor-command.file.resource.set-src-file",
        "cubism.editor-command.file.resource.linked-guide-images",
        "cubism.editor-command.file.resource.linked-moc3",
        "cubism.editor-command.file.serialize.instance",
        "cubism.editor-command.file.serialize.write-xml",
        "cubism.editor-command.file.serialize.read-xml",
    ),
}

ENTRY = re.compile(r"^ {4}([A-Z][A-Z0-9_]*)\((.+)\)([,;])$", re.M)
SET_TOKEN = re.compile(r"(?:ReviewedVersions\.(?:since|line|between)\([^()]*\)|Set\.of\(\))")
LINE_TOKEN = re.compile(r"^5\.\d{1,2}$")


class CommandTableError(Exception):
    """The command evidence cannot render a fail-closed version table."""


def read_json(path: Path) -> dict:
    """Read json."""
    try:
        return _read_json(path)
    except OSError as failure:
        raise CommandTableError(f"cannot read {path}: {failure}") from failure
    except ValueError as failure:
        raise CommandTableError(f"cannot parse {path}: {failure}") from failure


def reviewed_versions(root: Path) -> list[str]:
    """Handle reviewed versions for root."""
    try:
        releases = load_releases(root / SOURCE_RELATIVE)
    except (OSError, ValueError) as failure:
        raise CommandTableError(f"cannot read the reviewed release table: {failure}") from failure
    versions = [release["version"] for release in releases]
    if not versions:
        raise CommandTableError("the reviewed release table is empty")
    return versions


def absent_versions(root: Path, versions: list[str]) -> dict[str, set[str]]:
    """Constant name -> releases whose jar lacks the native command."""
    document = read_json(root / BOUNDARIES)
    admitted = set(versions)
    absent: dict[str, set[str]] = {}
    for boundary in document.get("boundaries", ()):
        identifier = boundary.get("id", "")
        if not identifier.startswith(BOUNDARY_PREFIX):
            continue
        name = identifier[len(BOUNDARY_PREFIX) :]
        recorded = set(boundary.get("absentOn", ()))
        unknown = recorded - admitted
        if unknown:
            raise CommandTableError(
                f"{identifier}: absentOn names unreviewed releases {sorted(unknown)}"
            )
        if name in absent:
            raise CommandTableError(f"{identifier}: duplicate command boundary")
        absent[name] = recorded
    return absent


def menu_command_sets(
    root: Path, versions: list[str], constants: dict[str, dict[str, str]]
) -> dict[str, dict[str, set[str]]]:
    """Menu command version sets from the recorded command absences."""
    absent = absent_versions(root, versions)
    admitted = set(versions)
    owners: dict[str, str] = {}
    for enum, entries in constants.items():
        for name in entries:
            if name in owners:
                raise CommandTableError(f"{name}: declared by both {owners[name]} and {enum}")
            owners[name] = enum
    stale = sorted(name for name in absent if name not in owners)
    if stale:
        raise CommandTableError(
            "version-boundaries.json declares boundaries for unknown command constants: "
            + ", ".join(stale)
        )
    tables: dict[str, dict[str, set[str]]] = {}
    for enum in MENU_ENUMS:
        tables[enum] = {name: admitted - absent.get(name, set()) for name in constants[enum]}
    return tables


def record_alias_versions(root: Path, versions: list[str]) -> dict[str, set[str]]:
    """Alias -> releases whose file-command or template record resolves it."""
    resolved: dict[str, set[str]] = {}
    for record_path in FILE_COMMAND_RECORDS:
        document = read_json(root / record_path)
        for selector in document.get("selectors", ()):
            alias = selector.get("base", {}).get("alias", "")
            spec = selector.get("versions")
            if not alias or not isinstance(spec, str):
                raise CommandTableError(f"{root / record_path}: selector without alias or versions")
            try:
                span = set(expand_ranges(spec, versions))
            except ValueError as failure:
                raise CommandTableError(
                    f"{alias}: bad record span {spec!r}: {failure}"
                ) from failure
            resolved[alias] = resolved.get(alias, set()).union(span)
    return resolved


def file_command_sets(
    root: Path, versions: list[str], constants: dict[str, dict[str, str]]
) -> dict[str, set[str]]:
    """File command version sets from the selectors the typed dispatcher replays."""
    resolved = record_alias_versions(root, versions)
    missing = sorted(
        alias
        for aliases in FILE_COMMAND_ALIASES.values()
        for alias in aliases
        if alias not in resolved
    )
    if missing:
        raise CommandTableError("the file-command record no longer declares: " + ", ".join(missing))
    unknown = sorted(set(FILE_COMMAND_ALIASES) - set(constants[FILE_COMMAND_ENUM]))
    if unknown:
        raise CommandTableError(
            "FILE_COMMAND_ALIASES names commands the enum does not declare: " + ", ".join(unknown)
        )
    tables: dict[str, set[str]] = {}
    for name in constants[FILE_COMMAND_ENUM]:
        aliases = FILE_COMMAND_ALIASES.get(name, ())
        # A file command without a replayed selector has no typed operation yet, so it
        # advertises nothing instead of a version claim the runtime cannot honour.
        admitted = set(versions) if aliases else set()
        for alias in aliases:
            admitted &= resolved[alias]
        tables[name] = admitted
    return tables


def render_set(selected: set[str], versions: list[str]) -> str:
    """Render one admitted set as a reviewed-range selection."""
    if not selected:
        return "Set.of()"
    order = {version: index for index, version in enumerate(versions)}
    positions = sorted(order[version] for version in selected)
    contiguous = positions == list(range(positions[0], positions[-1] + 1))
    if not contiguous:
        raise CommandTableError(
            "admitted set is not one contiguous reviewed range: "
            + ", ".join(versions[index] for index in positions)
        )
    first, last = versions[positions[0]], versions[positions[-1]]
    if len(positions) == len(versions):
        return f'ReviewedVersions.since("{first}")'
    line = ".".join(first.split(".")[:2])
    in_line = {version for version in versions if version.startswith(line + ".")}
    if LINE_TOKEN.fullmatch(line) and selected == in_line:
        return f'ReviewedVersions.line("{line}")'
    if last == versions[-1]:
        return f'ReviewedVersions.since("{first}")'
    return f'ReviewedVersions.between("{first}", "{last}")'


def enum_constants(path: Path) -> dict[str, str]:
    """Constant name -> the version-set token currently written for it."""
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as failure:
        raise CommandTableError(f"cannot read {path}: {failure}") from failure
    body = text[: text.rindex(";")] if ";" in text else text
    entries: dict[str, str] = {}
    for match in ENTRY.finditer(body):
        name, arguments = match.group(1), match.group(2)
        if name in entries:
            raise CommandTableError(f"{path}: duplicate constant {name}")
        token = SET_TOKEN.search(arguments)
        if token is None:
            raise CommandTableError(f"{path}: {name} has no version-set argument")
        entries[name] = token.group(0)
    return entries


def rewrite(text: str, expected: dict[str, str]) -> str:
    """Replace every version-set argument with its rendered form."""

    def replace(match: re.Match[str]) -> str:
        """Handle replace for match."""
        name, arguments, terminator = match.group(1), match.group(2), match.group(3)
        if name not in expected:
            raise CommandTableError(f"enum entry {name} has no evidence row")
        token = SET_TOKEN.search(arguments)
        if token is None:
            raise CommandTableError(f"{name} has no version-set argument")
        rendered = arguments[: token.start()] + expected[name] + arguments[token.end() :]
        return f"    {name}({rendered}){terminator}"

    return ENTRY.sub(replace, text)


def render(root: Path) -> dict[str, str]:
    """Path -> full file text for every command enum."""
    versions = reviewed_versions(root)
    constants = {enum: enum_constants(root / ENUM_DIR / f"{enum}.java") for enum in ENUMS}
    tables = menu_command_sets(root, versions, constants)
    tables[FILE_COMMAND_ENUM] = file_command_sets(root, versions, constants)
    output: dict[str, str] = {}
    for enum in ENUMS:
        source = root / ENUM_DIR / f"{enum}.java"
        expected = {name: render_set(selected, versions) for name, selected in tables[enum].items()}
        output[(ENUM_DIR / f"{enum}.java").as_posix()] = rewrite(
            source.read_text(encoding="utf-8"), expected
        )
    return output


def main(argv: list[str] | None = None) -> int:
    """CLI entry point for generate_command_tables.py."""
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument(
        "--check", action="store_true", help="report stale version tables and write nothing"
    )
    args = parser.parse_args(argv)
    root = args.root.resolve()
    try:
        rendered = render(root)
    except CommandTableError as failure:
        sys.stderr.write(f"generate_command_tables: {failure}\n")
        return 1
    stale = [
        relative
        for relative, text in sorted(rendered.items())
        if not (root / relative).is_file() or (root / relative).read_text(encoding="utf-8") != text
    ]
    if args.check:
        if stale:
            sys.stderr.write(
                "command version tables are stale; regenerate with "
                "`python3 scripts/generate_command_tables.py`:\n"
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
