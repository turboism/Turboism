package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.callsites.EditorObjectBaseCallSites;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.function.Function;

/**
 * Package-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.object}.
 *
 * <p>Prebinds verified method, constructor, field, and class-check handles once at construction
 * inside a {@link VerifiedCallSiteBundle}, releasing all bound handles when {@link #close()} is
 * called.</p>
 */
public final class EditorObjectCallSites extends EditorObjectBaseCallSites {

    private record ActiveScope(VerifiedMemberResolver resolver, EditorObjectCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final VerifiedMethodCallSite artMeshSourceIndices;
    private final VerifiedMethodCallSite artMeshSourceUvs;
    private final VerifiedMethodCallSite artPathPointColor;
    private final VerifiedMethodCallSite artPathPointCorner;
    private final VerifiedMethodCallSite artPathPointCurvePosition;
    private final VerifiedMethodCallSite artPathPointOpacity;
    private final VerifiedMethodCallSite artPathPointSetCorner;
    private final VerifiedMethodCallSite artPathPointSetOpacity;
    private final VerifiedMethodCallSite artPathPointSetWidth;
    private final VerifiedMethodCallSite artPathPointWidth;
    private final VerifiedMethodCallSite artPathSourceClosed;
    private final VerifiedMethodCallSite deformerFormOpacity;
    private final VerifiedMethodCallSite deformerFormSetOpacity;
    private final VerifiedMethodCallSite partFormMultiplyColor;
    private final VerifiedMethodCallSite partFormOpacity;
    private final VerifiedMethodCallSite partFormScreenColor;
    private final VerifiedMethodCallSite partFormSetDrawOrder;
    private final VerifiedMethodCallSite partFormSetOpacity;
    private final VerifiedMethodCallSite rotationFormAngle;
    private final VerifiedMethodCallSite rotationFormOriginX;
    private final VerifiedMethodCallSite rotationFormOriginY;
    private final VerifiedMethodCallSite rotationFormReflectX;
    private final VerifiedMethodCallSite rotationFormReflectY;
    private final VerifiedMethodCallSite rotationFormScale;
    private final VerifiedMethodCallSite rotationSourceBaseAngle;
    private final VerifiedMethodCallSite splineCurvePointPoint;
    private final VerifiedMethodCallSite splineCurvePointSetPoint;
    private final VerifiedMethodCallSite vectorX;
    private final VerifiedMethodCallSite vectorY;
    private final VerifiedMethodCallSite warpFormPositions;
    private final VerifiedMethodCallSite warpSourceCol;
    private final VerifiedMethodCallSite warpSourceQuadTransform;
    private final VerifiedMethodCallSite warpSourceRow;
    private final VerifiedMethodCallSite artPathSourceSetClosed;
    private final VerifiedMethodCallSite artPathSourceSetDivNum;
    private final VerifiedMethodCallSite artPathSourceSetColorComposition;
    private final VerifiedMethodCallSite artPathSourceSetLineAlgorithm;
    private final VerifiedMethodCallSite artPathSourceSetLineAlignment;
    private final VerifiedMethodCallSite artPathSourceSetUserData;
    private final VerifiedMethodCallSite artPathSpriteDataSetAtlasSizeInfo;
    private final VerifiedMethodCallSite artPathSpriteDataSetAtlasUvInfo;
    private final VerifiedMethodCallSite artPathSpriteDataSetDensity;
    private final VerifiedMethodCallSite artPathSpriteDataSetUseTextureMagnification;
    private final VerifiedMethodCallSite artPathTextureUvDataSetCenter;
    private final VerifiedMethodCallSite artPathTextureUvDataSetDown;
    private final VerifiedMethodCallSite artPathTextureUvDataSetDownInter;
    private final VerifiedMethodCallSite artPathTextureUvDataSetInStart;
    private final VerifiedMethodCallSite artPathTextureUvDataSetOutEnd;
    private final VerifiedMethodCallSite artPathTextureUvDataSetRepeatEnd;
    private final VerifiedMethodCallSite artPathTextureUvDataSetRepeatStart;
    private final VerifiedMethodCallSite artPathTextureUvDataSetUp;
    private final VerifiedMethodCallSite artPathTextureUvDataSetUpInter;
    private final VerifiedMethodCallSite cArrayListAdd;
    private final VerifiedMethodCallSite colorCompositionValues;
    private final VerifiedMethodCallSite colorAlpha;
    private final VerifiedMethodCallSite colorBlue;
    private final VerifiedMethodCallSite colorGreen;
    private final VerifiedMethodCallSite colorRed;
    private final VerifiedMethodCallSite completePackRepaintCanvas;
    private final VerifiedMethodCallSite completePackUpdateDeformerPalette;
    private final VerifiedMethodCallSite completePackUpdateInspector;
    private final VerifiedMethodCallSite completePackUpdateParameter;
    private final VerifiedMethodCallSite completePackUpdatePartPalette;
    private final VerifiedMethodCallSite coordTypeLabel;
    private final VerifiedMethodCallSite deformerFormMultiplyColor;
    private final VerifiedMethodCallSite deformerFormScreenColor;
    private final VerifiedMethodCallSite deformerGuidRoot;
    private final VerifiedMethodCallSite deformerSourceGuid;
    private final VerifiedMethodCallSite deformerSourceSetId;
    private final VerifiedMethodCallSite deformerSourceSetLocalName;
    private final VerifiedMethodCallSite drawableFormCoordType;
    private final VerifiedMethodCallSite drawableFormDrawOrder;
    private final VerifiedMethodCallSite drawableFormMultiplyColor;
    private final VerifiedMethodCallSite drawableFormOpacity;
    private final VerifiedMethodCallSite drawableFormScreenColor;
    private final VerifiedMethodCallSite drawableFormSetDrawOrder;
    private final VerifiedMethodCallSite drawableFormSetMultiplyColor;
    private final VerifiedMethodCallSite drawableFormSetOpacity;
    private final VerifiedMethodCallSite drawableFormSetScreenColor;
    private final VerifiedMethodCallSite drawableSourceSetId;
    private final VerifiedMethodCallSite editableMeshExtensionMesh;
    private final VerifiedMethodCallSite editableMeshPointUid;
    private final VerifiedMethodCallSite editableMeshGlPositions;
    private final VerifiedMethodCallSite editableMeshInitByIndices;
    private final VerifiedMethodCallSite editableMeshPoints;
    private final VerifiedMethodCallSite extendedInterpolationMorphForms;
    private final VerifiedMethodCallSite extendedInterpolationSetupForms;
    private final VerifiedMethodCallSite extendedInterpolationUpdateForms;
    private final VerifiedMethodCallSite extendedMorphSetContainsIllegal;
    private final VerifiedMethodCallSite extendedMorphSetEnabled;
    private final VerifiedMethodCallSite extendedMorphSetSetting;
    private final VerifiedMethodCallSite extendedMorphSettingIllegal;
    private final VerifiedMethodCallSite extendedMorphSettingInsertCount;
    private final VerifiedMethodCallSite extendedMorphSettingScale;
    private final VerifiedMethodCallSite extendedMorphSettingType;
    private final VerifiedMethodCallSite floatColorAlpha;
    private final VerifiedMethodCallSite floatColorBlue;
    private final VerifiedMethodCallSite floatColorGreen;
    private final VerifiedMethodCallSite floatColorRed;
    private final VerifiedMethodCallSite floatColorSetAlpha;
    private final VerifiedMethodCallSite floatColorSetBlue;
    private final VerifiedMethodCallSite floatColorSetGreen;
    private final VerifiedMethodCallSite floatColorSetRed;
    private final VerifiedMethodCallSite formGuidValue;
    private final VerifiedMethodCallSite glueFormIntensity;
    private final VerifiedMethodCallSite glueFormSetIntensity;
    private final VerifiedMethodCallSite glueSourceBindVertexUids;
    private final VerifiedMethodCallSite glueSourceCachedBindVertexIndices;
    private final VerifiedMethodCallSite glueSourceLocalName;
    private final VerifiedMethodCallSite glueSourceSetBindVertexUids;
    private final VerifiedMethodCallSite glueSourceSetId;
    private final VerifiedMethodCallSite glueSourceSetLocalName;
    private final VerifiedMethodCallSite glueSourceSetTargetArtMeshA;
    private final VerifiedMethodCallSite glueSourceSetTargetArtMeshB;
    private final VerifiedMethodCallSite glueSourceSetUpdated;
    private final VerifiedMethodCallSite glueSourceSetWeights;
    private final VerifiedMethodCallSite glueSourceTargetArtMeshA;
    private final VerifiedMethodCallSite glueSourceTargetArtMeshB;
    private final VerifiedMethodCallSite glueSourceWeights;
    private final VerifiedMethodCallSite glueCurrentKeyform;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite idListAddAll;
    private final VerifiedMethodCallSite idListClear;
    private final VerifiedMethodCallSite idValue;
    private final VerifiedMethodCallSite keyformBindingKeys;
    private final VerifiedMethodCallSite keyformBindingParameterGuid;
    private final VerifiedMethodCallSite keyformBindingParameterId;
    private final VerifiedMethodCallSite keyformGridBindings;
    private final VerifiedMethodCallSite mainFrameParameterPalette;
    private final VerifiedMethodCallSite modelImageGuid;
    private final VerifiedMethodCallSite modelSourceAliasSourceSet;
    private final VerifiedMethodCallSite modelSourceAllAliases;
    private final VerifiedMethodCallSite modelSourceAllArtMeshes;
    private final VerifiedMethodCallSite modelSourceAllArtPaths;
    private final VerifiedMethodCallSite modelSourceAllDeformers;
    private final VerifiedMethodCallSite modelSourceAllGlues;
    private final VerifiedMethodCallSite modelSourceAllObjects;
    private final VerifiedMethodCallSite modelSourceAllParameters;
    private final VerifiedMethodCallSite modelSourceArtPathBrushesSetting;
    private final VerifiedMethodCallSite modelSourceDefaultKeyformLocked;
    private final VerifiedMethodCallSite modelSourceParts;
    private final VerifiedMethodCallSite modelSourceSetDefaultKeyformLocked;
    private final VerifiedMethodCallSite modelSourceTargetVersion;
    private final VerifiedMethodCallSite modelSourceTextureManager;
    private final VerifiedMethodCallSite modelSourceUpdateInstances;
    private final VerifiedMethodCallSite modelAllArtMeshes;
    private final VerifiedMethodCallSite modelGetObject;
    private final VerifiedMethodCallSite modelLastUpdatedParameterSet;
    private final VerifiedMethodCallSite modelLastUpdatedTime;
    private final VerifiedMethodCallSite modelParameterSet;
    private final VerifiedMethodCallSite modelingDocumentModelSource;
    private final VerifiedMethodCallSite morphTargetSetCreateUndo;
    private final VerifiedMethodCallSite morphTargetSetMorphTargets;
    private final VerifiedMethodCallSite morphTargetKeyValue;
    private final VerifiedMethodCallSite morphTargetKeyformGuid;
    private final VerifiedMethodCallSite morphTargetParameterGuid;
    private final VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid;
    private final VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit;
    private final VerifiedMethodCallSite parameterControllableSourceExtensions;
    private final VerifiedMethodCallSite parameterControllableSourceGuid;
    private final VerifiedMethodCallSite parameterControllableSourceHandler;
    private final VerifiedMethodCallSite parameterControllableSourceId;
    private final VerifiedMethodCallSite parameterControllableSourceLocalName;
    private final VerifiedMethodCallSite parameterControllableSourceLocked;
    private final VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy;
    private final VerifiedMethodCallSite parameterControllableSourceSetLocalName;
    private final VerifiedMethodCallSite parameterControllableSourceSetLocked;
    private final VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid;
    private final VerifiedMethodCallSite parameterControllableSourceSetVisible;
    private final VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource;
    private final VerifiedMethodCallSite parameterControllableSourceVisible;
    private final VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy;
    private final VerifiedMethodCallSite parameterControllableKeyformGrid;
    private final VerifiedMethodCallSite parameterControllableMorphTargetSet;
    private final VerifiedMethodCallSite parameterOperationRefresh;
    private final VerifiedMethodCallSite parameterPaletteViewOperation;
    private final VerifiedMethodCallSite parameterPaletteView;
    private final VerifiedMethodCallSite parameterSetParameters;
    private final VerifiedMethodCallSite parameterSetUpdateVersion;
    private final VerifiedMethodCallSite parameterSourceCombined;
    private final VerifiedMethodCallSite parameterSourceDefault;
    private final VerifiedMethodCallSite parameterSourceGuid;
    private final VerifiedMethodCallSite parameterSourceId;
    private final VerifiedMethodCallSite parameterSourceMaximum;
    private final VerifiedMethodCallSite parameterSourceMinimum;
    private final VerifiedMethodCallSite parameterId;
    private final VerifiedMethodCallSite parameterSource;
    private final VerifiedMethodCallSite parameterValue;
    private final VerifiedMethodCallSite partFormDrawOrder;
    private final VerifiedMethodCallSite partIdValue;
    private final VerifiedMethodCallSite partSourceAddChild;
    private final VerifiedMethodCallSite partSourceAliasList;
    private final VerifiedMethodCallSite partSourceId;
    private final VerifiedMethodCallSite partSourceRemoveChild;
    private final VerifiedMethodCallSite partSourceUseOffscreen;
    private final VerifiedMethodCallSite read;
    private final VerifiedMethodCallSite targetVersionNumber;
    private final VerifiedMethodCallSite textureAtlasGuid;
    private final VerifiedMethodCallSite textureManagerAllModelImages;
    private final VerifiedMethodCallSite textureManagerTextureAtlases;
    private final VerifiedMethodCallSite undoAdd;
    private final VerifiedMethodCallSite undoAddListener;
    private final VerifiedMethodCallSite undoExecuteUndo;
    private final VerifiedMethodCallSite undoLocalSimpleFactoryCreate;
    private final VerifiedMethodCallSite updateManagerSelectionGuidList;
    private final VerifiedMethodCallSite glueDrawableASet;
    private final VerifiedMethodCallSite glueDrawableBSet;
    private final VerifiedMethodCallSite glueIdSet;
    private final VerifiedMethodCallSite glueIntensitySet;
    private final VerifiedMethodCallSite glueNameSet;
    private final VerifiedMethodCallSite glueVertexBindingsSet;
    private final VerifiedMethodCallSite modelSetDefaultKeyformLocked;
    private final VerifiedMethodCallSite objectInspectorWrite;
    private final VerifiedFieldHandle deformerGuidCompanionStaticField;
    private final VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField;
    private final VerifiedMethodCallSite appControllerInstanceStatic;
    private final VerifiedMethodCallSite coordTypeCanvasStatic;
    private final VerifiedMethodCallSite editableMeshGlIndicesDefaultStatic;
    private final VerifiedMethodCallSite modelSourceVerifyStatic;

    private EditorObjectCallSites(final VerifiedCallSiteBundle bundle) {
        super(bundle);
        this.artMeshSourceIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.indices");
        this.artMeshSourceUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.uvs");
        this.artPathPointColor = bundle.bindOptional("cubism.editor-model.art-path-point.color");
        this.artPathPointCorner = bundle.bindOptional("cubism.editor-model.art-path-point.corner");
        this.artPathPointCurvePosition = bundle.bindOptional("cubism.editor-model.art-path-point.curve-position");
        this.artPathPointOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.opacity");
        this.artPathPointSetCorner = bundle.bindOptional("cubism.editor-model.art-path-point.set-corner");
        this.artPathPointSetOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.set-opacity");
        this.artPathPointSetWidth = bundle.bindOptional("cubism.editor-model.art-path-point.set-width");
        this.artPathPointWidth = bundle.bindOptional("cubism.editor-model.art-path-point.width");
        this.artPathSourceClosed = bundle.bindOptional("cubism.editor-model.art-path-source.closed");
        this.deformerFormOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.opacity");
        this.deformerFormSetOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.set-opacity");
        this.partFormMultiplyColor = bundle.bindOptional("cubism.editor-model.part-form.multiply-color");
        this.partFormOpacity = bundle.bindOptional("cubism.editor-model.part-form.opacity");
        this.partFormScreenColor = bundle.bindOptional("cubism.editor-model.part-form.screen-color");
        this.partFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.part-form.set-draw-order");
        this.partFormSetOpacity = bundle.bindOptional("cubism.editor-model.part-form.set-opacity");
        this.rotationFormAngle = bundle.bindOptional("cubism.editor-model.rotation-form.angle");
        this.rotationFormOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.origin-x");
        this.rotationFormOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.origin-y");
        this.rotationFormReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-x");
        this.rotationFormReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-y");
        this.rotationFormScale = bundle.bindOptional("cubism.editor-model.rotation-form.scale");
        this.rotationSourceBaseAngle = bundle.bindOptional("cubism.editor-model.rotation-source.base-angle");
        this.splineCurvePointPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.point");
        this.splineCurvePointSetPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.set-point");
        this.vectorX = bundle.bindOptional("cubism.editor-model.vector.x");
        this.vectorY = bundle.bindOptional("cubism.editor-model.vector.y");
        this.warpFormPositions = bundle.bindOptional("cubism.editor-model.warp-form.positions");
        this.warpSourceCol = bundle.bindOptional("cubism.editor-model.warp-source.col");
        this.warpSourceQuadTransform = bundle.bindOptional("cubism.editor-model.warp-source.quad-transform");
        this.warpSourceRow = bundle.bindOptional("cubism.editor-model.warp-source.row");
        this.artPathSourceSetClosed = bundle.bindOptional("cubism.editor-model.art-path-source.set-closed");
        this.artPathSourceSetDivNum = bundle.bindOptional("cubism.editor-model.art-path-source.set-div-num");
        this.artPathSourceSetColorComposition =
                bundle.bindOptional("cubism.editor-model.art-path-source.set-color-composition");
        this.artPathSourceSetLineAlgorithm =
                bundle.bindOptional("cubism.editor-model.art-path-source.set-line-algorithm");
        this.artPathSourceSetLineAlignment =
                bundle.bindOptional("cubism.editor-model.art-path-source.set-line-alignment");
        this.artPathSourceSetUserData = bundle.bindOptional("cubism.editor-model.art-path-source.set-user-data");
        this.artPathSpriteDataSetAtlasSizeInfo =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.set-atlas-size-info");
        this.artPathSpriteDataSetAtlasUvInfo =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.set-atlas-uv-info");
        this.artPathSpriteDataSetDensity = bundle.bindOptional("cubism.editor-model.art-path-sprite-data.set-density");
        this.artPathSpriteDataSetUseTextureMagnification =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.set-use-texture-magnification");
        this.artPathTextureUvDataSetCenter =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-center");
        this.artPathTextureUvDataSetDown = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-down");
        this.artPathTextureUvDataSetDownInter =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-down-inter");
        this.artPathTextureUvDataSetInStart =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-in-start");
        this.artPathTextureUvDataSetOutEnd =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-out-end");
        this.artPathTextureUvDataSetRepeatEnd =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-repeat-end");
        this.artPathTextureUvDataSetRepeatStart =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-repeat-start");
        this.artPathTextureUvDataSetUp = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-up");
        this.artPathTextureUvDataSetUpInter =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.set-up-inter");
        this.cArrayListAdd = bundle.bindOptional("cubism.editor-model.c-array-list.add");
        this.colorCompositionValues = bundle.bindStaticOptional("cubism.editor-model.color-composition.values");
        this.colorAlpha = bundle.bindOptional("cubism.editor-model.color.alpha");
        this.colorBlue = bundle.bindOptional("cubism.editor-model.color.blue");
        this.colorGreen = bundle.bindOptional("cubism.editor-model.color.green");
        this.colorRed = bundle.bindOptional("cubism.editor-model.color.red");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.completePackUpdateDeformerPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-deformer-palette");
        this.completePackUpdateInspector = bundle.bindOptional("cubism.editor-model.complete-pack.update-inspector");
        this.completePackUpdateParameter = bundle.bindOptional("cubism.editor-model.complete-pack.update-parameter");
        this.completePackUpdatePartPalette =
                bundle.bindOptional("cubism.editor-model.complete-pack.update-part-palette");
        this.coordTypeLabel = bundle.bindOptional("cubism.editor-model.coord-type.label");
        this.deformerFormMultiplyColor = bundle.bindOptional("cubism.editor-model.deformer-form.multiply-color");
        this.deformerFormScreenColor = bundle.bindOptional("cubism.editor-model.deformer-form.screen-color");
        this.deformerGuidRoot = bundle.bindOptional("cubism.editor-model.deformer-guid.root");
        this.deformerSourceGuid = bundle.bindOptional("cubism.editor-model.deformer-source.guid");
        this.deformerSourceSetId = bundle.bindOptional("cubism.editor-model.deformer-source.set-id");
        this.deformerSourceSetLocalName = bundle.bindOptional("cubism.editor-model.deformer-source.set-local-name");
        this.drawableFormCoordType = bundle.bindOptional("cubism.editor-model.drawable-form.coord-type");
        this.drawableFormDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.draw-order");
        this.drawableFormMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.multiply-color");
        this.drawableFormOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.opacity");
        this.drawableFormScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.screen-color");
        this.drawableFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.set-draw-order");
        this.drawableFormSetMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.set-multiply-color");
        this.drawableFormSetOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.set-opacity");
        this.drawableFormSetScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.set-screen-color");
        this.drawableSourceSetId = bundle.bindOptional("cubism.editor-model.drawable-source.set-id");
        this.editableMeshExtensionMesh = bundle.bindOptional("cubism.editor-model.editable-mesh-extension.mesh");
        this.editableMeshPointUid = bundle.bindOptional("cubism.editor-model.editable-mesh-point.uid");
        this.editableMeshGlPositions = bundle.bindOptional("cubism.editor-model.editable-mesh.gl-positions");
        this.editableMeshInitByIndices = bundle.bindOptional("cubism.editor-model.editable-mesh.init-by-indices");
        this.editableMeshPoints = bundle.bindOptional("cubism.editor-model.editable-mesh.points");
        this.extendedInterpolationMorphForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.morph-forms");
        this.extendedInterpolationSetupForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.setup-forms");
        this.extendedInterpolationUpdateForms =
                bundle.bindOptional("cubism.editor-model.extended-interpolation.update-forms");
        this.extendedMorphSetContainsIllegal =
                bundle.bindOptional("cubism.editor-model.extended-morph-set.contains-illegal");
        this.extendedMorphSetEnabled = bundle.bindOptional("cubism.editor-model.extended-morph-set.enabled");
        this.extendedMorphSetSetting = bundle.bindOptional("cubism.editor-model.extended-morph-set.setting");
        this.extendedMorphSettingIllegal = bundle.bindOptional("cubism.editor-model.extended-morph-setting.illegal");
        this.extendedMorphSettingInsertCount =
                bundle.bindOptional("cubism.editor-model.extended-morph-setting.insert-count");
        this.extendedMorphSettingScale = bundle.bindOptional("cubism.editor-model.extended-morph-setting.scale");
        this.extendedMorphSettingType = bundle.bindOptional("cubism.editor-model.extended-morph-setting.type");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.formGuidValue = bundle.bindOptional("cubism.editor-model.form-guid.value");
        this.glueFormIntensity = bundle.bindOptional("cubism.editor-model.glue-form.intensity");
        this.glueFormSetIntensity = bundle.bindOptional("cubism.editor-model.glue-form.set-intensity");
        this.glueSourceBindVertexUids = bundle.bindOptional("cubism.editor-model.glue-source.bind-vertex-uids");
        this.glueSourceCachedBindVertexIndices =
                bundle.bindOptional("cubism.editor-model.glue-source.cached-bind-vertex-indices");
        this.glueSourceLocalName = bundle.bindOptional("cubism.editor-model.glue-source.local-name");
        this.glueSourceSetBindVertexUids = bundle.bindOptional("cubism.editor-model.glue-source.set-bind-vertex-uids");
        this.glueSourceSetId = bundle.bindOptional("cubism.editor-model.glue-source.set-id");
        this.glueSourceSetLocalName = bundle.bindOptional("cubism.editor-model.glue-source.set-local-name");
        this.glueSourceSetTargetArtMeshA = bundle.bindOptional("cubism.editor-model.glue-source.set-target-art-mesh-a");
        this.glueSourceSetTargetArtMeshB = bundle.bindOptional("cubism.editor-model.glue-source.set-target-art-mesh-b");
        this.glueSourceSetUpdated = bundle.bindOptional("cubism.editor-model.glue-source.set-updated");
        this.glueSourceSetWeights = bundle.bindOptional("cubism.editor-model.glue-source.set-weights");
        this.glueSourceTargetArtMeshA = bundle.bindOptional("cubism.editor-model.glue-source.target-art-mesh-a");
        this.glueSourceTargetArtMeshB = bundle.bindOptional("cubism.editor-model.glue-source.target-art-mesh-b");
        this.glueSourceWeights = bundle.bindOptional("cubism.editor-model.glue-source.weights");
        this.glueCurrentKeyform = bundle.bindOptional("cubism.editor-model.glue.current-keyform");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.idListAddAll = bundle.bindOptional("cubism.editor-model.id-list.add-all");
        this.idListClear = bundle.bindOptional("cubism.editor-model.id-list.clear");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.keyformBindingKeys = bundle.bindOptional("cubism.editor-model.keyform-binding.keys");
        this.keyformBindingParameterGuid = bundle.bindOptional("cubism.editor-model.keyform-binding.parameter-guid");
        this.keyformBindingParameterId = bundle.bindOptional("cubism.editor-model.keyform-binding.parameter-id");
        this.keyformGridBindings = bundle.bindOptional("cubism.editor-model.keyform-grid.bindings");
        this.mainFrameParameterPalette = bundle.bindOptional("cubism.editor-model.main-frame.parameter-palette");
        this.modelImageGuid = bundle.bindOptional("cubism.editor-model.model-image.guid");
        this.modelSourceAliasSourceSet = bundle.bindOptional("cubism.editor-model.model-source.alias-source-set");
        this.modelSourceAllAliases = bundle.bindOptional("cubism.editor-model.model-source.all-aliases");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceAllArtPaths = bundle.bindOptional("cubism.editor-model.model-source.all-art-paths");
        this.modelSourceAllDeformers = bundle.bindOptional("cubism.editor-model.model-source.all-deformers");
        this.modelSourceAllGlues = bundle.bindOptional("cubism.editor-model.model-source.all-glues");
        this.modelSourceAllObjects = bundle.bindOptional("cubism.editor-model.model-source.all-objects");
        this.modelSourceAllParameters = bundle.bindOptional("cubism.editor-model.model-source.all-parameters");
        this.modelSourceArtPathBrushesSetting =
                bundle.bindOptional("cubism.editor-model.model-source.art-path-brushes-setting");
        this.modelSourceDefaultKeyformLocked =
                bundle.bindOptional("cubism.editor-model.model-source.default-keyform-locked");
        this.modelSourceParts = bundle.bindOptional("cubism.editor-model.model-source.parts");
        this.modelSourceSetDefaultKeyformLocked =
                bundle.bindOptional("cubism.editor-model.model-source.set-default-keyform-locked");
        this.modelSourceTargetVersion = bundle.bindOptional("cubism.editor-model.model-source.target-version");
        this.modelSourceTextureManager = bundle.bindOptional("cubism.editor-model.model-source.texture-manager");
        this.modelSourceUpdateInstances = bundle.bindOptional("cubism.editor-model.model-source.update-instances");
        this.modelAllArtMeshes = bundle.bindOptional("cubism.editor-model.model.all-art-meshes");
        this.modelGetObject = bundle.bindOptional("cubism.editor-model.model.get-object");
        this.modelLastUpdatedParameterSet = bundle.bindOptional("cubism.editor-model.model.last-updated-parameter-set");
        this.modelLastUpdatedTime = bundle.bindOptional("cubism.editor-model.model.last-updated-time");
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.modelingDocumentModelSource = bundle.bindOptional("cubism.editor-model.modeling-document.model-source");
        this.morphTargetSetCreateUndo = bundle.bindOptional("cubism.editor-model.morph-target-set.create-undo");
        this.morphTargetSetMorphTargets = bundle.bindOptional("cubism.editor-model.morph-target-set.morph-targets");
        this.morphTargetKeyValue = bundle.bindOptional("cubism.editor-model.morph-target.key-value");
        this.morphTargetKeyformGuid = bundle.bindOptional("cubism.editor-model.morph-target.keyform-guid");
        this.morphTargetParameterGuid = bundle.bindOptional("cubism.editor-model.morph-target.parameter-guid");
        this.parameterControllableHandlerChangeTargetDeformerGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
        this.parameterControllableHandlerCreateUndoForAllEdit =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
        this.parameterControllableSourceExtensions =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.extensions");
        this.parameterControllableSourceGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.guid");
        this.parameterControllableSourceHandler =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.handler");
        this.parameterControllableSourceId =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id");
        this.parameterControllableSourceLocalName =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.local-name");
        this.parameterControllableSourceLocked =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked");
        this.parameterControllableSourceLockedInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
        this.parameterControllableSourceSetLocalName =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-local-name");
        this.parameterControllableSourceSetLocked =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-locked");
        this.parameterControllableSourceSetTargetDeformerGuid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-target-deformer-guid");
        this.parameterControllableSourceSetVisible =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.set-visible");
        this.parameterControllableSourceTargetDeformerSource =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.target-deformer-source");
        this.parameterControllableSourceVisible =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.visible");
        this.parameterControllableSourceVisibleInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.visible-in-hierarchy");
        this.parameterControllableKeyformGrid =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.keyform-grid");
        this.parameterControllableMorphTargetSet =
                bundle.bindOptional("cubism.editor-model.parameter-controllable.morph-target-set");
        this.parameterOperationRefresh = bundle.bindOptional("cubism.editor-model.parameter-operation.refresh");
        this.parameterPaletteViewOperation =
                bundle.bindOptional("cubism.editor-model.parameter-palette-view.operation");
        this.parameterPaletteView = bundle.bindOptional("cubism.editor-model.parameter-palette.view");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterSetUpdateVersion = bundle.bindOptional("cubism.editor-model.parameter-set.update-version");
        this.parameterSourceCombined = bundle.bindOptional("cubism.editor-model.parameter-source.combined");
        this.parameterSourceDefault = bundle.bindOptional("cubism.editor-model.parameter-source.default");
        this.parameterSourceGuid = bundle.bindOptional("cubism.editor-model.parameter-source.guid");
        this.parameterSourceId = bundle.bindOptional("cubism.editor-model.parameter-source.id");
        this.parameterSourceMaximum = bundle.bindOptional("cubism.editor-model.parameter-source.maximum");
        this.parameterSourceMinimum = bundle.bindOptional("cubism.editor-model.parameter-source.minimum");
        this.parameterId = bundle.bindOptional("cubism.editor-model.parameter.id");
        this.parameterSource = bundle.bindOptional("cubism.editor-model.parameter.source");
        this.parameterValue = bundle.bindOptional("cubism.editor-model.parameter.value");
        this.partFormDrawOrder = bundle.bindOptional("cubism.editor-model.part-form.draw-order");
        this.partIdValue = bundle.bindOptional("cubism.editor-model.part-id.value");
        this.partSourceAddChild = bundle.bindOptional("cubism.editor-model.part-source.add-child");
        this.partSourceAliasList = bundle.bindOptional("cubism.editor-model.part-source.alias-list");
        this.partSourceId = bundle.bindOptional("cubism.editor-model.part-source.id");
        this.partSourceRemoveChild = bundle.bindOptional("cubism.editor-model.part-source.remove-child");
        this.partSourceUseOffscreen = bundle.bindOptional("cubism.editor-model.part-source.use-offscreen");
        this.read = bundle.bindOptional("cubism.editor-model.read");
        this.targetVersionNumber = bundle.bindOptional("cubism.editor-model.target-version.number");
        this.textureAtlasGuid = bundle.bindOptional("cubism.editor-model.texture-atlas.guid");
        this.textureManagerAllModelImages = bundle.bindOptional("cubism.editor-model.texture-manager.all-model-images");
        this.textureManagerTextureAtlases = bundle.bindOptional("cubism.editor-model.texture-manager.texture-atlases");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.undoExecuteUndo = bundle.bindOptional("cubism.editor-model.undo.execute-undo");
        this.undoLocalSimpleFactoryCreate = bundle.bindOptional("cubism.editor-model.undo.local-simple-factory-create");
        this.updateManagerSelectionGuidList =
                bundle.bindOptional("cubism.editor-model.update-manager.selection-guid-list");
        this.glueDrawableASet = bundle.bindOptional("cubism.glue.drawable-a.set");
        this.glueDrawableBSet = bundle.bindOptional("cubism.glue.drawable-b.set");
        this.glueIdSet = bundle.bindOptional("cubism.glue.id.set");
        this.glueIntensitySet = bundle.bindOptional("cubism.glue.intensity.set");
        this.glueNameSet = bundle.bindOptional("cubism.glue.name.set");
        this.glueVertexBindingsSet = bundle.bindOptional("cubism.glue.vertex-bindings.set");
        this.modelSetDefaultKeyformLocked = bundle.bindOptional("cubism.model.set-default-keyform-locked");
        this.objectInspectorWrite = bundle.bindOptional("cubism.object.inspector-write");
        this.deformerGuidCompanionStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-model.deformer-guid.companion");
        this.undoLocalSimpleFactoryInstanceStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-model.undo.local-simple-factory-instance");
        this.appControllerInstanceStatic = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.coordTypeCanvasStatic = bundle.bindStaticOptional("cubism.editor-model.coord-type.canvas");
        this.editableMeshGlIndicesDefaultStatic =
                bundle.bindStaticOptional("cubism.editor-model.editable-mesh.gl-indices-default");
        this.modelSourceVerifyStatic = bundle.bindStaticOptional("cubism.editor-model.model-source.verify");
        registerMethod("cubism.editor-model.art-mesh-source.indices", artMeshSourceIndices);
        registerMethod("cubism.editor-model.art-mesh-source.uvs", artMeshSourceUvs);
        registerMethod("cubism.editor-model.art-path-point.color", artPathPointColor);
        registerMethod("cubism.editor-model.art-path-point.corner", artPathPointCorner);
        registerMethod("cubism.editor-model.art-path-point.curve-position", artPathPointCurvePosition);
        registerMethod("cubism.editor-model.art-path-point.opacity", artPathPointOpacity);
        registerMethod("cubism.editor-model.art-path-point.set-corner", artPathPointSetCorner);
        registerMethod("cubism.editor-model.art-path-point.set-opacity", artPathPointSetOpacity);
        registerMethod("cubism.editor-model.art-path-point.set-width", artPathPointSetWidth);
        registerMethod("cubism.editor-model.art-path-point.width", artPathPointWidth);
        registerMethod("cubism.editor-model.art-path-source.closed", artPathSourceClosed);
        registerMethod("cubism.editor-model.deformer-form.opacity", deformerFormOpacity);
        registerMethod("cubism.editor-model.deformer-form.set-opacity", deformerFormSetOpacity);
        registerMethod("cubism.editor-model.part-form.multiply-color", partFormMultiplyColor);
        registerMethod("cubism.editor-model.part-form.opacity", partFormOpacity);
        registerMethod("cubism.editor-model.part-form.screen-color", partFormScreenColor);
        registerMethod("cubism.editor-model.part-form.set-draw-order", partFormSetDrawOrder);
        registerMethod("cubism.editor-model.part-form.set-opacity", partFormSetOpacity);
        registerMethod("cubism.editor-model.rotation-form.angle", rotationFormAngle);
        registerMethod("cubism.editor-model.rotation-form.origin-x", rotationFormOriginX);
        registerMethod("cubism.editor-model.rotation-form.origin-y", rotationFormOriginY);
        registerMethod("cubism.editor-model.rotation-form.reflect-x", rotationFormReflectX);
        registerMethod("cubism.editor-model.rotation-form.reflect-y", rotationFormReflectY);
        registerMethod("cubism.editor-model.rotation-form.scale", rotationFormScale);
        registerMethod("cubism.editor-model.rotation-source.base-angle", rotationSourceBaseAngle);
        registerMethod("cubism.editor-model.spline-curve-point.point", splineCurvePointPoint);
        registerMethod("cubism.editor-model.spline-curve-point.set-point", splineCurvePointSetPoint);
        registerMethod("cubism.editor-model.vector.x", vectorX);
        registerMethod("cubism.editor-model.vector.y", vectorY);
        registerMethod("cubism.editor-model.warp-form.positions", warpFormPositions);
        registerMethod("cubism.editor-model.warp-source.col", warpSourceCol);
        registerMethod("cubism.editor-model.warp-source.quad-transform", warpSourceQuadTransform);
        registerMethod("cubism.editor-model.warp-source.row", warpSourceRow);
        registerMethod("cubism.editor-model.art-path-source.set-closed", artPathSourceSetClosed);
        registerMethod("cubism.editor-model.art-path-source.set-div-num", artPathSourceSetDivNum);
        registerMethod("cubism.editor-model.art-path-source.set-color-composition", artPathSourceSetColorComposition);
        registerMethod("cubism.editor-model.art-path-source.set-line-algorithm", artPathSourceSetLineAlgorithm);
        registerMethod("cubism.editor-model.art-path-source.set-line-alignment", artPathSourceSetLineAlignment);
        registerMethod("cubism.editor-model.art-path-source.set-user-data", artPathSourceSetUserData);
        registerMethod(
                "cubism.editor-model.art-path-sprite-data.set-atlas-size-info", artPathSpriteDataSetAtlasSizeInfo);
        registerMethod("cubism.editor-model.art-path-sprite-data.set-atlas-uv-info", artPathSpriteDataSetAtlasUvInfo);
        registerMethod("cubism.editor-model.art-path-sprite-data.set-density", artPathSpriteDataSetDensity);
        registerMethod(
                "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification",
                artPathSpriteDataSetUseTextureMagnification);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-center", artPathTextureUvDataSetCenter);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-down", artPathTextureUvDataSetDown);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-down-inter", artPathTextureUvDataSetDownInter);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-in-start", artPathTextureUvDataSetInStart);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-out-end", artPathTextureUvDataSetOutEnd);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-repeat-end", artPathTextureUvDataSetRepeatEnd);
        registerMethod(
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-start", artPathTextureUvDataSetRepeatStart);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-up", artPathTextureUvDataSetUp);
        registerMethod("cubism.editor-model.art-path-texture-uv-data.set-up-inter", artPathTextureUvDataSetUpInter);
        registerMethod("cubism.editor-model.c-array-list.add", cArrayListAdd);
        registerMethod("cubism.editor-model.color-composition.values", colorCompositionValues);
        registerMethod("cubism.editor-model.color.alpha", colorAlpha);
        registerMethod("cubism.editor-model.color.blue", colorBlue);
        registerMethod("cubism.editor-model.color.green", colorGreen);
        registerMethod("cubism.editor-model.color.red", colorRed);
        registerMethod("cubism.editor-model.complete-pack.repaint-canvas", completePackRepaintCanvas);
        registerMethod("cubism.editor-model.complete-pack.update-deformer-palette", completePackUpdateDeformerPalette);
        registerMethod("cubism.editor-model.complete-pack.update-inspector", completePackUpdateInspector);
        registerMethod("cubism.editor-model.complete-pack.update-parameter", completePackUpdateParameter);
        registerMethod("cubism.editor-model.complete-pack.update-part-palette", completePackUpdatePartPalette);
        registerMethod("cubism.editor-model.coord-type.label", coordTypeLabel);
        registerMethod("cubism.editor-model.deformer-form.multiply-color", deformerFormMultiplyColor);
        registerMethod("cubism.editor-model.deformer-form.screen-color", deformerFormScreenColor);
        registerMethod("cubism.editor-model.deformer-guid.root", deformerGuidRoot);
        registerMethod("cubism.editor-model.deformer-source.guid", deformerSourceGuid);
        registerMethod("cubism.editor-model.deformer-source.set-id", deformerSourceSetId);
        registerMethod("cubism.editor-model.deformer-source.set-local-name", deformerSourceSetLocalName);
        registerMethod("cubism.editor-model.drawable-form.coord-type", drawableFormCoordType);
        registerMethod("cubism.editor-model.drawable-form.draw-order", drawableFormDrawOrder);
        registerMethod("cubism.editor-model.drawable-form.multiply-color", drawableFormMultiplyColor);
        registerMethod("cubism.editor-model.drawable-form.opacity", drawableFormOpacity);
        registerMethod("cubism.editor-model.drawable-form.screen-color", drawableFormScreenColor);
        registerMethod("cubism.editor-model.drawable-form.set-draw-order", drawableFormSetDrawOrder);
        registerMethod("cubism.editor-model.drawable-form.set-multiply-color", drawableFormSetMultiplyColor);
        registerMethod("cubism.editor-model.drawable-form.set-opacity", drawableFormSetOpacity);
        registerMethod("cubism.editor-model.drawable-form.set-screen-color", drawableFormSetScreenColor);
        registerMethod("cubism.editor-model.drawable-source.set-id", drawableSourceSetId);
        registerMethod("cubism.editor-model.editable-mesh-extension.mesh", editableMeshExtensionMesh);
        registerMethod("cubism.editor-model.editable-mesh-point.uid", editableMeshPointUid);
        registerMethod("cubism.editor-model.editable-mesh.gl-positions", editableMeshGlPositions);
        registerMethod("cubism.editor-model.editable-mesh.init-by-indices", editableMeshInitByIndices);
        registerMethod("cubism.editor-model.editable-mesh.points", editableMeshPoints);
        registerMethod("cubism.editor-model.extended-interpolation.morph-forms", extendedInterpolationMorphForms);
        registerMethod("cubism.editor-model.extended-interpolation.setup-forms", extendedInterpolationSetupForms);
        registerMethod("cubism.editor-model.extended-interpolation.update-forms", extendedInterpolationUpdateForms);
        registerMethod("cubism.editor-model.extended-morph-set.contains-illegal", extendedMorphSetContainsIllegal);
        registerMethod("cubism.editor-model.extended-morph-set.enabled", extendedMorphSetEnabled);
        registerMethod("cubism.editor-model.extended-morph-set.setting", extendedMorphSetSetting);
        registerMethod("cubism.editor-model.extended-morph-setting.illegal", extendedMorphSettingIllegal);
        registerMethod("cubism.editor-model.extended-morph-setting.insert-count", extendedMorphSettingInsertCount);
        registerMethod("cubism.editor-model.extended-morph-setting.scale", extendedMorphSettingScale);
        registerMethod("cubism.editor-model.extended-morph-setting.type", extendedMorphSettingType);
        registerMethod("cubism.editor-model.float-color.alpha", floatColorAlpha);
        registerMethod("cubism.editor-model.float-color.blue", floatColorBlue);
        registerMethod("cubism.editor-model.float-color.green", floatColorGreen);
        registerMethod("cubism.editor-model.float-color.red", floatColorRed);
        registerMethod("cubism.editor-model.float-color.set-alpha", floatColorSetAlpha);
        registerMethod("cubism.editor-model.float-color.set-blue", floatColorSetBlue);
        registerMethod("cubism.editor-model.float-color.set-green", floatColorSetGreen);
        registerMethod("cubism.editor-model.float-color.set-red", floatColorSetRed);
        registerMethod("cubism.editor-model.form-guid.value", formGuidValue);
        registerMethod("cubism.editor-model.glue-form.intensity", glueFormIntensity);
        registerMethod("cubism.editor-model.glue-form.set-intensity", glueFormSetIntensity);
        registerMethod("cubism.editor-model.glue-source.bind-vertex-uids", glueSourceBindVertexUids);
        registerMethod("cubism.editor-model.glue-source.cached-bind-vertex-indices", glueSourceCachedBindVertexIndices);
        registerMethod("cubism.editor-model.glue-source.local-name", glueSourceLocalName);
        registerMethod("cubism.editor-model.glue-source.set-bind-vertex-uids", glueSourceSetBindVertexUids);
        registerMethod("cubism.editor-model.glue-source.set-id", glueSourceSetId);
        registerMethod("cubism.editor-model.glue-source.set-local-name", glueSourceSetLocalName);
        registerMethod("cubism.editor-model.glue-source.set-target-art-mesh-a", glueSourceSetTargetArtMeshA);
        registerMethod("cubism.editor-model.glue-source.set-target-art-mesh-b", glueSourceSetTargetArtMeshB);
        registerMethod("cubism.editor-model.glue-source.set-updated", glueSourceSetUpdated);
        registerMethod("cubism.editor-model.glue-source.set-weights", glueSourceSetWeights);
        registerMethod("cubism.editor-model.glue-source.target-art-mesh-a", glueSourceTargetArtMeshA);
        registerMethod("cubism.editor-model.glue-source.target-art-mesh-b", glueSourceTargetArtMeshB);
        registerMethod("cubism.editor-model.glue-source.weights", glueSourceWeights);
        registerMethod("cubism.editor-model.glue.current-keyform", glueCurrentKeyform);
        registerMethod("cubism.editor-model.guid.value", guidValue);
        registerMethod("cubism.editor-model.id-list.add-all", idListAddAll);
        registerMethod("cubism.editor-model.id-list.clear", idListClear);
        registerMethod("cubism.editor-model.id.value", idValue);
        registerMethod("cubism.editor-model.keyform-binding.keys", keyformBindingKeys);
        registerMethod("cubism.editor-model.keyform-binding.parameter-guid", keyformBindingParameterGuid);
        registerMethod("cubism.editor-model.keyform-binding.parameter-id", keyformBindingParameterId);
        registerMethod("cubism.editor-model.keyform-grid.bindings", keyformGridBindings);
        registerMethod("cubism.editor-model.main-frame.parameter-palette", mainFrameParameterPalette);
        registerMethod("cubism.editor-model.model-image.guid", modelImageGuid);
        registerMethod("cubism.editor-model.model-source.alias-source-set", modelSourceAliasSourceSet);
        registerMethod("cubism.editor-model.model-source.all-aliases", modelSourceAllAliases);
        registerMethod("cubism.editor-model.model-source.all-art-meshes", modelSourceAllArtMeshes);
        registerMethod("cubism.editor-model.model-source.all-art-paths", modelSourceAllArtPaths);
        registerMethod("cubism.editor-model.model-source.all-deformers", modelSourceAllDeformers);
        registerMethod("cubism.editor-model.model-source.all-glues", modelSourceAllGlues);
        registerMethod("cubism.editor-model.model-source.all-objects", modelSourceAllObjects);
        registerMethod("cubism.editor-model.model-source.all-parameters", modelSourceAllParameters);
        registerMethod("cubism.editor-model.model-source.art-path-brushes-setting", modelSourceArtPathBrushesSetting);
        registerMethod("cubism.editor-model.model-source.default-keyform-locked", modelSourceDefaultKeyformLocked);
        registerMethod("cubism.editor-model.model-source.parts", modelSourceParts);
        registerMethod(
                "cubism.editor-model.model-source.set-default-keyform-locked", modelSourceSetDefaultKeyformLocked);
        registerMethod("cubism.editor-model.model-source.target-version", modelSourceTargetVersion);
        registerMethod("cubism.editor-model.model-source.texture-manager", modelSourceTextureManager);
        registerMethod("cubism.editor-model.model-source.update-instances", modelSourceUpdateInstances);
        registerMethod("cubism.editor-model.model.all-art-meshes", modelAllArtMeshes);
        registerMethod("cubism.editor-model.model.get-object", modelGetObject);
        registerMethod("cubism.editor-model.model.last-updated-parameter-set", modelLastUpdatedParameterSet);
        registerMethod("cubism.editor-model.model.last-updated-time", modelLastUpdatedTime);
        registerMethod("cubism.editor-model.model.parameter-set", modelParameterSet);
        registerMethod("cubism.editor-model.modeling-document.model-source", modelingDocumentModelSource);
        registerMethod("cubism.editor-model.morph-target-set.create-undo", morphTargetSetCreateUndo);
        registerMethod("cubism.editor-model.morph-target-set.morph-targets", morphTargetSetMorphTargets);
        registerMethod("cubism.editor-model.morph-target.key-value", morphTargetKeyValue);
        registerMethod("cubism.editor-model.morph-target.keyform-guid", morphTargetKeyformGuid);
        registerMethod("cubism.editor-model.morph-target.parameter-guid", morphTargetParameterGuid);
        registerMethod(
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid",
                parameterControllableHandlerChangeTargetDeformerGuid);
        registerMethod(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                parameterControllableHandlerCreateUndoForAllEdit);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.extensions", parameterControllableSourceExtensions);
        registerMethod("cubism.editor-model.parameter-controllable-source.guid", parameterControllableSourceGuid);
        registerMethod("cubism.editor-model.parameter-controllable-source.handler", parameterControllableSourceHandler);
        registerMethod("cubism.editor-model.parameter-controllable-source.id", parameterControllableSourceId);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.local-name", parameterControllableSourceLocalName);
        registerMethod("cubism.editor-model.parameter-controllable-source.locked", parameterControllableSourceLocked);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                parameterControllableSourceLockedInHierarchy);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.set-local-name",
                parameterControllableSourceSetLocalName);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.set-locked", parameterControllableSourceSetLocked);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                parameterControllableSourceSetTargetDeformerGuid);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.set-visible", parameterControllableSourceSetVisible);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                parameterControllableSourceTargetDeformerSource);
        registerMethod("cubism.editor-model.parameter-controllable-source.visible", parameterControllableSourceVisible);
        registerMethod(
                "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy",
                parameterControllableSourceVisibleInHierarchy);
        registerMethod("cubism.editor-model.parameter-controllable.keyform-grid", parameterControllableKeyformGrid);
        registerMethod(
                "cubism.editor-model.parameter-controllable.morph-target-set", parameterControllableMorphTargetSet);
        registerMethod("cubism.editor-model.parameter-operation.refresh", parameterOperationRefresh);
        registerMethod("cubism.editor-model.parameter-palette-view.operation", parameterPaletteViewOperation);
        registerMethod("cubism.editor-model.parameter-palette.view", parameterPaletteView);
        registerMethod("cubism.editor-model.parameter-set.parameters", parameterSetParameters);
        registerMethod("cubism.editor-model.parameter-set.update-version", parameterSetUpdateVersion);
        registerMethod("cubism.editor-model.parameter-source.combined", parameterSourceCombined);
        registerMethod("cubism.editor-model.parameter-source.default", parameterSourceDefault);
        registerMethod("cubism.editor-model.parameter-source.guid", parameterSourceGuid);
        registerMethod("cubism.editor-model.parameter-source.id", parameterSourceId);
        registerMethod("cubism.editor-model.parameter-source.maximum", parameterSourceMaximum);
        registerMethod("cubism.editor-model.parameter-source.minimum", parameterSourceMinimum);
        registerMethod("cubism.editor-model.parameter.id", parameterId);
        registerMethod("cubism.editor-model.parameter.source", parameterSource);
        registerMethod("cubism.editor-model.parameter.value", parameterValue);
        registerMethod("cubism.editor-model.part-form.draw-order", partFormDrawOrder);
        registerMethod("cubism.editor-model.part-id.value", partIdValue);
        registerMethod("cubism.editor-model.part-source.add-child", partSourceAddChild);
        registerMethod("cubism.editor-model.part-source.alias-list", partSourceAliasList);
        registerMethod("cubism.editor-model.part-source.id", partSourceId);
        registerMethod("cubism.editor-model.part-source.remove-child", partSourceRemoveChild);
        registerMethod("cubism.editor-model.part-source.use-offscreen", partSourceUseOffscreen);
        registerMethod("cubism.editor-model.read", read);
        registerMethod("cubism.editor-model.target-version.number", targetVersionNumber);
        registerMethod("cubism.editor-model.texture-atlas.guid", textureAtlasGuid);
        registerMethod("cubism.editor-model.texture-manager.all-model-images", textureManagerAllModelImages);
        registerMethod("cubism.editor-model.texture-manager.texture-atlases", textureManagerTextureAtlases);
        registerMethod("cubism.editor-model.undo.add", undoAdd);
        registerMethod("cubism.editor-model.undo.add-listener", undoAddListener);
        registerMethod("cubism.editor-model.undo.execute-undo", undoExecuteUndo);
        registerMethod("cubism.editor-model.undo.local-simple-factory-create", undoLocalSimpleFactoryCreate);
        registerMethod("cubism.editor-model.update-manager.selection-guid-list", updateManagerSelectionGuidList);
        registerMethod("cubism.glue.drawable-a.set", glueDrawableASet);
        registerMethod("cubism.glue.drawable-b.set", glueDrawableBSet);
        registerMethod("cubism.glue.id.set", glueIdSet);
        registerMethod("cubism.glue.intensity.set", glueIntensitySet);
        registerMethod("cubism.glue.name.set", glueNameSet);
        registerMethod("cubism.glue.vertex-bindings.set", glueVertexBindingsSet);
        registerMethod("cubism.model.set-default-keyform-locked", modelSetDefaultKeyformLocked);
        registerMethod("cubism.object.inspector-write", objectInspectorWrite);
        registerMethod("cubism.editor-model.app-controller.instance", appControllerInstanceStatic);
        registerMethod("cubism.editor-model.coord-type.canvas", coordTypeCanvasStatic);
        registerMethod("cubism.editor-model.editable-mesh.gl-indices-default", editableMeshGlIndicesDefaultStatic);
        registerMethod("cubism.editor-model.model-source.verify", modelSourceVerifyStatic);
    }

    /**
     * Opens a new prebound handle table for the supplied verified member resolver.
     *
     * @param resolver verified member resolver
     * @return prebound handle table
     */
    public static EditorObjectCallSites open(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, EditorObjectCallSites::new);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final EditorObjectCallSites handles,
            final Function<EditorObjectCallSites, T> action) {
        final ActiveScope previous = ACTIVE_SCOPE.get();
        ACTIVE_SCOPE.set(new ActiveScope(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                ACTIVE_SCOPE.remove();
            } else {
                ACTIVE_SCOPE.set(previous);
            }
        }
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<EditorObjectCallSites, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (EditorObjectCallSites transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    boolean isClosed() {
        return isBundleClosed();
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return require(artMeshSourceIndices, "cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return require(artMeshSourceUvs, "cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return require(artPathPointCorner, "cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return require(artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return require(artPathPointOpacity, "cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return require(artPathPointSetCorner, "cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return require(artPathPointSetOpacity, "cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return require(artPathPointSetWidth, "cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return require(artPathPointWidth, "cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite artPathSourceClosed() {
        return require(artPathSourceClosed, "cubism.editor-model.art-path-source.closed");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return require(deformerFormSetOpacity, "cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return require(partFormMultiplyColor, "cubism.editor-model.part-form.multiply-color");
    }

    VerifiedMethodCallSite partFormOpacity() {
        return require(partFormOpacity, "cubism.editor-model.part-form.opacity");
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return require(partFormScreenColor, "cubism.editor-model.part-form.screen-color");
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return require(partFormSetDrawOrder, "cubism.editor-model.part-form.set-draw-order");
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return require(partFormSetOpacity, "cubism.editor-model.part-form.set-opacity");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return require(rotationFormAngle, "cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return require(rotationFormOriginX, "cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return require(rotationFormOriginY, "cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return require(rotationFormReflectX, "cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return require(rotationFormReflectY, "cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return require(rotationFormScale, "cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationSourceBaseAngle() {
        return require(rotationSourceBaseAngle, "cubism.editor-model.rotation-source.base-angle");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return require(splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite vectorX() {
        return require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return require(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return require(warpFormPositions, "cubism.editor-model.warp-form.positions");
    }

    VerifiedMethodCallSite warpSourceCol() {
        return require(warpSourceCol, "cubism.editor-model.warp-source.col");
    }

    VerifiedMethodCallSite warpSourceQuadTransform() {
        return require(warpSourceQuadTransform, "cubism.editor-model.warp-source.quad-transform");
    }

    VerifiedMethodCallSite warpSourceRow() {
        return require(warpSourceRow, "cubism.editor-model.warp-source.row");
    }

    VerifiedMethodCallSite artPathSourceSetClosed() {
        return require(artPathSourceSetClosed, "cubism.editor-model.art-path-source.set-closed");
    }

    VerifiedMethodCallSite artPathSourceSetDivNum() {
        return require(artPathSourceSetDivNum, "cubism.editor-model.art-path-source.set-div-num");
    }

    VerifiedMethodCallSite artPathSourceSetColorComposition() {
        return require(artPathSourceSetColorComposition, "cubism.editor-model.art-path-source.set-color-composition");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlgorithm() {
        return require(artPathSourceSetLineAlgorithm, "cubism.editor-model.art-path-source.set-line-algorithm");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlignment() {
        return require(artPathSourceSetLineAlignment, "cubism.editor-model.art-path-source.set-line-alignment");
    }

    VerifiedMethodCallSite artPathSourceSetUserData() {
        return require(artPathSourceSetUserData, "cubism.editor-model.art-path-source.set-user-data");
    }

    VerifiedMethodCallSite artPathSpriteDataSetAtlasSizeInfo() {
        return require(
                artPathSpriteDataSetAtlasSizeInfo, "cubism.editor-model.art-path-sprite-data.set-atlas-size-info");
    }

    VerifiedMethodCallSite artPathSpriteDataSetAtlasUvInfo() {
        return require(artPathSpriteDataSetAtlasUvInfo, "cubism.editor-model.art-path-sprite-data.set-atlas-uv-info");
    }

    VerifiedMethodCallSite artPathSpriteDataSetDensity() {
        return require(artPathSpriteDataSetDensity, "cubism.editor-model.art-path-sprite-data.set-density");
    }

    VerifiedMethodCallSite artPathSpriteDataSetUseTextureMagnification() {
        return require(
                artPathSpriteDataSetUseTextureMagnification,
                "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetCenter() {
        return require(artPathTextureUvDataSetCenter, "cubism.editor-model.art-path-texture-uv-data.set-center");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetDown() {
        return require(artPathTextureUvDataSetDown, "cubism.editor-model.art-path-texture-uv-data.set-down");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetDownInter() {
        return require(artPathTextureUvDataSetDownInter, "cubism.editor-model.art-path-texture-uv-data.set-down-inter");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetInStart() {
        return require(artPathTextureUvDataSetInStart, "cubism.editor-model.art-path-texture-uv-data.set-in-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetOutEnd() {
        return require(artPathTextureUvDataSetOutEnd, "cubism.editor-model.art-path-texture-uv-data.set-out-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetRepeatEnd() {
        return require(artPathTextureUvDataSetRepeatEnd, "cubism.editor-model.art-path-texture-uv-data.set-repeat-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetRepeatStart() {
        return require(
                artPathTextureUvDataSetRepeatStart, "cubism.editor-model.art-path-texture-uv-data.set-repeat-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetUp() {
        return require(artPathTextureUvDataSetUp, "cubism.editor-model.art-path-texture-uv-data.set-up");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetUpInter() {
        return require(artPathTextureUvDataSetUpInter, "cubism.editor-model.art-path-texture-uv-data.set-up-inter");
    }

    VerifiedMethodCallSite cArrayListAdd() {
        return require(cArrayListAdd, "cubism.editor-model.c-array-list.add");
    }

    VerifiedMethodCallSite colorCompositionValues() {
        return require(colorCompositionValues, "cubism.editor-model.color-composition.values");
    }

    VerifiedMethodCallSite colorAlpha() {
        return require(colorAlpha, "cubism.editor-model.color.alpha");
    }

    VerifiedMethodCallSite colorBlue() {
        return require(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorGreen() {
        return require(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorRed() {
        return require(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return require(completePackUpdateDeformerPalette, "cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return require(completePackUpdateInspector, "cubism.editor-model.complete-pack.update-inspector");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return require(completePackUpdateParameter, "cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return require(completePackUpdatePartPalette, "cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite coordTypeLabel() {
        return require(coordTypeLabel, "cubism.editor-model.coord-type.label");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return require(deformerFormMultiplyColor, "cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return require(deformerFormScreenColor, "cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite deformerGuidRoot() {
        return require(deformerGuidRoot, "cubism.editor-model.deformer-guid.root");
    }

    VerifiedMethodCallSite deformerSourceGuid() {
        return require(deformerSourceGuid, "cubism.editor-model.deformer-source.guid");
    }

    VerifiedMethodCallSite deformerSourceSetId() {
        return require(deformerSourceSetId, "cubism.editor-model.deformer-source.set-id");
    }

    VerifiedMethodCallSite deformerSourceSetLocalName() {
        return require(deformerSourceSetLocalName, "cubism.editor-model.deformer-source.set-local-name");
    }

    VerifiedMethodCallSite drawableFormCoordType() {
        return require(drawableFormCoordType, "cubism.editor-model.drawable-form.coord-type");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return require(drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return require(drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return require(drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormSetMultiplyColor() {
        return require(drawableFormSetMultiplyColor, "cubism.editor-model.drawable-form.set-multiply-color");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormSetScreenColor() {
        return require(drawableFormSetScreenColor, "cubism.editor-model.drawable-form.set-screen-color");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return require(drawableSourceSetId, "cubism.editor-model.drawable-source.set-id");
    }

    VerifiedMethodCallSite editableMeshExtensionMesh() {
        return require(editableMeshExtensionMesh, "cubism.editor-model.editable-mesh-extension.mesh");
    }

    VerifiedMethodCallSite editableMeshPointUid() {
        return require(editableMeshPointUid, "cubism.editor-model.editable-mesh-point.uid");
    }

    VerifiedMethodCallSite editableMeshGlPositions() {
        return require(editableMeshGlPositions, "cubism.editor-model.editable-mesh.gl-positions");
    }

    VerifiedMethodCallSite editableMeshInitByIndices() {
        return require(editableMeshInitByIndices, "cubism.editor-model.editable-mesh.init-by-indices");
    }

    VerifiedMethodCallSite editableMeshPoints() {
        return require(editableMeshPoints, "cubism.editor-model.editable-mesh.points");
    }

    VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return require(extendedInterpolationMorphForms, "cubism.editor-model.extended-interpolation.morph-forms");
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return require(extendedInterpolationSetupForms, "cubism.editor-model.extended-interpolation.setup-forms");
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return require(extendedInterpolationUpdateForms, "cubism.editor-model.extended-interpolation.update-forms");
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return require(extendedMorphSetContainsIllegal, "cubism.editor-model.extended-morph-set.contains-illegal");
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return require(extendedMorphSetEnabled, "cubism.editor-model.extended-morph-set.enabled");
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return require(extendedMorphSetSetting, "cubism.editor-model.extended-morph-set.setting");
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return require(extendedMorphSettingIllegal, "cubism.editor-model.extended-morph-setting.illegal");
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return require(extendedMorphSettingInsertCount, "cubism.editor-model.extended-morph-setting.insert-count");
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return require(extendedMorphSettingScale, "cubism.editor-model.extended-morph-setting.scale");
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return require(extendedMorphSettingType, "cubism.editor-model.extended-morph-setting.type");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorRed() {
        return require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite formGuidValue() {
        return require(formGuidValue, "cubism.editor-model.form-guid.value");
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return require(glueFormIntensity, "cubism.editor-model.glue-form.intensity");
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return require(glueFormSetIntensity, "cubism.editor-model.glue-form.set-intensity");
    }

    VerifiedMethodCallSite glueSourceBindVertexUids() {
        return require(glueSourceBindVertexUids, "cubism.editor-model.glue-source.bind-vertex-uids");
    }

    VerifiedMethodCallSite glueSourceCachedBindVertexIndices() {
        return require(glueSourceCachedBindVertexIndices, "cubism.editor-model.glue-source.cached-bind-vertex-indices");
    }

    VerifiedMethodCallSite glueSourceLocalName() {
        return require(glueSourceLocalName, "cubism.editor-model.glue-source.local-name");
    }

    VerifiedMethodCallSite glueSourceSetBindVertexUids() {
        return require(glueSourceSetBindVertexUids, "cubism.editor-model.glue-source.set-bind-vertex-uids");
    }

    VerifiedMethodCallSite glueSourceSetId() {
        return require(glueSourceSetId, "cubism.editor-model.glue-source.set-id");
    }

    VerifiedMethodCallSite glueSourceSetLocalName() {
        return require(glueSourceSetLocalName, "cubism.editor-model.glue-source.set-local-name");
    }

    VerifiedMethodCallSite glueSourceSetTargetArtMeshA() {
        return require(glueSourceSetTargetArtMeshA, "cubism.editor-model.glue-source.set-target-art-mesh-a");
    }

    VerifiedMethodCallSite glueSourceSetTargetArtMeshB() {
        return require(glueSourceSetTargetArtMeshB, "cubism.editor-model.glue-source.set-target-art-mesh-b");
    }

    VerifiedMethodCallSite glueSourceSetUpdated() {
        return require(glueSourceSetUpdated, "cubism.editor-model.glue-source.set-updated");
    }

    VerifiedMethodCallSite glueSourceSetWeights() {
        return require(glueSourceSetWeights, "cubism.editor-model.glue-source.set-weights");
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshA() {
        return require(glueSourceTargetArtMeshA, "cubism.editor-model.glue-source.target-art-mesh-a");
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return require(glueSourceTargetArtMeshB, "cubism.editor-model.glue-source.target-art-mesh-b");
    }

    VerifiedMethodCallSite glueSourceWeights() {
        return require(glueSourceWeights, "cubism.editor-model.glue-source.weights");
    }

    VerifiedMethodCallSite glueCurrentKeyform() {
        return require(glueCurrentKeyform, "cubism.editor-model.glue.current-keyform");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idListAddAll() {
        return require(idListAddAll, "cubism.editor-model.id-list.add-all");
    }

    VerifiedMethodCallSite idListClear() {
        return require(idListClear, "cubism.editor-model.id-list.clear");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return require(keyformBindingKeys, "cubism.editor-model.keyform-binding.keys");
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return require(keyformBindingParameterGuid, "cubism.editor-model.keyform-binding.parameter-guid");
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return require(keyformBindingParameterId, "cubism.editor-model.keyform-binding.parameter-id");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return require(keyformGridBindings, "cubism.editor-model.keyform-grid.bindings");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return require(mainFrameParameterPalette, "cubism.editor-model.main-frame.parameter-palette");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return require(modelImageGuid, "cubism.editor-model.model-image.guid");
    }

    VerifiedMethodCallSite modelSourceAliasSourceSet() {
        return require(modelSourceAliasSourceSet, "cubism.editor-model.model-source.alias-source-set");
    }

    VerifiedMethodCallSite modelSourceAllAliases() {
        return require(modelSourceAllAliases, "cubism.editor-model.model-source.all-aliases");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return require(modelSourceAllArtMeshes, "cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceAllArtPaths() {
        return require(modelSourceAllArtPaths, "cubism.editor-model.model-source.all-art-paths");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return require(modelSourceAllDeformers, "cubism.editor-model.model-source.all-deformers");
    }

    VerifiedMethodCallSite modelSourceAllGlues() {
        return require(modelSourceAllGlues, "cubism.editor-model.model-source.all-glues");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return require(modelSourceAllObjects, "cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceAllParameters() {
        return require(modelSourceAllParameters, "cubism.editor-model.model-source.all-parameters");
    }

    VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return require(modelSourceArtPathBrushesSetting, "cubism.editor-model.model-source.art-path-brushes-setting");
    }

    VerifiedMethodCallSite modelSourceDefaultKeyformLocked() {
        return require(modelSourceDefaultKeyformLocked, "cubism.editor-model.model-source.default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return require(modelSourceParts, "cubism.editor-model.model-source.parts");
    }

    VerifiedMethodCallSite modelSourceSetDefaultKeyformLocked() {
        return require(
                modelSourceSetDefaultKeyformLocked, "cubism.editor-model.model-source.set-default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return require(modelSourceTargetVersion, "cubism.editor-model.model-source.target-version");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return require(modelSourceTextureManager, "cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return require(modelSourceUpdateInstances, "cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return require(modelAllArtMeshes, "cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelGetObject() {
        return require(modelGetObject, "cubism.editor-model.model.get-object");
    }

    VerifiedMethodCallSite modelLastUpdatedParameterSet() {
        return require(modelLastUpdatedParameterSet, "cubism.editor-model.model.last-updated-parameter-set");
    }

    VerifiedMethodCallSite modelLastUpdatedTime() {
        return require(modelLastUpdatedTime, "cubism.editor-model.model.last-updated-time");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return require(modelParameterSet, "cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return require(modelingDocumentModelSource, "cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetCreateUndo() {
        return require(morphTargetSetCreateUndo, "cubism.editor-model.morph-target-set.create-undo");
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return require(morphTargetSetMorphTargets, "cubism.editor-model.morph-target-set.morph-targets");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return require(morphTargetKeyValue, "cubism.editor-model.morph-target.key-value");
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return require(morphTargetKeyformGuid, "cubism.editor-model.morph-target.keyform-guid");
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return require(morphTargetParameterGuid, "cubism.editor-model.morph-target.parameter-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid() {
        return require(
                parameterControllableHandlerChangeTargetDeformerGuid,
                "cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return require(
                parameterControllableHandlerCreateUndoForAllEdit,
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return require(
                parameterControllableSourceExtensions, "cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return require(parameterControllableSourceGuid, "cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return require(parameterControllableSourceHandler, "cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return require(parameterControllableSourceId, "cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return require(
                parameterControllableSourceLocalName, "cubism.editor-model.parameter-controllable-source.local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return require(parameterControllableSourceLocked, "cubism.editor-model.parameter-controllable-source.locked");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return require(
                parameterControllableSourceLockedInHierarchy,
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocalName() {
        return require(
                parameterControllableSourceSetLocalName,
                "cubism.editor-model.parameter-controllable-source.set-local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocked() {
        return require(
                parameterControllableSourceSetLocked, "cubism.editor-model.parameter-controllable-source.set-locked");
    }

    VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid() {
        return require(
                parameterControllableSourceSetTargetDeformerGuid,
                "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableSourceSetVisible() {
        return require(
                parameterControllableSourceSetVisible, "cubism.editor-model.parameter-controllable-source.set-visible");
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return require(
                parameterControllableSourceTargetDeformerSource,
                "cubism.editor-model.parameter-controllable-source.target-deformer-source");
    }

    VerifiedMethodCallSite parameterControllableSourceVisible() {
        return require(parameterControllableSourceVisible, "cubism.editor-model.parameter-controllable-source.visible");
    }

    VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy() {
        return require(
                parameterControllableSourceVisibleInHierarchy,
                "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return require(parameterControllableKeyformGrid, "cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return require(
                parameterControllableMorphTargetSet, "cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return require(parameterOperationRefresh, "cubism.editor-model.parameter-operation.refresh");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return require(parameterPaletteViewOperation, "cubism.editor-model.parameter-palette-view.operation");
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return require(parameterPaletteView, "cubism.editor-model.parameter-palette.view");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return require(parameterSetParameters, "cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterSetUpdateVersion() {
        return require(parameterSetUpdateVersion, "cubism.editor-model.parameter-set.update-version");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return require(parameterSourceCombined, "cubism.editor-model.parameter-source.combined");
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return require(parameterSourceDefault, "cubism.editor-model.parameter-source.default");
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return require(parameterSourceGuid, "cubism.editor-model.parameter-source.guid");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return require(parameterSourceId, "cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return require(parameterSourceMaximum, "cubism.editor-model.parameter-source.maximum");
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return require(parameterSourceMinimum, "cubism.editor-model.parameter-source.minimum");
    }

    VerifiedMethodCallSite parameterId() {
        return require(parameterId, "cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite parameterSource() {
        return require(parameterSource, "cubism.editor-model.parameter.source");
    }

    VerifiedMethodCallSite parameterValue() {
        return require(parameterValue, "cubism.editor-model.parameter.value");
    }

    VerifiedMethodCallSite partFormDrawOrder() {
        return require(partFormDrawOrder, "cubism.editor-model.part-form.draw-order");
    }

    VerifiedMethodCallSite partIdValue() {
        return require(partIdValue, "cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceAddChild() {
        return require(partSourceAddChild, "cubism.editor-model.part-source.add-child");
    }

    VerifiedMethodCallSite partSourceAliasList() {
        return require(partSourceAliasList, "cubism.editor-model.part-source.alias-list");
    }

    VerifiedMethodCallSite partSourceId() {
        return require(partSourceId, "cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite partSourceRemoveChild() {
        return require(partSourceRemoveChild, "cubism.editor-model.part-source.remove-child");
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return require(partSourceUseOffscreen, "cubism.editor-model.part-source.use-offscreen");
    }

    VerifiedMethodCallSite read() {
        return require(read, "cubism.editor-model.read");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return require(targetVersionNumber, "cubism.editor-model.target-version.number");
    }

    VerifiedMethodCallSite textureAtlasGuid() {
        return require(textureAtlasGuid, "cubism.editor-model.texture-atlas.guid");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return require(textureManagerAllModelImages, "cubism.editor-model.texture-manager.all-model-images");
    }

    VerifiedMethodCallSite textureManagerTextureAtlases() {
        return require(textureManagerTextureAtlases, "cubism.editor-model.texture-manager.texture-atlases");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return require(undoExecuteUndo, "cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite undoLocalSimpleFactoryCreate() {
        return require(undoLocalSimpleFactoryCreate, "cubism.editor-model.undo.local-simple-factory-create");
    }

    VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return require(updateManagerSelectionGuidList, "cubism.editor-model.update-manager.selection-guid-list");
    }

    VerifiedMethodCallSite glueDrawableASet() {
        return require(glueDrawableASet, "cubism.glue.drawable-a.set");
    }

    VerifiedMethodCallSite glueDrawableBSet() {
        return require(glueDrawableBSet, "cubism.glue.drawable-b.set");
    }

    VerifiedMethodCallSite glueIdSet() {
        return require(glueIdSet, "cubism.glue.id.set");
    }

    VerifiedMethodCallSite glueIntensitySet() {
        return require(glueIntensitySet, "cubism.glue.intensity.set");
    }

    VerifiedMethodCallSite glueNameSet() {
        return require(glueNameSet, "cubism.glue.name.set");
    }

    VerifiedMethodCallSite glueVertexBindingsSet() {
        return require(glueVertexBindingsSet, "cubism.glue.vertex-bindings.set");
    }

    VerifiedMethodCallSite modelSetDefaultKeyformLocked() {
        return require(modelSetDefaultKeyformLocked, "cubism.model.set-default-keyform-locked");
    }

    VerifiedMethodCallSite objectInspectorWrite() {
        return require(objectInspectorWrite, "cubism.object.inspector-write");
    }

    VerifiedFieldHandle deformerGuidCompanionStaticField() {
        return require(deformerGuidCompanionStaticField, "cubism.editor-model.deformer-guid.companion");
    }

    VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField() {
        return require(
                undoLocalSimpleFactoryInstanceStaticField, "cubism.editor-model.undo.local-simple-factory-instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return require(appControllerInstanceStatic, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite coordTypeCanvasStatic() {
        return require(coordTypeCanvasStatic, "cubism.editor-model.coord-type.canvas");
    }

    VerifiedMethodCallSite editableMeshGlIndicesDefaultStatic() {
        return require(editableMeshGlIndicesDefaultStatic, "cubism.editor-model.editable-mesh.gl-indices-default");
    }

    VerifiedMethodCallSite modelSourceVerifyStatic() {
        return require(modelSourceVerifyStatic, "cubism.editor-model.model-source.verify");
    }
}
