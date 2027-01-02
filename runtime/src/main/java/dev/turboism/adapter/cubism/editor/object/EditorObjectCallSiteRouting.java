package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.model.WarpDivisionResampler;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.util.List;
import java.util.Objects;

/**
 * Typed selector routing helpers over prebound editor object call-site bundles.
 */
final class EditorObjectCallSiteRouting {

    private EditorObjectCallSiteRouting() {}

    static VerifiedMethodCallSite sourceFlagSite(final GeneratedEditorObjectReadCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.visible" ->
                handles.parameterControllableSourceVisible();
            case "cubism.editor-model.parameter-controllable-source.locked" ->
                handles.parameterControllableSourceLocked();
            case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                handles.parameterControllableSourceVisibleInHierarchy();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                handles.parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.art-mesh-source.inverted-mask" -> handles.artMeshSourceInvertedMask();
            case "cubism.editor-model.art-mesh-source.culling" -> handles.artMeshSourceCulling();
            default -> throw unavailable(alias);
        };
    }

    static VerifiedMethodCallSite glueTargetSite(final GeneratedEditorObjectReadCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.glue-source.target-art-mesh-a" -> handles.glueSourceTargetArtMeshA();
            case "cubism.editor-model.glue-source.target-art-mesh-b" -> handles.glueSourceTargetArtMeshB();
            default -> throw unavailable(alias);
        };
    }

    static VerifiedMethodCallSite undoSite(
            final GeneratedEditorObjectWriteCallSites handles, final EditorObjectWriteAccess.UndoKind kind) {
        return switch (kind) {
            case ALL_EDIT -> handles.parameterControllableHandlerCreateUndoForAllEdit();
            case BASIC_SETTING -> handles.parameterControllableHandlerCreateUndoForBasicSetting();
            case KEYFORM_EDIT -> handles.parameterControllableHandlerCreateUndoForKeyformEdit();
        };
    }

    static VerifiedMethodCallSite sourceFlagWriteSite(
            final GeneratedEditorObjectWriteCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.set-visible" ->
                handles.parameterControllableSourceSetVisible();
            case "cubism.editor-model.parameter-controllable-source.set-locked" ->
                handles.parameterControllableSourceSetLocked();
            default -> throw resolutionError(alias, "Unsupported source flag write alias: " + alias);
        };
    }

    static VerifiedMethodCallSite opacitySite(final GeneratedEditorObjectWriteCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.opacity" -> handles.drawableFormOpacity();
            case "cubism.editor-model.drawable-form.set-opacity" -> handles.drawableFormSetOpacity();
            case "cubism.editor-model.deformer-form.opacity" -> handles.deformerFormOpacity();
            case "cubism.editor-model.deformer-form.set-opacity" -> handles.deformerFormSetOpacity();
            default -> throw resolutionError(alias, "Unsupported opacity alias: " + alias);
        };
    }

    static VerifiedMethodCallSite colorSite(final GeneratedEditorObjectWriteCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.multiply-color" -> handles.drawableFormMultiplyColor();
            case "cubism.editor-model.drawable-form.screen-color" -> handles.drawableFormScreenColor();
            default -> throw resolutionError(alias, "Unsupported color alias: " + alias);
        };
    }

    static VerifiedMethodCallSite keyformsSite(
            final GeneratedEditorObjectHierarchyEditCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.art-path-source.keyforms" -> handles.artPathSourceKeyforms();
            case "cubism.editor-model.part-source.keyforms" -> handles.partSourceKeyforms();
            case "cubism.editor-model.glue-source.keyforms" -> handles.glueSourceKeyforms();
            case "cubism.editor-model.art-mesh-source.keyforms" -> handles.artMeshSourceKeyforms();
            case "cubism.editor-model.warp-source.keyforms" -> handles.warpSourceKeyforms();
            case "cubism.editor-model.rotation-source.keyforms" -> handles.rotationSourceKeyforms();
            default -> throw resolutionError(alias, "Unsupported keyforms alias: " + alias);
        };
    }

    static VerifiedMethodCallSite registeredSite(
            final GeneratedEditorObjectHierarchyEditCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.model-source.parts" -> handles.modelSourceParts();
            case "cubism.editor-model.model-source.all-art-meshes" -> handles.modelSourceAllArtMeshes();
            case "cubism.editor-model.model-source.all-art-paths" -> handles.modelSourceAllArtPaths();
            case "cubism.editor-model.model-source.all-deformers" -> handles.modelSourceAllDeformers();
            case "cubism.editor-model.model-source.all-glues" -> handles.modelSourceAllGlues();
            case "cubism.editor-model.part-source.children" -> handles.partSourceChildren();
            case "cubism.editor-model.texture-manager.model-image-groups" -> handles.textureManagerModelImageGroups();
            case "cubism.editor-model.model-image-group.model-images" -> handles.modelImageGroupModelImages();
            default -> throw resolutionError(alias, "Unsupported registered collection alias: " + alias);
        };
    }

    static VerifiedMethodCallSite paletteSite(
            final GeneratedEditorObjectHierarchyEditCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.complete-pack.update-part-palette" -> handles.completePackUpdatePartPalette();
            case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                handles.completePackUpdateDeformerPalette();
            default -> throw resolutionError(alias, "Unsupported palette refresh alias: " + alias);
        };
    }

    static VerifiedMethodCallSite idSetterSite(
            final GeneratedEditorObjectHierarchyEditCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.set-id" -> handles.partSourceSetId();
            case "cubism.editor-model.drawable-source.set-id" -> handles.drawableSourceSetId();
            case "cubism.editor-model.deformer-source.set-id" -> handles.deformerSourceSetId();
            case "cubism.editor-model.glue-source.set-id" -> handles.glueSourceSetId();
            default -> throw resolutionError(alias, "Unsupported object ID setter alias: " + alias);
        };
    }

    static VerifiedMethodCallSite method(final GeneratedEditorObjectCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-history.semantic.form.guid" -> handles.formGuid();
            case "cubism.editor-history.semantic.key-on-parameter.binding" -> handles.keyOnParameterBinding();
            case "cubism.editor-history.semantic.key-on-parameter.value" -> handles.keyOnParameterValue();
            case "cubism.editor-history.semantic.keyform-access-key.coordinates" ->
                handles.keyformAccessKeyCoordinates();
            case "cubism.editor-history.semantic.keyform-binding.parameter" -> handles.keyformBindingParameter();
            case "cubism.editor-history.semantic.keyform-grid.forms-for-guid" -> handles.keyformGridFormsForGuid();
            case "cubism.editor-history.semantic.keyform-on-grid.access-key" -> handles.keyformOnGridAccessKey();
            case "cubism.editor-model.alias-form.draw-order" -> handles.aliasFormDrawOrder();
            case "cubism.editor-model.alias-form.multiply-color" -> handles.aliasFormMultiplyColor();
            case "cubism.editor-model.alias-form.opacity" -> handles.aliasFormOpacity();
            case "cubism.editor-model.alias-form.screen-color" -> handles.aliasFormScreenColor();
            case "cubism.editor-model.alias-form.set-draw-order" -> handles.aliasFormSetDrawOrder();
            case "cubism.editor-model.alias-form.set-opacity" -> handles.aliasFormSetOpacity();
            case "cubism.editor-model.alias-handler.create-undo-for-all-edit" ->
                handles.aliasHandlerCreateUndoForAllEdit();
            case "cubism.editor-model.alias-source-set.add" -> handles.aliasSourceSetAdd();
            case "cubism.editor-model.alias-source-set.remove" -> handles.aliasSourceSetRemove();
            case "cubism.editor-model.alias-source-set.update-map" -> handles.aliasSourceSetUpdateMap();
            case "cubism.editor-model.alias-source.alpha-composition" -> handles.aliasSourceAlphaComposition();
            case "cubism.editor-model.alias-source.circulated" -> handles.aliasSourceCirculated();
            case "cubism.editor-model.alias-source.clip-guid-list" -> handles.aliasSourceClipGuidList();
            case "cubism.editor-model.alias-source.color-composition" -> handles.aliasSourceColorComposition();
            case "cubism.editor-model.alias-source.default-key-form" -> handles.aliasSourceDefaultKeyForm();
            case "cubism.editor-model.alias-source.handler" -> handles.aliasSourceHandler();
            case "cubism.editor-model.alias-source.invert-clipping-mask" -> handles.aliasSourceInvertClippingMask();
            case "cubism.editor-model.alias-source.keyforms" -> handles.aliasSourceKeyforms();
            case "cubism.editor-model.alias-source.reference-object-guid" -> handles.aliasSourceReferenceObjectGuid();
            case "cubism.editor-model.alias-source.set-alpha-composition" -> handles.aliasSourceSetAlphaComposition();
            case "cubism.editor-model.alias-source.set-color-composition" -> handles.aliasSourceSetColorComposition();
            case "cubism.editor-model.alias-source.set-id" -> handles.aliasSourceSetId();
            case "cubism.editor-model.alias-source.set-invert-clipping-mask" ->
                handles.aliasSourceSetInvertClippingMask();
            case "cubism.editor-model.alias-source.set-reference-object-guid" ->
                handles.aliasSourceSetReferenceObjectGuid();
            case "cubism.editor-model.alias-source.set-use-offscreen" -> handles.aliasSourceSetUseOffscreen();
            case "cubism.editor-model.alias-source.use-offscreen" -> handles.aliasSourceUseOffscreen();
            case "cubism.editor-model.alias.current-keyform" -> handles.aliasCurrentKeyform();
            case "cubism.editor-model.app-controller.complete-pack" -> handles.appControllerCompletePack();
            case "cubism.editor-model.app-controller.current-document" -> handles.appControllerCurrentDocument();
            case "cubism.editor-model.app-controller.main-frame" -> handles.appControllerMainFrame();
            case "cubism.editor-model.app-controller.update-manager" -> handles.appControllerUpdateManager();
            case "cubism.editor-model.art-mesh-form.positions" -> handles.artMeshFormPositions();
            case "cubism.editor-model.art-mesh-form.set-positions" -> handles.artMeshFormSetPositions();
            case "cubism.editor-model.art-mesh-source.clip-guid-list" -> handles.artMeshSourceClipGuidList();
            case "cubism.editor-model.art-mesh-source.guid" -> handles.artMeshSourceGuid();
            case "cubism.editor-model.art-mesh-source.indices" -> handles.artMeshSourceIndices();
            case "cubism.editor-model.art-mesh-source.keyforms" -> handles.artMeshSourceKeyforms();
            case "cubism.editor-model.art-mesh-source.positions" -> handles.artMeshSourcePositions();
            case "cubism.editor-model.art-mesh-source.set-clip-guid-list" -> handles.artMeshSourceSetClipGuidList();
            case "cubism.editor-model.art-mesh-source.set-inverted-mask" -> handles.artMeshSourceSetInvertedMask();
            case "cubism.editor-model.art-mesh-source.uvs" -> handles.artMeshSourceUvs();
            case "cubism.editor-model.art-mesh.calculated-form" -> handles.artMeshCalculatedForm();
            case "cubism.editor-model.art-mesh.interpolated-form" -> handles.artMeshInterpolatedForm();
            case "cubism.editor-model.art-mesh.source" -> handles.artMeshSource();
            case "cubism.editor-model.art-path-brush-setting.add-brush" -> handles.artPathBrushSettingAddBrush();
            case "cubism.editor-model.art-path-brush-setting.brushes" -> handles.artPathBrushSettingBrushes();
            case "cubism.editor-model.art-path-brush-setting.remove-brush" -> handles.artPathBrushSettingRemoveBrush();
            case "cubism.editor-model.art-path-brush.add-texture-input" -> handles.artPathBrushAddTextureInput();
            case "cubism.editor-model.art-path-brush.current-texture-input" ->
                handles.artPathBrushCurrentTextureInput();
            case "cubism.editor-model.art-path-brush.fix-width-data" -> handles.artPathBrushFixWidthData();
            case "cubism.editor-model.art-path-brush.guid" -> handles.artPathBrushGuid();
            case "cubism.editor-model.art-path-brush.remove-texture-input" -> handles.artPathBrushRemoveTextureInput();
            case "cubism.editor-model.art-path-brush.set-current-texture-input" ->
                handles.artPathBrushSetCurrentTextureInput();
            case "cubism.editor-model.art-path-brush.set-drawing-curve-type" ->
                handles.artPathBrushSetDrawingCurveType();
            case "cubism.editor-model.art-path-brush.set-id" -> handles.artPathBrushSetId();
            case "cubism.editor-model.art-path-brush.set-name" -> handles.artPathBrushSetName();
            case "cubism.editor-model.art-path-brush.set-sprite-data" -> handles.artPathBrushSetSpriteData();
            case "cubism.editor-model.art-path-brush.set-width-coefficient" ->
                handles.artPathBrushSetWidthCoefficient();
            case "cubism.editor-model.art-path-brush.sprite-data" -> handles.artPathBrushSpriteData();
            case "cubism.editor-model.art-path-brush.texture-uv-data" -> handles.artPathBrushTextureUvData();
            case "cubism.editor-model.art-path-default-brush-setting.set-brush-guid" ->
                handles.artPathDefaultBrushSettingSetBrushGuid();
            case "cubism.editor-model.art-path-default-brush-setting.set-color" ->
                handles.artPathDefaultBrushSettingSetColor();
            case "cubism.editor-model.art-path-default-brush-setting.set-opacity" ->
                handles.artPathDefaultBrushSettingSetOpacity();
            case "cubism.editor-model.art-path-default-brush-setting.set-width" ->
                handles.artPathDefaultBrushSettingSetWidth();
            case "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width" ->
                handles.artPathFixWidthDataSetDownFixedWidth();
            case "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width" ->
                handles.artPathFixWidthDataSetUpFixedWidth();
            case "cubism.editor-model.art-path-form.positions" -> handles.artPathFormPositions();
            case "cubism.editor-model.art-path-form.set-positions" -> handles.artPathFormSetPositions();
            case "cubism.editor-model.art-path-point.color" -> handles.artPathPointColor();
            case "cubism.editor-model.art-path-point.corner" -> handles.artPathPointCorner();
            case "cubism.editor-model.art-path-point.curve-position" -> handles.artPathPointCurvePosition();
            case "cubism.editor-model.art-path-point.id" -> handles.artPathPointId();
            case "cubism.editor-model.art-path-point.opacity" -> handles.artPathPointOpacity();
            case "cubism.editor-model.art-path-point.set-corner" -> handles.artPathPointSetCorner();
            case "cubism.editor-model.art-path-point.set-opacity" -> handles.artPathPointSetOpacity();
            case "cubism.editor-model.art-path-point.set-width" -> handles.artPathPointSetWidth();
            case "cubism.editor-model.art-path-point.width" -> handles.artPathPointWidth();
            case "cubism.editor-model.art-path-source.brush-guid" -> handles.artPathSourceBrushGuid();
            case "cubism.editor-model.art-path-source.closed" -> handles.artPathSourceClosed();
            case "cubism.editor-model.art-path-source.color-composition" -> handles.artPathSourceColorComposition();
            case "cubism.editor-model.art-path-source.create-undo-for-basic-settings" ->
                handles.artPathSourceCreateUndoForBasicSettings();
            case "cubism.editor-model.art-path-source.keyforms" -> handles.artPathSourceKeyforms();
            case "cubism.editor-model.art-path-source.line-algorithm" -> handles.artPathSourceLineAlgorithm();
            case "cubism.editor-model.art-path-source.set-brush-guid" -> handles.artPathSourceSetBrushGuid();
            case "cubism.editor-model.art-path-source.set-closed" -> handles.artPathSourceSetClosed();
            case "cubism.editor-model.art-path-source.set-color-composition" ->
                handles.artPathSourceSetColorComposition();
            case "cubism.editor-model.art-path-source.set-div-num" -> handles.artPathSourceSetDivNum();
            case "cubism.editor-model.art-path-source.set-line-algorithm" -> handles.artPathSourceSetLineAlgorithm();
            case "cubism.editor-model.art-path-source.set-line-alignment" -> handles.artPathSourceSetLineAlignment();
            case "cubism.editor-model.art-path-source.set-user-data" -> handles.artPathSourceSetUserData();
            case "cubism.editor-model.art-path-sprite-data.set-atlas-size-info" ->
                handles.artPathSpriteDataSetAtlasSizeInfo();
            case "cubism.editor-model.art-path-sprite-data.set-atlas-uv-info" ->
                handles.artPathSpriteDataSetAtlasUvInfo();
            case "cubism.editor-model.art-path-sprite-data.set-density" -> handles.artPathSpriteDataSetDensity();
            case "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification" ->
                handles.artPathSpriteDataSetUseTextureMagnification();
            case "cubism.editor-model.art-path-texture-uv-data.set-center" -> handles.artPathTextureUvDataSetCenter();
            case "cubism.editor-model.art-path-texture-uv-data.set-down" -> handles.artPathTextureUvDataSetDown();
            case "cubism.editor-model.art-path-texture-uv-data.set-down-inter" ->
                handles.artPathTextureUvDataSetDownInter();
            case "cubism.editor-model.art-path-texture-uv-data.set-in-start" ->
                handles.artPathTextureUvDataSetInStart();
            case "cubism.editor-model.art-path-texture-uv-data.set-out-end" -> handles.artPathTextureUvDataSetOutEnd();
            case "cubism.editor-model.art-path-texture-uv-data.set-repeat-end" ->
                handles.artPathTextureUvDataSetRepeatEnd();
            case "cubism.editor-model.art-path-texture-uv-data.set-repeat-start" ->
                handles.artPathTextureUvDataSetRepeatStart();
            case "cubism.editor-model.art-path-texture-uv-data.set-up" -> handles.artPathTextureUvDataSetUp();
            case "cubism.editor-model.art-path-texture-uv-data.set-up-inter" ->
                handles.artPathTextureUvDataSetUpInter();
            case "cubism.editor-model.c-array-list.add" -> handles.cArrayListAdd();
            case "cubism.editor-model.color.alpha" -> handles.colorAlpha();
            case "cubism.editor-model.color.blue" -> handles.colorBlue();
            case "cubism.editor-model.color.green" -> handles.colorGreen();
            case "cubism.editor-model.color.red" -> handles.colorRed();
            case "cubism.editor-model.complete-pack.repaint-canvas" -> handles.completePackRepaintCanvas();
            case "cubism.editor-model.complete-pack.update-deformer-palette" ->
                handles.completePackUpdateDeformerPalette();
            case "cubism.editor-model.complete-pack.update-inspector" -> handles.completePackUpdateInspector();
            case "cubism.editor-model.complete-pack.update-parameter" -> handles.completePackUpdateParameter();
            case "cubism.editor-model.complete-pack.update-part-palette" -> handles.completePackUpdatePartPalette();
            case "cubism.editor-model.coord-type.label" -> handles.coordTypeLabel();
            case "cubism.editor-model.deformer-form.multiply-color" -> handles.deformerFormMultiplyColor();
            case "cubism.editor-model.deformer-form.opacity" -> handles.deformerFormOpacity();
            case "cubism.editor-model.deformer-form.screen-color" -> handles.deformerFormScreenColor();
            case "cubism.editor-model.deformer-form.set-opacity" -> handles.deformerFormSetOpacity();
            case "cubism.editor-model.deformer-guid.root" -> handles.deformerGuidRoot();
            case "cubism.editor-model.deformer-source.guid" -> handles.deformerSourceGuid();
            case "cubism.editor-model.deformer-source.set-id" -> handles.deformerSourceSetId();
            case "cubism.editor-model.deformer-source.set-local-name" -> handles.deformerSourceSetLocalName();
            case "cubism.editor-model.drawable-form.coord-type" -> handles.drawableFormCoordType();
            case "cubism.editor-model.drawable-form.draw-order" -> handles.drawableFormDrawOrder();
            case "cubism.editor-model.drawable-form.multiply-color" -> handles.drawableFormMultiplyColor();
            case "cubism.editor-model.drawable-form.opacity" -> handles.drawableFormOpacity();
            case "cubism.editor-model.drawable-form.screen-color" -> handles.drawableFormScreenColor();
            case "cubism.editor-model.drawable-form.set-draw-order" -> handles.drawableFormSetDrawOrder();
            case "cubism.editor-model.drawable-form.set-multiply-color" -> handles.drawableFormSetMultiplyColor();
            case "cubism.editor-model.drawable-form.set-opacity" -> handles.drawableFormSetOpacity();
            case "cubism.editor-model.drawable-form.set-screen-color" -> handles.drawableFormSetScreenColor();
            case "cubism.editor-model.drawable-source.set-id" -> handles.drawableSourceSetId();
            case "cubism.editor-model.editable-mesh-extension.mesh" -> handles.editableMeshExtensionMesh();
            case "cubism.editor-model.editable-mesh-point.uid" -> handles.editableMeshPointUid();
            case "cubism.editor-model.editable-mesh.gl-positions" -> handles.editableMeshGlPositions();
            case "cubism.editor-model.editable-mesh.init-by-indices" -> handles.editableMeshInitByIndices();
            case "cubism.editor-model.editable-mesh.points" -> handles.editableMeshPoints();
            case "cubism.editor-model.extended-interpolation.morph-forms" -> handles.extendedInterpolationMorphForms();
            case "cubism.editor-model.extended-interpolation.setup-forms" -> handles.extendedInterpolationSetupForms();
            case "cubism.editor-model.extended-interpolation.update-forms" ->
                handles.extendedInterpolationUpdateForms();
            case "cubism.editor-model.extended-morph-set.contains-illegal" -> handles.extendedMorphSetContainsIllegal();
            case "cubism.editor-model.extended-morph-set.enabled" -> handles.extendedMorphSetEnabled();
            case "cubism.editor-model.extended-morph-set.setting" -> handles.extendedMorphSetSetting();
            case "cubism.editor-model.extended-morph-setting.illegal" -> handles.extendedMorphSettingIllegal();
            case "cubism.editor-model.extended-morph-setting.insert-count" -> handles.extendedMorphSettingInsertCount();
            case "cubism.editor-model.extended-morph-setting.scale" -> handles.extendedMorphSettingScale();
            case "cubism.editor-model.extended-morph-setting.type" -> handles.extendedMorphSettingType();
            case "cubism.editor-model.float-color.alpha" -> handles.floatColorAlpha();
            case "cubism.editor-model.float-color.blue" -> handles.floatColorBlue();
            case "cubism.editor-model.float-color.green" -> handles.floatColorGreen();
            case "cubism.editor-model.float-color.red" -> handles.floatColorRed();
            case "cubism.editor-model.float-color.set-alpha" -> handles.floatColorSetAlpha();
            case "cubism.editor-model.float-color.set-blue" -> handles.floatColorSetBlue();
            case "cubism.editor-model.float-color.set-green" -> handles.floatColorSetGreen();
            case "cubism.editor-model.float-color.set-red" -> handles.floatColorSetRed();
            case "cubism.editor-model.form-guid.value" -> handles.formGuidValue();
            case "cubism.editor-model.glue-form.intensity" -> handles.glueFormIntensity();
            case "cubism.editor-model.glue-form.set-intensity" -> handles.glueFormSetIntensity();
            case "cubism.editor-model.glue-source.bind-vertex-uids" -> handles.glueSourceBindVertexUids();
            case "cubism.editor-model.glue-source.cached-bind-vertex-indices" ->
                handles.glueSourceCachedBindVertexIndices();
            case "cubism.editor-model.glue-source.keyforms" -> handles.glueSourceKeyforms();
            case "cubism.editor-model.glue-source.local-name" -> handles.glueSourceLocalName();
            case "cubism.editor-model.glue-source.set-bind-vertex-uids" -> handles.glueSourceSetBindVertexUids();
            case "cubism.editor-model.glue-source.set-id" -> handles.glueSourceSetId();
            case "cubism.editor-model.glue-source.set-local-name" -> handles.glueSourceSetLocalName();
            case "cubism.editor-model.glue-source.set-target-art-mesh-a" -> handles.glueSourceSetTargetArtMeshA();
            case "cubism.editor-model.glue-source.set-target-art-mesh-b" -> handles.glueSourceSetTargetArtMeshB();
            case "cubism.editor-model.glue-source.set-updated" -> handles.glueSourceSetUpdated();
            case "cubism.editor-model.glue-source.set-weights" -> handles.glueSourceSetWeights();
            case "cubism.editor-model.glue-source.target-art-mesh-a" -> handles.glueSourceTargetArtMeshA();
            case "cubism.editor-model.glue-source.target-art-mesh-b" -> handles.glueSourceTargetArtMeshB();
            case "cubism.editor-model.glue-source.weights" -> handles.glueSourceWeights();
            case "cubism.editor-model.glue.current-keyform" -> handles.glueCurrentKeyform();
            case "cubism.editor-model.guid.value" -> handles.guidValue();
            case "cubism.editor-model.id-list.add-all" -> handles.idListAddAll();
            case "cubism.editor-model.id-list.clear" -> handles.idListClear();
            case "cubism.editor-model.id.value" -> handles.idValue();
            case "cubism.editor-model.keyform-binding.keys" -> handles.keyformBindingKeys();
            case "cubism.editor-model.keyform-binding.parameter-guid" -> handles.keyformBindingParameterGuid();
            case "cubism.editor-model.keyform-binding.parameter-id" -> handles.keyformBindingParameterId();
            case "cubism.editor-model.keyform-grid.bindings" -> handles.keyformGridBindings();
            case "cubism.editor-model.main-frame.parameter-palette" -> handles.mainFrameParameterPalette();
            case "cubism.editor-model.model-image.guid" -> handles.modelImageGuid();
            case "cubism.editor-model.model-source.alias-source-set" -> handles.modelSourceAliasSourceSet();
            case "cubism.editor-model.model-source.all-aliases" -> handles.modelSourceAllAliases();
            case "cubism.editor-model.model-source.all-art-meshes" -> handles.modelSourceAllArtMeshes();
            case "cubism.editor-model.model-source.all-art-paths" -> handles.modelSourceAllArtPaths();
            case "cubism.editor-model.model-source.all-deformers" -> handles.modelSourceAllDeformers();
            case "cubism.editor-model.model-source.all-glues" -> handles.modelSourceAllGlues();
            case "cubism.editor-model.model-source.all-objects" -> handles.modelSourceAllObjects();
            case "cubism.editor-model.model-source.all-parameters" -> handles.modelSourceAllParameters();
            case "cubism.editor-model.model-source.art-path-brushes-setting" ->
                handles.modelSourceArtPathBrushesSetting();
            case "cubism.editor-model.model-source.default-keyform-locked" -> handles.modelSourceDefaultKeyformLocked();
            case "cubism.editor-model.model-source.parts" -> handles.modelSourceParts();
            case "cubism.editor-model.model-source.set-default-keyform-locked" ->
                handles.modelSourceSetDefaultKeyformLocked();
            case "cubism.editor-model.model-source.target-version" -> handles.modelSourceTargetVersion();
            case "cubism.editor-model.model-source.texture-manager" -> handles.modelSourceTextureManager();
            case "cubism.editor-model.model-source.update-instances" -> handles.modelSourceUpdateInstances();
            case "cubism.editor-model.model.all-art-meshes" -> handles.modelAllArtMeshes();
            case "cubism.editor-model.model.get-object" -> handles.modelGetObject();
            case "cubism.editor-model.model.last-updated-parameter-set" -> handles.modelLastUpdatedParameterSet();
            case "cubism.editor-model.model.last-updated-time" -> handles.modelLastUpdatedTime();
            case "cubism.editor-model.model.parameter-set" -> handles.modelParameterSet();
            case "cubism.editor-model.modeling-document.model-source" -> handles.modelingDocumentModelSource();
            case "cubism.editor-model.morph-target-set.create-undo" -> handles.morphTargetSetCreateUndo();
            case "cubism.editor-model.morph-target-set.morph-targets" -> handles.morphTargetSetMorphTargets();
            case "cubism.editor-model.morph-target.key-value" -> handles.morphTargetKeyValue();
            case "cubism.editor-model.morph-target.keyform-guid" -> handles.morphTargetKeyformGuid();
            case "cubism.editor-model.morph-target.parameter-guid" -> handles.morphTargetParameterGuid();
            case "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid" ->
                handles.parameterControllableHandlerChangeTargetDeformerGuid();
            case "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit" ->
                handles.parameterControllableHandlerCreateUndoForAllEdit();
            case "cubism.editor-model.parameter-controllable-source.extensions" ->
                handles.parameterControllableSourceExtensions();
            case "cubism.editor-model.parameter-controllable-source.guid" -> handles.parameterControllableSourceGuid();
            case "cubism.editor-model.parameter-controllable-source.handler" ->
                handles.parameterControllableSourceHandler();
            case "cubism.editor-model.parameter-controllable-source.id" -> handles.parameterControllableSourceId();
            case "cubism.editor-model.parameter-controllable-source.local-name" ->
                handles.parameterControllableSourceLocalName();
            case "cubism.editor-model.parameter-controllable-source.locked" ->
                handles.parameterControllableSourceLocked();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                handles.parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.parameter-controllable-source.set-local-name" ->
                handles.parameterControllableSourceSetLocalName();
            case "cubism.editor-model.parameter-controllable-source.set-locked" ->
                handles.parameterControllableSourceSetLocked();
            case "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid" ->
                handles.parameterControllableSourceSetTargetDeformerGuid();
            case "cubism.editor-model.parameter-controllable-source.set-visible" ->
                handles.parameterControllableSourceSetVisible();
            case "cubism.editor-model.parameter-controllable-source.target-deformer-source" ->
                handles.parameterControllableSourceTargetDeformerSource();
            case "cubism.editor-model.parameter-controllable-source.visible" ->
                handles.parameterControllableSourceVisible();
            case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                handles.parameterControllableSourceVisibleInHierarchy();
            case "cubism.editor-model.parameter-controllable.keyform-grid" ->
                handles.parameterControllableKeyformGrid();
            case "cubism.editor-model.parameter-controllable.morph-target-set" ->
                handles.parameterControllableMorphTargetSet();
            case "cubism.editor-model.parameter-operation.refresh" -> handles.parameterOperationRefresh();
            case "cubism.editor-model.parameter-palette-view.operation" -> handles.parameterPaletteViewOperation();
            case "cubism.editor-model.parameter-palette.view" -> handles.parameterPaletteView();
            case "cubism.editor-model.parameter-set.parameters" -> handles.parameterSetParameters();
            case "cubism.editor-model.parameter-set.update-version" -> handles.parameterSetUpdateVersion();
            case "cubism.editor-model.parameter-source.combined" -> handles.parameterSourceCombined();
            case "cubism.editor-model.parameter-source.default" -> handles.parameterSourceDefault();
            case "cubism.editor-model.parameter-source.guid" -> handles.parameterSourceGuid();
            case "cubism.editor-model.parameter-source.id" -> handles.parameterSourceId();
            case "cubism.editor-model.parameter-source.maximum" -> handles.parameterSourceMaximum();
            case "cubism.editor-model.parameter-source.minimum" -> handles.parameterSourceMinimum();
            case "cubism.editor-model.parameter.id" -> handles.parameterId();
            case "cubism.editor-model.parameter.source" -> handles.parameterSource();
            case "cubism.editor-model.parameter.value" -> handles.parameterValue();
            case "cubism.editor-model.part-form.draw-order" -> handles.partFormDrawOrder();
            case "cubism.editor-model.part-form.multiply-color" -> handles.partFormMultiplyColor();
            case "cubism.editor-model.part-form.opacity" -> handles.partFormOpacity();
            case "cubism.editor-model.part-form.screen-color" -> handles.partFormScreenColor();
            case "cubism.editor-model.part-form.set-draw-order" -> handles.partFormSetDrawOrder();
            case "cubism.editor-model.part-form.set-opacity" -> handles.partFormSetOpacity();
            case "cubism.editor-model.part-id.value" -> handles.partIdValue();
            case "cubism.editor-model.part-source.add-child" -> handles.partSourceAddChild();
            case "cubism.editor-model.part-source.alias-list" -> handles.partSourceAliasList();
            case "cubism.editor-model.part-source.id" -> handles.partSourceId();
            case "cubism.editor-model.part-source.keyforms" -> handles.partSourceKeyforms();
            case "cubism.editor-model.part-source.remove-child" -> handles.partSourceRemoveChild();
            case "cubism.editor-model.part-source.use-offscreen" -> handles.partSourceUseOffscreen();
            case "cubism.editor-model.rotation-form.angle" -> handles.rotationFormAngle();
            case "cubism.editor-model.rotation-form.origin-x" -> handles.rotationFormOriginX();
            case "cubism.editor-model.rotation-form.origin-y" -> handles.rotationFormOriginY();
            case "cubism.editor-model.rotation-form.reflect-x" -> handles.rotationFormReflectX();
            case "cubism.editor-model.rotation-form.reflect-y" -> handles.rotationFormReflectY();
            case "cubism.editor-model.rotation-form.scale" -> handles.rotationFormScale();
            case "cubism.editor-model.rotation-source.base-angle" -> handles.rotationSourceBaseAngle();
            case "cubism.editor-model.rotation-source.keyforms" -> handles.rotationSourceKeyforms();
            case "cubism.editor-model.spline-curve-point.point" -> handles.splineCurvePointPoint();
            case "cubism.editor-model.spline-curve-point.set-point" -> handles.splineCurvePointSetPoint();
            case "cubism.editor-model.target-version.number" -> handles.targetVersionNumber();
            case "cubism.editor-model.texture-atlas.guid" -> handles.textureAtlasGuid();
            case "cubism.editor-model.texture-manager.all-model-images" -> handles.textureManagerAllModelImages();
            case "cubism.editor-model.texture-manager.texture-atlases" -> handles.textureManagerTextureAtlases();
            case "cubism.editor-model.undo.add" -> handles.undoAdd();
            case "cubism.editor-model.undo.add-listener" -> handles.undoAddListener();
            case "cubism.editor-model.undo.execute-undo" -> handles.undoExecuteUndo();
            case "cubism.editor-model.undo.local-simple-factory-create" -> handles.undoLocalSimpleFactoryCreate();
            case "cubism.editor-model.update-manager.selection-guid-list" -> handles.updateManagerSelectionGuidList();
            case "cubism.editor-model.vector.x" -> handles.vectorX();
            case "cubism.editor-model.vector.y" -> handles.vectorY();
            case "cubism.editor-model.warp-form.positions" -> handles.warpFormPositions();
            case "cubism.editor-model.warp-source.col" -> handles.warpSourceCol();
            case "cubism.editor-model.warp-source.keyforms" -> handles.warpSourceKeyforms();
            case "cubism.editor-model.warp-source.quad-transform" -> handles.warpSourceQuadTransform();
            case "cubism.editor-model.warp-source.row" -> handles.warpSourceRow();
            default -> throw unavailable(alias);
        };
    }

    static VerifiedMethodCallSite staticMethod(final GeneratedEditorObjectCallSites handles, final String alias) {
        return switch (alias) {
            case "cubism.editor-model.alpha-composition.values" -> handles.alphaCompositionValues();
            case "cubism.editor-model.app-controller.instance" -> handles.appControllerInstanceStatic();
            case "cubism.editor-model.art-path-drawing-curve-type.values" -> handles.artPathDrawingCurveTypeValues();
            case "cubism.editor-model.color-composition.values" -> handles.colorCompositionValues();
            case "cubism.editor-model.coord-type.canvas" -> handles.coordTypeCanvasStatic();
            case "cubism.editor-model.editable-mesh.gl-indices-default" -> handles.editableMeshGlIndicesDefaultStatic();
            case "cubism.editor-model.model-source.verify" -> handles.modelSourceVerifyStatic();
            default -> throw unavailable(alias);
        };
    }

    static WarpDivisionResampler.HostBridge warpHostBridge(final GeneratedEditorObjectWriteCallSites handles) {
        Objects.requireNonNull(handles, "handles");
        return new WarpDivisionResampler.HostBridge() {
            @Override
            public List<?> warpSourceKeyforms(final Object source) {
                try {
                    return handles.warpSourceKeyforms().invoke(source) instanceof List<?> list ? list : List.of();
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return List.of();
                }
            }

            @Override
            public List<?> sourceExtensions(final Object source) {
                try {
                    return handles.parameterControllableSourceExtensions().invoke(source) instanceof List<?> list
                            ? list
                            : List.of();
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return List.of();
                }
            }

            @Override
            public boolean isExtendedInterpolationExtension(final Object extension) {
                try {
                    return handles.extendedInterpolationClass().isInstance(extension);
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return false;
                }
            }

            @Override
            public boolean isExtendedInterpolationEnabled(final Object extension) {
                try {
                    return Boolean.TRUE.equals(
                            handles.extendedInterpolationEnabled().invoke(extension));
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return false;
                }
            }

            @Override
            public List<?> extendedNormalKeyforms(final Object extension) {
                try {
                    return handles.extendedInterpolationForms().invoke(extension) instanceof List<?> list
                            ? list
                            : List.of();
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return List.of();
                }
            }

            @Override
            public List<?> extendedMorphKeyforms(final Object extension) {
                try {
                    return handles.extendedInterpolationMorphForms().invoke(extension) instanceof List<?> list
                            ? list
                            : List.of();
                } catch (VerifiedAccessException unavailableInMinimalFixture) {
                    return List.of();
                }
            }

            @Override
            public float[] warpFormPositions(final Object form) {
                final Object raw = handles.warpFormPositions().invoke(form);
                if (raw instanceof float[] positions) {
                    return positions;
                }
                throw new IllegalStateException("Warp stored positions were not a float array.");
            }

            @Override
            public void setWarpFormPositions(final Object form, final float[] positions) {
                handles.warpFormSetPositions().invoke(form, positions);
            }

            @Override
            public void markFormUpdated(final Object form) {
                try {
                    handles.formSetUpdated().invoke(form);
                } catch (VerifiedAccessException ignored) {
                    // Optional refresh selector in minimal fixtures.
                }
            }

            @Override
            public void markDeformerSourceUpdated(final Object source) {
                try {
                    handles.deformerSourceSetUpdatedFlag().invoke(source);
                } catch (VerifiedAccessException ignored) {
                    // Optional refresh selector in minimal fixtures.
                }
            }

            @Override
            public void clearSubSelection() {
                try {
                    final Object app = handles.appControllerInstance().invokeStatic();
                    final Object document =
                            handles.appControllerCurrentDocument().invoke(app);
                    if (document == null) {
                        return;
                    }
                    final Object selector = handles.modelingDocumentSelector().invoke(document);
                    if (selector != null) {
                        handles.selectorClearSubSelection().invoke(selector);
                    }
                } catch (VerifiedAccessException ignored) {
                    // Optional selector in minimal fixtures.
                }
            }
        };
    }

    private static VerifiedAccessException unavailable(final String alias) {
        return new VerifiedAccessException(
                alias,
                VerifiedAccessException.FailureKind.RESOLUTION,
                "Verified host selector is unavailable in the access plan.",
                null);
    }

    private static VerifiedAccessException resolutionError(final String alias, final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }
}
