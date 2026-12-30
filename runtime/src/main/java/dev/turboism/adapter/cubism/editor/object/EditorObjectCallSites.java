package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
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

    private final EditorSharedModelCallSites shared;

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
        this.shared = new EditorSharedModelCallSites(dynamicTable);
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
        return shared.artMeshSourceIndices();
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return shared.artMeshSourceUvs();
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

    VerifiedMethodCallSite artPathSourceClosed() {
        return shared.artPathSourceClosed();
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return shared.deformerFormOpacity();
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return shared.deformerFormSetOpacity();
    }

    VerifiedMethodCallSite partFormMultiplyColor() {
        return shared.partFormMultiplyColor();
    }

    VerifiedMethodCallSite partFormOpacity() {
        return shared.partFormOpacity();
    }

    VerifiedMethodCallSite partFormScreenColor() {
        return shared.partFormScreenColor();
    }

    VerifiedMethodCallSite partFormSetDrawOrder() {
        return shared.partFormSetDrawOrder();
    }

    VerifiedMethodCallSite partFormSetOpacity() {
        return shared.partFormSetOpacity();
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

    VerifiedMethodCallSite rotationSourceBaseAngle() {
        return table.requireMethod("cubism.editor-model.rotation-source.base-angle");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return shared.splineCurvePointPoint();
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return shared.splineCurvePointSetPoint();
    }

    VerifiedMethodCallSite vectorX() {
        return shared.vectorX();
    }

    VerifiedMethodCallSite vectorY() {
        return shared.vectorY();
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

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return shared.completePackRepaintCanvas();
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return shared.completePackUpdateDeformerPalette();
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return shared.completePackUpdateInspector();
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return shared.completePackUpdateParameter();
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return shared.completePackUpdatePartPalette();
    }

    VerifiedMethodCallSite coordTypeLabel() {
        return table.requireMethod("cubism.editor-model.coord-type.label");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return shared.deformerFormMultiplyColor();
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return shared.deformerFormScreenColor();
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
        return shared.drawableFormDrawOrder();
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return shared.drawableFormMultiplyColor();
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return shared.drawableFormOpacity();
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return shared.drawableFormScreenColor();
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return shared.drawableFormSetDrawOrder();
    }

    VerifiedMethodCallSite drawableFormSetMultiplyColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-multiply-color");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return shared.drawableFormSetOpacity();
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
        return shared.extendedInterpolationMorphForms();
    }

    VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return shared.extendedInterpolationSetupForms();
    }

    VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return shared.extendedInterpolationUpdateForms();
    }

    VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return shared.extendedMorphSetContainsIllegal();
    }

    VerifiedMethodCallSite extendedMorphSetEnabled() {
        return shared.extendedMorphSetEnabled();
    }

    VerifiedMethodCallSite extendedMorphSetSetting() {
        return shared.extendedMorphSetSetting();
    }

    VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return shared.extendedMorphSettingIllegal();
    }

    VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return shared.extendedMorphSettingInsertCount();
    }

    VerifiedMethodCallSite extendedMorphSettingScale() {
        return shared.extendedMorphSettingScale();
    }

    VerifiedMethodCallSite extendedMorphSettingType() {
        return shared.extendedMorphSettingType();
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

    VerifiedMethodCallSite formGuidValue() {
        return shared.formGuidValue();
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return shared.glueFormIntensity();
    }

    VerifiedMethodCallSite glueFormSetIntensity() {
        return shared.glueFormSetIntensity();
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
        return shared.glueSourceTargetArtMeshA();
    }

    VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return shared.glueSourceTargetArtMeshB();
    }

    VerifiedMethodCallSite glueSourceWeights() {
        return table.requireMethod("cubism.editor-model.glue-source.weights");
    }

    VerifiedMethodCallSite glueCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.glue.current-keyform");
    }

    VerifiedMethodCallSite guidValue() {
        return shared.guidValue();
    }

    VerifiedMethodCallSite idListAddAll() {
        return table.requireMethod("cubism.editor-model.id-list.add-all");
    }

    VerifiedMethodCallSite idListClear() {
        return table.requireMethod("cubism.editor-model.id-list.clear");
    }

    VerifiedMethodCallSite idValue() {
        return shared.idValue();
    }

    VerifiedMethodCallSite keyformBindingKeys() {
        return shared.keyformBindingKeys();
    }

    VerifiedMethodCallSite keyformBindingParameterGuid() {
        return shared.keyformBindingParameterGuid();
    }

    VerifiedMethodCallSite keyformBindingParameterId() {
        return shared.keyformBindingParameterId();
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return shared.keyformGridBindings();
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return shared.mainFrameParameterPalette();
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

    VerifiedMethodCallSite modelSourceAllObjects() {
        return shared.modelSourceAllObjects();
    }

    VerifiedMethodCallSite modelSourceAllParameters() {
        return table.requireMethod("cubism.editor-model.model-source.all-parameters");
    }

    VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return shared.modelSourceArtPathBrushesSetting();
    }

    VerifiedMethodCallSite modelSourceDefaultKeyformLocked() {
        return table.requireMethod("cubism.editor-model.model-source.default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return shared.modelSourceParts();
    }

    VerifiedMethodCallSite modelSourceSetDefaultKeyformLocked() {
        return table.requireMethod("cubism.editor-model.model-source.set-default-keyform-locked");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return shared.modelSourceTargetVersion();
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return table.requireMethod("cubism.editor-model.model-source.texture-manager");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return shared.modelSourceUpdateInstances();
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return shared.modelAllArtMeshes();
    }

    VerifiedMethodCallSite modelGetObject() {
        return shared.modelGetObject();
    }

    VerifiedMethodCallSite modelLastUpdatedParameterSet() {
        return table.requireMethod("cubism.editor-model.model.last-updated-parameter-set");
    }

    VerifiedMethodCallSite modelLastUpdatedTime() {
        return table.requireMethod("cubism.editor-model.model.last-updated-time");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return shared.modelParameterSet();
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return shared.modelingDocumentModelSource();
    }

    VerifiedMethodCallSite morphTargetSetCreateUndo() {
        return table.requireMethod("cubism.editor-model.morph-target-set.create-undo");
    }

    VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return shared.morphTargetSetMorphTargets();
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return shared.morphTargetKeyValue();
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return shared.morphTargetKeyformGuid();
    }

    VerifiedMethodCallSite morphTargetParameterGuid() {
        return shared.morphTargetParameterGuid();
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.change-target-deformer-guid");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return shared.parameterControllableHandlerCreateUndoForAllEdit();
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return shared.parameterControllableSourceExtensions();
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return shared.parameterControllableSourceGuid();
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return shared.parameterControllableSourceHandler();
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
        return shared.parameterControllableSourceTargetDeformerSource();
    }

    VerifiedMethodCallSite parameterControllableSourceVisible() {
        return shared.parameterControllableSourceVisible();
    }

    VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy() {
        return shared.parameterControllableSourceVisibleInHierarchy();
    }

    VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return shared.parameterControllableKeyformGrid();
    }

    VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return shared.parameterControllableMorphTargetSet();
    }

    VerifiedMethodCallSite parameterOperationRefresh() {
        return shared.parameterOperationRefresh();
    }

    VerifiedMethodCallSite parameterPaletteViewOperation() {
        return shared.parameterPaletteViewOperation();
    }

    VerifiedMethodCallSite parameterPaletteView() {
        return shared.parameterPaletteView();
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return shared.parameterSetParameters();
    }

    VerifiedMethodCallSite parameterSetUpdateVersion() {
        return table.requireMethod("cubism.editor-model.parameter-set.update-version");
    }

    VerifiedMethodCallSite parameterSourceCombined() {
        return shared.parameterSourceCombined();
    }

    VerifiedMethodCallSite parameterSourceDefault() {
        return shared.parameterSourceDefault();
    }

    VerifiedMethodCallSite parameterSourceGuid() {
        return shared.parameterSourceGuid();
    }

    VerifiedMethodCallSite parameterSourceId() {
        return shared.parameterSourceId();
    }

    VerifiedMethodCallSite parameterSourceMaximum() {
        return shared.parameterSourceMaximum();
    }

    VerifiedMethodCallSite parameterSourceMinimum() {
        return shared.parameterSourceMinimum();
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

    VerifiedMethodCallSite partFormDrawOrder() {
        return shared.partFormDrawOrder();
    }

    VerifiedMethodCallSite partIdValue() {
        return shared.partIdValue();
    }

    VerifiedMethodCallSite partSourceAddChild() {
        return table.requireMethod("cubism.editor-model.part-source.add-child");
    }

    VerifiedMethodCallSite partSourceAliasList() {
        return table.requireMethod("cubism.editor-model.part-source.alias-list");
    }

    VerifiedMethodCallSite partSourceId() {
        return shared.partSourceId();
    }

    VerifiedMethodCallSite partSourceRemoveChild() {
        return table.requireMethod("cubism.editor-model.part-source.remove-child");
    }

    VerifiedMethodCallSite partSourceUseOffscreen() {
        return shared.partSourceUseOffscreen();
    }

    VerifiedMethodCallSite read() {
        return table.requireMethod("cubism.editor-model.read");
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return shared.targetVersionNumber();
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
        return shared.undoAdd();
    }

    VerifiedMethodCallSite undoAddListener() {
        return shared.undoAddListener();
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return shared.undoExecuteUndo();
    }

    VerifiedMethodCallSite undoLocalSimpleFactoryCreate() {
        return table.requireMethod("cubism.editor-model.undo.local-simple-factory-create");
    }

    VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return shared.updateManagerSelectionGuidList();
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
        return shared.appControllerInstanceStatic();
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
