package dev.turboism.adapter.cubism.editor.object.callsites;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.HashMap;
import java.util.Map;

/**
 * Base prebound handle table for {@code dev.turboism.adapter.cubism.editor.object}.
 */
public abstract class EditorObjectBaseCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private final VerifiedCallSiteBundle bundle;
    private final Map<String, VerifiedMethodCallSite> methodsByAlias = new HashMap<>();
    private final VerifiedClassCheck aliasFormClass;
    private final VerifiedClassCheck aliasSourceClass;
    private final VerifiedClassCheck aliasClass;
    private final VerifiedClassCheck artPathBrushSettingClass;
    private final VerifiedClassCheck artPathFixWidthDataClass;
    private final VerifiedClassCheck artPathPointClass;
    private final VerifiedClassCheck artPathSpriteDataClass;
    private final VerifiedClassCheck artPathTextureUvDataClass;
    private final VerifiedClassCheck cArrayListClass;
    private final VerifiedClassCheck editableMeshExtensionClass;
    private final VerifiedClassCheck editableMeshClass;
    private final VerifiedClassCheck extendedInterpolationClass;
    private final VerifiedClassCheck keyformBindingClass;
    private final VerifiedClassCheck keyformGridClass;
    private final VerifiedClassCheck modelingDocumentClass;
    private final VerifiedClassCheck parameterControllableHandlerClass;
    private final VerifiedClassCheck parameterClass;
    private final VerifiedClassCheck partSourceClass;
    private final VerifiedClassCheck undoListenerClass;
    private final VerifiedClassCheck warpSourceClass;
    private final VerifiedConstructorCallSite newAliasIdCreate;
    private final VerifiedConstructorCallSite newAliasSourceCreate;
    private final VerifiedConstructorCallSite newArtPathBrushGuidCreate;
    private final VerifiedConstructorCallSite newArtPathBrushIdCreate;
    private final VerifiedConstructorCallSite newArtPathBrushCreate;
    private final VerifiedConstructorCallSite newArtPathSpriteDataCreate;
    private final VerifiedConstructorCallSite newCArrayListCreate;
    private final VerifiedConstructorCallSite newColorCreate;
    private final VerifiedConstructorCallSite newDeformerIdCreate;
    private final VerifiedConstructorCallSite newDrawableIdCreate;
    private final VerifiedConstructorCallSite newEditableMeshCreate;
    private final VerifiedConstructorCallSite newFloatColorCreate;
    private final VerifiedConstructorCallSite newGlueIdCreate;
    private final VerifiedConstructorCallSite newGroupUndoCreate;
    private final VerifiedConstructorCallSite newLambdaUndoCreate;
    private final VerifiedConstructorCallSite newListUndoCreate;
    private final VerifiedConstructorCallSite newSimpleUndoCreate;
    private final VerifiedConstructorCallSite newTextureInputModelImageCreate;
    private final VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate;
    private final VerifiedConstructorCallSite newArtMeshFormCreate;
    private final VerifiedConstructorCallSite newArtMeshSourceCreate;
    private final VerifiedConstructorCallSite newArtPathFormCreate;
    private final VerifiedConstructorCallSite newArtPathPointCreate;
    private final VerifiedConstructorCallSite newArtPathSourceCreate;
    private final VerifiedConstructorCallSite newCaffineCreate;
    private final VerifiedConstructorCallSite newConstValueConnectorCreate;
    private final VerifiedConstructorCallSite newEditableMeshExtensionCreate;
    private final VerifiedConstructorCallSite newEmptyFilterCreate;
    private final VerifiedConstructorCallSite newFilterValueCreate;
    private final VerifiedConstructorCallSite newFormGuidCreate;
    private final VerifiedConstructorCallSite newGlueFormCreate;
    private final VerifiedConstructorCallSite newGlueSourceCreate;
    private final VerifiedConstructorCallSite newImageResourceCreate;
    private final VerifiedConstructorCallSite newKeyformGridSourceCreate;
    private final VerifiedConstructorCallSite newLineInfoPickParamCreate;
    private final VerifiedConstructorCallSite newModelImageGroupCreate;
    private final VerifiedConstructorCallSite newModelImageCreate;
    private final VerifiedConstructorCallSite newPartFormCreate;
    private final VerifiedConstructorCallSite newPartIdCreate;
    private final VerifiedConstructorCallSite newPartSourceCreate;
    private final VerifiedConstructorCallSite newRotationFormCreate;
    private final VerifiedConstructorCallSite newRotationSourceCreate;
    private final VerifiedConstructorCallSite newTextureInputExtensionCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate;
    private final VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate;
    private final VerifiedConstructorCallSite newVectorCreate;
    private final VerifiedConstructorCallSite newVerifyCollectorCreate;
    private final VerifiedConstructorCallSite newWarpFormCreate;
    private final VerifiedConstructorCallSite newWarpSourceCreate;
    private final VerifiedMethodCallSite aliasWrite;
    private final VerifiedMethodCallSite deformerChangeTarget;
    private final VerifiedMethodCallSite formGuid;
    private final VerifiedMethodCallSite keyOnParameterBinding;
    private final VerifiedMethodCallSite keyOnParameterValue;
    private final VerifiedMethodCallSite keyformAccessKeyCoordinates;
    private final VerifiedMethodCallSite keyformBindingParameter;
    private final VerifiedMethodCallSite keyformGridFormsForGuid;
    private final VerifiedMethodCallSite keyformOnGridAccessKey;
    private final VerifiedMethodCallSite aliasFormDrawOrder;
    private final VerifiedMethodCallSite aliasFormMultiplyColor;
    private final VerifiedMethodCallSite aliasFormOpacity;
    private final VerifiedMethodCallSite aliasFormScreenColor;
    private final VerifiedMethodCallSite aliasFormSetDrawOrder;
    private final VerifiedMethodCallSite aliasFormSetOpacity;
    private final VerifiedMethodCallSite aliasHandlerCreateUndoForAllEdit;
    private final VerifiedMethodCallSite aliasSourceSetAdd;
    private final VerifiedMethodCallSite aliasSourceSetRemove;
    private final VerifiedMethodCallSite aliasSourceSetUpdateMap;
    private final VerifiedMethodCallSite aliasSourceAlphaComposition;
    private final VerifiedMethodCallSite aliasSourceCirculated;
    private final VerifiedMethodCallSite aliasSourceClipGuidList;
    private final VerifiedMethodCallSite aliasSourceColorComposition;
    private final VerifiedMethodCallSite aliasSourceDefaultKeyForm;
    private final VerifiedMethodCallSite aliasSourceHandler;
    private final VerifiedMethodCallSite aliasSourceInvertClippingMask;
    private final VerifiedMethodCallSite aliasSourceKeyforms;
    private final VerifiedMethodCallSite aliasSourceReferenceObjectGuid;
    private final VerifiedMethodCallSite aliasSourceSetAlphaComposition;
    private final VerifiedMethodCallSite aliasSourceSetColorComposition;
    private final VerifiedMethodCallSite aliasSourceSetId;
    private final VerifiedMethodCallSite aliasSourceSetInvertClippingMask;
    private final VerifiedMethodCallSite aliasSourceSetReferenceObjectGuid;
    private final VerifiedMethodCallSite aliasSourceSetUseOffscreen;
    private final VerifiedMethodCallSite aliasSourceUseOffscreen;
    private final VerifiedMethodCallSite aliasCurrentKeyform;
    private final VerifiedMethodCallSite alphaCompositionValues;
    private final VerifiedMethodCallSite appControllerCompletePack;
    private final VerifiedMethodCallSite appControllerCurrentDocument;
    private final VerifiedMethodCallSite appControllerMainFrame;
    private final VerifiedMethodCallSite appControllerUpdateManager;
    private final VerifiedMethodCallSite artMeshFormPositions;
    private final VerifiedMethodCallSite artMeshFormSetPositions;
    private final VerifiedMethodCallSite artMeshSourceClipGuidList;
    private final VerifiedMethodCallSite artMeshSourceGuid;
    private final VerifiedMethodCallSite artMeshSourceKeyforms;
    private final VerifiedMethodCallSite artMeshSourcePositions;
    private final VerifiedMethodCallSite artMeshSourceSetClipGuidList;
    private final VerifiedMethodCallSite artMeshSourceSetInvertedMask;
    private final VerifiedMethodCallSite artMeshCalculatedForm;
    private final VerifiedMethodCallSite artMeshInterpolatedForm;
    private final VerifiedMethodCallSite artMeshSource;
    private final VerifiedMethodCallSite artPathBrushSettingAddBrush;
    private final VerifiedMethodCallSite artPathBrushSettingBrushes;
    private final VerifiedMethodCallSite artPathBrushSettingRemoveBrush;
    private final VerifiedMethodCallSite artPathBrushAddTextureInput;
    private final VerifiedMethodCallSite artPathBrushCurrentTextureInput;
    private final VerifiedMethodCallSite artPathBrushFixWidthData;
    private final VerifiedMethodCallSite artPathBrushGuid;
    private final VerifiedMethodCallSite artPathBrushRemoveTextureInput;
    private final VerifiedMethodCallSite artPathBrushSetCurrentTextureInput;
    private final VerifiedMethodCallSite artPathBrushSetDrawingCurveType;
    private final VerifiedMethodCallSite artPathBrushSetId;
    private final VerifiedMethodCallSite artPathBrushSetName;
    private final VerifiedMethodCallSite artPathBrushSetSpriteData;
    private final VerifiedMethodCallSite artPathBrushSetWidthCoefficient;
    private final VerifiedMethodCallSite artPathBrushSpriteData;
    private final VerifiedMethodCallSite artPathBrushTextureUvData;
    private final VerifiedMethodCallSite artPathDefaultBrushSettingSetBrushGuid;
    private final VerifiedMethodCallSite artPathDefaultBrushSettingSetColor;
    private final VerifiedMethodCallSite artPathDefaultBrushSettingSetOpacity;
    private final VerifiedMethodCallSite artPathDefaultBrushSettingSetWidth;
    private final VerifiedMethodCallSite artPathDrawingCurveTypeValues;
    private final VerifiedMethodCallSite artPathFixWidthDataSetDownFixedWidth;
    private final VerifiedMethodCallSite artPathFixWidthDataSetUpFixedWidth;
    private final VerifiedMethodCallSite artPathFormPositions;
    private final VerifiedMethodCallSite artPathFormSetPositions;
    private final VerifiedMethodCallSite artPathPointId;
    private final VerifiedMethodCallSite artPathSourceBrushGuid;
    private final VerifiedMethodCallSite artPathSourceColorComposition;
    private final VerifiedMethodCallSite artPathSourceCreateUndoForBasicSettings;
    private final VerifiedMethodCallSite artPathSourceLineAlgorithm;
    private final VerifiedMethodCallSite artPathSourceSetBrushGuid;
    private final VerifiedMethodCallSite artPathSourceKeyforms;
    private final VerifiedMethodCallSite glueSourceKeyforms;
    private final VerifiedMethodCallSite partSourceKeyforms;
    private final VerifiedMethodCallSite rotationSourceKeyforms;
    private final VerifiedMethodCallSite warpSourceKeyforms;

    /**
     * Binds the base handles for the editor-object package.
     *
     * @param bundle prebound call-site bundle
     */
    protected EditorObjectBaseCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.aliasFormClass = bundle.bindClassOptional("cubism.editor-model.alias-form.class");
        this.aliasSourceClass = bundle.bindClassOptional("cubism.editor-model.alias-source.class");
        this.aliasClass = bundle.bindClassOptional("cubism.editor-model.alias.class");
        this.artPathBrushSettingClass = bundle.bindClassOptional("cubism.editor-model.art-path-brush-setting.class");
        this.artPathFixWidthDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-fix-width-data.class");
        this.artPathPointClass = bundle.bindClassOptional("cubism.editor-model.art-path-point.class");
        this.artPathSpriteDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-sprite-data.class");
        this.artPathTextureUvDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-texture-uv-data.class");
        this.cArrayListClass = bundle.bindClassOptional("cubism.editor-model.c-array-list.class");
        this.editableMeshExtensionClass = bundle.bindClassOptional("cubism.editor-model.editable-mesh-extension.class");
        this.editableMeshClass = bundle.bindClassOptional("cubism.editor-model.editable-mesh.class");
        this.extendedInterpolationClass = bundle.bindClassOptional("cubism.editor-model.extended-interpolation.class");
        this.keyformBindingClass = bundle.bindClassOptional("cubism.editor-model.keyform-binding.class");
        this.keyformGridClass = bundle.bindClassOptional("cubism.editor-model.keyform-grid.class");
        this.modelingDocumentClass = bundle.bindClassOptional("cubism.editor-model.modeling-document.class");
        this.parameterControllableHandlerClass =
                bundle.bindClassOptional("cubism.editor-model.parameter-controllable-handler.class");
        this.parameterClass = bundle.bindClassOptional("cubism.editor-model.parameter.class");
        this.partSourceClass = bundle.bindClassOptional("cubism.editor-model.part-source.class");
        this.undoListenerClass = bundle.bindClassOptional("cubism.editor-model.undo-listener.class");
        this.warpSourceClass = bundle.bindClassOptional("cubism.editor-model.warp-source.class");
        this.newAliasIdCreate = bundle.bindConstructorOptional("cubism.editor-model.alias-id.create");
        this.newAliasSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.alias-source.create");
        this.newArtPathBrushGuidCreate =
                bundle.bindConstructorOptional("cubism.editor-model.art-path-brush-guid.create");
        this.newArtPathBrushIdCreate = bundle.bindConstructorOptional("cubism.editor-model.art-path-brush-id.create");
        this.newArtPathBrushCreate = bundle.bindConstructorOptional("cubism.editor-model.art-path-brush.create");
        this.newArtPathSpriteDataCreate =
                bundle.bindConstructorOptional("cubism.editor-model.art-path-sprite-data.create");
        this.newCArrayListCreate = bundle.bindConstructorOptional("cubism.editor-model.c-array-list.create");
        this.newColorCreate = bundle.bindConstructorOptional("cubism.editor-model.color.create");
        this.newDeformerIdCreate = bundle.bindConstructorOptional("cubism.editor-model.deformer-id.create");
        this.newDrawableIdCreate = bundle.bindConstructorOptional("cubism.editor-model.drawable-id.create");
        this.newEditableMeshCreate = bundle.bindConstructorOptional("cubism.editor-model.editable-mesh.create");
        this.newFloatColorCreate = bundle.bindConstructorOptional("cubism.editor-model.float-color.create");
        this.newGlueIdCreate = bundle.bindConstructorOptional("cubism.editor-model.glue-id.create");
        this.newGroupUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.group-undo.create");
        this.newLambdaUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.lambda-undo.create");
        this.newListUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.list-undo.create");
        this.newSimpleUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.simple-undo.create");
        this.newTextureInputModelImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-model-image.create");
        this.newTextureInputTextureAtlasRegionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-texture-atlas-region.create");
        this.newArtMeshFormCreate = bundle.bindConstructorOptional("cubism.editor-model.art-mesh-form.create");
        this.newArtMeshSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.art-mesh-source.create");
        this.newArtPathFormCreate = bundle.bindConstructorOptional("cubism.editor-model.art-path-form.create");
        this.newArtPathPointCreate = bundle.bindConstructorOptional("cubism.editor-model.art-path-point.create");
        this.newArtPathSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.art-path-source.create");
        this.newCaffineCreate = bundle.bindConstructorOptional("cubism.editor-model.caffine.create");
        this.newConstValueConnectorCreate =
                bundle.bindConstructorOptional("cubism.editor-model.const-value-connector.create");
        this.newEditableMeshExtensionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.editable-mesh-extension.create");
        this.newEmptyFilterCreate = bundle.bindConstructorOptional("cubism.editor-model.empty-filter.create");
        this.newFilterValueCreate = bundle.bindConstructorOptional("cubism.editor-model.filter-value.create");
        this.newFormGuidCreate = bundle.bindConstructorOptional("cubism.editor-model.form-guid.create");
        this.newGlueFormCreate = bundle.bindConstructorOptional("cubism.editor-model.glue-form.create");
        this.newGlueSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.glue-source.create");
        this.newImageResourceCreate = bundle.bindConstructorOptional("cubism.editor-model.image-resource.create");
        this.newKeyformGridSourceCreate =
                bundle.bindConstructorOptional("cubism.editor-model.keyform-grid-source.create");
        this.newLineInfoPickParamCreate =
                bundle.bindConstructorOptional("cubism.editor-model.line-info-pick-param.create");
        this.newModelImageGroupCreate = bundle.bindConstructorOptional("cubism.editor-model.model-image-group.create");
        this.newModelImageCreate = bundle.bindConstructorOptional("cubism.editor-model.model-image.create");
        this.newPartFormCreate = bundle.bindConstructorOptional("cubism.editor-model.part-form.create");
        this.newPartIdCreate = bundle.bindConstructorOptional("cubism.editor-model.part-id.create");
        this.newPartSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.part-source.create");
        this.newRotationFormCreate = bundle.bindConstructorOptional("cubism.editor-model.rotation-form.create");
        this.newRotationSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.rotation-source.create");
        this.newTextureInputExtensionCreate =
                bundle.bindConstructorOptional("cubism.editor-model.texture-input-extension.create");
        this.newUndoAddRemoveModelImageGroupCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-model-image-group.create");
        this.newUndoAddRemoveModelImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-remove-model-image.create");
        this.newVectorCreate = bundle.bindConstructorOptional("cubism.editor-model.vector.create");
        this.newVerifyCollectorCreate = bundle.bindConstructorOptional("cubism.editor-model.verify-collector.create");
        this.newWarpFormCreate = bundle.bindConstructorOptional("cubism.editor-model.warp-form.create");
        this.newWarpSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.warp-source.create");
        this.aliasWrite = bundle.bindOptional("cubism.alias.write");
        this.deformerChangeTarget = bundle.bindOptional("cubism.deformer.change-target");
        this.formGuid = bundle.bindOptional("cubism.editor-history.semantic.form.guid");
        this.keyOnParameterBinding = bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.binding");
        this.keyOnParameterValue = bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.value");
        this.keyformAccessKeyCoordinates =
                bundle.bindOptional("cubism.editor-history.semantic.keyform-access-key.coordinates");
        this.keyformBindingParameter = bundle.bindOptional("cubism.editor-history.semantic.keyform-binding.parameter");
        this.keyformGridFormsForGuid =
                bundle.bindOptional("cubism.editor-history.semantic.keyform-grid.forms-for-guid");
        this.keyformOnGridAccessKey = bundle.bindOptional("cubism.editor-history.semantic.keyform-on-grid.access-key");
        this.aliasFormDrawOrder = bundle.bindOptional("cubism.editor-model.alias-form.draw-order");
        this.aliasFormMultiplyColor = bundle.bindOptional("cubism.editor-model.alias-form.multiply-color");
        this.aliasFormOpacity = bundle.bindOptional("cubism.editor-model.alias-form.opacity");
        this.aliasFormScreenColor = bundle.bindOptional("cubism.editor-model.alias-form.screen-color");
        this.aliasFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.alias-form.set-draw-order");
        this.aliasFormSetOpacity = bundle.bindOptional("cubism.editor-model.alias-form.set-opacity");
        this.aliasHandlerCreateUndoForAllEdit =
                bundle.bindOptional("cubism.editor-model.alias-handler.create-undo-for-all-edit");
        this.aliasSourceSetAdd = bundle.bindOptional("cubism.editor-model.alias-source-set.add");
        this.aliasSourceSetRemove = bundle.bindOptional("cubism.editor-model.alias-source-set.remove");
        this.aliasSourceSetUpdateMap = bundle.bindOptional("cubism.editor-model.alias-source-set.update-map");
        this.aliasSourceAlphaComposition = bundle.bindOptional("cubism.editor-model.alias-source.alpha-composition");
        this.aliasSourceCirculated = bundle.bindOptional("cubism.editor-model.alias-source.circulated");
        this.aliasSourceClipGuidList = bundle.bindOptional("cubism.editor-model.alias-source.clip-guid-list");
        this.aliasSourceColorComposition = bundle.bindOptional("cubism.editor-model.alias-source.color-composition");
        this.aliasSourceDefaultKeyForm = bundle.bindOptional("cubism.editor-model.alias-source.default-key-form");
        this.aliasSourceHandler = bundle.bindOptional("cubism.editor-model.alias-source.handler");
        this.aliasSourceInvertClippingMask =
                bundle.bindOptional("cubism.editor-model.alias-source.invert-clipping-mask");
        this.aliasSourceKeyforms = bundle.bindOptional("cubism.editor-model.alias-source.keyforms");
        this.aliasSourceReferenceObjectGuid =
                bundle.bindOptional("cubism.editor-model.alias-source.reference-object-guid");
        this.aliasSourceSetAlphaComposition =
                bundle.bindOptional("cubism.editor-model.alias-source.set-alpha-composition");
        this.aliasSourceSetColorComposition =
                bundle.bindOptional("cubism.editor-model.alias-source.set-color-composition");
        this.aliasSourceSetId = bundle.bindOptional("cubism.editor-model.alias-source.set-id");
        this.aliasSourceSetInvertClippingMask =
                bundle.bindOptional("cubism.editor-model.alias-source.set-invert-clipping-mask");
        this.aliasSourceSetReferenceObjectGuid =
                bundle.bindOptional("cubism.editor-model.alias-source.set-reference-object-guid");
        this.aliasSourceSetUseOffscreen = bundle.bindOptional("cubism.editor-model.alias-source.set-use-offscreen");
        this.aliasSourceUseOffscreen = bundle.bindOptional("cubism.editor-model.alias-source.use-offscreen");
        this.aliasCurrentKeyform = bundle.bindOptional("cubism.editor-model.alias.current-keyform");
        this.alphaCompositionValues = bundle.bindStaticOptional("cubism.editor-model.alpha-composition.values");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.appControllerMainFrame = bundle.bindOptional("cubism.editor-model.app-controller.main-frame");
        this.appControllerUpdateManager = bundle.bindOptional("cubism.editor-model.app-controller.update-manager");
        this.artMeshFormPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.positions");
        this.artMeshFormSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.set-positions");
        this.artMeshSourceClipGuidList = bundle.bindOptional("cubism.editor-model.art-mesh-source.clip-guid-list");
        this.artMeshSourceGuid = bundle.bindOptional("cubism.editor-model.art-mesh-source.guid");
        this.artMeshSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-mesh-source.keyforms");
        this.artMeshSourcePositions = bundle.bindOptional("cubism.editor-model.art-mesh-source.positions");
        this.artMeshSourceSetClipGuidList =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-clip-guid-list");
        this.artMeshSourceSetInvertedMask =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-inverted-mask");
        this.artMeshCalculatedForm = bundle.bindOptional("cubism.editor-model.art-mesh.calculated-form");
        this.artMeshInterpolatedForm = bundle.bindOptional("cubism.editor-model.art-mesh.interpolated-form");
        this.artMeshSource = bundle.bindOptional("cubism.editor-model.art-mesh.source");
        this.artPathBrushSettingAddBrush = bundle.bindOptional("cubism.editor-model.art-path-brush-setting.add-brush");
        this.artPathBrushSettingBrushes = bundle.bindOptional("cubism.editor-model.art-path-brush-setting.brushes");
        this.artPathBrushSettingRemoveBrush =
                bundle.bindOptional("cubism.editor-model.art-path-brush-setting.remove-brush");
        this.artPathBrushAddTextureInput = bundle.bindOptional("cubism.editor-model.art-path-brush.add-texture-input");
        this.artPathBrushCurrentTextureInput =
                bundle.bindOptional("cubism.editor-model.art-path-brush.current-texture-input");
        this.artPathBrushFixWidthData = bundle.bindOptional("cubism.editor-model.art-path-brush.fix-width-data");
        this.artPathBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-brush.guid");
        this.artPathBrushRemoveTextureInput =
                bundle.bindOptional("cubism.editor-model.art-path-brush.remove-texture-input");
        this.artPathBrushSetCurrentTextureInput =
                bundle.bindOptional("cubism.editor-model.art-path-brush.set-current-texture-input");
        this.artPathBrushSetDrawingCurveType =
                bundle.bindOptional("cubism.editor-model.art-path-brush.set-drawing-curve-type");
        this.artPathBrushSetId = bundle.bindOptional("cubism.editor-model.art-path-brush.set-id");
        this.artPathBrushSetName = bundle.bindOptional("cubism.editor-model.art-path-brush.set-name");
        this.artPathBrushSetSpriteData = bundle.bindOptional("cubism.editor-model.art-path-brush.set-sprite-data");
        this.artPathBrushSetWidthCoefficient =
                bundle.bindOptional("cubism.editor-model.art-path-brush.set-width-coefficient");
        this.artPathBrushSpriteData = bundle.bindOptional("cubism.editor-model.art-path-brush.sprite-data");
        this.artPathBrushTextureUvData = bundle.bindOptional("cubism.editor-model.art-path-brush.texture-uv-data");
        this.artPathDefaultBrushSettingSetBrushGuid =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.set-brush-guid");
        this.artPathDefaultBrushSettingSetColor =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.set-color");
        this.artPathDefaultBrushSettingSetOpacity =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.set-opacity");
        this.artPathDefaultBrushSettingSetWidth =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.set-width");
        this.artPathDrawingCurveTypeValues =
                bundle.bindStaticOptional("cubism.editor-model.art-path-drawing-curve-type.values");
        this.artPathFixWidthDataSetDownFixedWidth =
                bundle.bindOptional("cubism.editor-model.art-path-fix-width-data.set-down-fixed-width");
        this.artPathFixWidthDataSetUpFixedWidth =
                bundle.bindOptional("cubism.editor-model.art-path-fix-width-data.set-up-fixed-width");
        this.artPathFormPositions = bundle.bindOptional("cubism.editor-model.art-path-form.positions");
        this.artPathFormSetPositions = bundle.bindOptional("cubism.editor-model.art-path-form.set-positions");
        this.artPathPointId = bundle.bindOptional("cubism.editor-model.art-path-point.id");
        this.artPathSourceBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-source.brush-guid");
        this.artPathSourceColorComposition =
                bundle.bindOptional("cubism.editor-model.art-path-source.color-composition");
        this.artPathSourceCreateUndoForBasicSettings =
                bundle.bindOptional("cubism.editor-model.art-path-source.create-undo-for-basic-settings");
        this.artPathSourceLineAlgorithm = bundle.bindOptional("cubism.editor-model.art-path-source.line-algorithm");
        this.artPathSourceSetBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-source.set-brush-guid");
        this.artPathSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-path-source.keyforms");
        this.glueSourceKeyforms = bundle.bindOptional("cubism.editor-model.glue-source.keyforms");
        this.partSourceKeyforms = bundle.bindOptional("cubism.editor-model.part-source.keyforms");
        this.rotationSourceKeyforms = bundle.bindOptional("cubism.editor-model.rotation-source.keyforms");
        this.warpSourceKeyforms = bundle.bindOptional("cubism.editor-model.warp-source.keyforms");
        registerMethod("cubism.alias.write", aliasWrite);
        registerMethod("cubism.deformer.change-target", deformerChangeTarget);
        registerMethod("cubism.editor-history.semantic.form.guid", formGuid);
        registerMethod("cubism.editor-history.semantic.key-on-parameter.binding", keyOnParameterBinding);
        registerMethod("cubism.editor-history.semantic.key-on-parameter.value", keyOnParameterValue);
        registerMethod("cubism.editor-history.semantic.keyform-access-key.coordinates", keyformAccessKeyCoordinates);
        registerMethod("cubism.editor-history.semantic.keyform-binding.parameter", keyformBindingParameter);
        registerMethod("cubism.editor-history.semantic.keyform-grid.forms-for-guid", keyformGridFormsForGuid);
        registerMethod("cubism.editor-history.semantic.keyform-on-grid.access-key", keyformOnGridAccessKey);
        registerMethod("cubism.editor-model.alias-form.draw-order", aliasFormDrawOrder);
        registerMethod("cubism.editor-model.alias-form.multiply-color", aliasFormMultiplyColor);
        registerMethod("cubism.editor-model.alias-form.opacity", aliasFormOpacity);
        registerMethod("cubism.editor-model.alias-form.screen-color", aliasFormScreenColor);
        registerMethod("cubism.editor-model.alias-form.set-draw-order", aliasFormSetDrawOrder);
        registerMethod("cubism.editor-model.alias-form.set-opacity", aliasFormSetOpacity);
        registerMethod("cubism.editor-model.alias-handler.create-undo-for-all-edit", aliasHandlerCreateUndoForAllEdit);
        registerMethod("cubism.editor-model.alias-source-set.add", aliasSourceSetAdd);
        registerMethod("cubism.editor-model.alias-source-set.remove", aliasSourceSetRemove);
        registerMethod("cubism.editor-model.alias-source-set.update-map", aliasSourceSetUpdateMap);
        registerMethod("cubism.editor-model.alias-source.alpha-composition", aliasSourceAlphaComposition);
        registerMethod("cubism.editor-model.alias-source.circulated", aliasSourceCirculated);
        registerMethod("cubism.editor-model.alias-source.clip-guid-list", aliasSourceClipGuidList);
        registerMethod("cubism.editor-model.alias-source.color-composition", aliasSourceColorComposition);
        registerMethod("cubism.editor-model.alias-source.default-key-form", aliasSourceDefaultKeyForm);
        registerMethod("cubism.editor-model.alias-source.handler", aliasSourceHandler);
        registerMethod("cubism.editor-model.alias-source.invert-clipping-mask", aliasSourceInvertClippingMask);
        registerMethod("cubism.editor-model.alias-source.keyforms", aliasSourceKeyforms);
        registerMethod("cubism.editor-model.alias-source.reference-object-guid", aliasSourceReferenceObjectGuid);
        registerMethod("cubism.editor-model.alias-source.set-alpha-composition", aliasSourceSetAlphaComposition);
        registerMethod("cubism.editor-model.alias-source.set-color-composition", aliasSourceSetColorComposition);
        registerMethod("cubism.editor-model.alias-source.set-id", aliasSourceSetId);
        registerMethod("cubism.editor-model.alias-source.set-invert-clipping-mask", aliasSourceSetInvertClippingMask);
        registerMethod("cubism.editor-model.alias-source.set-reference-object-guid", aliasSourceSetReferenceObjectGuid);
        registerMethod("cubism.editor-model.alias-source.set-use-offscreen", aliasSourceSetUseOffscreen);
        registerMethod("cubism.editor-model.alias-source.use-offscreen", aliasSourceUseOffscreen);
        registerMethod("cubism.editor-model.alias.current-keyform", aliasCurrentKeyform);
        registerMethod("cubism.editor-model.alpha-composition.values", alphaCompositionValues);
        registerMethod("cubism.editor-model.app-controller.complete-pack", appControllerCompletePack);
        registerMethod("cubism.editor-model.app-controller.current-document", appControllerCurrentDocument);
        registerMethod("cubism.editor-model.app-controller.main-frame", appControllerMainFrame);
        registerMethod("cubism.editor-model.app-controller.update-manager", appControllerUpdateManager);
        registerMethod("cubism.editor-model.art-mesh-form.positions", artMeshFormPositions);
        registerMethod("cubism.editor-model.art-mesh-form.set-positions", artMeshFormSetPositions);
        registerMethod("cubism.editor-model.art-mesh-source.clip-guid-list", artMeshSourceClipGuidList);
        registerMethod("cubism.editor-model.art-mesh-source.guid", artMeshSourceGuid);
        registerMethod("cubism.editor-model.art-mesh-source.keyforms", artMeshSourceKeyforms);
        registerMethod("cubism.editor-model.art-mesh-source.positions", artMeshSourcePositions);
        registerMethod("cubism.editor-model.art-mesh-source.set-clip-guid-list", artMeshSourceSetClipGuidList);
        registerMethod("cubism.editor-model.art-mesh-source.set-inverted-mask", artMeshSourceSetInvertedMask);
        registerMethod("cubism.editor-model.art-mesh.calculated-form", artMeshCalculatedForm);
        registerMethod("cubism.editor-model.art-mesh.interpolated-form", artMeshInterpolatedForm);
        registerMethod("cubism.editor-model.art-mesh.source", artMeshSource);
        registerMethod("cubism.editor-model.art-path-brush-setting.add-brush", artPathBrushSettingAddBrush);
        registerMethod("cubism.editor-model.art-path-brush-setting.brushes", artPathBrushSettingBrushes);
        registerMethod("cubism.editor-model.art-path-brush-setting.remove-brush", artPathBrushSettingRemoveBrush);
        registerMethod("cubism.editor-model.art-path-brush.add-texture-input", artPathBrushAddTextureInput);
        registerMethod("cubism.editor-model.art-path-brush.current-texture-input", artPathBrushCurrentTextureInput);
        registerMethod("cubism.editor-model.art-path-brush.fix-width-data", artPathBrushFixWidthData);
        registerMethod("cubism.editor-model.art-path-brush.guid", artPathBrushGuid);
        registerMethod("cubism.editor-model.art-path-brush.remove-texture-input", artPathBrushRemoveTextureInput);
        registerMethod(
                "cubism.editor-model.art-path-brush.set-current-texture-input", artPathBrushSetCurrentTextureInput);
        registerMethod("cubism.editor-model.art-path-brush.set-drawing-curve-type", artPathBrushSetDrawingCurveType);
        registerMethod("cubism.editor-model.art-path-brush.set-id", artPathBrushSetId);
        registerMethod("cubism.editor-model.art-path-brush.set-name", artPathBrushSetName);
        registerMethod("cubism.editor-model.art-path-brush.set-sprite-data", artPathBrushSetSpriteData);
        registerMethod("cubism.editor-model.art-path-brush.set-width-coefficient", artPathBrushSetWidthCoefficient);
        registerMethod("cubism.editor-model.art-path-brush.sprite-data", artPathBrushSpriteData);
        registerMethod("cubism.editor-model.art-path-brush.texture-uv-data", artPathBrushTextureUvData);
        registerMethod(
                "cubism.editor-model.art-path-default-brush-setting.set-brush-guid",
                artPathDefaultBrushSettingSetBrushGuid);
        registerMethod(
                "cubism.editor-model.art-path-default-brush-setting.set-color", artPathDefaultBrushSettingSetColor);
        registerMethod(
                "cubism.editor-model.art-path-default-brush-setting.set-opacity", artPathDefaultBrushSettingSetOpacity);
        registerMethod(
                "cubism.editor-model.art-path-default-brush-setting.set-width", artPathDefaultBrushSettingSetWidth);
        registerMethod("cubism.editor-model.art-path-drawing-curve-type.values", artPathDrawingCurveTypeValues);
        registerMethod(
                "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width",
                artPathFixWidthDataSetDownFixedWidth);
        registerMethod(
                "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width", artPathFixWidthDataSetUpFixedWidth);
        registerMethod("cubism.editor-model.art-path-form.positions", artPathFormPositions);
        registerMethod("cubism.editor-model.art-path-form.set-positions", artPathFormSetPositions);
        registerMethod("cubism.editor-model.art-path-point.id", artPathPointId);
        registerMethod("cubism.editor-model.art-path-source.brush-guid", artPathSourceBrushGuid);
        registerMethod("cubism.editor-model.art-path-source.color-composition", artPathSourceColorComposition);
        registerMethod(
                "cubism.editor-model.art-path-source.create-undo-for-basic-settings",
                artPathSourceCreateUndoForBasicSettings);
        registerMethod("cubism.editor-model.art-path-source.line-algorithm", artPathSourceLineAlgorithm);
        registerMethod("cubism.editor-model.art-path-source.set-brush-guid", artPathSourceSetBrushGuid);
        registerMethod("cubism.editor-model.art-path-source.keyforms", artPathSourceKeyforms);
        registerMethod("cubism.editor-model.glue-source.keyforms", glueSourceKeyforms);
        registerMethod("cubism.editor-model.part-source.keyforms", partSourceKeyforms);
        registerMethod("cubism.editor-model.rotation-source.keyforms", rotationSourceKeyforms);
        registerMethod("cubism.editor-model.warp-source.keyforms", warpSourceKeyforms);
    }

    /**
     * Reports whether the underlying handle bundle has been closed.
     *
     * @return {@code true} if closed
     */
    protected boolean isBundleClosed() {
        return bundle.isClosed();
    }

    @Override
    public void close() {
        bundle.close();
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasFormClass() {
        return require(aliasFormClass, "cubism.editor-model.alias-form.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasSourceClass() {
        return require(aliasSourceClass, "cubism.editor-model.alias-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasClass() {
        return require(aliasClass, "cubism.editor-model.alias.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathBrushSettingClass() {
        return require(artPathBrushSettingClass, "cubism.editor-model.art-path-brush-setting.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathFixWidthDataClass() {
        return require(artPathFixWidthDataClass, "cubism.editor-model.art-path-fix-width-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathPointClass() {
        return require(artPathPointClass, "cubism.editor-model.art-path-point.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathSpriteDataClass() {
        return require(artPathSpriteDataClass, "cubism.editor-model.art-path-sprite-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathTextureUvDataClass() {
        return require(artPathTextureUvDataClass, "cubism.editor-model.art-path-texture-uv-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck cArrayListClass() {
        return require(cArrayListClass, "cubism.editor-model.c-array-list.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck editableMeshExtensionClass() {
        return require(editableMeshExtensionClass, "cubism.editor-model.editable-mesh-extension.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck editableMeshClass() {
        return require(editableMeshClass, "cubism.editor-model.editable-mesh.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck extendedInterpolationClass() {
        return require(extendedInterpolationClass, "cubism.editor-model.extended-interpolation.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck keyformBindingClass() {
        return require(keyformBindingClass, "cubism.editor-model.keyform-binding.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck keyformGridClass() {
        return require(keyformGridClass, "cubism.editor-model.keyform-grid.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck modelingDocumentClass() {
        return require(modelingDocumentClass, "cubism.editor-model.modeling-document.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck parameterControllableHandlerClass() {
        return require(parameterControllableHandlerClass, "cubism.editor-model.parameter-controllable-handler.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck parameterClass() {
        return require(parameterClass, "cubism.editor-model.parameter.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck partSourceClass() {
        return require(partSourceClass, "cubism.editor-model.part-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck undoListenerClass() {
        return require(undoListenerClass, "cubism.editor-model.undo-listener.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck warpSourceClass() {
        return require(warpSourceClass, "cubism.editor-model.warp-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newAliasIdCreate() {
        return require(newAliasIdCreate, "cubism.editor-model.alias-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newAliasSourceCreate() {
        return require(newAliasSourceCreate, "cubism.editor-model.alias-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushGuidCreate() {
        return require(newArtPathBrushGuidCreate, "cubism.editor-model.art-path-brush-guid.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushIdCreate() {
        return require(newArtPathBrushIdCreate, "cubism.editor-model.art-path-brush-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushCreate() {
        return require(newArtPathBrushCreate, "cubism.editor-model.art-path-brush.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathSpriteDataCreate() {
        return require(newArtPathSpriteDataCreate, "cubism.editor-model.art-path-sprite-data.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newCArrayListCreate() {
        return require(newCArrayListCreate, "cubism.editor-model.c-array-list.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newColorCreate() {
        return require(newColorCreate, "cubism.editor-model.color.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newDeformerIdCreate() {
        return require(newDeformerIdCreate, "cubism.editor-model.deformer-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newDrawableIdCreate() {
        return require(newDrawableIdCreate, "cubism.editor-model.drawable-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEditableMeshCreate() {
        return require(newEditableMeshCreate, "cubism.editor-model.editable-mesh.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFloatColorCreate() {
        return require(newFloatColorCreate, "cubism.editor-model.float-color.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueIdCreate() {
        return require(newGlueIdCreate, "cubism.editor-model.glue-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGroupUndoCreate() {
        return require(newGroupUndoCreate, "cubism.editor-model.group-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newLambdaUndoCreate() {
        return require(newLambdaUndoCreate, "cubism.editor-model.lambda-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newListUndoCreate() {
        return require(newListUndoCreate, "cubism.editor-model.list-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newSimpleUndoCreate() {
        return require(newSimpleUndoCreate, "cubism.editor-model.simple-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputModelImageCreate() {
        return require(newTextureInputModelImageCreate, "cubism.editor-model.texture-input-model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate() {
        return require(
                newTextureInputTextureAtlasRegionCreate,
                "cubism.editor-model.texture-input-texture-atlas-region.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtMeshFormCreate() {
        return require(newArtMeshFormCreate, "cubism.editor-model.art-mesh-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtMeshSourceCreate() {
        return require(newArtMeshSourceCreate, "cubism.editor-model.art-mesh-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathFormCreate() {
        return require(newArtPathFormCreate, "cubism.editor-model.art-path-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathPointCreate() {
        return require(newArtPathPointCreate, "cubism.editor-model.art-path-point.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathSourceCreate() {
        return require(newArtPathSourceCreate, "cubism.editor-model.art-path-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newCaffineCreate() {
        return require(newCaffineCreate, "cubism.editor-model.caffine.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newConstValueConnectorCreate() {
        return require(newConstValueConnectorCreate, "cubism.editor-model.const-value-connector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEditableMeshExtensionCreate() {
        return require(newEditableMeshExtensionCreate, "cubism.editor-model.editable-mesh-extension.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEmptyFilterCreate() {
        return require(newEmptyFilterCreate, "cubism.editor-model.empty-filter.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFilterValueCreate() {
        return require(newFilterValueCreate, "cubism.editor-model.filter-value.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFormGuidCreate() {
        return require(newFormGuidCreate, "cubism.editor-model.form-guid.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueFormCreate() {
        return require(newGlueFormCreate, "cubism.editor-model.glue-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueSourceCreate() {
        return require(newGlueSourceCreate, "cubism.editor-model.glue-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newImageResourceCreate() {
        return require(newImageResourceCreate, "cubism.editor-model.image-resource.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newKeyformGridSourceCreate() {
        return require(newKeyformGridSourceCreate, "cubism.editor-model.keyform-grid-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newLineInfoPickParamCreate() {
        return require(newLineInfoPickParamCreate, "cubism.editor-model.line-info-pick-param.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newModelImageGroupCreate() {
        return require(newModelImageGroupCreate, "cubism.editor-model.model-image-group.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newModelImageCreate() {
        return require(newModelImageCreate, "cubism.editor-model.model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartFormCreate() {
        return require(newPartFormCreate, "cubism.editor-model.part-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartIdCreate() {
        return require(newPartIdCreate, "cubism.editor-model.part-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartSourceCreate() {
        return require(newPartSourceCreate, "cubism.editor-model.part-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newRotationFormCreate() {
        return require(newRotationFormCreate, "cubism.editor-model.rotation-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newRotationSourceCreate() {
        return require(newRotationSourceCreate, "cubism.editor-model.rotation-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputExtensionCreate() {
        return require(newTextureInputExtensionCreate, "cubism.editor-model.texture-input-extension.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate() {
        return require(
                newUndoAddRemoveModelImageGroupCreate, "cubism.editor-model.undo-add-remove-model-image-group.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate() {
        return require(newUndoAddRemoveModelImageCreate, "cubism.editor-model.undo-add-remove-model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newVectorCreate() {
        return require(newVectorCreate, "cubism.editor-model.vector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newVerifyCollectorCreate() {
        return require(newVerifyCollectorCreate, "cubism.editor-model.verify-collector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newWarpFormCreate() {
        return require(newWarpFormCreate, "cubism.editor-model.warp-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newWarpSourceCreate() {
        return require(newWarpSourceCreate, "cubism.editor-model.warp-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasWrite() {
        return require(aliasWrite, "cubism.alias.write");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite deformerChangeTarget() {
        return require(deformerChangeTarget, "cubism.deformer.change-target");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite formGuid() {
        return require(formGuid, "cubism.editor-history.semantic.form.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyOnParameterBinding() {
        return require(keyOnParameterBinding, "cubism.editor-history.semantic.key-on-parameter.binding");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyOnParameterValue() {
        return require(keyOnParameterValue, "cubism.editor-history.semantic.key-on-parameter.value");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return require(keyformAccessKeyCoordinates, "cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformBindingParameter() {
        return require(keyformBindingParameter, "cubism.editor-history.semantic.keyform-binding.parameter");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformGridFormsForGuid() {
        return require(keyformGridFormsForGuid, "cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformOnGridAccessKey() {
        return require(keyformOnGridAccessKey, "cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormDrawOrder() {
        return require(aliasFormDrawOrder, "cubism.editor-model.alias-form.draw-order");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormMultiplyColor() {
        return require(aliasFormMultiplyColor, "cubism.editor-model.alias-form.multiply-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormOpacity() {
        return require(aliasFormOpacity, "cubism.editor-model.alias-form.opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormScreenColor() {
        return require(aliasFormScreenColor, "cubism.editor-model.alias-form.screen-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormSetDrawOrder() {
        return require(aliasFormSetDrawOrder, "cubism.editor-model.alias-form.set-draw-order");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormSetOpacity() {
        return require(aliasFormSetOpacity, "cubism.editor-model.alias-form.set-opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasHandlerCreateUndoForAllEdit() {
        return require(aliasHandlerCreateUndoForAllEdit, "cubism.editor-model.alias-handler.create-undo-for-all-edit");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetAdd() {
        return require(aliasSourceSetAdd, "cubism.editor-model.alias-source-set.add");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetRemove() {
        return require(aliasSourceSetRemove, "cubism.editor-model.alias-source-set.remove");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetUpdateMap() {
        return require(aliasSourceSetUpdateMap, "cubism.editor-model.alias-source-set.update-map");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceAlphaComposition() {
        return require(aliasSourceAlphaComposition, "cubism.editor-model.alias-source.alpha-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceCirculated() {
        return require(aliasSourceCirculated, "cubism.editor-model.alias-source.circulated");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceClipGuidList() {
        return require(aliasSourceClipGuidList, "cubism.editor-model.alias-source.clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceColorComposition() {
        return require(aliasSourceColorComposition, "cubism.editor-model.alias-source.color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceDefaultKeyForm() {
        return require(aliasSourceDefaultKeyForm, "cubism.editor-model.alias-source.default-key-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceHandler() {
        return require(aliasSourceHandler, "cubism.editor-model.alias-source.handler");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceInvertClippingMask() {
        return require(aliasSourceInvertClippingMask, "cubism.editor-model.alias-source.invert-clipping-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceKeyforms() {
        return require(aliasSourceKeyforms, "cubism.editor-model.alias-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceReferenceObjectGuid() {
        return require(aliasSourceReferenceObjectGuid, "cubism.editor-model.alias-source.reference-object-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetAlphaComposition() {
        return require(aliasSourceSetAlphaComposition, "cubism.editor-model.alias-source.set-alpha-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetColorComposition() {
        return require(aliasSourceSetColorComposition, "cubism.editor-model.alias-source.set-color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetId() {
        return require(aliasSourceSetId, "cubism.editor-model.alias-source.set-id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetInvertClippingMask() {
        return require(aliasSourceSetInvertClippingMask, "cubism.editor-model.alias-source.set-invert-clipping-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetReferenceObjectGuid() {
        return require(aliasSourceSetReferenceObjectGuid, "cubism.editor-model.alias-source.set-reference-object-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetUseOffscreen() {
        return require(aliasSourceSetUseOffscreen, "cubism.editor-model.alias-source.set-use-offscreen");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceUseOffscreen() {
        return require(aliasSourceUseOffscreen, "cubism.editor-model.alias-source.use-offscreen");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasCurrentKeyform() {
        return require(aliasCurrentKeyform, "cubism.editor-model.alias.current-keyform");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite alphaCompositionValues() {
        return require(alphaCompositionValues, "cubism.editor-model.alpha-composition.values");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerMainFrame() {
        return require(appControllerMainFrame, "cubism.editor-model.app-controller.main-frame");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerUpdateManager() {
        return require(appControllerUpdateManager, "cubism.editor-model.app-controller.update-manager");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshFormSetPositions() {
        return require(artMeshFormSetPositions, "cubism.editor-model.art-mesh-form.set-positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return require(artMeshSourceClipGuidList, "cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceGuid() {
        return require(artMeshSourceGuid, "cubism.editor-model.art-mesh-source.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceKeyforms() {
        return require(artMeshSourceKeyforms, "cubism.editor-model.art-mesh-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourcePositions() {
        return require(artMeshSourcePositions, "cubism.editor-model.art-mesh-source.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceSetClipGuidList() {
        return require(artMeshSourceSetClipGuidList, "cubism.editor-model.art-mesh-source.set-clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceSetInvertedMask() {
        return require(artMeshSourceSetInvertedMask, "cubism.editor-model.art-mesh-source.set-inverted-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshCalculatedForm() {
        return require(artMeshCalculatedForm, "cubism.editor-model.art-mesh.calculated-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshInterpolatedForm() {
        return require(artMeshInterpolatedForm, "cubism.editor-model.art-mesh.interpolated-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSource() {
        return require(artMeshSource, "cubism.editor-model.art-mesh.source");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingAddBrush() {
        return require(artPathBrushSettingAddBrush, "cubism.editor-model.art-path-brush-setting.add-brush");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingBrushes() {
        return require(artPathBrushSettingBrushes, "cubism.editor-model.art-path-brush-setting.brushes");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingRemoveBrush() {
        return require(artPathBrushSettingRemoveBrush, "cubism.editor-model.art-path-brush-setting.remove-brush");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushAddTextureInput() {
        return require(artPathBrushAddTextureInput, "cubism.editor-model.art-path-brush.add-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushCurrentTextureInput() {
        return require(artPathBrushCurrentTextureInput, "cubism.editor-model.art-path-brush.current-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushFixWidthData() {
        return require(artPathBrushFixWidthData, "cubism.editor-model.art-path-brush.fix-width-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushGuid() {
        return require(artPathBrushGuid, "cubism.editor-model.art-path-brush.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushRemoveTextureInput() {
        return require(artPathBrushRemoveTextureInput, "cubism.editor-model.art-path-brush.remove-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetCurrentTextureInput() {
        return require(
                artPathBrushSetCurrentTextureInput, "cubism.editor-model.art-path-brush.set-current-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetDrawingCurveType() {
        return require(artPathBrushSetDrawingCurveType, "cubism.editor-model.art-path-brush.set-drawing-curve-type");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetId() {
        return require(artPathBrushSetId, "cubism.editor-model.art-path-brush.set-id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetName() {
        return require(artPathBrushSetName, "cubism.editor-model.art-path-brush.set-name");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetSpriteData() {
        return require(artPathBrushSetSpriteData, "cubism.editor-model.art-path-brush.set-sprite-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetWidthCoefficient() {
        return require(artPathBrushSetWidthCoefficient, "cubism.editor-model.art-path-brush.set-width-coefficient");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSpriteData() {
        return require(artPathBrushSpriteData, "cubism.editor-model.art-path-brush.sprite-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushTextureUvData() {
        return require(artPathBrushTextureUvData, "cubism.editor-model.art-path-brush.texture-uv-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetBrushGuid() {
        return require(
                artPathDefaultBrushSettingSetBrushGuid,
                "cubism.editor-model.art-path-default-brush-setting.set-brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetColor() {
        return require(
                artPathDefaultBrushSettingSetColor, "cubism.editor-model.art-path-default-brush-setting.set-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetOpacity() {
        return require(
                artPathDefaultBrushSettingSetOpacity, "cubism.editor-model.art-path-default-brush-setting.set-opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetWidth() {
        return require(
                artPathDefaultBrushSettingSetWidth, "cubism.editor-model.art-path-default-brush-setting.set-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDrawingCurveTypeValues() {
        return require(artPathDrawingCurveTypeValues, "cubism.editor-model.art-path-drawing-curve-type.values");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFixWidthDataSetDownFixedWidth() {
        return require(
                artPathFixWidthDataSetDownFixedWidth,
                "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFixWidthDataSetUpFixedWidth() {
        return require(
                artPathFixWidthDataSetUpFixedWidth, "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFormPositions() {
        return require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFormSetPositions() {
        return require(artPathFormSetPositions, "cubism.editor-model.art-path-form.set-positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathPointId() {
        return require(artPathPointId, "cubism.editor-model.art-path-point.id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceBrushGuid() {
        return require(artPathSourceBrushGuid, "cubism.editor-model.art-path-source.brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceColorComposition() {
        return require(artPathSourceColorComposition, "cubism.editor-model.art-path-source.color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceCreateUndoForBasicSettings() {
        return require(
                artPathSourceCreateUndoForBasicSettings,
                "cubism.editor-model.art-path-source.create-undo-for-basic-settings");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceLineAlgorithm() {
        return require(artPathSourceLineAlgorithm, "cubism.editor-model.art-path-source.line-algorithm");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceSetBrushGuid() {
        return require(artPathSourceSetBrushGuid, "cubism.editor-model.art-path-source.set-brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceKeyforms() {
        return require(artPathSourceKeyforms, "cubism.editor-model.art-path-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite glueSourceKeyforms() {
        return require(glueSourceKeyforms, "cubism.editor-model.glue-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite partSourceKeyforms() {
        return require(partSourceKeyforms, "cubism.editor-model.part-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite rotationSourceKeyforms() {
        return require(rotationSourceKeyforms, "cubism.editor-model.rotation-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite warpSourceKeyforms() {
        return require(warpSourceKeyforms, "cubism.editor-model.warp-source.keyforms");
    }

    /**
     * Validates that a prebound handle is present.
     *
     * @param handle bound handle
     * @param alias selector alias
     * @param <T> handle type
     * @return non-null bound handle
     */
    protected static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
        }
        return handle;
    }

    /**
     * Registers a prebound method call site by alias.
     *
     * @param alias selector alias
     * @param handle bound method call site
     */
    protected void registerMethod(final String alias, final VerifiedMethodCallSite handle) {
        if (handle != null) {
            methodsByAlias.put(alias, handle);
        }
    }

    /**
     * Returns a prebound method call site by alias.
     *
     * @param alias selector alias
     * @return prebound method call site
     */
    public VerifiedMethodCallSite methodByAlias(final String alias) {
        return require(methodsByAlias.get(alias), alias);
    }

    /**
     * Returns a prebound static method call site by alias.
     *
     * @param alias selector alias
     * @return prebound static method call site
     */
    public VerifiedMethodCallSite staticMethodByAlias(final String alias) {
        return require(methodsByAlias.get(alias), alias);
    }
}
