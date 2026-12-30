package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionReadSupport;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Lazily bound host method, field, and class handles for {@link EditorObjectReadCore},
 * delegating cross-adapter model selectors to {@link EditorSharedModelCallSites}.
 */
final class EditorObjectReadCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorDynamicCallSiteTable table;
    private final EditorSharedModelCallSites shared;
    private final EditorObjectCallSites constructors;
    final EditorCompositionReadSupport composition;

    private EditorObjectReadCallSites(
            final VerifiedMemberResolver resolver,
            final VerifiedCallSiteBundle bundle,
            final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.table = new EditorDynamicCallSiteTable(resolver, EditorObjectReadCallSites.class.getName());
        this.shared = new EditorSharedModelCallSites(table);
        this.composition = EditorCompositionReadSupport.bind(bundle);
    }

    static EditorObjectReadCallSites bind(final VerifiedMemberResolver resolver) {
        return bind(resolver, null);
    }

    static EditorObjectReadCallSites bind(
            final VerifiedMemberResolver resolver, final EditorObjectCallSites sharedObjectCallSites) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new EditorObjectReadCallSites(
                        resolver,
                        bundle,
                        sharedObjectCallSites != null
                                ? sharedObjectCallSites
                                : bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return shared.appControllerCompletePack();
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return shared.artMeshFormPositions();
    }

    VerifiedMethodCallSite artMeshHandlerPickLineCenter() {
        return table.requireMethod("cubism.editor-model.art-mesh-handler.pick-line-center");
    }

    VerifiedMethodCallSite artMeshHandlerPickLineWidth() {
        return table.requireMethod("cubism.editor-model.art-mesh-handler.pick-line-width");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return shared.artMeshSourceClipGuidList();
    }

    VerifiedMethodCallSite artMeshSourceCulling() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.culling");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return shared.artMeshSourceGuid();
    }

    VerifiedMethodCallSite artMeshSourceHandler() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.handler");
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return shared.artMeshSourceIndices();
    }

    VerifiedMethodCallSite artMeshSourceInvertedMask() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.inverted-mask");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return shared.artMeshSourceTextureInputExtension();
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return shared.artMeshSourceUvs();
    }

    VerifiedMethodCallSite artMeshCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.art-mesh.current-keyform");
    }

    VerifiedMethodCallSite artMeshSource() {
        return shared.artMeshSource();
    }

    VerifiedMethodCallSite artPathBrushSettingBrushes() {
        return table.requireMethod("cubism.editor-model.art-path-brush-setting.brushes");
    }

    VerifiedMethodCallSite artPathBrushCurrentTextureInput() {
        return table.requireMethod("cubism.editor-model.art-path-brush.current-texture-input");
    }

    VerifiedMethodCallSite artPathBrushDrawingCurveType() {
        return table.requireMethod("cubism.editor-model.art-path-brush.drawing-curve-type");
    }

    VerifiedMethodCallSite artPathBrushFixWidthData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.fix-width-data");
    }

    VerifiedMethodCallSite artPathBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-brush.guid");
    }

    VerifiedMethodCallSite artPathBrushId() {
        return table.requireMethod("cubism.editor-model.art-path-brush.id");
    }

    VerifiedMethodCallSite artPathBrushName() {
        return table.requireMethod("cubism.editor-model.art-path-brush.name");
    }

    VerifiedMethodCallSite artPathBrushSpriteData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.sprite-data");
    }

    VerifiedMethodCallSite artPathBrushTextureUvData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.texture-uv-data");
    }

    VerifiedMethodCallSite artPathBrushWidthCoefficient() {
        return table.requireMethod("cubism.editor-model.art-path-brush.width-coefficient");
    }

    VerifiedMethodCallSite artPathDefaultBrushHolderSetting() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-holder.setting");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.brush-guid");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingColor() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.color");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.opacity");
    }

    VerifiedMethodCallSite artPathDefaultBrushSettingWidth() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.width");
    }

    VerifiedMethodCallSite artPathFixWidthDataDownFixedWidth() {
        return table.requireMethod("cubism.editor-model.art-path-fix-width-data.down-fixed-width");
    }

    VerifiedMethodCallSite artPathFixWidthDataUpFixedWidth() {
        return table.requireMethod("cubism.editor-model.art-path-fix-width-data.up-fixed-width");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return shared.artPathFormPositions();
    }

    VerifiedMethodCallSite artPathPointColor() {
        return shared.artPathPointColor();
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return shared.artPathPointCorner();
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return shared.artPathPointCurvePosition();
    }

    VerifiedMethodCallSite artPathPointId() {
        return shared.artPathPointId();
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return shared.artPathPointOpacity();
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return shared.artPathPointSetCorner();
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return shared.artPathPointSetOpacity();
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return shared.artPathPointSetWidth();
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return shared.artPathPointWidth();
    }

    VerifiedMethodCallSite artPathSourceBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-source.brush-guid");
    }

    VerifiedMethodCallSite artPathSourceClosed() {
        return shared.artPathSourceClosed();
    }

    VerifiedMethodCallSite artPathSourceDefaultKeyForm() {
        return table.requireMethod("cubism.editor-model.art-path-source.default-key-form");
    }

    VerifiedMethodCallSite artPathSourceDivNum() {
        return table.requireMethod("cubism.editor-model.art-path-source.div-num");
    }

    VerifiedMethodCallSite artPathSourceLineAlgorithm() {
        return table.requireMethod("cubism.editor-model.art-path-source.line-algorithm");
    }

    VerifiedMethodCallSite artPathSourceLineAlignment() {
        return table.requireMethod("cubism.editor-model.art-path-source.line-alignment");
    }

    VerifiedMethodCallSite artPathSourceUserData() {
        return table.requireMethod("cubism.editor-model.art-path-source.user-data");
    }

    VerifiedMethodCallSite artPathSpriteDataAtlasSizeInfo() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.atlas-size-info");
    }

    VerifiedMethodCallSite artPathSpriteDataAtlasUvInfo() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.atlas-uv-info");
    }

    VerifiedMethodCallSite artPathSpriteDataDensity() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.density");
    }

    VerifiedMethodCallSite artPathSpriteDataUseTextureMagnification() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.use-texture-magnification");
    }

    VerifiedMethodCallSite artPathTextureUvDataCenter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.center");
    }

    VerifiedMethodCallSite artPathTextureUvDataDown() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.down");
    }

    VerifiedMethodCallSite artPathTextureUvDataDownInter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.down-inter");
    }

    VerifiedMethodCallSite artPathTextureUvDataInStart() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.in-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataOutEnd() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.out-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataRepeatEnd() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.repeat-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataRepeatStart() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.repeat-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataUp() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.up");
    }

    VerifiedMethodCallSite artPathTextureUvDataUpInter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.up-inter");
    }

    VerifiedMethodCallSite artPathCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.art-path.current-keyform");
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return table.requireMethod("cubism.editor-model.cached-image-param.default");
    }

    VerifiedMethodCallSite cachedImageRaw01ToCached01() {
        return table.requireMethod("cubism.editor-model.cached-image.raw01-to-cached01");
    }

    VerifiedMethodCallSite cachedImageResource() {
        return table.requireMethod("cubism.editor-model.cached-image.resource");
    }

    VerifiedMethodCallSite cachedImageSize() {
        return table.requireMethod("cubism.editor-model.cached-image.size");
    }

    VerifiedMethodCallSite caffineMatrix() {
        return table.requireMethod("cubism.editor-model.caffine.matrix");
    }

    VerifiedMethodCallSite colorAlpha() {
        return shared.colorAlpha();
    }

    VerifiedMethodCallSite colorBlue() {
        return shared.colorBlue();
    }

    VerifiedMethodCallSite colorGreen() {
        return shared.colorGreen();
    }

    VerifiedMethodCallSite colorRed() {
        return shared.colorRed();
    }

    VerifiedMethodCallSite completePackCurrentViewContext() {
        return table.requireMethod("cubism.editor-model.complete-pack.current-view-context");
    }

    VerifiedMethodCallSite csizeHeight() {
        return table.requireMethod("cubism.editor-model.csize.height");
    }

    VerifiedMethodCallSite csizeWidth() {
        return table.requireMethod("cubism.editor-model.csize.width");
    }

    VerifiedMethodCallSite deformerCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.deformer.current-keyform");
    }

    VerifiedMethodCallSite deformerSource() {
        return table.requireMethod("cubism.editor-model.deformer.source");
    }

    VerifiedMethodCallSite deformerTransformCanvasToLocal() {
        return table.requireMethod("cubism.editor-model.deformer.transform-canvas-to-local");
    }

    VerifiedMethodCallSite deformerTransformLocalToCanvas() {
        return table.requireMethod("cubism.editor-model.deformer.transform-local-to-canvas");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return shared.drawableFormMultiplyColor();
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return shared.drawableFormScreenColor();
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return shared.floatColorAlpha();
    }

    VerifiedMethodCallSite floatColorBlue() {
        return shared.floatColorBlue();
    }

    VerifiedMethodCallSite floatColorGreen() {
        return shared.floatColorGreen();
    }

    VerifiedMethodCallSite floatColorRed() {
        return shared.floatColorRed();
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return shared.floatColorSetAlpha();
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return shared.floatColorSetBlue();
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return shared.floatColorSetGreen();
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return shared.floatColorSetRed();
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshA() {
        return shared.glueSourceTargetArtMeshA();
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return shared.glueSourceTargetArtMeshB();
    }

    VerifiedMethodCallSite guidValue() {
        return shared.guidValue();
    }

    VerifiedMethodCallSite idValue() {
        return shared.idValue();
    }

    VerifiedMethodCallSite imageResourceImage() {
        return shared.imageResourceImage();
    }

    VerifiedMethodCallSite lineInfoPickParamSetAlphaThreshold() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-alpha-threshold");
    }

    VerifiedMethodCallSite lineInfoPickParamSetColorDiffThreshold() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-color-diff-threshold");
    }

    VerifiedMethodCallSite lineInfoPickParamSetIgnoreInvisiblePoint() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-ignore-invisible-point");
    }

    VerifiedMethodCallSite lineInfoPickParamSetLineStep() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-line-step");
    }

    VerifiedMethodCallSite lineInfoPickParamSetMaxLineWidth() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-max-line-width");
    }

    VerifiedMethodCallSite lineInfoPickParamSetSearchRange() {
        return table.requireMethod("cubism.editor-model.line-info-pick-param.set-search-range");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return shared.modelSourceAllArtMeshes();
    }

    VerifiedMethodCallSite modelSourceAllArtPaths() {
        return shared.modelSourceAllArtPaths();
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return shared.modelSourceAllDeformers();
    }

    VerifiedMethodCallSite modelSourceAllGlues() {
        return shared.modelSourceAllGlues();
    }

    VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return shared.modelSourceArtPathBrushesSetting();
    }

    VerifiedMethodCallSite modelSourceParts() {
        return shared.modelSourceParts();
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return shared.modelAllArtMeshes();
    }

    VerifiedMethodCallSite modelAllDeformers() {
        return shared.modelAllDeformers();
    }

    VerifiedMethodCallSite modelGetObject() {
        return shared.modelGetObject();
    }

    VerifiedMethodCallSite modelParameterSet() {
        return shared.modelParameterSet();
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return shared.parameterControllableSourceId();
    }

    VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return shared.parameterControllableSourceLocalName();
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return shared.parameterControllableSourceLocked();
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return shared.parameterControllableSourceLockedInHierarchy();
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return shared.parameterControllableSourceTargetDeformerSource();
    }

    VerifiedMethodCallSite parameterControllableSourceVisible() {
        return shared.parameterControllableSourceVisible();
    }

    VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy() {
        return shared.parameterControllableSourceVisibleInHierarchy();
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return shared.parameterSetParameters();
    }

    VerifiedMethodCallSite parameterId() {
        return shared.parameterId();
    }

    VerifiedMethodCallSite partIdValue() {
        return shared.partIdValue();
    }

    VerifiedMethodCallSite partSourceId() {
        return shared.partSourceId();
    }

    VerifiedMethodCallSite partSourceParent() {
        return shared.partSourceParent();
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return shared.rotationFormAngle();
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return shared.rotationFormOriginX();
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return shared.rotationFormOriginY();
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return shared.rotationFormReflectX();
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return shared.rotationFormReflectY();
    }

    VerifiedMethodCallSite rotationFormScale() {
        return shared.rotationFormScale();
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return shared.splineCurvePointPoint();
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return shared.splineCurvePointSetPoint();
    }

    VerifiedMethodCallSite textureInputExtensionCurrentTextureInputData() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.current-texture-input-data");
    }

    VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return shared.textureInputModelImageModelImageGuid();
    }

    VerifiedMethodCallSite textureInputTextureAtlasRegionTextureAtlasGuid() {
        return table.requireMethod("cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid");
    }

    VerifiedMethodCallSite textureInputCachedImage() {
        return table.requireMethod("cubism.editor-model.texture-input.cached-image");
    }

    VerifiedMethodCallSite vectorX() {
        return shared.vectorX();
    }

    VerifiedMethodCallSite vectorY() {
        return shared.vectorY();
    }

    VerifiedMethodCallSite viewContextLastActionPack() {
        return table.requireMethod("cubism.editor-model.view-context.last-action-pack");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return shared.warpFormPositions();
    }

    VerifiedMethodCallSite warpSourceCol() {
        return shared.warpSourceCol();
    }

    VerifiedMethodCallSite warpSourceQuadTransform() {
        return shared.warpSourceQuadTransform();
    }

    VerifiedMethodCallSite warpSourceRow() {
        return shared.warpSourceRow();
    }

    VerifiedMethodCallSite writableImageHeight() {
        return table.requireMethod("cubism.editor-model.writable-image.height");
    }

    VerifiedMethodCallSite writableImageIntBuffer() {
        return table.requireMethod("cubism.editor-model.writable-image.int-buffer");
    }

    VerifiedMethodCallSite writableImageJbuffered() {
        return table.requireMethod("cubism.editor-model.writable-image.jbuffered");
    }

    VerifiedMethodCallSite writableImageWidth() {
        return table.requireMethod("cubism.editor-model.writable-image.width");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return shared.appControllerInstance();
    }

    VerifiedMethodCallSite artPathLineAlgorithmValueOf() {
        return table.requireStaticMethod("cubism.editor-model.art-path-line-algorithm.value-of");
    }

    VerifiedMethodCallSite artPathLineAlignmentValueOf() {
        return table.requireStaticMethod("cubism.editor-model.art-path-line-alignment.value-of");
    }

    VerifiedFieldHandle artPathDefaultBrushHolderInstance() {
        return table.requireStaticField("cubism.editor-model.art-path-default-brush-holder.instance");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return table.requireStaticField("cubism.editor-model.cached-image-param.companion");
    }

    VerifiedClassCheck artMeshHandlerClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh-handler.class");
    }

    VerifiedClassCheck artMeshSourceClass() {
        return shared.artMeshSourceClass();
    }

    VerifiedClassCheck artMeshClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh.class");
    }

    VerifiedClassCheck artPathBrushSettingClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-brush-setting.class");
    }

    VerifiedClassCheck artPathBrushClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-brush.class");
    }

    VerifiedClassCheck artPathDefaultBrushHolderClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-default-brush-holder.class");
    }

    VerifiedClassCheck artPathDefaultBrushSettingClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-default-brush-setting.class");
    }

    VerifiedClassCheck artPathFixWidthDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-fix-width-data.class");
    }

    VerifiedClassCheck artPathFormClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-form.class");
    }

    VerifiedClassCheck artPathPointClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-point.class");
    }

    VerifiedClassCheck artPathSourceClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-source.class");
    }

    VerifiedClassCheck artPathSpriteDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-sprite-data.class");
    }

    VerifiedClassCheck artPathTextureUvDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-texture-uv-data.class");
    }

    VerifiedClassCheck artPathClass() {
        return table.requireClassCheck("cubism.editor-model.art-path.class");
    }

    VerifiedClassCheck glueSourceClass() {
        return table.requireClassCheck("cubism.editor-model.glue-source.class");
    }

    VerifiedClassCheck lineInfoPickParamClass() {
        return table.requireClassCheck("cubism.editor-model.line-info-pick-param.class");
    }

    VerifiedClassCheck modelingActionPackClass() {
        return table.requireClassCheck("cubism.editor-model.modeling-action-pack.class");
    }

    VerifiedClassCheck parameterClass() {
        return shared.parameterClass();
    }

    VerifiedClassCheck partSourceClass() {
        return shared.partSourceClass();
    }

    VerifiedClassCheck rotationSourceClass() {
        return table.requireClassCheck("cubism.editor-model.rotation-source.class");
    }

    VerifiedClassCheck rotationClass() {
        return table.requireClassCheck("cubism.editor-model.rotation.class");
    }

    VerifiedClassCheck textureInputModelImageClass() {
        return shared.textureInputModelImageClass();
    }

    VerifiedClassCheck textureInputTextureAtlasRegionClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-texture-atlas-region.class");
    }

    VerifiedClassCheck warpSourceClass() {
        return shared.warpSourceClass();
    }

    VerifiedClassCheck warpClass() {
        return table.requireClassCheck("cubism.editor-model.warp.class");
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
            default -> throw unavailable(alias);
        };
    }

    VerifiedMethodCallSite glueTargetSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.glue-source.target-art-mesh-a" -> glueSourceTargetArtMeshA();
            case "cubism.editor-model.glue-source.target-art-mesh-b" -> glueSourceTargetArtMeshB();
            default -> throw unavailable(alias);
        };
    }

    @Override
    public void close() {
        try {
            table.close();
        } finally {
            bundle.close();
        }
    }

    private static VerifiedAccessException unavailable(final String alias) {
        return new VerifiedAccessException(
                alias,
                VerifiedAccessException.FailureKind.RESOLUTION,
                "Verified host selector is unavailable in the access plan.",
                null);
    }

    EditorObjectCallSites constructors() {
        return constructors;
    }
}
