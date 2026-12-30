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
 * Lazily bound host method, field, and class handles for {@link EditorObjectHierarchyEditAccess},
 * delegating shared selectors to {@link EditorSharedModelCallSites} and {@link EditorObjectCallSites}.
 */
final class EditorObjectHierarchyEditCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorDynamicCallSiteTable table;
    private final EditorSharedModelCallSites shared;
    private final EditorObjectCallSites constructors;

    private EditorObjectHierarchyEditCallSites(
            final VerifiedMemberResolver resolver,
            final VerifiedCallSiteBundle bundle,
            final EditorObjectCallSites constructors) {
        this.constructors = constructors;
        this.bundle = bundle;
        this.table = new EditorDynamicCallSiteTable(resolver, EditorObjectHierarchyEditCallSites.class.getName());
        this.shared = new EditorSharedModelCallSites(table);
    }

    static EditorObjectHierarchyEditCallSites bind(final VerifiedMemberResolver resolver) {
        return bind(resolver, null);
    }

    static EditorObjectHierarchyEditCallSites bind(
            final VerifiedMemberResolver resolver, final EditorObjectCallSites sharedObjectCallSites) {
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new EditorObjectHierarchyEditCallSites(
                        resolver,
                        bundle,
                        sharedObjectCallSites != null
                                ? sharedObjectCallSites
                                : bundle.register(EditorObjectCallSites.open(resolver))));
    }

    VerifiedMethodCallSite modelSourceRootPart() {
        return table.requireMethod("cubism.editor-model.model-source.root-part");
    }

    VerifiedClassCheck partSourceClass() {
        return shared.partSourceClass();
    }

    VerifiedMethodCallSite parameterControllableSourceSetLocalName() {
        return activeConstructors().parameterControllableSourceSetLocalName();
    }

    VerifiedClassCheck glueSourceClass() {
        return table.requireClassCheck("cubism.editor-model.glue-source.class");
    }

    VerifiedMethodCallSite glueSourceSetLocalName() {
        return activeConstructors().glueSourceSetLocalName();
    }

    VerifiedMethodCallSite parameterControllableSourceHandler() {
        return shared.parameterControllableSourceHandler();
    }

    VerifiedClassCheck partHandlerClass() {
        return table.requireClassCheck("cubism.editor-model.part-handler.class");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return shared.modelSourceAllObjects();
    }

    VerifiedMethodCallSite modelSourceParts() {
        return shared.modelSourceParts();
    }

    VerifiedClassCheck artMeshSourceClass() {
        return shared.artMeshSourceClass();
    }

    VerifiedMethodCallSite partSourceChildren() {
        return table.requireMethod("cubism.editor-model.part-source.children");
    }

    VerifiedMethodCallSite modelSourceTextureManager() {
        return activeConstructors().modelSourceTextureManager();
    }

    VerifiedMethodCallSite modelImageGuidEmpty() {
        return table.requireStaticMethod("cubism.editor-model.model-image-guid.empty");
    }

    VerifiedClassCheck modelImageGroupClass() {
        return table.requireClassCheck("cubism.editor-model.model-image-group.class");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return shared.drawableFormSetDrawOrder();
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return shared.drawableFormSetOpacity();
    }

    VerifiedClassCheck textureInputExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-extension.class");
    }

    VerifiedMethodCallSite textureInputExtensionAddInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.add-input");
    }

    VerifiedMethodCallSite textureInputExtensionSetCurrentInput() {
        return table.requireMethod("cubism.editor-model.texture-input-extension.set-current-input");
    }

    VerifiedMethodCallSite parameterControllableSourceAddExtension() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.add-extension");
    }

    VerifiedFieldHandle textureStateModelImage() {
        return table.requireStaticField("cubism.editor-model.texture-state.model-image");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return shared.appControllerInstance();
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return shared.modelSourceUpdateInstances();
    }

    VerifiedMethodCallSite partHandlerAddPartChild() {
        return table.requireMethod("cubism.editor-model.part-handler.add-part-child");
    }

    VerifiedMethodCallSite undoAddListener() {
        return shared.undoAddListener();
    }

    VerifiedMethodCallSite cachedImageParamDefault() {
        return table.requireMethod("cubism.editor-model.cached-image-param.default");
    }

    VerifiedFieldHandle cachedImageParamCompanion() {
        return table.requireStaticField("cubism.editor-model.cached-image-param.companion");
    }

    VerifiedMethodCallSite textureInputModelImageCachedImage() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.cached-image");
    }

    VerifiedMethodCallSite cachedImageTexture() {
        return table.requireMethod("cubism.editor-model.cached-image.texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTexture() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-texture");
    }

    VerifiedMethodCallSite artMeshSourceSetTextureState() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-texture-state");
    }

    VerifiedMethodCallSite undoExecuteUndo() {
        return shared.undoExecuteUndo();
    }

    VerifiedMethodCallSite modelSourceCanvas() {
        return table.requireMethod("cubism.editor-model.model-source.canvas");
    }

    VerifiedMethodCallSite imageCanvasWidth() {
        return table.requireMethod("cubism.editor-model.image-canvas.width");
    }

    VerifiedMethodCallSite imageCanvasHeight() {
        return table.requireMethod("cubism.editor-model.image-canvas.height");
    }

    VerifiedMethodCallSite textureManagerAllModelImages() {
        return activeConstructors().textureManagerAllModelImages();
    }

    VerifiedClassCheck modelImageClass() {
        return table.requireClassCheck("cubism.editor-model.model-image.class");
    }

    VerifiedMethodCallSite modelImageGuid() {
        return activeConstructors().modelImageGuid();
    }

    VerifiedMethodCallSite textureManagerModelImageGroups() {
        return table.requireMethod("cubism.editor-model.texture-manager.model-image-groups");
    }

    VerifiedMethodCallSite modelImageGroupGroupName() {
        return table.requireMethod("cubism.editor-model.model-image-group.group-name");
    }

    VerifiedFieldHandle imageColorTypeIntArgb() {
        return table.requireStaticField("cubism.editor-model.image-color-type.int-argb");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return shared.imageResourceImage();
    }

    VerifiedFieldHandle modelImageFilterEnvCompanion() {
        return table.requireStaticField("cubism.editor-model.model-image-filter-env.companion");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputImage() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.output-image");
    }

    VerifiedMethodCallSite modelImageFilterEnvOutputTransform() {
        return table.requireMethod("cubism.editor-model.model-image-filter-env.output-transform");
    }

    VerifiedMethodCallSite modelImageInputFilter() {
        return table.requireMethod("cubism.editor-model.model-image.input-filter");
    }

    VerifiedMethodCallSite filterValueId() {
        return table.requireMethod("cubism.editor-model.filter-value.id");
    }

    VerifiedMethodCallSite filterSetAddFilter() {
        return table.requireMethod("cubism.editor-model.filter-set.add-filter");
    }

    VerifiedMethodCallSite filterInstanceSetInput() {
        return table.requireMethod("cubism.editor-model.filter-instance.set-input");
    }

    VerifiedMethodCallSite filterSetConnectEnvOutput() {
        return table.requireMethod("cubism.editor-model.filter-set.connect-env-output");
    }

    VerifiedMethodCallSite filterSetVerify() {
        return table.requireMethod("cubism.editor-model.filter-set.verify");
    }

    VerifiedMethodCallSite textureAtlasUndoForceRedo() {
        return table.requireMethod("cubism.texture-atlas.undo.force-redo");
    }

    VerifiedMethodCallSite modelImageGroupModelImages() {
        return table.requireMethod("cubism.editor-model.model-image-group.model-images");
    }

    VerifiedMethodCallSite guidValue() {
        return shared.guidValue();
    }

    VerifiedClassCheck artPathSourceClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-source.class");
    }

    VerifiedMethodCallSite artPathSourceSetBrushGuid() {
        return activeConstructors().artPathSourceSetBrushGuid();
    }

    VerifiedMethodCallSite artPathLineAlgorithmValueOf() {
        return table.requireStaticMethod("cubism.editor-model.art-path-line-algorithm.value-of");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlgorithm() {
        return activeConstructors().artPathSourceSetLineAlgorithm();
    }

    VerifiedMethodCallSite artPathLineAlignmentValueOf() {
        return table.requireStaticMethod("cubism.editor-model.art-path-line-alignment.value-of");
    }

    VerifiedMethodCallSite artPathSourceSetLineAlignment() {
        return activeConstructors().artPathSourceSetLineAlignment();
    }

    VerifiedMethodCallSite artPathSourceDivNum() {
        return table.requireMethod("cubism.editor-model.art-path-source.div-num");
    }

    VerifiedMethodCallSite artPathSourceSetDivNum() {
        return activeConstructors().artPathSourceSetDivNum();
    }

    VerifiedMethodCallSite coordTypeCanvas() {
        return activeConstructors().coordTypeCanvasStatic();
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return shared.artMeshSourceGuid();
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return shared.artPathPointCurvePosition();
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return shared.splineCurvePointSetPoint();
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return shared.artPathPointSetWidth();
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return shared.artPathPointSetOpacity();
    }

    VerifiedMethodCallSite artPathPointColor() {
        return shared.artPathPointColor();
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

    VerifiedMethodCallSite artPathPointSetCorner() {
        return shared.artPathPointSetCorner();
    }

    VerifiedMethodCallSite cArrayListAdd() {
        return activeConstructors().cArrayListAdd();
    }

    VerifiedMethodCallSite artPathFormSetPositions() {
        return activeConstructors().artPathFormSetPositions();
    }

    VerifiedMethodCallSite artPathSourceSetClosed() {
        return activeConstructors().artPathSourceSetClosed();
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return shared.appControllerCurrentDocument();
    }

    VerifiedMethodCallSite modelingDocumentSelector() {
        return table.requireMethod("cubism.editor-model.modeling-document.selector");
    }

    VerifiedMethodCallSite parameterControllableSourceSelection() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.selection");
    }

    VerifiedMethodCallSite selectorReplaceSelected() {
        return table.requireMethod("cubism.editor-model.selector.replace-selected");
    }

    VerifiedMethodCallSite selectorSelected() {
        return table.requireMethod("cubism.editor-model.selector.selected");
    }

    VerifiedMethodCallSite parameterControllableSourceGuid() {
        return shared.parameterControllableSourceGuid();
    }

    VerifiedMethodCallSite updateManagerSetSelection() {
        return table.requireMethod("cubism.editor-model.update-manager.set-selection");
    }

    VerifiedMethodCallSite appControllerUpdateManager() {
        return activeConstructors().appControllerUpdateManager();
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

    VerifiedClassCheck editableMeshExtensionClass() {
        return activeConstructors().editableMeshExtensionClass();
    }

    VerifiedMethodCallSite editableMeshExtensionOwner() {
        return table.requireMethod("cubism.editor-model.editable-mesh-extension.owner");
    }

    VerifiedMethodCallSite editableMeshExtensionLocked() {
        return table.requireMethod("cubism.editor-model.editable-mesh-extension.locked");
    }

    VerifiedMethodCallSite editableMeshInitByIndices() {
        return activeConstructors().editableMeshInitByIndices();
    }

    VerifiedMethodCallSite editableMeshExtensionMesh() {
        return activeConstructors().editableMeshExtensionMesh();
    }

    VerifiedMethodCallSite artMeshFormSetPositions() {
        return activeConstructors().artMeshFormSetPositions();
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

    VerifiedMethodCallSite warpFormSetPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.set-positions");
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

    VerifiedMethodCallSite formSetGuid() {
        return table.requireMethod("cubism.editor-model.form.set-guid");
    }

    VerifiedMethodCallSite keyformGridSourceImportCubism21() {
        return table.requireMethod("cubism.editor-model.keyform-grid-source.import-cubism21");
    }

    VerifiedMethodCallSite parameterControllableSourceSetKeyformGridSource() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.set-keyform-grid-source");
    }

    VerifiedClassCheck warpSourceClass() {
        return shared.warpSourceClass();
    }

    VerifiedMethodCallSite parameterControllableSourceSetTargetDeformerGuid() {
        return activeConstructors().parameterControllableSourceSetTargetDeformerGuid();
    }

    VerifiedClassCheck rotationSourceClass() {
        return table.requireClassCheck("cubism.editor-model.rotation-source.class");
    }

    VerifiedMethodCallSite partSourceAddChild() {
        return activeConstructors().partSourceAddChild();
    }

    VerifiedMethodCallSite appControllerCommandDelete() {
        return table.requireMethod("cubism.editor-model.app-controller.command-delete");
    }

    VerifiedMethodCallSite appControllerCommandDeleteDeformerAndSetParam() {
        return table.requireMethod("cubism.editor-model.app-controller.command-delete-deformer-and-set-param");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return shared.modelSourceAllDeformers();
    }

    VerifiedMethodCallSite modelingDocumentModelSource() {
        return shared.modelingDocumentModelSource();
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return table.requireMethod("cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return shared.parameterControllableSourceLocalName();
    }

    VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return shared.parameterControllableSourceTargetDeformerSource();
    }

    VerifiedMethodCallSite partSourceParent() {
        return shared.partSourceParent();
    }

    VerifiedMethodCallSite parameterControllableSourceAllParentDeformers() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.all-parent-deformers");
    }

    VerifiedMethodCallSite partSourceHandler() {
        return table.requireMethod("cubism.editor-model.part-source.handler");
    }

    VerifiedClassCheck parameterControllableHandlerClass() {
        return activeConstructors().parameterControllableHandlerClass();
    }

    VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return shared.parameterControllableHandlerCreateUndoForAllEdit();
    }

    VerifiedMethodCallSite modelSourceHandler() {
        return table.requireMethod("cubism.editor-model.model-source.handler");
    }

    VerifiedMethodCallSite modelHandlerAddSourceUndo() {
        return table.requireMethod("cubism.editor-model.model-handler.add-source-undo");
    }

    VerifiedMethodCallSite undoAdd() {
        return shared.undoAdd();
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return shared.appControllerCompletePack();
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return shared.completePackRepaintCanvas();
    }

    VerifiedMethodCallSite parameterControllableSourceId() {
        return shared.parameterControllableSourceId();
    }

    VerifiedMethodCallSite idValue() {
        return shared.idValue();
    }

    VerifiedMethodCallSite artPathSourceKeyforms() {
        return activeConstructors().artPathSourceKeyforms();
    }

    VerifiedMethodCallSite partSourceKeyforms() {
        return activeConstructors().partSourceKeyforms();
    }

    VerifiedMethodCallSite glueSourceKeyforms() {
        return activeConstructors().glueSourceKeyforms();
    }

    VerifiedMethodCallSite artMeshSourceKeyforms() {
        return activeConstructors().artMeshSourceKeyforms();
    }

    VerifiedMethodCallSite warpSourceKeyforms() {
        return activeConstructors().warpSourceKeyforms();
    }

    VerifiedMethodCallSite rotationSourceKeyforms() {
        return activeConstructors().rotationSourceKeyforms();
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return shared.modelSourceAllArtMeshes();
    }

    VerifiedMethodCallSite modelSourceAllArtPaths() {
        return shared.modelSourceAllArtPaths();
    }

    VerifiedMethodCallSite modelSourceAllGlues() {
        return shared.modelSourceAllGlues();
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return shared.completePackUpdatePartPalette();
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return shared.completePackUpdateDeformerPalette();
    }

    VerifiedMethodCallSite partSourceSetId() {
        return table.requireMethod("cubism.editor-model.part-source.set-id");
    }

    VerifiedMethodCallSite drawableSourceSetId() {
        return activeConstructors().drawableSourceSetId();
    }

    VerifiedMethodCallSite deformerSourceSetId() {
        return activeConstructors().deformerSourceSetId();
    }

    VerifiedMethodCallSite glueSourceSetId() {
        return activeConstructors().glueSourceSetId();
    }

    VerifiedMethodCallSite keyformsSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.art-path-source.keyforms" -> artPathSourceKeyforms();
            case "cubism.editor-model.part-source.keyforms" -> partSourceKeyforms();
            case "cubism.editor-model.glue-source.keyforms" -> glueSourceKeyforms();
            case "cubism.editor-model.art-mesh-source.keyforms" -> artMeshSourceKeyforms();
            case "cubism.editor-model.warp-source.keyforms" -> warpSourceKeyforms();
            case "cubism.editor-model.rotation-source.keyforms" -> rotationSourceKeyforms();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported keyforms alias: " + alias,
                        null);
        };
    }

    VerifiedMethodCallSite registeredSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.model-source.parts" -> modelSourceParts();
            case "cubism.editor-model.model-source.all-art-meshes" -> modelSourceAllArtMeshes();
            case "cubism.editor-model.model-source.all-art-paths" -> modelSourceAllArtPaths();
            case "cubism.editor-model.model-source.all-deformers" -> modelSourceAllDeformers();
            case "cubism.editor-model.model-source.all-glues" -> modelSourceAllGlues();
            case "cubism.editor-model.part-source.children" -> partSourceChildren();
            case "cubism.editor-model.texture-manager.model-image-groups" -> textureManagerModelImageGroups();
            case "cubism.editor-model.model-image-group.model-images" -> modelImageGroupModelImages();
            default -> throw resolutionError(alias, "Unsupported registered collection alias: " + alias);
        };
    }

    VerifiedMethodCallSite paletteSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.complete-pack.update-part-palette" -> completePackUpdatePartPalette();
            case "cubism.editor-model.complete-pack.update-deformer-palette" -> completePackUpdateDeformerPalette();
            default -> throw resolutionError(alias, "Unsupported palette refresh alias: " + alias);
        };
    }

    VerifiedMethodCallSite idSetterSite(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.part-source.set-id" -> partSourceSetId();
            case "cubism.editor-model.drawable-source.set-id" -> drawableSourceSetId();
            case "cubism.editor-model.deformer-source.set-id" -> deformerSourceSetId();
            case "cubism.editor-model.glue-source.set-id" -> glueSourceSetId();
            default -> throw resolutionError(alias, "Unsupported object ID setter alias: " + alias);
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
                    EditorObjectHierarchyEditCallSites.class.getName(),
                    EditorObjectHierarchyEditCallSites.class.getName() + " has been closed.");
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
