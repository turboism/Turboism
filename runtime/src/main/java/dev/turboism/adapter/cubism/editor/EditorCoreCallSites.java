package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Lazily bound call sites, field handles, constructors, and class checks for
 * {@link EditorBackedCubismModelAccess} and editor-core support classes.
 */
final class EditorCoreCallSites extends EditorCoreModelCallSites {

    private EditorCoreCallSites(final EditorDynamicCallSiteTable table) {
        super(table);
    }

    static EditorCoreCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorCoreCallSites(new EditorDynamicCallSiteTable(resolver, EditorCoreCallSites.class.getName()));
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return table.requireMethod("cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return table.requireMethod("cubism.editor-model.target-version.number");
    }

    VerifiedMethodCallSite targetVersionValues() {
        return table.requireStaticMethod("cubism.editor-model.target-version.values");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.current-input");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    VerifiedMethodCallSite textureGuid() {
        return table.requireMethod("cubism.editor-model.texture.guid");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return table.requireMethod("cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite trackModelModel() {
        return table.requireMethod("cubism.editor-model.track-model.model");
    }

    VerifiedMethodCallSite trackModelResourceRef() {
        return table.requireMethod("cubism.editor-model.track-model.resource-ref");
    }

    VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return table.requireMethod("cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return table.requireMethod("cubism.editor-model.update-manager.selection-guid-list");
    }

    VerifiedMethodCallSite vector2X() {
        return table.requireMethod("cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return table.requireMethod("cubism.editor-model.vector2.y");
    }

    VerifiedMethodCallSite writableImageCreateReduced() {
        return table.requireMethod("cubism.editor-model.writable-image.create-reduced");
    }

    VerifiedMethodCallSite writableImageFlush() {
        return table.requireMethod("cubism.editor-model.writable-image.flush");
    }

    VerifiedMethodCallSite writableImageJBufferedImage() {
        return table.requireMethod("cubism.editor-model.writable-image.j-buffered-image");
    }

    VerifiedMethodCallSite yureDeformConfigDecayLevel() {
        return table.requireMethod("cubism.editor-model.yure-deform-config.decay-level");
    }

    VerifiedMethodCallSite yureDeformConfigExpandScale() {
        return table.requireMethod("cubism.editor-model.yure-deform-config.expand-scale");
    }

    VerifiedMethodCallSite yureDeformConfigScalePercentX() {
        return table.requireMethod("cubism.editor-model.yure-deform-config.scale-percent-x");
    }

    VerifiedMethodCallSite yureDeformConfigScalePercentY() {
        return table.requireMethod("cubism.editor-model.yure-deform-config.scale-percent-y");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return table.requireMethod("cubism.texture-atlas.model-source.texture-manager");
    }

    VerifiedMethodCallSite textureManagerAtlases() {
        return table.requireMethod("cubism.texture-atlas.texture-manager.atlases");
    }

    VerifiedConstructorCallSite newColorCreate() {
        return table.requireConstructor("cubism.editor-model.color.create");
    }

    VerifiedConstructorCallSite newOfficialExportDisplayInfoCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.display-info-create");
    }

    VerifiedConstructorCallSite newOfficialExportExporterCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.exporter-create");
    }

    VerifiedConstructorCallSite newOfficialExportModelJsonCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.model-json-create");
    }

    VerifiedConstructorCallSite newOfficialExportPhysicsJsonCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.physics-json-create");
    }

    VerifiedConstructorCallSite newOfficialExportSettingsCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.settings-create");
    }

    VerifiedConstructorCallSite newOfficialExportUserDataJsonCreate() {
        return table.requireConstructor("cubism.editor-model.official-export.user-data-json-create");
    }

    VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-refresh-callback.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return table.requireConstructor("cubism.editor-model.simple-undo.create");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionBottomField() {
        return table.requireStaticField("cubism.editor-model.auto-yure-config-root-direction.bottom");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionLeftField() {
        return table.requireStaticField("cubism.editor-model.auto-yure-config-root-direction.left");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionRightField() {
        return table.requireStaticField("cubism.editor-model.auto-yure-config-root-direction.right");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionTopField() {
        return table.requireStaticField("cubism.editor-model.auto-yure-config-root-direction.top");
    }

    VerifiedFieldHandle labelColorTypeBlueField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.blue");
    }

    VerifiedFieldHandle labelColorTypeCustomField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.custom");
    }

    VerifiedFieldHandle labelColorTypeGrayField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.gray");
    }

    VerifiedFieldHandle labelColorTypeGreenField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.green");
    }

    VerifiedFieldHandle labelColorTypeOrangeField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.orange");
    }

    VerifiedFieldHandle labelColorTypePurpleField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.purple");
    }

    VerifiedFieldHandle labelColorTypeRedField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.red");
    }

    VerifiedFieldHandle labelColorTypeUndefinedField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.undefined");
    }

    VerifiedFieldHandle labelColorTypeYellowField() {
        return table.requireStaticField("cubism.editor-model.label-color-type.yellow");
    }

    VerifiedFieldHandle officialExportExportTypeNizimaField() {
        return table.requireStaticField("cubism.editor-model.official-export.export-type-nizima");
    }

    VerifiedFieldHandle officialExportExportTypeSdkField() {
        return table.requireStaticField("cubism.editor-model.official-export.export-type-sdk");
    }

    VerifiedFieldHandle officialExportExportedModelField() {
        return table.requireField("cubism.editor-model.official-export.exported-model");
    }

    VerifiedFieldHandle officialExportFormat300Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-300");
    }

    VerifiedFieldHandle officialExportFormat330Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-330");
    }

    VerifiedFieldHandle officialExportFormat400Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-400");
    }

    VerifiedFieldHandle officialExportFormat420Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-420");
    }

    VerifiedFieldHandle officialExportFormat500Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-500");
    }

    VerifiedFieldHandle officialExportFormat530Field() {
        return table.requireStaticField("cubism.editor-model.official-export.format-530");
    }

    VerifiedFieldHandle officialExportModelJsonFormatV3Field() {
        return table.requireStaticField("cubism.editor-model.official-export.model-json-format-v3");
    }

    VerifiedFieldHandle officialExportMotionSyncJsonInstanceField() {
        return table.requireStaticField("cubism.editor-model.official-export.motion-sync-json-instance");
    }

    VerifiedFieldHandle renderTypeArtPathField() {
        return table.requireStaticField("cubism.editor-model.render-type.art-path");
    }

    VerifiedFieldHandle renderTypeArtPathIllegalField() {
        return table.requireStaticField("cubism.editor-model.render-type.art-path-illegal");
    }

    VerifiedFieldHandle renderTypeNormalField() {
        return table.requireStaticField("cubism.editor-model.render-type.normal");
    }

    VerifiedFieldHandle renderTypeOnionSkinForModelingField() {
        return table.requireStaticField("cubism.editor-model.render-type.onion-skin-for-modeling");
    }

    VerifiedFieldHandle renderTypePsdExportField() {
        return table.requireStaticField("cubism.editor-model.render-type.psd-export");
    }

    VerifiedClassCheck animationFileContentClass() {
        return table.requireClassCheck("cubism.editor-model.animation-file-content.class");
    }

    VerifiedClassCheck animationClass() {
        return table.requireClassCheck("cubism.editor-model.animation.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh-source.class");
    }

    VerifiedClassCheck autoYureConfigExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.auto-yure-config-extension.class");
    }

    VerifiedClassCheck autoYureConfigClass() {
        return table.requireClassCheck("cubism.editor-model.auto-yure-config.class");
    }

    VerifiedClassCheck colorClass() {
        return table.requireClassCheck("cubism.editor-model.color.class");
    }

    VerifiedClassCheck deformerSourceClass() {
        return table.requireClassCheck("cubism.editor-model.deformer-source.class");
    }

    VerifiedClassCheck imageCanvasClass() {
        return table.requireClassCheck("cubism.editor-model.image-canvas.class");
    }

    VerifiedClassCheck labelColorClass() {
        return table.requireClassCheck("cubism.editor-model.label-color.class");
    }

    VerifiedClassCheck modelInfoClass() {
        return table.requireClassCheck("cubism.editor-model.model-info.class");
    }

    VerifiedClassCheck modelInstanceClass() {
        return table.requireClassCheck("cubism.editor-model.model-instance.class");
    }

    VerifiedClassCheck modelSourceClass() {
        return table.requireClassCheck("cubism.editor-model.model-source.class");
    }

    VerifiedClassCheck modelClass() {
        return table.requireClassCheck("cubism.editor-model.model.class");
    }

    VerifiedClassCheck modelingDocumentClass() {
        return table.requireClassCheck("cubism.editor-model.modeling-document.class");
    }

    VerifiedClassCheck parameterControllableClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-controllable.class");
    }

    VerifiedClassCheck parameterGroupClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-group.class");
    }

    VerifiedClassCheck parameterSetClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-set.class");
    }

    VerifiedClassCheck parameterClass() {
        return table.requireClassCheck("cubism.editor-model.parameter.class");
    }

    VerifiedClassCheck partSourceClass() {
        return table.requireClassCheck("cubism.editor-model.part-source.class");
    }

    VerifiedClassCheck physicsSettingsSourceSetClass() {
        return table.requireClassCheck("cubism.editor-model.physics-settings-source-set.class");
    }

    VerifiedClassCheck physicsSettingsSourceClass() {
        return table.requireClassCheck("cubism.editor-model.physics-settings-source.class");
    }

    VerifiedClassCheck pointClass() {
        return table.requireClassCheck("cubism.editor-model.point.class");
    }

    VerifiedClassCheck projectClass() {
        return table.requireClassCheck("cubism.editor-model.project.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return table.requireClassCheck("cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-extension.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-model-image.class");
    }

    VerifiedClassCheck trackGroupClass() {
        return table.requireClassCheck("cubism.editor-model.track-group.class");
    }

    VerifiedClassCheck trackModelClass() {
        return table.requireClassCheck("cubism.editor-model.track-model.class");
    }

    VerifiedClassCheck vector2Class() {
        return table.requireClassCheck("cubism.editor-model.vector2.class");
    }

    VerifiedClassCheck warpSourceClass() {
        return table.requireClassCheck("cubism.editor-model.warp-source.class");
    }

    VerifiedClassCheck writableImageClass() {
        return table.requireClassCheck("cubism.editor-model.writable-image.class");
    }

    VerifiedClassCheck yureDeformConfigClass() {
        return table.requireClassCheck("cubism.editor-model.yure-deform-config.class");
    }
}
