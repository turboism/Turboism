package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host call sites, constructors, field handles, and class checks for {@code dev.turboism.adapter.cubism.editor}. */
final class EditorCoreCallSites extends EditorCoreModelCallSites {

    private final VerifiedMethodCallSite sceneSourceSceneName;
    private final VerifiedMethodCallSite targetVersionNumber;
    private final VerifiedMethodCallSite targetVersionValues;
    private final VerifiedMethodCallSite textureInputExtensionCurrentInput;
    private final VerifiedMethodCallSite textureInputModelImageModelImageGuid;
    private final VerifiedMethodCallSite textureGuid;
    private final VerifiedMethodCallSite trackGroupChildren;
    private final VerifiedMethodCallSite trackModelModel;
    private final VerifiedMethodCallSite trackModelResourceRef;
    private final VerifiedMethodCallSite undoAdd;
    private final VerifiedMethodCallSite undoAddListener;
    private final VerifiedMethodCallSite updateManagerSelectionGuidList;
    private final VerifiedMethodCallSite vector2X;
    private final VerifiedMethodCallSite vector2Y;
    private final VerifiedMethodCallSite writableImageCreateReduced;
    private final VerifiedMethodCallSite writableImageFlush;
    private final VerifiedMethodCallSite writableImageJBufferedImage;
    private final VerifiedMethodCallSite yureDeformConfigDecayLevel;
    private final VerifiedMethodCallSite yureDeformConfigExpandScale;
    private final VerifiedMethodCallSite yureDeformConfigScalePercentX;
    private final VerifiedMethodCallSite yureDeformConfigScalePercentY;
    private final VerifiedMethodCallSite modelSourceTextureManager;
    private final VerifiedMethodCallSite textureManagerAtlases;
    private final VerifiedConstructorCallSite newColorCreate;
    private final VerifiedConstructorCallSite newOfficialExportDisplayInfoCreate;
    private final VerifiedConstructorCallSite newOfficialExportExporterCreate;
    private final VerifiedConstructorCallSite newOfficialExportModelJsonCreate;
    private final VerifiedConstructorCallSite newOfficialExportPhysicsJsonCreate;
    private final VerifiedConstructorCallSite newOfficialExportSettingsCreate;
    private final VerifiedConstructorCallSite newOfficialExportUserDataJsonCreate;
    private final VerifiedConstructorCallSite newParameterRefreshCallbackCreate;
    private final VerifiedConstructorCallSite newSimpleUndoCreate;
    private final VerifiedFieldHandle autoYureConfigRootDirectionBottomField;
    private final VerifiedFieldHandle autoYureConfigRootDirectionLeftField;
    private final VerifiedFieldHandle autoYureConfigRootDirectionRightField;
    private final VerifiedFieldHandle autoYureConfigRootDirectionTopField;
    private final VerifiedFieldHandle labelColorTypeBlueField;
    private final VerifiedFieldHandle labelColorTypeCustomField;
    private final VerifiedFieldHandle labelColorTypeGrayField;
    private final VerifiedFieldHandle labelColorTypeGreenField;
    private final VerifiedFieldHandle labelColorTypeOrangeField;
    private final VerifiedFieldHandle labelColorTypePurpleField;
    private final VerifiedFieldHandle labelColorTypeRedField;
    private final VerifiedFieldHandle labelColorTypeUndefinedField;
    private final VerifiedFieldHandle labelColorTypeYellowField;
    private final VerifiedFieldHandle officialExportExportTypeNizimaField;
    private final VerifiedFieldHandle officialExportExportTypeSdkField;
    private final VerifiedFieldHandle officialExportExportedModelField;
    private final VerifiedFieldHandle officialExportFormat300Field;
    private final VerifiedFieldHandle officialExportFormat330Field;
    private final VerifiedFieldHandle officialExportFormat400Field;
    private final VerifiedFieldHandle officialExportFormat420Field;
    private final VerifiedFieldHandle officialExportFormat500Field;
    private final VerifiedFieldHandle officialExportFormat530Field;
    private final VerifiedFieldHandle officialExportModelJsonFormatV3Field;
    private final VerifiedFieldHandle officialExportMotionSyncJsonInstanceField;
    private final VerifiedFieldHandle renderTypeArtPathField;
    private final VerifiedFieldHandle renderTypeArtPathIllegalField;
    private final VerifiedFieldHandle renderTypeNormalField;
    private final VerifiedFieldHandle renderTypeOnionSkinForModelingField;
    private final VerifiedFieldHandle renderTypePsdExportField;
    private final VerifiedClassCheck animationFileContentClass;
    private final VerifiedClassCheck animationClass;
    private final VerifiedClassCheck artMeshSourceClass;
    private final VerifiedClassCheck autoYureConfigExtensionClass;
    private final VerifiedClassCheck autoYureConfigClass;
    private final VerifiedClassCheck colorClass;
    private final VerifiedClassCheck deformerSourceClass;
    private final VerifiedClassCheck imageCanvasClass;
    private final VerifiedClassCheck labelColorClass;
    private final VerifiedClassCheck modelInfoClass;
    private final VerifiedClassCheck modelInstanceClass;
    private final VerifiedClassCheck modelSourceClass;
    private final VerifiedClassCheck modelClass;
    private final VerifiedClassCheck modelingDocumentClass;
    private final VerifiedClassCheck parameterControllableClass;
    private final VerifiedClassCheck parameterGroupClass;
    private final VerifiedClassCheck parameterSetClass;
    private final VerifiedClassCheck parameterClass;
    private final VerifiedClassCheck partSourceClass;
    private final VerifiedClassCheck physicsSettingsSourceSetClass;
    private final VerifiedClassCheck physicsSettingsSourceClass;
    private final VerifiedClassCheck pointClass;
    private final VerifiedClassCheck projectClass;
    private final VerifiedClassCheck sceneSourceClass;
    private final VerifiedClassCheck textureInputExtensionClass;
    private final VerifiedClassCheck textureInputModelImageClass;
    private final VerifiedClassCheck trackGroupClass;
    private final VerifiedClassCheck trackModelClass;
    private final VerifiedClassCheck vector2Class;
    private final VerifiedClassCheck warpSourceClass;
    private final VerifiedClassCheck writableImageClass;
    private final VerifiedClassCheck yureDeformConfigClass;

    private EditorCoreCallSites(final VerifiedCallSiteBundle bundle) {
        super(bundle);
        this.sceneSourceSceneName = bundle.bindOptional("cubism.editor-model.scene-source.scene-name");
        this.targetVersionNumber = bundle.bindOptional("cubism.editor-model.target-version.number");
        this.targetVersionValues = bundle.bindStaticOptional("cubism.editor-model.target-version.values");
        this.textureInputExtensionCurrentInput =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.current-input");
        this.textureInputModelImageModelImageGuid =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.model-image-guid");
        this.textureGuid = bundle.bindOptional("cubism.editor-model.texture.guid");
        this.trackGroupChildren = bundle.bindOptional("cubism.editor-model.track-group.children");
        this.trackModelModel = bundle.bindOptional("cubism.editor-model.track-model.model");
        this.trackModelResourceRef = bundle.bindOptional("cubism.editor-model.track-model.resource-ref");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.updateManagerSelectionGuidList =
                bundle.bindOptional("cubism.editor-model.update-manager.selection-guid-list");
        this.vector2X = bundle.bindOptional("cubism.editor-model.vector2.x");
        this.vector2Y = bundle.bindOptional("cubism.editor-model.vector2.y");
        this.writableImageCreateReduced = bundle.bindOptional("cubism.editor-model.writable-image.create-reduced");
        this.writableImageFlush = bundle.bindOptional("cubism.editor-model.writable-image.flush");
        this.writableImageJBufferedImage = bundle.bindOptional("cubism.editor-model.writable-image.j-buffered-image");
        this.yureDeformConfigDecayLevel = bundle.bindOptional("cubism.editor-model.yure-deform-config.decay-level");
        this.yureDeformConfigExpandScale = bundle.bindOptional("cubism.editor-model.yure-deform-config.expand-scale");
        this.yureDeformConfigScalePercentX =
                bundle.bindOptional("cubism.editor-model.yure-deform-config.scale-percent-x");
        this.yureDeformConfigScalePercentY =
                bundle.bindOptional("cubism.editor-model.yure-deform-config.scale-percent-y");
        this.modelSourceTextureManager = bundle.bindOptional("cubism.texture-atlas.model-source.texture-manager");
        this.textureManagerAtlases = bundle.bindOptional("cubism.texture-atlas.texture-manager.atlases");
        this.newColorCreate = bundle.bindConstructorOptional("cubism.editor-model.color.create");
        this.newOfficialExportDisplayInfoCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.display-info-create");
        this.newOfficialExportExporterCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.exporter-create");
        this.newOfficialExportModelJsonCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.model-json-create");
        this.newOfficialExportPhysicsJsonCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.physics-json-create");
        this.newOfficialExportSettingsCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.settings-create");
        this.newOfficialExportUserDataJsonCreate =
                bundle.bindConstructorOptional("cubism.editor-model.official-export.user-data-json-create");
        this.newParameterRefreshCallbackCreate =
                bundle.bindConstructorOptional("cubism.editor-model.parameter-refresh-callback.create");
        this.newSimpleUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.simple-undo.create");
        this.autoYureConfigRootDirectionBottomField =
                bundle.bindStaticFieldOptional("cubism.editor-model.auto-yure-config-root-direction.bottom");
        this.autoYureConfigRootDirectionLeftField =
                bundle.bindStaticFieldOptional("cubism.editor-model.auto-yure-config-root-direction.left");
        this.autoYureConfigRootDirectionRightField =
                bundle.bindStaticFieldOptional("cubism.editor-model.auto-yure-config-root-direction.right");
        this.autoYureConfigRootDirectionTopField =
                bundle.bindStaticFieldOptional("cubism.editor-model.auto-yure-config-root-direction.top");
        this.labelColorTypeBlueField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.blue");
        this.labelColorTypeCustomField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.custom");
        this.labelColorTypeGrayField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.gray");
        this.labelColorTypeGreenField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.green");
        this.labelColorTypeOrangeField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.orange");
        this.labelColorTypePurpleField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.purple");
        this.labelColorTypeRedField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.red");
        this.labelColorTypeUndefinedField =
                bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.undefined");
        this.labelColorTypeYellowField = bundle.bindStaticFieldOptional("cubism.editor-model.label-color-type.yellow");
        this.officialExportExportTypeNizimaField =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.export-type-nizima");
        this.officialExportExportTypeSdkField =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.export-type-sdk");
        this.officialExportExportedModelField =
                bundle.bindFieldOptional("cubism.editor-model.official-export.exported-model");
        this.officialExportFormat300Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-300");
        this.officialExportFormat330Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-330");
        this.officialExportFormat400Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-400");
        this.officialExportFormat420Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-420");
        this.officialExportFormat500Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-500");
        this.officialExportFormat530Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.format-530");
        this.officialExportModelJsonFormatV3Field =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.model-json-format-v3");
        this.officialExportMotionSyncJsonInstanceField =
                bundle.bindStaticFieldOptional("cubism.editor-model.official-export.motion-sync-json-instance");
        this.renderTypeArtPathField = bundle.bindStaticFieldOptional("cubism.editor-model.render-type.art-path");
        this.renderTypeArtPathIllegalField =
                bundle.bindStaticFieldOptional("cubism.editor-model.render-type.art-path-illegal");
        this.renderTypeNormalField = bundle.bindStaticFieldOptional("cubism.editor-model.render-type.normal");
        this.renderTypeOnionSkinForModelingField =
                bundle.bindStaticFieldOptional("cubism.editor-model.render-type.onion-skin-for-modeling");
        this.renderTypePsdExportField = bundle.bindStaticFieldOptional("cubism.editor-model.render-type.psd-export");
        this.animationFileContentClass = bundle.bindClassOptional("cubism.editor-model.animation-file-content.class");
        this.animationClass = bundle.bindClassOptional("cubism.editor-model.animation.class");
        this.artMeshSourceClass = bundle.bindClassOptional("cubism.editor-model.art-mesh-source.class");
        this.autoYureConfigExtensionClass =
                bundle.bindClassOptional("cubism.editor-model.auto-yure-config-extension.class");
        this.autoYureConfigClass = bundle.bindClassOptional("cubism.editor-model.auto-yure-config.class");
        this.colorClass = bundle.bindClassOptional("cubism.editor-model.color.class");
        this.deformerSourceClass = bundle.bindClassOptional("cubism.editor-model.deformer-source.class");
        this.imageCanvasClass = bundle.bindClassOptional("cubism.editor-model.image-canvas.class");
        this.labelColorClass = bundle.bindClassOptional("cubism.editor-model.label-color.class");
        this.modelInfoClass = bundle.bindClassOptional("cubism.editor-model.model-info.class");
        this.modelInstanceClass = bundle.bindClassOptional("cubism.editor-model.model-instance.class");
        this.modelSourceClass = bundle.bindClassOptional("cubism.editor-model.model-source.class");
        this.modelClass = bundle.bindClassOptional("cubism.editor-model.model.class");
        this.modelingDocumentClass = bundle.bindClassOptional("cubism.editor-model.modeling-document.class");
        this.parameterControllableClass = bundle.bindClassOptional("cubism.editor-model.parameter-controllable.class");
        this.parameterGroupClass = bundle.bindClassOptional("cubism.editor-model.parameter-group.class");
        this.parameterSetClass = bundle.bindClassOptional("cubism.editor-model.parameter-set.class");
        this.parameterClass = bundle.bindClassOptional("cubism.editor-model.parameter.class");
        this.partSourceClass = bundle.bindClassOptional("cubism.editor-model.part-source.class");
        this.physicsSettingsSourceSetClass =
                bundle.bindClassOptional("cubism.editor-model.physics-settings-source-set.class");
        this.physicsSettingsSourceClass = bundle.bindClassOptional("cubism.editor-model.physics-settings-source.class");
        this.pointClass = bundle.bindClassOptional("cubism.editor-model.point.class");
        this.projectClass = bundle.bindClassOptional("cubism.editor-model.project.class");
        this.sceneSourceClass = bundle.bindClassOptional("cubism.editor-model.scene-source.class");
        this.textureInputExtensionClass = bundle.bindClassOptional("cubism.editor-model.texture-input-extension.class");
        this.textureInputModelImageClass =
                bundle.bindClassOptional("cubism.editor-model.texture-input-model-image.class");
        this.trackGroupClass = bundle.bindClassOptional("cubism.editor-model.track-group.class");
        this.trackModelClass = bundle.bindClassOptional("cubism.editor-model.track-model.class");
        this.vector2Class = bundle.bindClassOptional("cubism.editor-model.vector2.class");
        this.warpSourceClass = bundle.bindClassOptional("cubism.editor-model.warp-source.class");
        this.writableImageClass = bundle.bindClassOptional("cubism.editor-model.writable-image.class");
        this.yureDeformConfigClass = bundle.bindClassOptional("cubism.editor-model.yure-deform-config.class");
        registerMethod("cubism.editor-model.scene-source.scene-name", sceneSourceSceneName);
        registerMethod("cubism.editor-model.target-version.number", targetVersionNumber);
        registerMethod("cubism.editor-model.target-version.values", targetVersionValues);
        registerMethod("cubism.editor-model.texture-input-extension.current-input", textureInputExtensionCurrentInput);
        registerMethod(
                "cubism.editor-model.texture-input-model-image.model-image-guid", textureInputModelImageModelImageGuid);
        registerMethod("cubism.editor-model.texture.guid", textureGuid);
        registerMethod("cubism.editor-model.track-group.children", trackGroupChildren);
        registerMethod("cubism.editor-model.track-model.model", trackModelModel);
        registerMethod("cubism.editor-model.track-model.resource-ref", trackModelResourceRef);
        registerMethod("cubism.editor-model.undo.add", undoAdd);
        registerMethod("cubism.editor-model.undo.add-listener", undoAddListener);
        registerMethod("cubism.editor-model.update-manager.selection-guid-list", updateManagerSelectionGuidList);
        registerMethod("cubism.editor-model.vector2.x", vector2X);
        registerMethod("cubism.editor-model.vector2.y", vector2Y);
        registerMethod("cubism.editor-model.writable-image.create-reduced", writableImageCreateReduced);
        registerMethod("cubism.editor-model.writable-image.flush", writableImageFlush);
        registerMethod("cubism.editor-model.writable-image.j-buffered-image", writableImageJBufferedImage);
        registerMethod("cubism.editor-model.yure-deform-config.decay-level", yureDeformConfigDecayLevel);
        registerMethod("cubism.editor-model.yure-deform-config.expand-scale", yureDeformConfigExpandScale);
        registerMethod("cubism.editor-model.yure-deform-config.scale-percent-x", yureDeformConfigScalePercentX);
        registerMethod("cubism.editor-model.yure-deform-config.scale-percent-y", yureDeformConfigScalePercentY);
        registerMethod("cubism.texture-atlas.model-source.texture-manager", modelSourceTextureManager);
        registerMethod("cubism.texture-atlas.texture-manager.atlases", textureManagerAtlases);
        registerField(
                "cubism.editor-model.auto-yure-config-root-direction.bottom", autoYureConfigRootDirectionBottomField);
        registerField("cubism.editor-model.auto-yure-config-root-direction.left", autoYureConfigRootDirectionLeftField);
        registerField(
                "cubism.editor-model.auto-yure-config-root-direction.right", autoYureConfigRootDirectionRightField);
        registerField("cubism.editor-model.auto-yure-config-root-direction.top", autoYureConfigRootDirectionTopField);
        registerField("cubism.editor-model.label-color-type.blue", labelColorTypeBlueField);
        registerField("cubism.editor-model.label-color-type.custom", labelColorTypeCustomField);
        registerField("cubism.editor-model.label-color-type.gray", labelColorTypeGrayField);
        registerField("cubism.editor-model.label-color-type.green", labelColorTypeGreenField);
        registerField("cubism.editor-model.label-color-type.orange", labelColorTypeOrangeField);
        registerField("cubism.editor-model.label-color-type.purple", labelColorTypePurpleField);
        registerField("cubism.editor-model.label-color-type.red", labelColorTypeRedField);
        registerField("cubism.editor-model.label-color-type.undefined", labelColorTypeUndefinedField);
        registerField("cubism.editor-model.label-color-type.yellow", labelColorTypeYellowField);
        registerField("cubism.editor-model.official-export.export-type-nizima", officialExportExportTypeNizimaField);
        registerField("cubism.editor-model.official-export.export-type-sdk", officialExportExportTypeSdkField);
        registerField("cubism.editor-model.official-export.exported-model", officialExportExportedModelField);
        registerField("cubism.editor-model.official-export.format-300", officialExportFormat300Field);
        registerField("cubism.editor-model.official-export.format-330", officialExportFormat330Field);
        registerField("cubism.editor-model.official-export.format-400", officialExportFormat400Field);
        registerField("cubism.editor-model.official-export.format-420", officialExportFormat420Field);
        registerField("cubism.editor-model.official-export.format-500", officialExportFormat500Field);
        registerField("cubism.editor-model.official-export.format-530", officialExportFormat530Field);
        registerField("cubism.editor-model.official-export.model-json-format-v3", officialExportModelJsonFormatV3Field);
        registerField(
                "cubism.editor-model.official-export.motion-sync-json-instance",
                officialExportMotionSyncJsonInstanceField);
        registerField("cubism.editor-model.render-type.art-path", renderTypeArtPathField);
        registerField("cubism.editor-model.render-type.art-path-illegal", renderTypeArtPathIllegalField);
        registerField("cubism.editor-model.render-type.normal", renderTypeNormalField);
        registerField("cubism.editor-model.render-type.onion-skin-for-modeling", renderTypeOnionSkinForModelingField);
        registerField("cubism.editor-model.render-type.psd-export", renderTypePsdExportField);
        registerClass("cubism.editor-model.animation-file-content.class", animationFileContentClass);
        registerClass("cubism.editor-model.animation.class", animationClass);
        registerClass("cubism.editor-model.art-mesh-source.class", artMeshSourceClass);
        registerClass("cubism.editor-model.auto-yure-config-extension.class", autoYureConfigExtensionClass);
        registerClass("cubism.editor-model.auto-yure-config.class", autoYureConfigClass);
        registerClass("cubism.editor-model.color.class", colorClass);
        registerClass("cubism.editor-model.deformer-source.class", deformerSourceClass);
        registerClass("cubism.editor-model.image-canvas.class", imageCanvasClass);
        registerClass("cubism.editor-model.label-color.class", labelColorClass);
        registerClass("cubism.editor-model.model-info.class", modelInfoClass);
        registerClass("cubism.editor-model.model-instance.class", modelInstanceClass);
        registerClass("cubism.editor-model.model-source.class", modelSourceClass);
        registerClass("cubism.editor-model.model.class", modelClass);
        registerClass("cubism.editor-model.modeling-document.class", modelingDocumentClass);
        registerClass("cubism.editor-model.parameter-controllable.class", parameterControllableClass);
        registerClass("cubism.editor-model.parameter-group.class", parameterGroupClass);
        registerClass("cubism.editor-model.parameter-set.class", parameterSetClass);
        registerClass("cubism.editor-model.parameter.class", parameterClass);
        registerClass("cubism.editor-model.part-source.class", partSourceClass);
        registerClass("cubism.editor-model.physics-settings-source-set.class", physicsSettingsSourceSetClass);
        registerClass("cubism.editor-model.physics-settings-source.class", physicsSettingsSourceClass);
        registerClass("cubism.editor-model.point.class", pointClass);
        registerClass("cubism.editor-model.project.class", projectClass);
        registerClass("cubism.editor-model.scene-source.class", sceneSourceClass);
        registerClass("cubism.editor-model.texture-input-extension.class", textureInputExtensionClass);
        registerClass("cubism.editor-model.texture-input-model-image.class", textureInputModelImageClass);
        registerClass("cubism.editor-model.track-group.class", trackGroupClass);
        registerClass("cubism.editor-model.track-model.class", trackModelClass);
        registerClass("cubism.editor-model.vector2.class", vector2Class);
        registerClass("cubism.editor-model.warp-source.class", warpSourceClass);
        registerClass("cubism.editor-model.writable-image.class", writableImageClass);
        registerClass("cubism.editor-model.yure-deform-config.class", yureDeformConfigClass);
    }

    static EditorCoreCallSites open(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, EditorCoreCallSites::new);
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return require(sceneSourceSceneName, "cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return require(targetVersionNumber, "cubism.editor-model.target-version.number");
    }

    VerifiedMethodCallSite targetVersionValues() {
        return require(targetVersionValues, "cubism.editor-model.target-version.values");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentInput() {
        return require(textureInputExtensionCurrentInput, "cubism.editor-model.texture-input-extension.current-input");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return require(
                textureInputModelImageModelImageGuid, "cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    VerifiedMethodCallSite textureGuid() {
        return require(textureGuid, "cubism.editor-model.texture.guid");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return require(trackGroupChildren, "cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite trackModelModel() {
        return require(trackModelModel, "cubism.editor-model.track-model.model");
    }

    VerifiedMethodCallSite trackModelResourceRef() {
        return require(trackModelResourceRef, "cubism.editor-model.track-model.resource-ref");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return require(updateManagerSelectionGuidList, "cubism.editor-model.update-manager.selection-guid-list");
    }

    VerifiedMethodCallSite vector2X() {
        return require(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return require(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedMethodCallSite writableImageCreateReduced() {
        return require(writableImageCreateReduced, "cubism.editor-model.writable-image.create-reduced");
    }

    VerifiedMethodCallSite writableImageFlush() {
        return require(writableImageFlush, "cubism.editor-model.writable-image.flush");
    }

    VerifiedMethodCallSite writableImageJBufferedImage() {
        return require(writableImageJBufferedImage, "cubism.editor-model.writable-image.j-buffered-image");
    }

    VerifiedMethodCallSite yureDeformConfigDecayLevel() {
        return require(yureDeformConfigDecayLevel, "cubism.editor-model.yure-deform-config.decay-level");
    }

    VerifiedMethodCallSite yureDeformConfigExpandScale() {
        return require(yureDeformConfigExpandScale, "cubism.editor-model.yure-deform-config.expand-scale");
    }

    VerifiedMethodCallSite yureDeformConfigScalePercentX() {
        return require(yureDeformConfigScalePercentX, "cubism.editor-model.yure-deform-config.scale-percent-x");
    }

    VerifiedMethodCallSite yureDeformConfigScalePercentY() {
        return require(yureDeformConfigScalePercentY, "cubism.editor-model.yure-deform-config.scale-percent-y");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return require(modelSourceTextureManager, "cubism.texture-atlas.model-source.texture-manager");
    }

    VerifiedMethodCallSite textureManagerAtlases() {
        return require(textureManagerAtlases, "cubism.texture-atlas.texture-manager.atlases");
    }

    VerifiedConstructorCallSite newColorCreate() {
        return require(newColorCreate, "cubism.editor-model.color.create");
    }

    VerifiedConstructorCallSite newOfficialExportDisplayInfoCreate() {
        return require(newOfficialExportDisplayInfoCreate, "cubism.editor-model.official-export.display-info-create");
    }

    VerifiedConstructorCallSite newOfficialExportExporterCreate() {
        return require(newOfficialExportExporterCreate, "cubism.editor-model.official-export.exporter-create");
    }

    VerifiedConstructorCallSite newOfficialExportModelJsonCreate() {
        return require(newOfficialExportModelJsonCreate, "cubism.editor-model.official-export.model-json-create");
    }

    VerifiedConstructorCallSite newOfficialExportPhysicsJsonCreate() {
        return require(newOfficialExportPhysicsJsonCreate, "cubism.editor-model.official-export.physics-json-create");
    }

    VerifiedConstructorCallSite newOfficialExportSettingsCreate() {
        return require(newOfficialExportSettingsCreate, "cubism.editor-model.official-export.settings-create");
    }

    VerifiedConstructorCallSite newOfficialExportUserDataJsonCreate() {
        return require(
                newOfficialExportUserDataJsonCreate, "cubism.editor-model.official-export.user-data-json-create");
    }

    VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return require(newParameterRefreshCallbackCreate, "cubism.editor-model.parameter-refresh-callback.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return require(newSimpleUndoCreate, "cubism.editor-model.simple-undo.create");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionBottomField() {
        return require(
                autoYureConfigRootDirectionBottomField, "cubism.editor-model.auto-yure-config-root-direction.bottom");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionLeftField() {
        return require(
                autoYureConfigRootDirectionLeftField, "cubism.editor-model.auto-yure-config-root-direction.left");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionRightField() {
        return require(
                autoYureConfigRootDirectionRightField, "cubism.editor-model.auto-yure-config-root-direction.right");
    }

    VerifiedFieldHandle autoYureConfigRootDirectionTopField() {
        return require(autoYureConfigRootDirectionTopField, "cubism.editor-model.auto-yure-config-root-direction.top");
    }

    VerifiedFieldHandle labelColorTypeBlueField() {
        return require(labelColorTypeBlueField, "cubism.editor-model.label-color-type.blue");
    }

    VerifiedFieldHandle labelColorTypeCustomField() {
        return require(labelColorTypeCustomField, "cubism.editor-model.label-color-type.custom");
    }

    VerifiedFieldHandle labelColorTypeGrayField() {
        return require(labelColorTypeGrayField, "cubism.editor-model.label-color-type.gray");
    }

    VerifiedFieldHandle labelColorTypeGreenField() {
        return require(labelColorTypeGreenField, "cubism.editor-model.label-color-type.green");
    }

    VerifiedFieldHandle labelColorTypeOrangeField() {
        return require(labelColorTypeOrangeField, "cubism.editor-model.label-color-type.orange");
    }

    VerifiedFieldHandle labelColorTypePurpleField() {
        return require(labelColorTypePurpleField, "cubism.editor-model.label-color-type.purple");
    }

    VerifiedFieldHandle labelColorTypeRedField() {
        return require(labelColorTypeRedField, "cubism.editor-model.label-color-type.red");
    }

    VerifiedFieldHandle labelColorTypeUndefinedField() {
        return require(labelColorTypeUndefinedField, "cubism.editor-model.label-color-type.undefined");
    }

    VerifiedFieldHandle labelColorTypeYellowField() {
        return require(labelColorTypeYellowField, "cubism.editor-model.label-color-type.yellow");
    }

    VerifiedFieldHandle officialExportExportTypeNizimaField() {
        return require(officialExportExportTypeNizimaField, "cubism.editor-model.official-export.export-type-nizima");
    }

    VerifiedFieldHandle officialExportExportTypeSdkField() {
        return require(officialExportExportTypeSdkField, "cubism.editor-model.official-export.export-type-sdk");
    }

    VerifiedFieldHandle officialExportExportedModelField() {
        return require(officialExportExportedModelField, "cubism.editor-model.official-export.exported-model");
    }

    VerifiedFieldHandle officialExportFormat300Field() {
        return require(officialExportFormat300Field, "cubism.editor-model.official-export.format-300");
    }

    VerifiedFieldHandle officialExportFormat330Field() {
        return require(officialExportFormat330Field, "cubism.editor-model.official-export.format-330");
    }

    VerifiedFieldHandle officialExportFormat400Field() {
        return require(officialExportFormat400Field, "cubism.editor-model.official-export.format-400");
    }

    VerifiedFieldHandle officialExportFormat420Field() {
        return require(officialExportFormat420Field, "cubism.editor-model.official-export.format-420");
    }

    VerifiedFieldHandle officialExportFormat500Field() {
        return require(officialExportFormat500Field, "cubism.editor-model.official-export.format-500");
    }

    VerifiedFieldHandle officialExportFormat530Field() {
        return require(officialExportFormat530Field, "cubism.editor-model.official-export.format-530");
    }

    VerifiedFieldHandle officialExportModelJsonFormatV3Field() {
        return require(
                officialExportModelJsonFormatV3Field, "cubism.editor-model.official-export.model-json-format-v3");
    }

    VerifiedFieldHandle officialExportMotionSyncJsonInstanceField() {
        return require(
                officialExportMotionSyncJsonInstanceField,
                "cubism.editor-model.official-export.motion-sync-json-instance");
    }

    VerifiedFieldHandle renderTypeArtPathField() {
        return require(renderTypeArtPathField, "cubism.editor-model.render-type.art-path");
    }

    VerifiedFieldHandle renderTypeArtPathIllegalField() {
        return require(renderTypeArtPathIllegalField, "cubism.editor-model.render-type.art-path-illegal");
    }

    VerifiedFieldHandle renderTypeNormalField() {
        return require(renderTypeNormalField, "cubism.editor-model.render-type.normal");
    }

    VerifiedFieldHandle renderTypeOnionSkinForModelingField() {
        return require(renderTypeOnionSkinForModelingField, "cubism.editor-model.render-type.onion-skin-for-modeling");
    }

    VerifiedFieldHandle renderTypePsdExportField() {
        return require(renderTypePsdExportField, "cubism.editor-model.render-type.psd-export");
    }

    VerifiedClassCheck animationFileContentClass() {
        return require(animationFileContentClass, "cubism.editor-model.animation-file-content.class");
    }

    VerifiedClassCheck animationClass() {
        return require(animationClass, "cubism.editor-model.animation.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return require(artMeshSourceClass, "cubism.editor-model.art-mesh-source.class");
    }

    VerifiedClassCheck autoYureConfigExtensionClass() {
        return require(autoYureConfigExtensionClass, "cubism.editor-model.auto-yure-config-extension.class");
    }

    VerifiedClassCheck autoYureConfigClass() {
        return require(autoYureConfigClass, "cubism.editor-model.auto-yure-config.class");
    }

    VerifiedClassCheck colorClass() {
        return require(colorClass, "cubism.editor-model.color.class");
    }

    VerifiedClassCheck deformerSourceClass() {
        return require(deformerSourceClass, "cubism.editor-model.deformer-source.class");
    }

    VerifiedClassCheck imageCanvasClass() {
        return require(imageCanvasClass, "cubism.editor-model.image-canvas.class");
    }

    VerifiedClassCheck labelColorClass() {
        return require(labelColorClass, "cubism.editor-model.label-color.class");
    }

    VerifiedClassCheck modelInfoClass() {
        return require(modelInfoClass, "cubism.editor-model.model-info.class");
    }

    VerifiedClassCheck modelInstanceClass() {
        return require(modelInstanceClass, "cubism.editor-model.model-instance.class");
    }

    VerifiedClassCheck modelSourceClass() {
        return require(modelSourceClass, "cubism.editor-model.model-source.class");
    }

    VerifiedClassCheck modelClass() {
        return require(modelClass, "cubism.editor-model.model.class");
    }

    VerifiedClassCheck modelingDocumentClass() {
        return require(modelingDocumentClass, "cubism.editor-model.modeling-document.class");
    }

    VerifiedClassCheck parameterControllableClass() {
        return require(parameterControllableClass, "cubism.editor-model.parameter-controllable.class");
    }

    VerifiedClassCheck parameterGroupClass() {
        return require(parameterGroupClass, "cubism.editor-model.parameter-group.class");
    }

    VerifiedClassCheck parameterSetClass() {
        return require(parameterSetClass, "cubism.editor-model.parameter-set.class");
    }

    VerifiedClassCheck parameterClass() {
        return require(parameterClass, "cubism.editor-model.parameter.class");
    }

    VerifiedClassCheck partSourceClass() {
        return require(partSourceClass, "cubism.editor-model.part-source.class");
    }

    VerifiedClassCheck physicsSettingsSourceSetClass() {
        return require(physicsSettingsSourceSetClass, "cubism.editor-model.physics-settings-source-set.class");
    }

    VerifiedClassCheck physicsSettingsSourceClass() {
        return require(physicsSettingsSourceClass, "cubism.editor-model.physics-settings-source.class");
    }

    VerifiedClassCheck pointClass() {
        return require(pointClass, "cubism.editor-model.point.class");
    }

    VerifiedClassCheck projectClass() {
        return require(projectClass, "cubism.editor-model.project.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return require(sceneSourceClass, "cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return require(textureInputExtensionClass, "cubism.editor-model.texture-input-extension.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return require(textureInputModelImageClass, "cubism.editor-model.texture-input-model-image.class");
    }

    VerifiedClassCheck trackGroupClass() {
        return require(trackGroupClass, "cubism.editor-model.track-group.class");
    }

    VerifiedClassCheck trackModelClass() {
        return require(trackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedClassCheck vector2Class() {
        return require(vector2Class, "cubism.editor-model.vector2.class");
    }

    VerifiedClassCheck warpSourceClass() {
        return require(warpSourceClass, "cubism.editor-model.warp-source.class");
    }

    VerifiedClassCheck writableImageClass() {
        return require(writableImageClass, "cubism.editor-model.writable-image.class");
    }

    VerifiedClassCheck yureDeformConfigClass() {
        return require(yureDeformConfigClass, "cubism.editor-model.yure-deform-config.class");
    }
}
