package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host call sites, field handles, and class checks for {@link EditorObjectWriteAccess}. */
final class EditorObjectWriteCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorObjectCallSites constructors;
    final VerifiedMethodCallSite artMeshSourcePositions;
    final VerifiedMethodCallSite artMeshFormPositions;
    final VerifiedMethodCallSite artMeshSourceUvs;
    final VerifiedMethodCallSite artMeshSourceIndices;
    final VerifiedMethodCallSite artMeshSourceSetPositions;
    final VerifiedMethodCallSite artMeshSourceSetUvs;
    final VerifiedMethodCallSite artMeshSourceSetIndices;
    final VerifiedMethodCallSite artMeshFormSetPositions;
    final VerifiedMethodCallSite artMeshSourceKeyforms;
    final VerifiedMethodCallSite warpSourceRow;
    final VerifiedMethodCallSite warpSourceCol;
    final VerifiedMethodCallSite warpSourceQuadTransform;
    final VerifiedMethodCallSite warpFormPositions;
    final VerifiedMethodCallSite warpSourceSetRow;
    final VerifiedMethodCallSite warpSourceSetCol;
    final VerifiedMethodCallSite warpSourceSetQuadTransform;
    final VerifiedMethodCallSite warpSourceKeyforms;
    final VerifiedMethodCallSite warpFormSetPositions;
    final VerifiedMethodCallSite formSetUpdated;
    final VerifiedMethodCallSite deformerSourceSetUpdatedFlag;
    final VerifiedMethodCallSite appControllerInstance;
    final VerifiedMethodCallSite modelSourceUpdateInstances;
    final VerifiedMethodCallSite parameterControllableSourceHandler;
    final VerifiedMethodCallSite undoAdd;
    final VerifiedMethodCallSite undoAddListener;
    final VerifiedMethodCallSite rotationFormSetAngle;
    final VerifiedMethodCallSite rotationFormSetOriginX;
    final VerifiedMethodCallSite rotationFormSetOriginY;
    final VerifiedMethodCallSite rotationFormSetScale;
    final VerifiedMethodCallSite rotationFormSetReflectX;
    final VerifiedMethodCallSite rotationFormSetReflectY;
    final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForKeyformEdit;
    final VerifiedMethodCallSite appControllerCurrentDocument;
    final VerifiedClassCheck parameterControllableHandlerClass;
    final VerifiedMethodCallSite appControllerCompletePack;
    final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    final VerifiedMethodCallSite completePackRepaintCanvas;
    final VerifiedMethodCallSite modelSourceTargetVersion;
    final VerifiedMethodCallSite targetVersionNumber;
    final VerifiedMethodCallSite modelSourceHandler;
    final VerifiedMethodCallSite modelHandlerIdMap;
    final VerifiedMethodCallSite idMapContains;
    final VerifiedMethodCallSite drawableSourceSetId;
    final VerifiedMethodCallSite modelSourceVerify;
    final VerifiedMethodCallSite completePackUpdateManager;
    final VerifiedMethodCallSite updateManagerUpdatePart;
    final VerifiedMethodCallSite updateManagerUpdateDeformer;
    final VerifiedFieldHandle deformerGuidCompanion;
    final VerifiedMethodCallSite deformerGuidRoot;
    final VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid;
    final VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformer;
    final VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource;
    final VerifiedMethodCallSite modelSourceGetObject;
    final VerifiedClassCheck drawableGuidClass;
    final VerifiedMethodCallSite parameterControllableSourceGuid;
    final VerifiedMethodCallSite artMeshSourceClipGuidList;
    final VerifiedMethodCallSite idListClear;
    final VerifiedMethodCallSite idListAddAll;
    final VerifiedMethodCallSite artMeshSourceSetInvertClippingMask;
    final VerifiedMethodCallSite drawableFormDrawOrder;
    final VerifiedMethodCallSite drawableFormSetDrawOrder;
    final VerifiedMethodCallSite floatColorSetRed;
    final VerifiedMethodCallSite floatColorSetGreen;
    final VerifiedMethodCallSite floatColorSetBlue;
    final VerifiedMethodCallSite floatColorSetAlpha;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite artMeshSourceSetColorComposition;
    final VerifiedMethodCallSite artMeshSourceColorComposition;
    final VerifiedMethodCallSite artMeshSourceSetAlphaComposition;
    final VerifiedMethodCallSite artMeshSourceAlphaComposition;
    final VerifiedMethodCallSite artMeshSourceSetCulling;
    final VerifiedMethodCallSite artMeshSetupShader;
    final VerifiedMethodCallSite artMeshSourceSetUserData;
    final VerifiedMethodCallSite artMeshSourceUserData;
    final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit;
    final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForBasicSetting;
    final VerifiedMethodCallSite completePackUpdatePartPalette;
    final VerifiedMethodCallSite parameterControllableSourceSetVisible;
    final VerifiedMethodCallSite parameterControllableSourceSetLocked;
    final VerifiedMethodCallSite drawableFormOpacity;
    final VerifiedMethodCallSite drawableFormSetOpacity;
    final VerifiedMethodCallSite deformerFormOpacity;
    final VerifiedMethodCallSite deformerFormSetOpacity;
    final VerifiedMethodCallSite drawableFormMultiplyColor;
    final VerifiedMethodCallSite drawableFormScreenColor;
    final VerifiedMethodCallSite colorCompositionValues;
    final VerifiedMethodCallSite alphaCompositionValues;

    private EditorObjectWriteCallSites(final VerifiedCallSiteBundle bundle, final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.artMeshSourcePositions = bundle.bindOptional("cubism.editor-model.art-mesh-source.positions");
        this.artMeshFormPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.positions");
        this.artMeshSourceUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.uvs");
        this.artMeshSourceIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.indices");
        this.artMeshSourceSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-positions");
        this.artMeshSourceSetUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-uvs");
        this.artMeshSourceSetIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-indices");
        this.artMeshFormSetPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.set-positions");
        this.artMeshSourceKeyforms = bundle.bindOptional("cubism.editor-model.art-mesh-source.keyforms");
        this.warpSourceRow = bundle.bindOptional("cubism.editor-model.warp-source.row");
        this.warpSourceCol = bundle.bindOptional("cubism.editor-model.warp-source.col");
        this.warpSourceQuadTransform = bundle.bindOptional("cubism.editor-model.warp-source.quad-transform");
        this.warpFormPositions = bundle.bindOptional("cubism.editor-model.warp-form.positions");
        this.warpSourceSetRow = bundle.bindOptional("cubism.editor-model.warp-source.set-row");
        this.warpSourceSetCol = bundle.bindOptional("cubism.editor-model.warp-source.set-col");
        this.warpSourceSetQuadTransform = bundle.bindOptional("cubism.editor-model.warp-source.set-quad-transform");
        this.warpSourceKeyforms = bundle.bindOptional("cubism.editor-model.warp-source.keyforms");
        this.warpFormSetPositions = bundle.bindOptional("cubism.editor-model.warp-form.set-positions");
        this.formSetUpdated = bundle.bindOptional("cubism.editor-model.form.set-updated");
        this.deformerSourceSetUpdatedFlag = bundle.bindOptional("cubism.editor-model.deformer-source.set-updated-flag");
        this.appControllerInstance = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.parameterControllableSourceHandler =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.handler");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.rotationFormSetAngle = bundle.bindOptional("cubism.editor-model.rotation-form.set-angle");
        this.rotationFormSetOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-x");
        this.rotationFormSetOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-y");
        this.rotationFormSetScale = bundle.bindOptional("cubism.editor-model.rotation-form.set-scale");
        this.rotationFormSetReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-x");
        this.rotationFormSetReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-y");
        this.parameterControllableHandlerCreateUndoForKeyformEdit =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit");
        this.appControllerCurrentDocument = bundle.bindOptional("cubism.editor-model.app-controller.current-document");
        this.parameterControllableHandlerClass =
                bundle.bindClassOptional("cubism.editor-model.parameter-controllable-handler.class");
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.modelSourceTargetVersion = bundle.bindOptional("cubism.editor-model.model-source.target-version");
        this.targetVersionNumber = bundle.bindOptional("cubism.editor-model.target-version.number");
        this.modelSourceHandler = bundle.bindOptional("cubism.editor-model.model-source.handler");
        this.modelHandlerIdMap = bundle.bindOptional("cubism.editor-model.model-handler.id-map");
        this.idMapContains = bundle.bindOptional("cubism.editor-model.id-map.contains");
        this.drawableSourceSetId = bundle.bindOptional("cubism.editor-model.drawable-source.set-id");
        this.modelSourceVerify = bundle.bindStaticOptional("cubism.editor-model.model-source.verify");
        this.completePackUpdateManager = bundle.bindOptional("cubism.editor-model.complete-pack.update-manager");
        this.updateManagerUpdatePart = bundle.bindOptional("cubism.editor-model.update-manager.update-part");
        this.updateManagerUpdateDeformer = bundle.bindOptional("cubism.editor-model.update-manager.update-deformer");
        this.deformerGuidCompanion = bundle.bindStaticFieldOptional("cubism.editor-model.deformer-guid.companion");
        this.deformerGuidRoot = bundle.bindOptional("cubism.editor-model.deformer-guid.root");
        this.parameterControllableHandlerChangeTargetDeformerGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
        this.parameterControllableHandlerChangeTargetDeformer =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.change-target-deformer");
        this.parameterControllableSourceTargetDeformerSource =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.target-deformer-source");
        this.modelSourceGetObject = bundle.bindOptional("cubism.editor-model.model-source.get-object");
        this.drawableGuidClass = bundle.bindClassOptional("cubism.editor-model.drawable-guid.class");
        this.parameterControllableSourceGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.guid");
        this.artMeshSourceClipGuidList = bundle.bindOptional("cubism.editor-model.art-mesh-source.clip-guid-list");
        this.idListClear = bundle.bindOptional("cubism.editor-model.id-list.clear");
        this.idListAddAll = bundle.bindOptional("cubism.editor-model.id-list.add-all");
        this.artMeshSourceSetInvertClippingMask =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-invert-clipping-mask");
        this.drawableFormDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.draw-order");
        this.drawableFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.set-draw-order");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.artMeshSourceSetColorComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-color-composition");
        this.artMeshSourceColorComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.color-composition");
        this.artMeshSourceSetAlphaComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.set-alpha-composition");
        this.artMeshSourceAlphaComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.alpha-composition");
        this.artMeshSourceSetCulling = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-culling");
        this.artMeshSetupShader = bundle.bindOptional("cubism.editor-model.art-mesh.setup-shader");
        this.artMeshSourceSetUserData = bundle.bindOptional("cubism.editor-model.art-mesh-source.set-user-data");
        this.artMeshSourceUserData = bundle.bindOptional("cubism.editor-model.art-mesh-source.user-data");
        this.parameterControllableHandlerCreateUndoForAllEdit =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
        this.parameterControllableHandlerCreateUndoForBasicSetting =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.parameterControllableSourceSetVisible =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-visible");
        this.parameterControllableSourceSetLocked =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-locked");
        this.drawableFormOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.opacity");
        this.drawableFormSetOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.set-opacity");
        this.deformerFormOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.opacity");
        this.deformerFormSetOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.set-opacity");
        this.drawableFormMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.multiply-color");
        this.drawableFormScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.screen-color");
        this.colorCompositionValues = bundle.bindStaticOptional("cubism.editor-model.color-composition.values");
        this.alphaCompositionValues = bundle.bindStaticOptional("cubism.editor-model.alpha-composition.values");
    }

    static EditorObjectWriteCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle ->
                        new EditorObjectWriteCallSites(bundle, bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite artMeshSourcePositions() {
        return require(artMeshSourcePositions, "cubism.editor-model.art-mesh-source.positions");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return require(artMeshSourceUvs, "cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return require(artMeshSourceIndices, "cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourceSetPositions() {
        return require(artMeshSourceSetPositions, "cubism.editor-model.art-mesh-source.set-positions");
    }

    VerifiedMethodCallSite artMeshSourceSetUvs() {
        return require(artMeshSourceSetUvs, "cubism.editor-model.art-mesh-source.set-uvs");
    }

    VerifiedMethodCallSite artMeshSourceSetIndices() {
        return require(artMeshSourceSetIndices, "cubism.editor-model.art-mesh-source.set-indices");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return require(artMeshFormSetPositions, "cubism.editor-model.art-mesh-form.set-positions");
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return require(artMeshSourceKeyforms, "cubism.editor-model.art-mesh-source.keyforms");
    }

    VerifiedMethodCallSite warpSourceRow() {
        return require(warpSourceRow, "cubism.editor-model.warp-source.row");
    }

    VerifiedMethodCallSite warpSourceCol() {
        return require(warpSourceCol, "cubism.editor-model.warp-source.col");
    }

    VerifiedMethodCallSite warpSourceQuadTransform() {
        return require(warpSourceQuadTransform, "cubism.editor-model.warp-source.quad-transform");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return require(warpFormPositions, "cubism.editor-model.warp-form.positions");
    }

    VerifiedMethodCallSite warpSourceSetRow() {
        return require(warpSourceSetRow, "cubism.editor-model.warp-source.set-row");
    }

    VerifiedMethodCallSite warpSourceSetCol() {
        return require(warpSourceSetCol, "cubism.editor-model.warp-source.set-col");
    }

    VerifiedMethodCallSite warpSourceSetQuadTransform() {
        return require(warpSourceSetQuadTransform, "cubism.editor-model.warp-source.set-quad-transform");
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return require(warpSourceKeyforms, "cubism.editor-model.warp-source.keyforms");
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return require(warpFormSetPositions, "cubism.editor-model.warp-form.set-positions");
    }

    VerifiedMethodCallSite formSetUpdated() {
        return require(formSetUpdated, "cubism.editor-model.form.set-updated");
    }

    VerifiedMethodCallSite deformerSourceSetUpdatedFlag() {
        return require(deformerSourceSetUpdatedFlag, "cubism.editor-model.deformer-source.set-updated-flag");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return require(appControllerInstance, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return require(parameterControllableSourceHandler, "cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return require(rotationFormSetAngle, "cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return require(rotationFormSetOriginX, "cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return require(rotationFormSetOriginY, "cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return require(rotationFormSetScale, "cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return require(rotationFormSetReflectX, "cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return require(rotationFormSetReflectY, "cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForKeyformEdit() {
        return require(
                parameterControllableHandlerCreateUndoForKeyformEdit,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return require(appControllerCurrentDocument, "cubism.editor-model.app-controller.current-document");
    }

    VerifiedClassCheck parameterControllableHandlerClass() {
        return require(parameterControllableHandlerClass, "cubism.editor-model.parameter-controllable-handler.class");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return require(modelSourceTargetVersion, "cubism.editor-model.model-source.target-version");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return require(targetVersionNumber, "cubism.editor-model.target-version.number");
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return require(modelSourceHandler, "cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelHandlerIdMap() {
        return require(modelHandlerIdMap, "cubism.editor-model.model-handler.id-map");
    }

    VerifiedMethodCallSite idMapContains() {
        return require(idMapContains, "cubism.editor-model.id-map.contains");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return require(drawableSourceSetId, "cubism.editor-model.drawable-source.set-id");
    }

    VerifiedMethodCallSite modelSourceVerify() {
        return require(modelSourceVerify, "cubism.editor-model.model-source.verify");
    }

    VerifiedMethodCallSite completePackUpdateManager() {
        return require(completePackUpdateManager, "cubism.editor-model.complete-pack.update-manager");
    }

    VerifiedMethodCallSite updateManagerUpdatePart() {
        return require(updateManagerUpdatePart, "cubism.editor-model.update-manager.update-part");
    }

    VerifiedMethodCallSite updateManagerUpdateDeformer() {
        return require(updateManagerUpdateDeformer, "cubism.editor-model.update-manager.update-deformer");
    }

    VerifiedFieldHandle deformerGuidCompanion() {
        return require(deformerGuidCompanion, "cubism.editor-model.deformer-guid.companion");
    }

    VerifiedMethodCallSite deformerGuidRoot() {
        return require(deformerGuidRoot, "cubism.editor-model.deformer-guid.root");
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid() {
        return require(
                parameterControllableHandlerChangeTargetDeformerGuid,
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformer() {
        return require(
                parameterControllableHandlerChangeTargetDeformer,
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer");
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return require(
                parameterControllableSourceTargetDeformerSource,
                "cubism.editor-model.parameter-controllable-source.target-deformer-source");
    }

    VerifiedMethodCallSite modelSourceGetObject() {
        return require(modelSourceGetObject, "cubism.editor-model.model-source.get-object");
    }

    VerifiedClassCheck drawableGuidClass() {
        return require(drawableGuidClass, "cubism.editor-model.drawable-guid.class");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return require(parameterControllableSourceGuid, "cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return require(artMeshSourceClipGuidList, "cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    VerifiedMethodCallSite idListClear() {
        return require(idListClear, "cubism.editor-model.id-list.clear");
    }

    VerifiedMethodCallSite idListAddAll() {
        return require(idListAddAll, "cubism.editor-model.id-list.add-all");
    }

    VerifiedMethodCallSite artMeshSourceSetInvertClippingMask() {
        return require(
                artMeshSourceSetInvertClippingMask, "cubism.editor-model.art-mesh-source.set-invert-clipping-mask");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return require(drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite floatColorRed() {
        return require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite artMeshSourceSetColorComposition() {
        return require(artMeshSourceSetColorComposition, "cubism.editor-model.art-mesh-source.set-color-composition");
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return require(artMeshSourceColorComposition, "cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceSetAlphaComposition() {
        return require(artMeshSourceSetAlphaComposition, "cubism.editor-model.art-mesh-source.set-alpha-composition");
    }

    VerifiedMethodCallSite artMeshSourceAlphaComposition() {
        return require(artMeshSourceAlphaComposition, "cubism.editor-model.art-mesh-source.alpha-composition");
    }

    VerifiedMethodCallSite artMeshSourceSetCulling() {
        return require(artMeshSourceSetCulling, "cubism.editor-model.art-mesh-source.set-culling");
    }

    VerifiedMethodCallSite artMeshSetupShader() {
        return require(artMeshSetupShader, "cubism.editor-model.art-mesh.setup-shader");
    }

    VerifiedMethodCallSite artMeshSourceSetUserData() {
        return require(artMeshSourceSetUserData, "cubism.editor-model.art-mesh-source.set-user-data");
    }

    VerifiedMethodCallSite artMeshSourceUserData() {
        return require(artMeshSourceUserData, "cubism.editor-model.art-mesh-source.user-data");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return require(
                parameterControllableHandlerCreateUndoForAllEdit,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForBasicSetting() {
        return require(
                parameterControllableHandlerCreateUndoForBasicSetting,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite parameterControllableSourceSetVisible() {
        return require(
                parameterControllableSourceSetVisible, "cubism.editor-model.parameter-controllable-source.set-visible");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocked() {
        return require(
                parameterControllableSourceSetLocked, "cubism.editor-model.parameter-controllable-source.set-locked");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return require(deformerFormSetOpacity, "cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return require(drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return require(drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite colorCompositionValues() {
        return require(colorCompositionValues, "cubism.editor-model.color-composition.values");
    }

    VerifiedMethodCallSite alphaCompositionValues() {
        return require(alphaCompositionValues, "cubism.editor-model.alpha-composition.values");
    }

    VerifiedMethodCallSite undoSite(final EditorObjectWriteAccess.UndoKind kind) {
        return switch (kind) {
            case ALL_EDIT -> parameterControllableHandlerCreateUndoForAllEdit();
            case BASIC_SETTING -> parameterControllableHandlerCreateUndoForBasicSetting();
            case KEYFORM_EDIT -> parameterControllableHandlerCreateUndoForKeyformEdit();
        };
    }

    VerifiedMethodCallSite sourceFlagWriteSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.set-visible" ->
                parameterControllableSourceSetVisible();
            case "cubism.editor-model.parameter-controllable-source.set-locked" ->
                parameterControllableSourceSetLocked();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported source flag write alias: " + alias,
                        null);
        };
    }

    VerifiedMethodCallSite opacitySite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.opacity" -> drawableFormOpacity();
            case "cubism.editor-model.drawable-form.set-opacity" -> drawableFormSetOpacity();
            case "cubism.editor-model.deformer-form.opacity" -> deformerFormOpacity();
            case "cubism.editor-model.deformer-form.set-opacity" -> deformerFormSetOpacity();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported opacity alias: " + alias,
                        null);
        };
    }

    VerifiedMethodCallSite colorSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.multiply-color" -> drawableFormMultiplyColor();
            case "cubism.editor-model.drawable-form.screen-color" -> drawableFormScreenColor();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported color alias: " + alias,
                        null);
        };
    }

    @Override
    public void close() {
        bundle.close();
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return handle;
    }

    Object construct(final String alias) {
        return constructors.construct(alias);
    }

    Object construct(final String alias, final Object arg0) {
        return constructors.construct(alias, arg0);
    }

    Object construct(final String alias, final Object arg0, final Object arg1) {
        return constructors.construct(alias, arg0, arg1);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return constructors.construct(alias, arg0, arg1, arg2);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return constructors.construct(alias, arg0, arg1, arg2, arg3);
    }

    Object construct(final String alias, final Object... arguments) {
        return constructors.construct(alias, arguments);
    }
}
