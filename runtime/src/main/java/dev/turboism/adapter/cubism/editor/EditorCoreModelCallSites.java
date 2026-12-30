package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared base call sites for model, parameter, and deformer editor host accessors,
 * lazily bound on demand via {@link EditorDynamicCallSiteTable}.
 */
abstract class EditorCoreModelCallSites extends EditorCoreDocumentCallSites {

    EditorCoreModelCallSites(final EditorDynamicCallSiteTable table) {
        super(table);
    }

    VerifiedMethodCallSite modelParameterSet() {
        return table.requireMethod("cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentEditMode() {
        return table.requireMethod("cubism.editor-model.modeling-document.edit-mode");
    }

    VerifiedMethodCallSite modelingDocumentMarkDirty() {
        return table.requireMethod("cubism.editor-model.modeling-document.mark-dirty");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return table.requireMethod("cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return table.requireMethod("cubism.editor-model.morph-target-set.contains-parameter");
    }

    VerifiedMethodCallSite motionSyncSetVerifiedSourcesForSdk() {
        return table.requireMethod("cubism.editor-model.motion-sync-set.verified-sources-for-sdk");
    }

    VerifiedMethodCallSite officialExportDisplayInfoFormat() {
        return table.requireMethod("cubism.editor-model.official-export.display-info-format");
    }

    VerifiedMethodCallSite officialExportExport() {
        return table.requireMethod("cubism.editor-model.official-export.export");
    }

    VerifiedMethodCallSite officialExportExportedModel() {
        return table.requireMethod("cubism.editor-model.official-export.exported-model");
    }

    VerifiedMethodCallSite officialExportExporterSettings() {
        return table.requireMethod("cubism.editor-model.official-export.exporter-settings");
    }

    VerifiedMethodCallSite officialExportMocBytes() {
        return table.requireMethod("cubism.editor-model.official-export.moc-bytes");
    }

    VerifiedMethodCallSite officialExportModelJsonFormat() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-format");
    }

    VerifiedMethodCallSite officialExportModelJsonSetDisplayInfo() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-display-info");
    }

    VerifiedMethodCallSite officialExportModelJsonSetEffectGroups() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-effect-groups");
    }

    VerifiedMethodCallSite officialExportModelJsonSetFormat() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-format");
    }

    VerifiedMethodCallSite officialExportModelJsonSetMoc() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-moc");
    }

    VerifiedMethodCallSite officialExportModelJsonSetMotionSync() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-motion-sync");
    }

    VerifiedMethodCallSite officialExportModelJsonSetPhysics() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-physics");
    }

    VerifiedMethodCallSite officialExportModelJsonSetUserData() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-set-user-data");
    }

    VerifiedMethodCallSite officialExportModelJsonTextures() {
        return table.requireMethod("cubism.editor-model.official-export.model-json-textures");
    }

    VerifiedMethodCallSite officialExportModelViewerSetting() {
        return table.requireMethod("cubism.editor-model.official-export.model-viewer-setting");
    }

    VerifiedMethodCallSite officialExportMotionSyncJsonFormat() {
        return table.requireMethod("cubism.editor-model.official-export.motion-sync-json-format");
    }

    VerifiedMethodCallSite officialExportPhysicsJsonFormat() {
        return table.requireMethod("cubism.editor-model.official-export.physics-json-format");
    }

    VerifiedMethodCallSite officialExportPhysicsSettingsSet() {
        return table.requireMethod("cubism.editor-model.official-export.physics-settings-set");
    }

    VerifiedMethodCallSite officialExportPhysicsVerifiedSet() {
        return table.requireMethod("cubism.editor-model.official-export.physics-verified-set");
    }

    VerifiedMethodCallSite officialExportSetExtendEdge() {
        return table.requireMethod("cubism.editor-model.official-export.set-extend-edge");
    }

    VerifiedMethodCallSite officialExportSetFormat() {
        return table.requireMethod("cubism.editor-model.official-export.set-format");
    }

    VerifiedMethodCallSite officialExportSetInvisibleAlias() {
        return table.requireMethod("cubism.editor-model.official-export.set-invisible-alias");
    }

    VerifiedMethodCallSite officialExportSetInvisibleMesh() {
        return table.requireMethod("cubism.editor-model.official-export.set-invisible-mesh");
    }

    VerifiedMethodCallSite officialExportSetInvisiblePart() {
        return table.requireMethod("cubism.editor-model.official-export.set-invisible-part");
    }

    VerifiedMethodCallSite officialExportSetOriginX() {
        return table.requireMethod("cubism.editor-model.official-export.set-origin-x");
    }

    VerifiedMethodCallSite officialExportSetOriginY() {
        return table.requireMethod("cubism.editor-model.official-export.set-origin-y");
    }

    VerifiedMethodCallSite officialExportSetPixelsPerUnit() {
        return table.requireMethod("cubism.editor-model.official-export.set-pixels-per-unit");
    }

    VerifiedMethodCallSite officialExportSetSketchPart() {
        return table.requireMethod("cubism.editor-model.official-export.set-sketch-part");
    }

    VerifiedMethodCallSite officialExportTextureImages() {
        return table.requireMethod("cubism.editor-model.official-export.texture-images");
    }

    VerifiedMethodCallSite officialExportTrackCursorGuid() {
        return table.requireMethod("cubism.editor-model.official-export.track-cursor-guid");
    }

    VerifiedMethodCallSite officialExportTrackCursorSettings() {
        return table.requireMethod("cubism.editor-model.official-export.track-cursor-settings");
    }

    VerifiedMethodCallSite officialExportTrackCursorValue() {
        return table.requireMethod("cubism.editor-model.official-export.track-cursor-value");
    }

    VerifiedMethodCallSite officialExportTrackCursorWeight() {
        return table.requireMethod("cubism.editor-model.official-export.track-cursor-weight");
    }

    VerifiedMethodCallSite officialExportUserDataJsonFormat() {
        return table.requireMethod("cubism.editor-model.official-export.user-data-json-format");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLabelColor() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.label-color");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return table.requireMethod("cubism.editor-model.parameter-group.children");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return table.requireMethod("cubism.editor-model.parameter-group.id");
    }

    VerifiedMethodCallSite parameterGroupLabelColor() {
        return table.requireMethod("cubism.editor-model.parameter-group.label-color");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return table.requireMethod("cubism.editor-model.parameter-operation.refresh");
    }

    VerifiedMethodCallSite parameterOperationSetValue() {
        return table.requireMethod("cubism.editor-model.parameter-operation.set-value");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return table.requireMethod("cubism.editor-model.parameter-palette-view.operation");
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return table.requireMethod("cubism.editor-model.parameter-palette.view");
    }

    VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.rebuild-keep-value");
    }

    VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.update-definition");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return table.requireMethod("cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return table.requireMethod("cubism.editor-model.parameter-source.combined");
    }

    VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return table.requireMethod("cubism.editor-model.parameter-source.decimal-places");
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return table.requireMethod("cubism.editor-model.parameter-source.default");
    }

    VerifiedMethodCallSite parameterSourceDescription() {
        return table.requireMethod("cubism.editor-model.parameter-source.description");
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-source.guid");
    }

    VerifiedMethodCallSite parameterSourceInterpolationEpsilon() {
        return table.requireMethod("cubism.editor-model.parameter-source.interpolation-epsilon");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return table.requireMethod("cubism.editor-model.parameter-source.maximum");
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return table.requireMethod("cubism.editor-model.parameter-source.minimum");
    }

    VerifiedMethodCallSite parameterSourceModelSource() {
        return table.requireMethod("cubism.editor-model.parameter-source.model-source");
    }

    VerifiedMethodCallSite parameterSourceMorphTarget() {
        return table.requireMethod("cubism.editor-model.parameter-source.morph-target");
    }

    VerifiedMethodCallSite parameterSourceName() {
        return table.requireMethod("cubism.editor-model.parameter-source.name");
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return table.requireMethod("cubism.editor-model.parameter-source.repeat");
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return table.requireMethod("cubism.editor-model.parameter-source.snap-epsilon");
    }

    VerifiedMethodCallSite parameterId() {
        return table.requireMethod("cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite parameterSource() {
        return table.requireMethod("cubism.editor-model.parameter.source");
    }

    VerifiedMethodCallSite parameterValue() {
        return table.requireMethod("cubism.editor-model.parameter.value");
    }

    VerifiedMethodCallSite partIdValue() {
        return table.requireMethod("cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceId() {
        return table.requireMethod("cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite partSourceLocalName() {
        return table.requireMethod("cubism.editor-model.part-source.local-name");
    }

    VerifiedMethodCallSite partSourceParent() {
        return table.requireMethod("cubism.editor-model.part-source.parent");
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return table.requireMethod("cubism.editor-model.part-source.use-offscreen");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetGravity() {
        return table.requireMethod("cubism.editor-model.physics-settings-source-set.gravity");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetSettingFps() {
        return table.requireMethod("cubism.editor-model.physics-settings-source-set.setting-fps");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetSources() {
        return table.requireMethod("cubism.editor-model.physics-settings-source-set.sources");
    }

    VerifiedMethodCallSite physicsSettingsSourceSetWind() {
        return table.requireMethod("cubism.editor-model.physics-settings-source-set.wind");
    }

    VerifiedMethodCallSite physicsSettingsSourceId() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.id");
    }

    VerifiedMethodCallSite physicsSettingsSourceInputs() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.inputs");
    }

    VerifiedMethodCallSite physicsSettingsSourceName() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.name");
    }

    VerifiedMethodCallSite physicsSettingsSourceOutputs() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.outputs");
    }

    VerifiedMethodCallSite physicsSettingsSourceTotalAngle() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.total-angle");
    }

    VerifiedMethodCallSite physicsSettingsSourceVertices() {
        return table.requireMethod("cubism.editor-model.physics-settings-source.vertices");
    }

    VerifiedMethodCallSite pointX() {
        return table.requireMethod("cubism.editor-model.point.x");
    }

    VerifiedMethodCallSite pointY() {
        return table.requireMethod("cubism.editor-model.point.y");
    }

    VerifiedMethodCallSite projectChildren() {
        return table.requireMethod("cubism.editor-model.project.children");
    }

    VerifiedMethodCallSite resourceFileSrcFile() {
        return table.requireMethod("cubism.editor-model.resource-file.src-file");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return table.requireMethod("cubism.editor-model.scene-source.root-track");
    }
}
