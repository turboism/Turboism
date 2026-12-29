package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host method, field, and class handles for {@link EditorObjectReadCore}. */
final class EditorObjectReadCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorObjectCallSites constructors;
    final VerifiedMethodCallSite appControllerCompletePack;
    final VerifiedMethodCallSite artMeshFormPositions;
    final VerifiedMethodCallSite artMeshHandlerPickLineCenter;
    final VerifiedMethodCallSite artMeshHandlerPickLineWidth;
    final VerifiedMethodCallSite artMeshSourceAlphaComposition;
    final VerifiedMethodCallSite artMeshSourceClipGuidList;
    final VerifiedMethodCallSite artMeshSourceColorComposition;
    final VerifiedMethodCallSite artMeshSourceCulling;
    final VerifiedMethodCallSite artMeshSourceGuid;
    final VerifiedMethodCallSite artMeshSourceHandler;
    final VerifiedMethodCallSite artMeshSourceIndices;
    final VerifiedMethodCallSite artMeshSourceInvertedMask;
    final VerifiedMethodCallSite artMeshSourceTextureInputExtension;
    final VerifiedMethodCallSite artMeshSourceUvs;
    final VerifiedMethodCallSite artMeshCurrentKeyform;
    final VerifiedMethodCallSite artMeshSource;
    final VerifiedMethodCallSite artPathBrushSettingBrushes;
    final VerifiedMethodCallSite artPathBrushCurrentTextureInput;
    final VerifiedMethodCallSite artPathBrushDrawingCurveType;
    final VerifiedMethodCallSite artPathBrushFixWidthData;
    final VerifiedMethodCallSite artPathBrushGuid;
    final VerifiedMethodCallSite artPathBrushId;
    final VerifiedMethodCallSite artPathBrushName;
    final VerifiedMethodCallSite artPathBrushSpriteData;
    final VerifiedMethodCallSite artPathBrushTextureUvData;
    final VerifiedMethodCallSite artPathBrushWidthCoefficient;
    final VerifiedMethodCallSite artPathDefaultBrushHolderSetting;
    final VerifiedMethodCallSite artPathDefaultBrushSettingBrushGuid;
    final VerifiedMethodCallSite artPathDefaultBrushSettingColor;
    final VerifiedMethodCallSite artPathDefaultBrushSettingOpacity;
    final VerifiedMethodCallSite artPathDefaultBrushSettingWidth;
    final VerifiedMethodCallSite artPathFixWidthDataDownFixedWidth;
    final VerifiedMethodCallSite artPathFixWidthDataUpFixedWidth;
    final VerifiedMethodCallSite artPathFormPositions;
    final VerifiedMethodCallSite artPathPointColor;
    final VerifiedMethodCallSite artPathPointCorner;
    final VerifiedMethodCallSite artPathPointCurvePosition;
    final VerifiedMethodCallSite artPathPointId;
    final VerifiedMethodCallSite artPathPointOpacity;
    final VerifiedMethodCallSite artPathPointSetCorner;
    final VerifiedMethodCallSite artPathPointSetOpacity;
    final VerifiedMethodCallSite artPathPointSetWidth;
    final VerifiedMethodCallSite artPathPointWidth;
    final VerifiedMethodCallSite artPathSourceBrushGuid;
    final VerifiedMethodCallSite artPathSourceClosed;
    final VerifiedMethodCallSite artPathSourceColorComposition;
    final VerifiedMethodCallSite artPathSourceDefaultKeyForm;
    final VerifiedMethodCallSite artPathSourceDivNum;
    final VerifiedMethodCallSite artPathSourceLineAlgorithm;
    final VerifiedMethodCallSite artPathSourceLineAlignment;
    final VerifiedMethodCallSite artPathSourceUserData;
    final VerifiedMethodCallSite artPathSpriteDataAtlasSizeInfo;
    final VerifiedMethodCallSite artPathSpriteDataAtlasUvInfo;
    final VerifiedMethodCallSite artPathSpriteDataDensity;
    final VerifiedMethodCallSite artPathSpriteDataUseTextureMagnification;
    final VerifiedMethodCallSite artPathTextureUvDataCenter;
    final VerifiedMethodCallSite artPathTextureUvDataDown;
    final VerifiedMethodCallSite artPathTextureUvDataDownInter;
    final VerifiedMethodCallSite artPathTextureUvDataInStart;
    final VerifiedMethodCallSite artPathTextureUvDataOutEnd;
    final VerifiedMethodCallSite artPathTextureUvDataRepeatEnd;
    final VerifiedMethodCallSite artPathTextureUvDataRepeatStart;
    final VerifiedMethodCallSite artPathTextureUvDataUp;
    final VerifiedMethodCallSite artPathTextureUvDataUpInter;
    final VerifiedMethodCallSite artPathCurrentKeyform;
    final VerifiedMethodCallSite cachedImageParamDefault;
    final VerifiedMethodCallSite cachedImageRaw01ToCached01;
    final VerifiedMethodCallSite cachedImageResource;
    final VerifiedMethodCallSite cachedImageSize;
    final VerifiedMethodCallSite caffineMatrix;
    final VerifiedMethodCallSite colorAlpha;
    final VerifiedMethodCallSite colorBlue;
    final VerifiedMethodCallSite colorGreen;
    final VerifiedMethodCallSite colorRed;
    final VerifiedMethodCallSite completePackCurrentViewContext;
    final VerifiedMethodCallSite csizeHeight;
    final VerifiedMethodCallSite csizeWidth;
    final VerifiedMethodCallSite deformerCurrentKeyform;
    final VerifiedMethodCallSite deformerSource;
    final VerifiedMethodCallSite deformerTransformCanvasToLocal;
    final VerifiedMethodCallSite deformerTransformLocalToCanvas;
    final VerifiedMethodCallSite drawableFormMultiplyColor;
    final VerifiedMethodCallSite drawableFormScreenColor;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite floatColorSetAlpha;
    final VerifiedMethodCallSite floatColorSetBlue;
    final VerifiedMethodCallSite floatColorSetGreen;
    final VerifiedMethodCallSite floatColorSetRed;
    final VerifiedMethodCallSite glueSourceTargetArtMeshA;
    final VerifiedMethodCallSite glueSourceTargetArtMeshB;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite imageResourceImage;
    final VerifiedMethodCallSite lineInfoPickParamSetAlphaThreshold;
    final VerifiedMethodCallSite lineInfoPickParamSetColorDiffThreshold;
    final VerifiedMethodCallSite lineInfoPickParamSetIgnoreInvisiblePoint;
    final VerifiedMethodCallSite lineInfoPickParamSetLineStep;
    final VerifiedMethodCallSite lineInfoPickParamSetMaxLineWidth;
    final VerifiedMethodCallSite lineInfoPickParamSetSearchRange;
    final VerifiedMethodCallSite modelSourceAllArtMeshes;
    final VerifiedMethodCallSite modelSourceAllArtPaths;
    final VerifiedMethodCallSite modelSourceAllDeformers;
    final VerifiedMethodCallSite modelSourceAllGlues;
    final VerifiedMethodCallSite modelSourceArtPathBrushesSetting;
    final VerifiedMethodCallSite modelSourceParts;
    final VerifiedMethodCallSite modelAllArtMeshes;
    final VerifiedMethodCallSite modelAllDeformers;
    final VerifiedMethodCallSite modelGetObject;
    final VerifiedMethodCallSite modelParameterSet;
    final VerifiedMethodCallSite parameterControllableSourceId;
    final VerifiedMethodCallSite parameterControllableSourceLocalName;
    final VerifiedMethodCallSite parameterControllableSourceLocked;
    final VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy;
    final VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource;
    final VerifiedMethodCallSite parameterControllableSourceVisible;
    final VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy;
    final VerifiedMethodCallSite parameterSetParameters;
    final VerifiedMethodCallSite parameterId;
    final VerifiedMethodCallSite partIdValue;
    final VerifiedMethodCallSite partSourceId;
    final VerifiedMethodCallSite partSourceParent;
    final VerifiedMethodCallSite rotationFormAngle;
    final VerifiedMethodCallSite rotationFormOriginX;
    final VerifiedMethodCallSite rotationFormOriginY;
    final VerifiedMethodCallSite rotationFormReflectX;
    final VerifiedMethodCallSite rotationFormReflectY;
    final VerifiedMethodCallSite rotationFormScale;
    final VerifiedMethodCallSite splineCurvePointPoint;
    final VerifiedMethodCallSite splineCurvePointSetPoint;
    final VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData;
    final VerifiedMethodCallSite textureInputModelImageModelImageGuid;
    final VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid;
    final VerifiedMethodCallSite textureInputCachedImage;
    final VerifiedMethodCallSite vectorX;
    final VerifiedMethodCallSite vectorY;
    final VerifiedMethodCallSite viewContextLastActionPack;
    final VerifiedMethodCallSite warpFormPositions;
    final VerifiedMethodCallSite warpSourceCol;
    final VerifiedMethodCallSite warpSourceQuadTransform;
    final VerifiedMethodCallSite warpSourceRow;
    final VerifiedMethodCallSite writableImageHeight;
    final VerifiedMethodCallSite writableImageIntBuffer;
    final VerifiedMethodCallSite writableImageJbuffered;
    final VerifiedMethodCallSite writableImageWidth;
    final VerifiedMethodCallSite appControllerInstance;
    final VerifiedMethodCallSite artPathLineAlgorithmValueOf;
    final VerifiedMethodCallSite artPathLineAlignmentValueOf;
    final VerifiedFieldHandle artPathDefaultBrushHolderInstance;
    final VerifiedFieldHandle cachedImageParamCompanion;
    final VerifiedClassCheck artMeshHandlerClass;
    final VerifiedClassCheck artMeshSourceClass;
    final VerifiedClassCheck artMeshClass;
    final VerifiedClassCheck artPathBrushSettingClass;
    final VerifiedClassCheck artPathBrushClass;
    final VerifiedClassCheck artPathDefaultBrushHolderClass;
    final VerifiedClassCheck artPathDefaultBrushSettingClass;
    final VerifiedClassCheck artPathFixWidthDataClass;
    final VerifiedClassCheck artPathFormClass;
    final VerifiedClassCheck artPathPointClass;
    final VerifiedClassCheck artPathSourceClass;
    final VerifiedClassCheck artPathSpriteDataClass;
    final VerifiedClassCheck artPathTextureUvDataClass;
    final VerifiedClassCheck artPathClass;
    final VerifiedClassCheck glueSourceClass;
    final VerifiedClassCheck lineInfoPickParamClass;
    final VerifiedClassCheck modelingActionPackClass;
    final VerifiedClassCheck parameterClass;
    final VerifiedClassCheck partSourceClass;
    final VerifiedClassCheck rotationSourceClass;
    final VerifiedClassCheck rotationClass;
    final VerifiedClassCheck textureInputModelImageClass;
    final VerifiedClassCheck textureInputTextureAtlasRegionClass;
    final VerifiedClassCheck warpSourceClass;
    final VerifiedClassCheck warpClass;

    private EditorObjectReadCallSites(final VerifiedCallSiteBundle bundle, final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.appControllerCompletePack = bundle.bindOptional("cubism.editor-model.app-controller.complete-pack");
        this.artMeshFormPositions = bundle.bindOptional("cubism.editor-model.art-mesh-form.positions");
        this.artMeshHandlerPickLineCenter =
                bundle.bindOptional("cubism.editor-model.art-mesh-handler.pick-line-center");
        this.artMeshHandlerPickLineWidth = bundle.bindOptional("cubism.editor-model.art-mesh-handler.pick-line-width");
        this.artMeshSourceAlphaComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.alpha-composition");
        this.artMeshSourceClipGuidList = bundle.bindOptional("cubism.editor-model.art-mesh-source.clip-guid-list");
        this.artMeshSourceColorComposition =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.color-composition");
        this.artMeshSourceCulling = bundle.bindOptional("cubism.editor-model.art-mesh-source.culling");
        this.artMeshSourceGuid = bundle.bindOptional("cubism.editor-model.art-mesh-source.guid");
        this.artMeshSourceHandler = bundle.bindOptional("cubism.editor-model.art-mesh-source.handler");
        this.artMeshSourceIndices = bundle.bindOptional("cubism.editor-model.art-mesh-source.indices");
        this.artMeshSourceInvertedMask = bundle.bindOptional("cubism.editor-model.art-mesh-source.inverted-mask");
        this.artMeshSourceTextureInputExtension =
                bundle.bindOptional("cubism.editor-model.art-mesh-source.texture-input-extension");
        this.artMeshSourceUvs = bundle.bindOptional("cubism.editor-model.art-mesh-source.uvs");
        this.artMeshCurrentKeyform = bundle.bindOptional("cubism.editor-model.art-mesh.current-keyform");
        this.artMeshSource = bundle.bindOptional("cubism.editor-model.art-mesh.source");
        this.artPathBrushSettingBrushes = bundle.bindOptional("cubism.editor-model.art-path-brush-setting.brushes");
        this.artPathBrushCurrentTextureInput =
                bundle.bindOptional("cubism.editor-model.art-path-brush.current-texture-input");
        this.artPathBrushDrawingCurveType =
                bundle.bindOptional("cubism.editor-model.art-path-brush.drawing-curve-type");
        this.artPathBrushFixWidthData = bundle.bindOptional("cubism.editor-model.art-path-brush.fix-width-data");
        this.artPathBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-brush.guid");
        this.artPathBrushId = bundle.bindOptional("cubism.editor-model.art-path-brush.id");
        this.artPathBrushName = bundle.bindOptional("cubism.editor-model.art-path-brush.name");
        this.artPathBrushSpriteData = bundle.bindOptional("cubism.editor-model.art-path-brush.sprite-data");
        this.artPathBrushTextureUvData = bundle.bindOptional("cubism.editor-model.art-path-brush.texture-uv-data");
        this.artPathBrushWidthCoefficient = bundle.bindOptional("cubism.editor-model.art-path-brush.width-coefficient");
        this.artPathDefaultBrushHolderSetting =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-holder.setting");
        this.artPathDefaultBrushSettingBrushGuid =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.brush-guid");
        this.artPathDefaultBrushSettingColor =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.color");
        this.artPathDefaultBrushSettingOpacity =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.opacity");
        this.artPathDefaultBrushSettingWidth =
                bundle.bindOptional("cubism.editor-model.art-path-default-brush-setting.width");
        this.artPathFixWidthDataDownFixedWidth =
                bundle.bindOptional("cubism.editor-model.art-path-fix-width-data.down-fixed-width");
        this.artPathFixWidthDataUpFixedWidth =
                bundle.bindOptional("cubism.editor-model.art-path-fix-width-data.up-fixed-width");
        this.artPathFormPositions = bundle.bindOptional("cubism.editor-model.art-path-form.positions");
        this.artPathPointColor = bundle.bindOptional("cubism.editor-model.art-path-point.color");
        this.artPathPointCorner = bundle.bindOptional("cubism.editor-model.art-path-point.corner");
        this.artPathPointCurvePosition = bundle.bindOptional("cubism.editor-model.art-path-point.curve-position");
        this.artPathPointId = bundle.bindOptional("cubism.editor-model.art-path-point.id");
        this.artPathPointOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.opacity");
        this.artPathPointSetCorner = bundle.bindOptional("cubism.editor-model.art-path-point.set-corner");
        this.artPathPointSetOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.set-opacity");
        this.artPathPointSetWidth = bundle.bindOptional("cubism.editor-model.art-path-point.set-width");
        this.artPathPointWidth = bundle.bindOptional("cubism.editor-model.art-path-point.width");
        this.artPathSourceBrushGuid = bundle.bindOptional("cubism.editor-model.art-path-source.brush-guid");
        this.artPathSourceClosed = bundle.bindOptional("cubism.editor-model.art-path-source.closed");
        this.artPathSourceColorComposition =
                bundle.bindOptional("cubism.editor-model.art-path-source.color-composition");
        this.artPathSourceDefaultKeyForm = bundle.bindOptional("cubism.editor-model.art-path-source.default-key-form");
        this.artPathSourceDivNum = bundle.bindOptional("cubism.editor-model.art-path-source.div-num");
        this.artPathSourceLineAlgorithm = bundle.bindOptional("cubism.editor-model.art-path-source.line-algorithm");
        this.artPathSourceLineAlignment = bundle.bindOptional("cubism.editor-model.art-path-source.line-alignment");
        this.artPathSourceUserData = bundle.bindOptional("cubism.editor-model.art-path-source.user-data");
        this.artPathSpriteDataAtlasSizeInfo =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.atlas-size-info");
        this.artPathSpriteDataAtlasUvInfo =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.atlas-uv-info");
        this.artPathSpriteDataDensity = bundle.bindOptional("cubism.editor-model.art-path-sprite-data.density");
        this.artPathSpriteDataUseTextureMagnification =
                bundle.bindOptional("cubism.editor-model.art-path-sprite-data.use-texture-magnification");
        this.artPathTextureUvDataCenter = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.center");
        this.artPathTextureUvDataDown = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.down");
        this.artPathTextureUvDataDownInter =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.down-inter");
        this.artPathTextureUvDataInStart = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.in-start");
        this.artPathTextureUvDataOutEnd = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.out-end");
        this.artPathTextureUvDataRepeatEnd =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.repeat-end");
        this.artPathTextureUvDataRepeatStart =
                bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.repeat-start");
        this.artPathTextureUvDataUp = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.up");
        this.artPathTextureUvDataUpInter = bundle.bindOptional("cubism.editor-model.art-path-texture-uv-data.up-inter");
        this.artPathCurrentKeyform = bundle.bindOptional("cubism.editor-model.art-path.current-keyform");
        this.cachedImageParamDefault = bundle.bindOptional("cubism.editor-model.cached-image-param.default");
        this.cachedImageRaw01ToCached01 = bundle.bindOptional("cubism.editor-model.cached-image.raw01-to-cached01");
        this.cachedImageResource = bundle.bindOptional("cubism.editor-model.cached-image.resource");
        this.cachedImageSize = bundle.bindOptional("cubism.editor-model.cached-image.size");
        this.caffineMatrix = bundle.bindOptional("cubism.editor-model.caffine.matrix");
        this.colorAlpha = bundle.bindOptional("cubism.editor-model.color.alpha");
        this.colorBlue = bundle.bindOptional("cubism.editor-model.color.blue");
        this.colorGreen = bundle.bindOptional("cubism.editor-model.color.green");
        this.colorRed = bundle.bindOptional("cubism.editor-model.color.red");
        this.completePackCurrentViewContext =
                bundle.bindOptional("cubism.editor-model.complete-pack.current-view-context");
        this.csizeHeight = bundle.bindOptional("cubism.editor-model.csize.height");
        this.csizeWidth = bundle.bindOptional("cubism.editor-model.csize.width");
        this.deformerCurrentKeyform = bundle.bindOptional("cubism.editor-model.deformer.current-keyform");
        this.deformerSource = bundle.bindOptional("cubism.editor-model.deformer.source");
        this.deformerTransformCanvasToLocal =
                bundle.bindOptional("cubism.editor-model.deformer.transform-canvas-to-local");
        this.deformerTransformLocalToCanvas =
                bundle.bindOptional("cubism.editor-model.deformer.transform-local-to-canvas");
        this.drawableFormMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.multiply-color");
        this.drawableFormScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.screen-color");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.glueSourceTargetArtMeshA = bundle.bindOptional("cubism.editor-model.glue-source.target-art-mesh-a");
        this.glueSourceTargetArtMeshB = bundle.bindOptional("cubism.editor-model.glue-source.target-art-mesh-b");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.imageResourceImage = bundle.bindOptional("cubism.editor-model.image-resource.image");
        this.lineInfoPickParamSetAlphaThreshold =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-alpha-threshold");
        this.lineInfoPickParamSetColorDiffThreshold =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-color-diff-threshold");
        this.lineInfoPickParamSetIgnoreInvisiblePoint =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-ignore-invisible-point");
        this.lineInfoPickParamSetLineStep =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-line-step");
        this.lineInfoPickParamSetMaxLineWidth =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-max-line-width");
        this.lineInfoPickParamSetSearchRange =
                bundle.bindOptional("cubism.editor-model.line-info-pick-param.set-search-range");
        this.modelSourceAllArtMeshes = bundle.bindOptional("cubism.editor-model.model-source.all-art-meshes");
        this.modelSourceAllArtPaths = bundle.bindOptional("cubism.editor-model.model-source.all-art-paths");
        this.modelSourceAllDeformers = bundle.bindOptional("cubism.editor-model.model-source.all-deformers");
        this.modelSourceAllGlues = bundle.bindOptional("cubism.editor-model.model-source.all-glues");
        this.modelSourceArtPathBrushesSetting =
                bundle.bindOptional("cubism.editor-model.model-source.art-path-brushes-setting");
        this.modelSourceParts = bundle.bindOptional("cubism.editor-model.model-source.parts");
        this.modelAllArtMeshes = bundle.bindOptional("cubism.editor-model.model.all-art-meshes");
        this.modelAllDeformers = bundle.bindOptional("cubism.editor-model.model.all-deformers");
        this.modelGetObject = bundle.bindOptional("cubism.editor-model.model.get-object");
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.parameterControllableSourceId =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id");
        this.parameterControllableSourceLocalName =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.local-name");
        this.parameterControllableSourceLocked =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked");
        this.parameterControllableSourceLockedInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
        this.parameterControllableSourceTargetDeformerSource =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.target-deformer-source");
        this.parameterControllableSourceVisible =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.visible");
        this.parameterControllableSourceVisibleInHierarchy =
                bundle.bindOptional("cubism.editor-model.parameter-controllable-source.visible-in-hierarchy");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterId = bundle.bindOptional("cubism.editor-model.parameter.id");
        this.partIdValue = bundle.bindOptional("cubism.editor-model.part-id.value");
        this.partSourceId = bundle.bindOptional("cubism.editor-model.part-source.id");
        this.partSourceParent = bundle.bindOptional("cubism.editor-model.part-source.parent");
        this.rotationFormAngle = bundle.bindOptional("cubism.editor-model.rotation-form.angle");
        this.rotationFormOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.origin-x");
        this.rotationFormOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.origin-y");
        this.rotationFormReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-x");
        this.rotationFormReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-y");
        this.rotationFormScale = bundle.bindOptional("cubism.editor-model.rotation-form.scale");
        this.splineCurvePointPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.point");
        this.splineCurvePointSetPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.set-point");
        this.textureInputExtensionCurrentTextureInputData =
                bundle.bindOptional("cubism.editor-model.texture-input-extension.current-texture-input-data");
        this.textureInputModelImageModelImageGuid =
                bundle.bindOptional("cubism.editor-model.texture-input-model-image.model-image-guid");
        this.textureInputTextureAtlasRegionTextureAtlasGuid =
                bundle.bindOptional("cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
        this.textureInputCachedImage = bundle.bindOptional("cubism.editor-model.texture-input.cached-image");
        this.vectorX = bundle.bindOptional("cubism.editor-model.vector.x");
        this.vectorY = bundle.bindOptional("cubism.editor-model.vector.y");
        this.viewContextLastActionPack = bundle.bindOptional("cubism.editor-model.view-context.last-action-pack");
        this.warpFormPositions = bundle.bindOptional("cubism.editor-model.warp-form.positions");
        this.warpSourceCol = bundle.bindOptional("cubism.editor-model.warp-source.col");
        this.warpSourceQuadTransform = bundle.bindOptional("cubism.editor-model.warp-source.quad-transform");
        this.warpSourceRow = bundle.bindOptional("cubism.editor-model.warp-source.row");
        this.writableImageHeight = bundle.bindOptional("cubism.editor-model.writable-image.height");
        this.writableImageIntBuffer = bundle.bindOptional("cubism.editor-model.writable-image.int-buffer");
        this.writableImageJbuffered = bundle.bindOptional("cubism.editor-model.writable-image.jbuffered");
        this.writableImageWidth = bundle.bindOptional("cubism.editor-model.writable-image.width");
        this.appControllerInstance = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.artPathLineAlgorithmValueOf =
                bundle.bindStaticOptional("cubism.editor-model.art-path-line-algorithm.value-of");
        this.artPathLineAlignmentValueOf =
                bundle.bindStaticOptional("cubism.editor-model.art-path-line-alignment.value-of");
        this.artPathDefaultBrushHolderInstance =
                bundle.bindStaticFieldOptional("cubism.editor-model.art-path-default-brush-holder.instance");
        this.cachedImageParamCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.cached-image-param.companion");
        this.artMeshHandlerClass = bundle.bindClassOptional("cubism.editor-model.art-mesh-handler.class");
        this.artMeshSourceClass = bundle.bindClassOptional("cubism.editor-model.art-mesh-source.class");
        this.artMeshClass = bundle.bindClassOptional("cubism.editor-model.art-mesh.class");
        this.artPathBrushSettingClass = bundle.bindClassOptional("cubism.editor-model.art-path-brush-setting.class");
        this.artPathBrushClass = bundle.bindClassOptional("cubism.editor-model.art-path-brush.class");
        this.artPathDefaultBrushHolderClass =
                bundle.bindClassOptional("cubism.editor-model.art-path-default-brush-holder.class");
        this.artPathDefaultBrushSettingClass =
                bundle.bindClassOptional("cubism.editor-model.art-path-default-brush-setting.class");
        this.artPathFixWidthDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-fix-width-data.class");
        this.artPathFormClass = bundle.bindClassOptional("cubism.editor-model.art-path-form.class");
        this.artPathPointClass = bundle.bindClassOptional("cubism.editor-model.art-path-point.class");
        this.artPathSourceClass = bundle.bindClassOptional("cubism.editor-model.art-path-source.class");
        this.artPathSpriteDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-sprite-data.class");
        this.artPathTextureUvDataClass = bundle.bindClassOptional("cubism.editor-model.art-path-texture-uv-data.class");
        this.artPathClass = bundle.bindClassOptional("cubism.editor-model.art-path.class");
        this.glueSourceClass = bundle.bindClassOptional("cubism.editor-model.glue-source.class");
        this.lineInfoPickParamClass = bundle.bindClassOptional("cubism.editor-model.line-info-pick-param.class");
        this.modelingActionPackClass = bundle.bindClassOptional("cubism.editor-model.modeling-action-pack.class");
        this.parameterClass = bundle.bindClassOptional("cubism.editor-model.parameter.class");
        this.partSourceClass = bundle.bindClassOptional("cubism.editor-model.part-source.class");
        this.rotationSourceClass = bundle.bindClassOptional("cubism.editor-model.rotation-source.class");
        this.rotationClass = bundle.bindClassOptional("cubism.editor-model.rotation.class");
        this.textureInputModelImageClass =
                bundle.bindClassOptional("cubism.editor-model.texture-input-model-image.class");
        this.textureInputTextureAtlasRegionClass =
                bundle.bindClassOptional("cubism.editor-model.texture-input-texture-atlas-region.class");
        this.warpSourceClass = bundle.bindClassOptional("cubism.editor-model.warp-source.class");
        this.warpClass = bundle.bindClassOptional("cubism.editor-model.warp.class");
    }

    static EditorObjectReadCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new EditorObjectReadCallSites(bundle, bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return require(appControllerCompletePack, "cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite artMeshHandlerPickLineCenter() {
        return require(artMeshHandlerPickLineCenter, "cubism.editor-model.art-mesh-handler.pick-line-center");
    }

    VerifiedMethodCallSite artMeshHandlerPickLineWidth() {
        return require(artMeshHandlerPickLineWidth, "cubism.editor-model.art-mesh-handler.pick-line-width");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return require(artMeshSourceClipGuidList, "cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    VerifiedMethodCallSite artMeshSourceCulling() {
        return require(artMeshSourceCulling, "cubism.editor-model.art-mesh-source.culling");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return require(artMeshSourceGuid, "cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceAlphaComposition() {
        return require(artMeshSourceAlphaComposition, "cubism.editor-model.art-mesh-source.alpha-composition");
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return require(artMeshSourceColorComposition, "cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceHandler() {
        return require(artMeshSourceHandler, "cubism.editor-model.art-mesh-source.handler");
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return require(artMeshSourceIndices, "cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourceInvertedMask() {
        return require(artMeshSourceInvertedMask, "cubism.editor-model.art-mesh-source.inverted-mask");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return require(
                artMeshSourceTextureInputExtension, "cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return require(artMeshSourceUvs, "cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artMeshCurrentKeyform() {
        return require(artMeshCurrentKeyform, "cubism.editor-model.art-mesh.current-keyform");
    }

    VerifiedMethodCallSite artMeshSource() {
        return require(artMeshSource, "cubism.editor-model.art-mesh.source");
    }

    VerifiedMethodCallSite artPathBrushSettingBrushes() {
        return require(artPathBrushSettingBrushes, "cubism.editor-model.art-path-brush-setting.brushes");
    }

    VerifiedMethodCallSite artPathBrushCurrentTextureInput() {
        return require(artPathBrushCurrentTextureInput, "cubism.editor-model.art-path-brush.current-texture-input");
    }

    VerifiedMethodCallSite artPathBrushDrawingCurveType() {
        return require(artPathBrushDrawingCurveType, "cubism.editor-model.art-path-brush.drawing-curve-type");
    }

    VerifiedMethodCallSite artPathBrushFixWidthData() {
        return require(artPathBrushFixWidthData, "cubism.editor-model.art-path-brush.fix-width-data");
    }

    VerifiedMethodCallSite artPathBrushGuid() {
        return require(artPathBrushGuid, "cubism.editor-model.art-path-brush.guid");
    }

    VerifiedMethodCallSite artPathBrushId() {
        return require(artPathBrushId, "cubism.editor-model.art-path-brush.id");
    }

    VerifiedMethodCallSite artPathBrushName() {
        return require(artPathBrushName, "cubism.editor-model.art-path-brush.name");
    }

    VerifiedMethodCallSite artPathBrushSpriteData() {
        return require(artPathBrushSpriteData, "cubism.editor-model.art-path-brush.sprite-data");
    }

    VerifiedMethodCallSite artPathBrushTextureUvData() {
        return require(artPathBrushTextureUvData, "cubism.editor-model.art-path-brush.texture-uv-data");
    }

    VerifiedMethodCallSite artPathBrushWidthCoefficient() {
        return require(artPathBrushWidthCoefficient, "cubism.editor-model.art-path-brush.width-coefficient");
    }

    VerifiedMethodCallSite artPathDefaultBrushHolderSetting() {
        return require(artPathDefaultBrushHolderSetting, "cubism.editor-model.art-path-default-brush-holder.setting");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingBrushGuid() {
        return require(
                artPathDefaultBrushSettingBrushGuid, "cubism.editor-model.art-path-default-brush-setting.brush-guid");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingColor() {
        return require(artPathDefaultBrushSettingColor, "cubism.editor-model.art-path-default-brush-setting.color");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingOpacity() {
        return require(artPathDefaultBrushSettingOpacity, "cubism.editor-model.art-path-default-brush-setting.opacity");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingWidth() {
        return require(artPathDefaultBrushSettingWidth, "cubism.editor-model.art-path-default-brush-setting.width");
    }

    VerifiedMethodCallSite artPathFixWidthDataDownFixedWidth() {
        return require(
                artPathFixWidthDataDownFixedWidth, "cubism.editor-model.art-path-fix-width-data.down-fixed-width");
    }

    VerifiedMethodCallSite artPathFixWidthDataUpFixedWidth() {
        return require(artPathFixWidthDataUpFixedWidth, "cubism.editor-model.art-path-fix-width-data.up-fixed-width");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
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

    VerifiedMethodCallSite artPathPointId() {
        return require(artPathPointId, "cubism.editor-model.art-path-point.id");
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

    VerifiedMethodCallSite artPathSourceBrushGuid() {
        return require(artPathSourceBrushGuid, "cubism.editor-model.art-path-source.brush-guid");
    }

    VerifiedMethodCallSite artPathSourceClosed() {
        return require(artPathSourceClosed, "cubism.editor-model.art-path-source.closed");
    }

    VerifiedMethodCallSite artPathSourceColorComposition() {
        return require(artPathSourceColorComposition, "cubism.editor-model.art-path-source.color-composition");
    }

    VerifiedMethodCallSite artPathSourceDefaultKeyForm() {
        return require(artPathSourceDefaultKeyForm, "cubism.editor-model.art-path-source.default-key-form");
    }

    VerifiedMethodCallSite artPathSourceDivNum() {
        return require(artPathSourceDivNum, "cubism.editor-model.art-path-source.div-num");
    }

    VerifiedMethodCallSite artPathSourceLineAlgorithm() {
        return require(artPathSourceLineAlgorithm, "cubism.editor-model.art-path-source.line-algorithm");
    }

    VerifiedMethodCallSite artPathSourceLineAlignment() {
        return require(artPathSourceLineAlignment, "cubism.editor-model.art-path-source.line-alignment");
    }

    VerifiedMethodCallSite artPathSourceUserData() {
        return require(artPathSourceUserData, "cubism.editor-model.art-path-source.user-data");
    }

    VerifiedMethodCallSite artPathSpriteDataAtlasSizeInfo() {
        return require(artPathSpriteDataAtlasSizeInfo, "cubism.editor-model.art-path-sprite-data.atlas-size-info");
    }

    VerifiedMethodCallSite artPathSpriteDataAtlasUvInfo() {
        return require(artPathSpriteDataAtlasUvInfo, "cubism.editor-model.art-path-sprite-data.atlas-uv-info");
    }

    VerifiedMethodCallSite artPathSpriteDataDensity() {
        return require(artPathSpriteDataDensity, "cubism.editor-model.art-path-sprite-data.density");
    }

    VerifiedMethodCallSite artPathSpriteDataUseTextureMagnification() {
        return require(
                artPathSpriteDataUseTextureMagnification,
                "cubism.editor-model.art-path-sprite-data.use-texture-magnification");
    }

    VerifiedMethodCallSite artPathTextureUvDataCenter() {
        return require(artPathTextureUvDataCenter, "cubism.editor-model.art-path-texture-uv-data.center");
    }

    VerifiedMethodCallSite artPathTextureUvDataDown() {
        return require(artPathTextureUvDataDown, "cubism.editor-model.art-path-texture-uv-data.down");
    }

    VerifiedMethodCallSite artPathTextureUvDataDownInter() {
        return require(artPathTextureUvDataDownInter, "cubism.editor-model.art-path-texture-uv-data.down-inter");
    }

    VerifiedMethodCallSite artPathTextureUvDataInStart() {
        return require(artPathTextureUvDataInStart, "cubism.editor-model.art-path-texture-uv-data.in-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataOutEnd() {
        return require(artPathTextureUvDataOutEnd, "cubism.editor-model.art-path-texture-uv-data.out-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataRepeatEnd() {
        return require(artPathTextureUvDataRepeatEnd, "cubism.editor-model.art-path-texture-uv-data.repeat-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataRepeatStart() {
        return require(artPathTextureUvDataRepeatStart, "cubism.editor-model.art-path-texture-uv-data.repeat-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataUp() {
        return require(artPathTextureUvDataUp, "cubism.editor-model.art-path-texture-uv-data.up");
    }

    VerifiedMethodCallSite artPathTextureUvDataUpInter() {
        return require(artPathTextureUvDataUpInter, "cubism.editor-model.art-path-texture-uv-data.up-inter");
    }

    VerifiedMethodCallSite artPathCurrentKeyform() {
        return require(artPathCurrentKeyform, "cubism.editor-model.art-path.current-keyform");
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return require(cachedImageParamDefault, "cubism.editor-model.cached-image-param.default");
    }

    VerifiedMethodCallSite cachedImageRaw01ToCached01() {
        return require(cachedImageRaw01ToCached01, "cubism.editor-model.cached-image.raw01-to-cached01");
    }

    VerifiedMethodCallSite cachedImageResource() {
        return require(cachedImageResource, "cubism.editor-model.cached-image.resource");
    }

    VerifiedMethodCallSite cachedImageSize() {
        return require(cachedImageSize, "cubism.editor-model.cached-image.size");
    }

    VerifiedMethodCallSite caffineMatrix() {
        return require(caffineMatrix, "cubism.editor-model.caffine.matrix");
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

    VerifiedMethodCallSite completePackCurrentViewContext() {
        return require(completePackCurrentViewContext, "cubism.editor-model.complete-pack.current-view-context");
    }

    VerifiedMethodCallSite csizeHeight() {
        return require(csizeHeight, "cubism.editor-model.csize.height");
    }

    VerifiedMethodCallSite csizeWidth() {
        return require(csizeWidth, "cubism.editor-model.csize.width");
    }

    VerifiedMethodCallSite deformerCurrentKeyform() {
        return require(deformerCurrentKeyform, "cubism.editor-model.deformer.current-keyform");
    }

    VerifiedMethodCallSite deformerSource() {
        return require(deformerSource, "cubism.editor-model.deformer.source");
    }

    VerifiedMethodCallSite deformerTransformCanvasToLocal() {
        return require(deformerTransformCanvasToLocal, "cubism.editor-model.deformer.transform-canvas-to-local");
    }

    VerifiedMethodCallSite deformerTransformLocalToCanvas() {
        return require(deformerTransformLocalToCanvas, "cubism.editor-model.deformer.transform-local-to-canvas");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return require(drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return require(drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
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

    VerifiedMethodCallSite glueSourceTargetArtMeshA() {
        return require(glueSourceTargetArtMeshA, "cubism.editor-model.glue-source.target-art-mesh-a");
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return require(glueSourceTargetArtMeshB, "cubism.editor-model.glue-source.target-art-mesh-b");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return require(imageResourceImage, "cubism.editor-model.image-resource.image");
    }

    VerifiedMethodCallSite lineInfoPickParamSetAlphaThreshold() {
        return require(
                lineInfoPickParamSetAlphaThreshold, "cubism.editor-model.line-info-pick-param.set-alpha-threshold");
    }

    VerifiedMethodCallSite lineInfoPickParamSetColorDiffThreshold() {
        return require(
                lineInfoPickParamSetColorDiffThreshold,
                "cubism.editor-model.line-info-pick-param.set-color-diff-threshold");
    }

    VerifiedMethodCallSite lineInfoPickParamSetIgnoreInvisiblePoint() {
        return require(
                lineInfoPickParamSetIgnoreInvisiblePoint,
                "cubism.editor-model.line-info-pick-param.set-ignore-invisible-point");
    }

    VerifiedMethodCallSite lineInfoPickParamSetLineStep() {
        return require(lineInfoPickParamSetLineStep, "cubism.editor-model.line-info-pick-param.set-line-step");
    }

    VerifiedMethodCallSite lineInfoPickParamSetMaxLineWidth() {
        return require(lineInfoPickParamSetMaxLineWidth, "cubism.editor-model.line-info-pick-param.set-max-line-width");
    }

    VerifiedMethodCallSite lineInfoPickParamSetSearchRange() {
        return require(lineInfoPickParamSetSearchRange, "cubism.editor-model.line-info-pick-param.set-search-range");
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

    VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return require(modelSourceArtPathBrushesSetting, "cubism.editor-model.model-source.art-path-brushes-setting");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return require(modelSourceParts, "cubism.editor-model.model-source.parts");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return require(modelAllArtMeshes, "cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelAllDeformers() {
        return require(modelAllDeformers, "cubism.editor-model.model.all-deformers");
    }

    VerifiedMethodCallSite modelGetObject() {
        return require(modelGetObject, "cubism.editor-model.model.get-object");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return require(modelParameterSet, "cubism.editor-model.model.parameter-set");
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

    VerifiedMethodCallSite parameterSetParameters() {
        return require(parameterSetParameters, "cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterId() {
        return require(parameterId, "cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite partIdValue() {
        return require(partIdValue, "cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceId() {
        return require(partSourceId, "cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite partSourceParent() {
        return require(partSourceParent, "cubism.editor-model.part-source.parent");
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

    VerifiedMethodCallSite splineCurvePointPoint() {
        return require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return require(splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData() {
        return require(
                textureInputExtensionCurrentTextureInputData,
                "cubism.editor-model.texture-input-extension.current-texture-input-data");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return require(
                textureInputModelImageModelImageGuid, "cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid() {
        return require(
                textureInputTextureAtlasRegionTextureAtlasGuid,
                "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureInputCachedImage() {
        return require(textureInputCachedImage, "cubism.editor-model.texture-input.cached-image");
    }

    VerifiedMethodCallSite vectorX() {
        return require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return require(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite viewContextLastActionPack() {
        return require(viewContextLastActionPack, "cubism.editor-model.view-context.last-action-pack");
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

    VerifiedMethodCallSite writableImageHeight() {
        return require(writableImageHeight, "cubism.editor-model.writable-image.height");
    }

    VerifiedMethodCallSite writableImageIntBuffer() {
        return require(writableImageIntBuffer, "cubism.editor-model.writable-image.int-buffer");
    }

    VerifiedMethodCallSite writableImageJbuffered() {
        return require(writableImageJbuffered, "cubism.editor-model.writable-image.jbuffered");
    }

    VerifiedMethodCallSite writableImageWidth() {
        return require(writableImageWidth, "cubism.editor-model.writable-image.width");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return require(appControllerInstance, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite artPathLineAlgorithmValueOf() {
        return require(artPathLineAlgorithmValueOf, "cubism.editor-model.art-path-line-algorithm.value-of");
    }

    VerifiedMethodCallSite artPathLineAlignmentValueOf() {
        return require(artPathLineAlignmentValueOf, "cubism.editor-model.art-path-line-alignment.value-of");
    }

    VerifiedFieldHandle artPathDefaultBrushHolderInstance() {
        return require(artPathDefaultBrushHolderInstance, "cubism.editor-model.art-path-default-brush-holder.instance");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return require(cachedImageParamCompanion, "cubism.editor-model.cached-image-param.companion");
    }

    VerifiedClassCheck artMeshHandlerClass() {
        return require(artMeshHandlerClass, "cubism.editor-model.art-mesh-handler.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return require(artMeshSourceClass, "cubism.editor-model.art-mesh-source.class");
    }

    VerifiedClassCheck artMeshClass() {
        return require(artMeshClass, "cubism.editor-model.art-mesh.class");
    }

    VerifiedClassCheck artPathBrushSettingClass() {
        return require(artPathBrushSettingClass, "cubism.editor-model.art-path-brush-setting.class");
    }

    VerifiedClassCheck artPathBrushClass() {
        return require(artPathBrushClass, "cubism.editor-model.art-path-brush.class");
    }

    VerifiedClassCheck artPathDefaultBrushHolderClass() {
        return require(artPathDefaultBrushHolderClass, "cubism.editor-model.art-path-default-brush-holder.class");
    }

    VerifiedClassCheck artPathDefaultBrushSettingClass() {
        return require(artPathDefaultBrushSettingClass, "cubism.editor-model.art-path-default-brush-setting.class");
    }

    VerifiedClassCheck artPathFixWidthDataClass() {
        return require(artPathFixWidthDataClass, "cubism.editor-model.art-path-fix-width-data.class");
    }

    VerifiedClassCheck artPathFormClass() {
        return require(artPathFormClass, "cubism.editor-model.art-path-form.class");
    }

    VerifiedClassCheck artPathPointClass() {
        return require(artPathPointClass, "cubism.editor-model.art-path-point.class");
    }

    VerifiedClassCheck artPathSourceClass() {
        return require(artPathSourceClass, "cubism.editor-model.art-path-source.class");
    }

    VerifiedClassCheck artPathSpriteDataClass() {
        return require(artPathSpriteDataClass, "cubism.editor-model.art-path-sprite-data.class");
    }

    VerifiedClassCheck artPathTextureUvDataClass() {
        return require(artPathTextureUvDataClass, "cubism.editor-model.art-path-texture-uv-data.class");
    }

    VerifiedClassCheck artPathClass() {
        return require(artPathClass, "cubism.editor-model.art-path.class");
    }

    VerifiedClassCheck glueSourceClass() {
        return require(glueSourceClass, "cubism.editor-model.glue-source.class");
    }

    VerifiedClassCheck lineInfoPickParamClass() {
        return require(lineInfoPickParamClass, "cubism.editor-model.line-info-pick-param.class");
    }

    VerifiedClassCheck modelingActionPackClass() {
        return require(modelingActionPackClass, "cubism.editor-model.modeling-action-pack.class");
    }

    VerifiedClassCheck parameterClass() {
        return require(parameterClass, "cubism.editor-model.parameter.class");
    }

    VerifiedClassCheck partSourceClass() {
        return require(partSourceClass, "cubism.editor-model.part-source.class");
    }

    VerifiedClassCheck rotationSourceClass() {
        return require(rotationSourceClass, "cubism.editor-model.rotation-source.class");
    }

    VerifiedClassCheck rotationClass() {
        return require(rotationClass, "cubism.editor-model.rotation.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return require(textureInputModelImageClass, "cubism.editor-model.texture-input-model-image.class");
    }

    VerifiedClassCheck textureInputTextureAtlasRegionClass() {
        return require(
                textureInputTextureAtlasRegionClass, "cubism.editor-model.texture-input-texture-atlas-region.class");
    }

    VerifiedClassCheck warpSourceClass() {
        return require(warpSourceClass, "cubism.editor-model.warp-source.class");
    }

    VerifiedClassCheck warpClass() {
        return require(warpClass, "cubism.editor-model.warp.class");
    }

    VerifiedMethodCallSite sourceFlagSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.parameter-controllable-source.visible" -> parameterControllableSourceVisible();
            case "cubism.editor-model.parameter-controllable-source.locked" -> parameterControllableSourceLocked();
            case "cubism.editor-model.parameter-controllable-source.visible-in-hierarchy" ->
                parameterControllableSourceVisibleInHierarchy();
            case "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy" ->
                parameterControllableSourceLockedInHierarchy();
            case "cubism.editor-model.art-mesh-source.inverted-mask" -> artMeshSourceInvertedMask();
            case "cubism.editor-model.art-mesh-source.culling" -> artMeshSourceCulling();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is unavailable in the access plan.",
                        null);
        };
    }

    VerifiedMethodCallSite glueTargetSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.glue-source.target-art-mesh-a" -> glueSourceTargetArtMeshA();
            case "cubism.editor-model.glue-source.target-art-mesh-b" -> glueSourceTargetArtMeshB();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is unavailable in the access plan.",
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
