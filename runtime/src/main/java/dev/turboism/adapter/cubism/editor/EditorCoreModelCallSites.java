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
        return shared.modelParameterSet();
    }

    VerifiedMethodCallSite modelingDocumentEditMode() {
        return table.requireMethod("cubism.editor-model.modeling-document.edit-mode");
    }

    VerifiedMethodCallSite modelingDocumentMarkDirty() {
        return table.requireMethod("cubism.editor-model.modeling-document.mark-dirty");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return shared.modelingDocumentModelSource();
    }

    VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return shared.morphTargetSetContainsParameter();
    }

    VerifiedMethodCallSite motionSyncSetVerifiedSourcesForSdk() {
        return table.requireMethod("cubism.editor-model.motion-sync-set.verified-sources-for-sdk");
    }

    VerifiedMethodCallSite officialExportDialogDataGetExportType() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-get-export-type");
    }

    VerifiedMethodCallSite officialExportDialogDataGetNizimaModelName() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-get-nizima-model-name");
    }

    VerifiedMethodCallSite officialExportDialogDataGetNizimaPreviewTextureScale() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-get-nizima-preview-texture-scale");
    }

    VerifiedMethodCallSite officialExportDialogDataSetExportType() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-set-export-type");
    }

    VerifiedMethodCallSite officialExportDialogDataSetNizimaModelName() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-set-nizima-model-name");
    }

    VerifiedMethodCallSite officialExportDialogDataSetNizimaPreviewTextureScale() {
        return table.requireMethod("cubism.editor-model.official-export.dialog-data-set-nizima-preview-texture-scale");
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

    VerifiedMethodCallSite officialExportModelSourceDocument() {
        return table.requireMethod("cubism.editor-model.official-export.model-source-document");
    }

    VerifiedMethodCallSite officialExportModelViewerSetting() {
        return table.requireMethod("cubism.editor-model.official-export.model-viewer-setting");
    }

    VerifiedMethodCallSite officialExportModelingDocumentFile() {
        return table.requireMethod("cubism.editor-model.official-export.modeling-document-file");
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
        return shared.parameterControllableSourceExtensions();
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return shared.parameterControllableSourceGuid();
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return shared.parameterControllableSourceId();
    }

    VerifiedMethodCallSite parameterControllableSourceLabelColor() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.label-color");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return shared.parameterControllableSourceLocked();
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return shared.parameterControllableKeyformGrid();
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return shared.parameterControllableMorphTargetSet();
    }

    VerifiedMethodCallSite parameterGroupChildren() {
        return shared.parameterGroupChildren();
    }

    VerifiedMethodCallSite parameterGroupId() {
        return shared.parameterGroupId();
    }

    VerifiedMethodCallSite parameterGroupLabelColor() {
        return table.requireMethod("cubism.editor-model.parameter-group.label-color");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return shared.parameterOperationRefresh();
    }

    VerifiedMethodCallSite parameterOperationSetValue() {
        return table.requireMethod("cubism.editor-model.parameter-operation.set-value");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return shared.parameterPaletteViewOperation();
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return shared.parameterPaletteView();
    }

    VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return shared.parameterPropertyEditorRebuildKeepValue();
    }

    VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return shared.parameterPropertyEditorUpdateDefinition();
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return shared.parameterSetParameters();
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return shared.parameterSourceCombined();
    }

    VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return shared.parameterSourceDecimalPlaces();
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return shared.parameterSourceDefault();
    }

    VerifiedMethodCallSite parameterSourceDescription() {
        return shared.parameterSourceDescription();
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return shared.parameterSourceGuid();
    }

    VerifiedMethodCallSite parameterSourceInterpolationEpsilon() {
        return table.requireMethod("cubism.editor-model.parameter-source.interpolation-epsilon");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return shared.parameterSourceMaximum();
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return shared.parameterSourceMinimum();
    }

    VerifiedMethodCallSite parameterSourceModelSource() {
        return shared.parameterSourceModelSource();
    }

    VerifiedMethodCallSite parameterSourceMorphTarget() {
        return shared.parameterSourceMorphTarget();
    }

    VerifiedMethodCallSite parameterSourceName() {
        return shared.parameterSourceName();
    }

    VerifiedMethodCallSite parameterSourceRepeat() {
        return shared.parameterSourceRepeat();
    }

    VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return shared.parameterSourceSnapEpsilon();
    }

    VerifiedMethodCallSite parameterId() {
        return shared.parameterId();
    }

    VerifiedMethodCallSite parameterSource() {
        return shared.parameterSource();
    }

    VerifiedMethodCallSite parameterValue() {
        return shared.parameterValue();
    }

    VerifiedMethodCallSite partIdValue() {
        return shared.partIdValue();
    }

    VerifiedMethodCallSite partSourceId() {
        return shared.partSourceId();
    }

    VerifiedMethodCallSite partSourceLocalName() {
        return table.requireMethod("cubism.editor-model.part-source.local-name");
    }

    VerifiedMethodCallSite partSourceParent() {
        return shared.partSourceParent();
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return shared.partSourceUseOffscreen();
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
