package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Lazily bound host method, field, and class handles for {@link EditorObjectWriteAccess},
 * delegating shared selectors to {@link EditorSharedModelCallSites} and {@link EditorObjectCallSites}.
 */
final class EditorObjectWriteCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorDynamicCallSiteTable table;
    private final EditorSharedModelCallSites shared;
    private final EditorObjectCallSites constructors;

    private EditorObjectWriteCallSites(
            final VerifiedMemberResolver resolver,
            final VerifiedCallSiteBundle bundle,
            final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.table = new EditorDynamicCallSiteTable(resolver, EditorObjectWriteCallSites.class.getName());
        this.shared = new EditorSharedModelCallSites(table);
    }

    static EditorObjectWriteCallSites bind(final VerifiedMemberResolver resolver) {
        return bind(resolver, null);
    }

    static EditorObjectWriteCallSites bind(
            final VerifiedMemberResolver resolver, final EditorObjectCallSites sharedObjectCallSites) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new EditorObjectWriteCallSites(
                        resolver,
                        bundle,
                        sharedObjectCallSites != null
                                ? sharedObjectCallSites
                                : bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite artMeshSourcePositions() {
        return activeConstructors().artMeshSourcePositions();
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return shared.artMeshFormPositions();
    }

    VerifiedMethodCallSite artMeshSourceUvs() {
        return shared.artMeshSourceUvs();
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return shared.artMeshSourceIndices();
    }

    VerifiedMethodCallSite artMeshSourceSetPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-positions");
    }

    VerifiedMethodCallSite artMeshSourceSetUvs() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-uvs");
    }

    VerifiedMethodCallSite artMeshSourceSetIndices() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-indices");
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return activeConstructors().artMeshFormSetPositions();
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return activeConstructors().artMeshSourceKeyforms();
    }

    VerifiedMethodCallSite warpSourceRow() {
        return shared.warpSourceRow();
    }

    VerifiedMethodCallSite warpSourceCol() {
        return shared.warpSourceCol();
    }

    VerifiedMethodCallSite warpSourceQuadTransform() {
        return shared.warpSourceQuadTransform();
    }

    VerifiedMethodCallSite warpFormPositions() {
        return shared.warpFormPositions();
    }

    VerifiedMethodCallSite warpSourceSetRow() {
        return table.requireMethod("cubism.editor-model.warp-source.set-row");
    }

    VerifiedMethodCallSite warpSourceSetCol() {
        return table.requireMethod("cubism.editor-model.warp-source.set-col");
    }

    VerifiedMethodCallSite warpSourceSetQuadTransform() {
        return table.requireMethod("cubism.editor-model.warp-source.set-quad-transform");
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return activeConstructors().warpSourceKeyforms();
    }

    VerifiedMethodCallSite warpFormSetPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.set-positions");
    }

    VerifiedMethodCallSite formSetUpdated() {
        return table.requireMethod("cubism.editor-model.form.set-updated");
    }

    VerifiedMethodCallSite deformerSourceSetUpdatedFlag() {
        return table.requireMethod("cubism.editor-model.deformer-source.set-updated-flag");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return shared.appControllerInstance();
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return shared.modelSourceUpdateInstances();
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return shared.parameterControllableSourceHandler();
    }

    VerifiedMethodCallSite undoAdd() {
        return shared.undoAdd();
    }

    VerifiedMethodCallSite undoAddListener() {
        return shared.undoAddListener();
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return table.requireMethod("cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForKeyformEdit() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return shared.appControllerCurrentDocument();
    }

    VerifiedClassCheck parameterControllableHandlerClass() {
        return activeConstructors().parameterControllableHandlerClass();
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return shared.appControllerCompletePack();
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return shared.completePackUpdateDeformerPalette();
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return shared.completePackRepaintCanvas();
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return shared.modelSourceTargetVersion();
    }

    VerifiedMethodCallSite targetVersionNumber() {
        return shared.targetVersionNumber();
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return table.requireMethod("cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelHandlerIdMap() {
        return table.requireMethod("cubism.editor-model.model-handler.id-map");
    }

    VerifiedMethodCallSite idMapContains() {
        return table.requireMethod("cubism.editor-model.id-map.contains");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return activeConstructors().drawableSourceSetId();
    }

    VerifiedMethodCallSite modelSourceVerify() {
        return activeConstructors().modelSourceVerifyStatic();
    }

    VerifiedMethodCallSite completePackUpdateManager() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-manager");
    }

    VerifiedMethodCallSite updateManagerUpdatePart() {
        return table.requireMethod("cubism.editor-model.update-manager.update-part");
    }

    VerifiedMethodCallSite updateManagerUpdateDeformer() {
        return table.requireMethod("cubism.editor-model.update-manager.update-deformer");
    }

    VerifiedFieldHandle deformerGuidCompanion() {
        return activeConstructors().deformerGuidCompanionStaticField();
    }

    VerifiedMethodCallSite deformerGuidRoot() {
        return activeConstructors().deformerGuidRoot();
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformerGuid() {
        return activeConstructors().parameterControllableHandlerChangeTargetDeformerGuid();
    }

    VerifiedMethodCallSite parameterControllableHandlerChangeTargetDeformer() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.change-target-deformer");
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return shared.parameterControllableSourceTargetDeformerSource();
    }

    VerifiedMethodCallSite modelSourceGetObject() {
        return table.requireMethod("cubism.editor-model.model-source.get-object");
    }

    VerifiedClassCheck drawableGuidClass() {
        return table.requireClassCheck("cubism.editor-model.drawable-guid.class");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return shared.parameterControllableSourceGuid();
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return shared.artMeshSourceClipGuidList();
    }

    VerifiedMethodCallSite idListClear() {
        return activeConstructors().idListClear();
    }

    VerifiedMethodCallSite idListAddAll() {
        return activeConstructors().idListAddAll();
    }

    VerifiedMethodCallSite artMeshSourceSetInvertClippingMask() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-invert-clipping-mask");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return shared.drawableFormDrawOrder();
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return shared.drawableFormSetDrawOrder();
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return shared.floatColorSetRed();
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return shared.floatColorSetGreen();
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return shared.floatColorSetBlue();
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return shared.floatColorSetAlpha();
    }

    VerifiedMethodCallSite floatColorRed() {
        return shared.floatColorRed();
    }

    VerifiedMethodCallSite floatColorGreen() {
        return shared.floatColorGreen();
    }

    VerifiedMethodCallSite floatColorBlue() {
        return shared.floatColorBlue();
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return shared.floatColorAlpha();
    }

    VerifiedMethodCallSite artMeshSourceSetColorComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-color-composition");
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceSetAlphaComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-alpha-composition");
    }

    VerifiedMethodCallSite artMeshSourceAlphaComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.alpha-composition");
    }

    VerifiedMethodCallSite artMeshSourceSetCulling() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-culling");
    }

    VerifiedMethodCallSite artMeshSetupShader() {
        return table.requireMethod("cubism.editor-model.art-mesh.setup-shader");
    }

    VerifiedMethodCallSite artMeshSourceSetUserData() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-user-data");
    }

    VerifiedMethodCallSite artMeshSourceUserData() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.user-data");
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return shared.parameterControllableHandlerCreateUndoForAllEdit();
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForBasicSetting() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.create-undo-for-basic-setting");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return shared.completePackUpdatePartPalette();
    }

    VerifiedMethodCallSite parameterControllableSourceSetVisible() {
        return activeConstructors().parameterControllableSourceSetVisible();
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocked() {
        return activeConstructors().parameterControllableSourceSetLocked();
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return shared.drawableFormOpacity();
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return shared.drawableFormSetOpacity();
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return shared.deformerFormOpacity();
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return shared.deformerFormSetOpacity();
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return shared.drawableFormMultiplyColor();
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return shared.drawableFormScreenColor();
    }

    VerifiedMethodCallSite colorCompositionValues() {
        return activeConstructors().colorCompositionValues();
    }

    VerifiedMethodCallSite alphaCompositionValues() {
        return activeConstructors().alphaCompositionValues();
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
            default -> throw resolutionError(alias, "Unsupported source flag write alias: " + alias);
        };
    }

    VerifiedMethodCallSite opacitySite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.opacity" -> drawableFormOpacity();
            case "cubism.editor-model.drawable-form.set-opacity" -> drawableFormSetOpacity();
            case "cubism.editor-model.deformer-form.opacity" -> deformerFormOpacity();
            case "cubism.editor-model.deformer-form.set-opacity" -> deformerFormSetOpacity();
            default -> throw resolutionError(alias, "Unsupported opacity alias: " + alias);
        };
    }

    VerifiedMethodCallSite colorSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.drawable-form.multiply-color" -> drawableFormMultiplyColor();
            case "cubism.editor-model.drawable-form.screen-color" -> drawableFormScreenColor();
            default -> throw resolutionError(alias, "Unsupported color alias: " + alias);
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

    private EditorObjectCallSites activeConstructors() {
        if (table.isClosed()) {
            throw resolutionError(
                    EditorObjectWriteCallSites.class.getName(),
                    EditorObjectWriteCallSites.class.getName() + " has been closed.");
        }
        return constructors;
    }

    private static VerifiedAccessException resolutionError(final String alias, final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }

    EditorObjectCallSites constructors() {
        return constructors;
    }
}
