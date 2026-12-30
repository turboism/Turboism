package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.adapter.cubism.editor.object.callsites.EditorObjectBaseCallSites;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.function.Function;

/**
 * Lazily bound call sites, field handles, constructors, and class checks for
 * Cubism Editor object operations.
 */
public final class EditorObjectCallSites extends EditorObjectBaseCallSites {

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private record ActiveScope(VerifiedMemberResolver resolver, EditorObjectCallSites handles) {}

    private EditorObjectCallSites(final EditorDynamicCallSiteTable dynamicTable) {
        super(new LazyTable() {
            @Override
            public VerifiedMethodCallSite requireMethod(final String alias) {
                return dynamicTable.requireMethod(alias);
            }

            @Override
            public VerifiedMethodCallSite requireStaticMethod(final String alias) {
                return dynamicTable.requireStaticMethod(alias);
            }

            @Override
            public VerifiedConstructorCallSite requireConstructor(final String alias) {
                return dynamicTable.requireConstructor(alias);
            }

            @Override
            public VerifiedFieldHandle requireField(final String alias) {
                return dynamicTable.requireField(alias);
            }

            @Override
            public VerifiedFieldHandle requireStaticField(final String alias) {
                return dynamicTable.requireStaticField(alias);
            }

            @Override
            public VerifiedClassCheck requireClassCheck(final String alias) {
                return dynamicTable.requireClassCheck(alias);
            }

            @Override
            public boolean isClosed() {
                return dynamicTable.isClosed();
            }

            @Override
            public int boundHandleCount() {
                return dynamicTable.boundHandleCount();
            }

            @Override
            public void close() {
                dynamicTable.close();
            }
        });
    }

    /**
     * Opens a new object call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new call-site table
     */
    public static EditorObjectCallSites open(final VerifiedMemberResolver resolver) {
        return new EditorObjectCallSites(
                new EditorDynamicCallSiteTable(resolver, EditorObjectCallSites.class.getName()));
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
        return table.requireMethod("cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.uvs");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return table.requireMethod("cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return table.requireMethod("cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite artPathSourceClosed() {
        return table.requireMethod("cubism.editor-model.art-path-source.closed");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.part-form.multiply-color");
    }

    VerifiedMethodCallSite partFormOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.opacity");
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return table.requireMethod("cubism.editor-model.part-form.screen-color");
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.set-draw-order");
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.set-opacity");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return table.requireMethod("cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return table.requireMethod("cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationSourceBaseAngle() {
        return table.requireMethod("cubism.editor-model.rotation-source.base-angle");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite vectorX() {
        return table.requireMethod("cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return table.requireMethod("cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.positions");
    }

    VerifiedMethodCallSite warpSourceCol() {
        return table.requireMethod("cubism.editor-model.warp-source.col");
    }

    VerifiedMethodCallSite warpSourceQuadTransform() {
        return table.requireMethod("cubism.editor-model.warp-source.quad-transform");
    }

    VerifiedMethodCallSite warpSourceRow() {
        return table.requireMethod("cubism.editor-model.warp-source.row");
    }

    VerifiedMethodCallSite artPathSourceSetClosed() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-closed");
    }

    VerifiedMethodCallSite artPathSourceSetDivNum() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-div-num");
    }

    VerifiedMethodCallSite artPathSourceSetColorComposition() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-color-composition");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlgorithm() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-line-algorithm");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlignment() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-line-alignment");
    }

    VerifiedMethodCallSite artPathSourceSetUserData() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-user-data");
    }

    VerifiedMethodCallSite artPathSpriteDataSetAtlasSizeInfo() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.set-atlas-size-info");
    }

    VerifiedMethodCallSite artPathSpriteDataSetAtlasUvInfo() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.set-atlas-uv-info");
    }

    VerifiedMethodCallSite artPathSpriteDataSetDensity() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.set-density");
    }

    VerifiedMethodCallSite artPathSpriteDataSetUseTextureMagnification() {
        return table.requireMethod("cubism.editor-model.art-path-sprite-data.set-use-texture-magnification");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetCenter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-center");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetDown() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-down");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetDownInter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-down-inter");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetInStart() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-in-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetOutEnd() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-out-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetRepeatEnd() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-repeat-end");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetRepeatStart() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-repeat-start");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetUp() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-up");
    }

    VerifiedMethodCallSite artPathTextureUvDataSetUpInter() {
        return table.requireMethod("cubism.editor-model.art-path-texture-uv-data.set-up-inter");
    }

    VerifiedMethodCallSite cArrayListAdd() {
        return table.requireMethod("cubism.editor-model.c-array-list.add");
    }

    VerifiedMethodCallSite colorCompositionValues() {
        return table.requireStaticMethod("cubism.editor-model.color-composition.values");
    }

    VerifiedMethodCallSite colorAlpha() {
        return table.requireMethod("cubism.editor-model.color.alpha");
    }

    VerifiedMethodCallSite colorBlue() {
        return table.requireMethod("cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorGreen() {
        return table.requireMethod("cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorRed() {
        return table.requireMethod("cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-inspector");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite coordTypeLabel() {
        return table.requireMethod("cubism.editor-model.coord-type.label");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite deformerGuidRoot() {
        return table.requireMethod("cubism.editor-model.deformer-guid.root");
    }

    VerifiedMethodCallSite deformerSourceGuid() {
        return table.requireMethod("cubism.editor-model.deformer-source.guid");
    }

    VerifiedMethodCallSite deformerSourceSetId() {
        return table.requireMethod("cubism.editor-model.deformer-source.set-id");
    }

    VerifiedMethodCallSite deformerSourceSetLocalName() {
        return table.requireMethod("cubism.editor-model.deformer-source.set-local-name");
    }

    VerifiedMethodCallSite drawableFormCoordType() {
        return table.requireMethod("cubism.editor-model.drawable-form.coord-type");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormSetMultiplyColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-multiply-color");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormSetScreenColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-screen-color");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return table.requireMethod("cubism.editor-model.drawable-source.set-id");
    }

    VerifiedMethodCallSite editableMeshExtensionMesh() {
        return table.requireMethod("cubism.editor-model.editable-mesh-extension.mesh");
    }

    VerifiedMethodCallSite editableMeshPointUid() {
        return table.requireMethod("cubism.editor-model.editable-mesh-point.uid");
    }

    VerifiedMethodCallSite editableMeshGlPositions() {
        return table.requireMethod("cubism.editor-model.editable-mesh.gl-positions");
    }

    VerifiedMethodCallSite editableMeshInitByIndices() {
        return table.requireMethod("cubism.editor-model.editable-mesh.init-by-indices");
    }

    VerifiedMethodCallSite editableMeshPoints() {
        return table.requireMethod("cubism.editor-model.editable-mesh.points");
    }

    VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.morph-forms");
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.setup-forms");
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.update-forms");
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.contains-illegal");
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.enabled");
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.setting");
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.illegal");
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.insert-count");
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.scale");
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.type");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return table.requireMethod("cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return table.requireMethod("cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorRed() {
        return table.requireMethod("cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return table.requireMethod("cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return table.requireMethod("cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return table.requireMethod("cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite formGuidValue() {
        return table.requireMethod("cubism.editor-model.form-guid.value");
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.intensity");
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.set-intensity");
    }

    VerifiedMethodCallSite glueSourceBindVertexUids() {
        return table.requireMethod("cubism.editor-model.glue-source.bind-vertex-uids");
    }

    VerifiedMethodCallSite glueSourceCachedBindVertexIndices() {
        return table.requireMethod("cubism.editor-model.glue-source.cached-bind-vertex-indices");
    }

    VerifiedMethodCallSite glueSourceLocalName() {
        return table.requireMethod("cubism.editor-model.glue-source.local-name");
    }

    VerifiedMethodCallSite glueSourceSetBindVertexUids() {
        return table.requireMethod("cubism.editor-model.glue-source.set-bind-vertex-uids");
    }

    VerifiedMethodCallSite glueSourceSetId() {
        return table.requireMethod("cubism.editor-model.glue-source.set-id");
    }

    VerifiedMethodCallSite glueSourceSetLocalName() {
        return table.requireMethod("cubism.editor-model.glue-source.set-local-name");
    }

    VerifiedMethodCallSite glueSourceSetTargetArtMeshA() {
        return table.requireMethod("cubism.editor-model.glue-source.set-target-art-mesh-a");
    }

    VerifiedMethodCallSite glueSourceSetTargetArtMeshB() {
        return table.requireMethod("cubism.editor-model.glue-source.set-target-art-mesh-b");
    }

    VerifiedMethodCallSite glueSourceSetUpdated() {
        return table.requireMethod("cubism.editor-model.glue-source.set-updated");
    }

    VerifiedMethodCallSite glueSourceSetWeights() {
        return table.requireMethod("cubism.editor-model.glue-source.set-weights");
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshA() {
        return table.requireMethod("cubism.editor-model.glue-source.target-art-mesh-a");
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return table.requireMethod("cubism.editor-model.glue-source.target-art-mesh-b");
    }

    VerifiedMethodCallSite glueSourceWeights() {
        return table.requireMethod("cubism.editor-model.glue-source.weights");
    }

    VerifiedMethodCallSite glueCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.glue.current-keyform");
    }

    VerifiedMethodCallSite guidValue() {
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idListAddAll() {
        return table.requireMethod("cubism.editor-model.id-list.add-all");
    }

    VerifiedMethodCallSite idListClear() {
        return table.requireMethod("cubism.editor-model.id-list.clear");
    }

    VerifiedMethodCallSite idValue() {
        return table.requireMethod("cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return table.requireMethod("cubism.editor-model.keyform-binding.keys");
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-guid");
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-id");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return table.requireMethod("cubism.editor-model.keyform-grid.bindings");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return table.requireMethod("cubism.editor-model.main-frame.parameter-palette");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return table.requireMethod("cubism.editor-model.model-image.guid");
    }

    VerifiedMethodCallSite modelSourceAliasSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.alias-source-set");
    }

    VerifiedMethodCallSite modelSourceAllAliases() {
        return table.requireMethod("cubism.editor-model.model-source.all-aliases");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceAllArtPaths() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-paths");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return table.requireMethod("cubism.editor-model.model-source.all-deformers");
    }

    VerifiedMethodCallSite modelSourceAllGlues() {
        return table.requireMethod("cubism.editor-model.model-source.all-glues");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return table.requireMethod("cubism.editor-model.model-source.all-objects");
    }

    VerifiedMethodCallSite modelSourceAllParameters() {
        return table.requireMethod("cubism.editor-model.model-source.all-parameters");
    }

    VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return table.requireMethod("cubism.editor-model.model-source.art-path-brushes-setting");
    }

    VerifiedMethodCallSite modelSourceDefaultKeyformLocked() {
        return table.requireMethod("cubism.editor-model.model-source.default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return table.requireMethod("cubism.editor-model.model-source.parts");
    }

    VerifiedMethodCallSite modelSourceSetDefaultKeyformLocked() {
        return table.requireMethod("cubism.editor-model.model-source.set-default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return table.requireMethod("cubism.editor-model.model-source.target-version");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return table.requireMethod("cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelGetObject() {
        return table.requireMethod("cubism.editor-model.model.get-object");
    }

    VerifiedMethodCallSite modelLastUpdatedParameterSet() {
        return table.requireMethod("cubism.editor-model.model.last-updated-parameter-set");
    }

    VerifiedMethodCallSite modelLastUpdatedTime() {
        return table.requireMethod("cubism.editor-model.model.last-updated-time");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return table.requireMethod("cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return table.requireMethod("cubism.editor-model.modeling-document.model-source");
    }

    VerifiedMethodCallSite morphTargetSetCreateUndo() {
        return table.requireMethod("cubism.editor-model.morph-target-set.create-undo");
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return table.requireMethod("cubism.editor-model.morph-target-set.morph-targets");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return table.requireMethod("cubism.editor-model.morph-target.key-value");
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.keyform-guid");
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.parameter-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.guid");
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.handler");
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked");
    }

    VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocalName() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.set-local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocked() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.set-locked");
    }

    VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.set-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableSourceSetVisible() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.set-visible");
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.target-deformer-source");
    }

    VerifiedMethodCallSite parameterControllableSourceVisible() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.visible");
    }

    VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.visible-in-hierarchy");
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return table.requireMethod("cubism.editor-model.parameter-operation.refresh");
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return table.requireMethod("cubism.editor-model.parameter-palette-view.operation");
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return table.requireMethod("cubism.editor-model.parameter-palette.view");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return table.requireMethod("cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterSetUpdateVersion() {
        return table.requireMethod("cubism.editor-model.parameter-set.update-version");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return table.requireMethod("cubism.editor-model.parameter-source.combined");
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return table.requireMethod("cubism.editor-model.parameter-source.default");
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-source.guid");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return table.requireMethod("cubism.editor-model.parameter-source.maximum");
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return table.requireMethod("cubism.editor-model.parameter-source.minimum");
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

    VerifiedMethodCallSite partFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.draw-order");
    }

    VerifiedMethodCallSite partIdValue() {
        return table.requireMethod("cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceAddChild() {
        return table.requireMethod("cubism.editor-model.part-source.add-child");
    }

    VerifiedMethodCallSite partSourceAliasList() {
        return table.requireMethod("cubism.editor-model.part-source.alias-list");
    }

    VerifiedMethodCallSite partSourceId() {
        return table.requireMethod("cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite partSourceRemoveChild() {
        return table.requireMethod("cubism.editor-model.part-source.remove-child");
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return table.requireMethod("cubism.editor-model.part-source.use-offscreen");
    }

    VerifiedMethodCallSite read() {
        return table.requireMethod("cubism.editor-model.read");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return table.requireMethod("cubism.editor-model.target-version.number");
    }

    VerifiedMethodCallSite textureAtlasGuid() {
        return table.requireMethod("cubism.editor-model.texture-atlas.guid");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return table.requireMethod("cubism.editor-model.texture-manager.all-model-images");
    }

    VerifiedMethodCallSite textureManagerTextureAtlases() {
        return table.requireMethod("cubism.editor-model.texture-manager.texture-atlases");
    }

    VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite undoAddListener() {
        return table.requireMethod("cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return table.requireMethod("cubism.editor-model.undo.execute-undo");
    }

    VerifiedMethodCallSite undoLocalSimpleFactoryCreate() {
        return table.requireMethod("cubism.editor-model.undo.local-simple-factory-create");
    }

    VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return table.requireMethod("cubism.editor-model.update-manager.selection-guid-list");
    }

    VerifiedMethodCallSite glueDrawableASet() {
        return table.requireMethod("cubism.glue.drawable-a.set");
    }

    VerifiedMethodCallSite glueDrawableBSet() {
        return table.requireMethod("cubism.glue.drawable-b.set");
    }

    VerifiedMethodCallSite glueIdSet() {
        return table.requireMethod("cubism.glue.id.set");
    }

    VerifiedMethodCallSite glueIntensitySet() {
        return table.requireMethod("cubism.glue.intensity.set");
    }

    VerifiedMethodCallSite glueNameSet() {
        return table.requireMethod("cubism.glue.name.set");
    }

    VerifiedMethodCallSite glueVertexBindingsSet() {
        return table.requireMethod("cubism.glue.vertex-bindings.set");
    }

    VerifiedMethodCallSite modelSetDefaultKeyformLocked() {
        return table.requireMethod("cubism.model.set-default-keyform-locked");
    }

    VerifiedMethodCallSite objectInspectorWrite() {
        return table.requireMethod("cubism.object.inspector-write");
    }

    VerifiedFieldHandle deformerGuidCompanionStaticField() {
        return table.requireStaticField("cubism.editor-model.deformer-guid.companion");
    }

    VerifiedFieldHandle undoLocalSimpleFactoryInstanceStaticField() {
        return table.requireStaticField("cubism.editor-model.undo.local-simple-factory-instance");
    }

    VerifiedMethodCallSite appControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite coordTypeCanvasStatic() {
        return table.requireStaticMethod("cubism.editor-model.coord-type.canvas");
    }

    VerifiedMethodCallSite editableMeshGlIndicesDefaultStatic() {
        return table.requireStaticMethod("cubism.editor-model.editable-mesh.gl-indices-default");
    }

    VerifiedMethodCallSite modelSourceVerifyStatic() {
        return table.requireStaticMethod("cubism.editor-model.model-source.verify");
    }
}
