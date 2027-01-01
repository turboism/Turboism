package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.bridge.NativeDeformerReparentBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.history.HierarchyRelationCapture;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess.CreatedSource;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess.RenameTarget;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.model.WarpDeformerPrimitives;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Object creation and reparenting helpers for {@link EditorObjectHierarchyEditAccess}. */
abstract class EditorObjectCreationSupport extends EditorObjectHierarchyLowLevelSupport {

    Object findModelImageGroupByName(final Object textureManager, final String groupName) {
        for (Object group :
                iterable(handles().textureManagerModelImageGroups().invoke(textureManager), "Model image groups")) {
            if (!handles().modelImageGroupClass().isInstance(group)) {
                continue;
            }
            final Object name = handles().modelImageGroupGroupName().invoke(group);
            if (groupName.equals(name)) {
                return group;
            }
        }
        return null;
    }

    String guidValue(final Object guid, final String label) {
        final Object raw = handles().guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw unavailable("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    int iterableSize(final Object rawCollection, final String label) {
        int count = 0;
        for (Object ignored : iterable(rawCollection, label)) {
            count++;
        }
        return count;
    }

    /**
     * Create art path source.
     *
     * @param parentIsDeformer the parent is deformer
     * @param identity the identity
     * @param requestedName the requested name
     * @param geometry the geometry
     * @param index the index
     * @param parentSource the parent source
     * @param modelSource the model source
     * @param model the model
     * @return the created art path source
     */
    public CreatedSource createArtPathSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final ArtPathGeometry geometry) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createArtPathSource(
                            identity,
                            modelSource,
                            model,
                            requestedName,
                            parentSource,
                            parentIsDeformer,
                            index,
                            geometry));
        }
        final String name = requireName(requestedName);
        final ArtPathGeometry checkedGeometry = Objects.requireNonNull(geometry, "geometry");
        requireArtPathCreateAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Object attachmentParent;
        if (parentSource == null && !parentIsDeformer && EditorReviewedGeneration.admits(resolver)) {
            attachmentParent = handles().modelSourceRootPart().invoke(modelSource);
            if (!handles().partSourceClass().isInstance(attachmentParent)) {
                throw unavailable("Editor root Part is unavailable.");
            }
        } else {
            attachmentParent = parentSource;
        }
        final Object created = handles().constructors().newArtPathSourceCreate().construct(modelSource);
        if (!handles().artPathSourceClass().isInstance(created)) {
            throw unavailable("Editor ArtPath source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "ArtPath", name);
        setObjectId(created, "ArtPath", id);
        handles().parameterControllableSourceSetLocalName().invoke(created, name);
        initializeArtPath(created, checkedGeometry, modelSource);
        if (checkedGeometry.divNum().isPresent()) {
            final int expected = checkedGeometry.divNum().orElseThrow();
            final Object rawDivNum = handles().artPathSourceDivNum().invoke(created);
            if (!(rawDivNum instanceof Integer actual) || actual != expected) {
                throw new IllegalStateException(
                        "Editor ArtPath divNum did not apply: expected " + expected + ", got " + rawDivNum);
            }
        }
        writeCreatedSourceThroughCoordinator(
                modelSource,
                created,
                id,
                name,
                attachmentParent,
                index,
                "Turboism: Create ArtPath",
                "cubism.editor-model.complete-pack.update-part-palette",
                "ArtPath creation",
                parentIsDeformer,
                "cubism.art-path.create",
                "art-path",
                "cubism.editor-model.model-source.all-art-paths",
                "Create ArtPath " + name,
                "ART_PATH",
                "artPath");
        return new CreatedSource(id, created);
    }

    void initializeArtPath(final Object source, final ArtPathGeometry geometry, final Object modelSource) {
        if (geometry.brushGuid().isPresent()) {
            final Object brushGuid = handles()
                    .constructors()
                    .newArtPathBrushGuidCreate()
                    .construct(geometry.brushGuid().orElseThrow());
            handles().artPathSourceSetBrushGuid().invoke(source, brushGuid);
        }
        if (geometry.curveType().isPresent()) {
            final String requestedCurve = geometry.curveType().orElseThrow().trim();
            final Object algorithm;
            try {
                algorithm = handles()
                        .artPathLineAlgorithmValueOf()
                        .invokeStatic(requestedCurve.toUpperCase(java.util.Locale.ROOT));
            } catch (RuntimeException exception) {
                throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requestedCurve);
            }
            handles().artPathSourceSetLineAlgorithm().invoke(source, algorithm);
        }
        if (geometry.lineAlignment().isPresent()) {
            final Object nativeAlignment = handles()
                    .artPathLineAlignmentValueOf()
                    .invokeStatic(geometry.lineAlignment().orElseThrow().name());
            handles().artPathSourceSetLineAlignment().invoke(source, nativeAlignment);
        }
        if (geometry.divNum().isPresent()) {
            handles().artPathSourceSetDivNum().invoke(source, geometry.divNum().orElseThrow());
        }
        final Object form = handles()
                .constructors()
                .newArtPathFormCreate()
                .construct(source, null, handles().coordTypeCanvas().invokeStatic());
        final Object drawableGuid = handles().artMeshSourceGuid().invoke(source);
        final Object nativePoints =
                handles().constructors().newCArrayListCreate().construct();
        for (ArtPathPoint point : geometry.controlPoints()) {
            final Object nativePoint =
                    handles().constructors().newArtPathPointCreate().construct(drawableGuid);
            final Object curvePos = handles().artPathPointCurvePosition().invoke(nativePoint);
            final Object vec = handles()
                    .constructors()
                    .newVectorCreate()
                    .construct(
                            Float.valueOf(point.position().x()),
                            Float.valueOf(point.position().y()));
            handles().splineCurvePointSetPoint().invoke(curvePos, vec);
            handles().artPathPointSetWidth().invoke(nativePoint, Float.valueOf(point.width()));
            handles().artPathPointSetOpacity().invoke(nativePoint, Float.valueOf(point.opacity()));
            final Object color = handles().artPathPointColor().invoke(nativePoint);
            handles()
                    .floatColorSetRed()
                    .invoke(color, Float.valueOf(point.color().red()));
            handles()
                    .floatColorSetGreen()
                    .invoke(color, Float.valueOf(point.color().green()));
            handles()
                    .floatColorSetBlue()
                    .invoke(color, Float.valueOf(point.color().blue()));
            handles()
                    .floatColorSetAlpha()
                    .invoke(color, Float.valueOf(point.color().alpha()));
            handles().artPathPointSetCorner().invoke(nativePoint, Boolean.valueOf(point.corner()));
            handles().cArrayListAdd().invoke(nativePoints, nativePoint);
        }
        handles().artPathFormSetPositions().invoke(form, nativePoints);
        handles().artPathSourceSetClosed().invoke(source, Boolean.valueOf(geometry.closed()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.art-path-source.keyforms");
    }

    /**
     * Sources.
     *
     * @param identity the identity
     * @param model the model
     * @param sources the sources
     */
    public void selectArtMeshSources(final String identity, final Object model, final List<Object> sources) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism hierarchy edit", () -> {
                selectArtMeshSources(identity, model, sources);
                return null;
            });
            return;
        }
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object document = handles().appControllerCurrentDocument().invoke(app);
        if (EditorReviewedGeneration.admits(resolver)) {
            if (!resolver.authorizesFeature(
                    EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                    EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                    EditorObjectHierarchyEditSelectorContract.ART_MESH_SELECT_5302_ALIASES)) {
                throw unavailable("Editor ArtMesh selector is unavailable.");
            }
            final Object selector = handles().modelingDocumentSelector().invoke(document);
            final List<Object> selections = sources.stream()
                    .map(source ->
                            handles().parameterControllableSourceSelection().invoke(source))
                    .toList();
            handles().selectorReplaceSelected().invoke(selector, selections, Integer.valueOf(-1));
            if (!selections.equals(handles().selectorSelected().invoke(selector))) {
                throw new IllegalStateException("Cubism did not select the requested ArtMeshes in its editor.");
            }
        }
        final List<Object> guids = sources.stream()
                .map(source -> handles().parameterControllableSourceGuid().invoke(source))
                .toList();
        // The first boolean publishes native selector notifications; it is not append.
        handles()
                .updateManagerSetSelection()
                .invoke(
                        handles().appControllerUpdateManager().invoke(app),
                        document,
                        guids,
                        Boolean.TRUE,
                        Boolean.TRUE);
    }

    void initializePart(final Object source, final Object modelSource) {
        final Object form = handles().constructors().newPartFormCreate().construct(source, null);
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.part-source.keyforms");
    }

    Object initializeArtMesh(
            final Object source,
            final ArtMeshGeometry geometry,
            final List<Point2> defaultPositions,
            final Object modelSource) {
        final float[] positions = flatten(geometry.positions());
        final float[] uvs = flatten(geometry.uvs());
        final int[] indices =
                geometry.triangleIndices().stream().mapToInt(Integer::intValue).toArray();
        handles().artMeshSourceSetPositions().invoke(source, positions);
        handles().artMeshSourceSetUvs().invoke(source, uvs);
        handles().artMeshSourceSetIndices().invoke(source, indices);
        if (EditorReviewedGeneration.admits(resolver)) {
            // The source plane can differ from the folded neutral form. Mesh editing
            // requires the original source topology, not its projected keyform.
            final Object extension =
                    handles().constructors().newEditableMeshExtensionCreate().construct(source);
            if (!handles().editableMeshExtensionClass().isInstance(extension)
                    || handles().editableMeshExtensionOwner().invoke(extension) != source
                    || !Boolean.FALSE.equals(
                            handles().editableMeshExtensionLocked().invoke(extension))) {
                throw unavailable("Editor editable mesh extension construction is invalid.");
            }
            handles()
                    .editableMeshInitByIndices()
                    .invoke(
                            handles().editableMeshExtensionMesh().invoke(extension),
                            positions.clone(),
                            indices.clone(),
                            handles().coordTypeCanvas().invokeStatic());
            handles().parameterControllableSourceAddExtension().invoke(source, extension, Integer.valueOf(-1));
        }
        final Object form = handles()
                .constructors()
                .newArtMeshFormCreate()
                .construct(source, null, handles().coordTypeCanvas().invokeStatic());
        handles().artMeshFormSetPositions().invoke(form, flatten(defaultPositions));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.art-mesh-source.keyforms");
        return form;
    }

    void initializeWarp(final Object source, final Object modelSource, final WarpGrid grid) {
        handles().warpSourceSetRow().invoke(source, Integer.valueOf(grid.rows()));
        handles().warpSourceSetCol().invoke(source, Integer.valueOf(grid.columns()));
        handles().warpSourceSetQuadTransform().invoke(source, Boolean.valueOf(grid.quadTransform()));
        NativeWarpBezierBridge.attachDefaultBezierExtensions(source, grid.columns(), grid.rows());
        final Object form = handles()
                .constructors()
                .newWarpFormCreate()
                .construct(source, null, handles().coordTypeCanvas().invokeStatic());
        handles().warpFormSetPositions().invoke(form, flatten(grid.controlPoints()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.warp-source.keyforms");
    }

    void initializeRotation(final Object source, final Object modelSource, final RotationDeformerForm requestedForm) {
        final RotationDeformerForm checkedForm = Objects.requireNonNull(requestedForm, "form");
        final Object form = handles()
                .constructors()
                .newRotationFormCreate()
                .construct(source, null, handles().coordTypeCanvas().invokeStatic());
        handles().rotationFormSetAngle().invoke(form, Float.valueOf(checkedForm.angle()));
        handles().rotationFormSetOriginX().invoke(form, Float.valueOf(checkedForm.originX()));
        handles().rotationFormSetOriginY().invoke(form, Float.valueOf(checkedForm.originY()));
        handles().rotationFormSetScale().invoke(form, Float.valueOf(checkedForm.scale()));
        handles().rotationFormSetReflectX().invoke(form, Boolean.valueOf(checkedForm.reflectedX()));
        handles().rotationFormSetReflectY().invoke(form, Boolean.valueOf(checkedForm.reflectedY()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.rotation-source.keyforms");
    }

    @Override
    void initializeKeyformSource(
            final Object source, final Object form, final Object modelSource, final String keyformsAlias) {
        final Object formGuid = handles().constructors().newFormGuidCreate().construct();
        handles().formSetGuid().invoke(form, formGuid);
        final Object keyforms = EditorObjectCallSiteRouting.keyformsSite(handles(), keyformsAlias)
                .invoke(source);
        handles().cArrayListAdd().invoke(keyforms, form);
        final Object keyformGrid =
                handles().constructors().newKeyformGridSourceCreate().construct(source);
        handles()
                .keyformGridSourceImportCubism21()
                .invoke(keyformGrid, modelSource, List.of(), List.of(formGuid), null);
        handles().parameterControllableSourceSetKeyformGridSource().invoke(source, keyformGrid);
    }

    /**
     * Create warp source.
     *
     * @param requestedName the requested name
     * @param index the index
     * @param parentSource the parent source
     * @param requestedGrid the requested grid
     * @param modelSource the model source
     * @param model the model
     * @param parentIsDeformer the parent is deformer
     * @param identity the identity
     * @return the created warp source
     */
    public CreatedSource createWarpSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final WarpGrid requestedGrid) {
        return createWarpSource(
                identity,
                modelSource,
                model,
                requestedName,
                parentSource,
                parentIsDeformer,
                index,
                requestedGrid,
                null);
    }

    /**
     * Create warp source.
     *
     * @param requestedName the requested name
     * @param index the index
     * @param parentSource the parent source
     * @param requestedGrid the requested grid
     * @param modelSource the model source
     * @param model the model
     * @param parentIsDeformer the parent is deformer
     * @param identity the identity
     * @param targetDeformerSource the target deformer source
     * @return the created warp source
     */
    public CreatedSource createWarpSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final WarpGrid requestedGrid,
            final Object targetDeformerSource) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createWarpSource(
                            identity,
                            modelSource,
                            model,
                            requestedName,
                            parentSource,
                            parentIsDeformer,
                            index,
                            requestedGrid,
                            targetDeformerSource));
        }
        final WarpGrid grid = requireGrid(requestedGrid);
        final String name = requireName(requestedName);
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Object created = handles().constructors().newWarpSourceCreate().construct(modelSource);
        if (!handles().warpSourceClass().isInstance(created)) {
            throw unavailable("Editor Warp Deformer source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "WarpDeformer", name);
        setObjectId(created, "Deformer", id);
        handles().parameterControllableSourceSetLocalName().invoke(created, name);
        initializeWarp(created, modelSource, grid);
        final Object effectiveTargetDeformer =
                targetDeformerSource != null ? targetDeformerSource : (parentIsDeformer ? parentSource : null);
        final Object targetDeformerGuid = effectiveTargetDeformer != null
                ? handles().parameterControllableSourceGuid().invoke(effectiveTargetDeformer)
                : null;
        final boolean nativeReparent = targetDeformerGuid != null
                && NativeDeformerReparentBridge.isAvailable(model, created, targetDeformerGuid);
        final Object attachmentParent;
        if ((nativeReparent && parentIsDeformer)
                || (parentSource == null && !parentIsDeformer && EditorReviewedGeneration.admits(resolver))) {
            attachmentParent = WarpDeformerPrimitives.resolveAttachmentPart(
                    null,
                    null,
                    () -> handles().modelSourceRootPart().invoke(modelSource),
                    candidate -> handles().partSourceClass().isInstance(candidate),
                    () -> unavailable("Editor root Part is unavailable."));
        } else {
            attachmentParent = parentSource;
        }
        if (targetDeformerSource != null && !nativeReparent) {
            handles().parameterControllableSourceSetTargetDeformerGuid().invoke(created, targetDeformerGuid);
        }
        writeCreatedSourceThroughCoordinator(
                model,
                modelSource,
                created,
                id,
                name,
                attachmentParent,
                index,
                CREATE_WARP_ACTION,
                "cubism.editor-model.complete-pack.update-deformer-palette",
                "Warp Deformer creation",
                parentIsDeformer && !nativeReparent,
                nativeReparent ? targetDeformerGuid : null,
                "cubism.warp-deformer.create",
                "warp-deformer",
                "cubism.editor-model.model-source.all-deformers",
                "Create Warp Deformer " + name,
                "EDITOR_OBJECT",
                "deformer");
        return new CreatedSource(id, created);
    }

    /**
     * Create rotation source.
     *
     * @param requestedForm the requested form
     * @param identity the identity
     * @param requestedName the requested name
     * @param index the index
     * @param parentSource the parent source
     * @param modelSource the model source
     * @param model the model
     * @param parentIsDeformer the parent is deformer
     * @return the created rotation source
     */
    public CreatedSource createRotationSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final RotationDeformerForm requestedForm) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createRotationSource(
                            identity,
                            modelSource,
                            model,
                            requestedName,
                            parentSource,
                            parentIsDeformer,
                            index,
                            requestedForm));
        }
        final RotationDeformerForm form = Objects.requireNonNull(requestedForm, "form");
        final String name = requireName(requestedName);
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Object created =
                handles().constructors().newRotationSourceCreate().construct(modelSource);
        if (!handles().rotationSourceClass().isInstance(created)) {
            throw unavailable("Editor Rotation Deformer source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "RotationDeformer", name);
        setObjectId(created, "Deformer", id);
        handles().parameterControllableSourceSetLocalName().invoke(created, name);
        initializeRotation(created, modelSource, form);
        final Object targetDeformerGuid = parentIsDeformer && parentSource != null
                ? handles().parameterControllableSourceGuid().invoke(parentSource)
                : null;
        final boolean nativeReparent = targetDeformerGuid != null
                && NativeDeformerReparentBridge.isAvailable(model, created, targetDeformerGuid);
        final Object attachmentParent;
        if (nativeReparent
                || (parentSource == null && !parentIsDeformer && EditorReviewedGeneration.admits(resolver))) {
            attachmentParent = WarpDeformerPrimitives.resolveAttachmentPart(
                    null,
                    null,
                    () -> handles().modelSourceRootPart().invoke(modelSource),
                    candidate -> handles().partSourceClass().isInstance(candidate),
                    () -> unavailable("Editor root Part is unavailable."));
        } else {
            attachmentParent = parentSource;
        }
        writeCreatedSourceThroughCoordinator(
                model,
                modelSource,
                created,
                id,
                name,
                attachmentParent,
                index,
                CREATE_ROTATION_ACTION,
                "cubism.editor-model.complete-pack.update-deformer-palette",
                "Rotation Deformer creation",
                parentIsDeformer && !nativeReparent,
                nativeReparent ? targetDeformerGuid : null,
                "cubism.rotation-deformer.create",
                "rotation-deformer",
                "cubism.editor-model.model-source.all-deformers",
                "Create Rotation Deformer " + name,
                "EDITOR_OBJECT",
                "deformer");
        return new CreatedSource(id, created);
    }

    @Override
    void attachToParent(
            final Object nodeSource, final Object parentSource, final boolean parentIsDeformer, final int index) {
        if (parentSource == null) return;
        if (parentIsDeformer) {
            final Object parentGuid =
                    handles().parameterControllableSourceGuid().invoke(parentSource);
            handles().parameterControllableSourceSetTargetDeformerGuid().invoke(nodeSource, parentGuid);
            return;
        }
        handles().partSourceAddChild().invoke(parentSource, nodeSource, Integer.valueOf(index));
    }

    // ------------------------------------------------------------------
    // delete — NATIVE path: selection + native DELETE command
    // ------------------------------------------------------------------

    /**
     * Remove.
     *
     * @param modelSource the model source
     * @param model the model
     * @param kindLabel the kind label
     * @param nodeSource the node source
     * @param identity the identity
     */
    public void remove(
            final String identity,
            final Object modelSource,
            final Object model,
            final Object nodeSource,
            final String kindLabel) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism hierarchy edit", () -> {
                remove(identity, modelSource, model, nodeSource, kindLabel);
                return null;
            });
            return;
        }
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        // command_delete owns the native Undo scope, source removal and refresh.
        // Surrounding it with write() nests edits and makes Cubism reject deletion.
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object document = handles().appControllerCurrentDocument().invoke(app);
        if (EditorReviewedGeneration.admits(resolver)) {
            // Native DELETE reads the document selector, not the update-manager notification.
            selectArtMeshSources(identity, model, List.of(nodeSource));
        } else {
            final Object guid = handles().parameterControllableSourceGuid().invoke(nodeSource);
            final Object updateManager = handles().appControllerUpdateManager().invoke(app);
            handles()
                    .updateManagerSetSelection()
                    .invoke(updateManager, document, List.of(guid), Boolean.FALSE, Boolean.TRUE);
        }
        handles().appControllerCommandDelete().invoke(app);
    }

    /**
     * Executes the exact native apply-to-children command after selecting the target deformer.
     * Child semantics remain owned by Cubism; this path deliberately avoids generic DELETE,
     * Undo, and refresh/dirty envelopes used by ordinary hierarchy edits.
     *
     * @param nodeSource the node source
     * @param currentDeformerCheck the current deformer check
     * @param model the model
     * @param modelSource the model source
     * @param identity the identity
     */
    public void applyToChildren(
            final String identity,
            final Object modelSource,
            final Object model,
            final Object nodeSource,
            final Runnable currentDeformerCheck) {
        final Runnable checkedCurrentDeformer = Objects.requireNonNull(currentDeformerCheck, "currentDeformerCheck");
        requireApplyToChildrenAuthorized();
        currentGuard.requireCurrent(identity, model);
        final Object app = handles().appControllerInstance().invokeStatic();
        final Object document = handles().appControllerCurrentDocument().invoke(app);
        final Object guid = handles().parameterControllableSourceGuid().invoke(nodeSource);
        final String targetGuidValue =
                requireValidGuidValue(handles().guidValue().invoke(guid), "Target Deformer");
        final Object updateManager = handles().appControllerUpdateManager().invoke(app);
        handles()
                .updateManagerSetSelection()
                .invoke(updateManager, document, List.of(guid), Boolean.FALSE, Boolean.TRUE);
        // sendEvent=true may synchronously re-enter the host; re-run the caller's exact source and
        // identity guard before using the one-shot native command.
        checkedCurrentDeformer.run();
        final Object currentApp =
                requireCurrentApplyToChildrenState(identity, document, modelSource, model, nodeSource, targetGuidValue);
        handles().appControllerCommandDeleteDeformerAndSetParam().invoke(currentApp);
        requireRemovedByGuid(modelSource, targetGuidValue);
    }

    void requireRemovedByGuid(final Object modelSource, final String targetGuidValue) {
        for (Object candidate : iterable(
                handles().modelSourceAllDeformers().invoke(modelSource), "Editor Deformer source collection")) {
            final Object guid = handles().parameterControllableSourceGuid().invoke(candidate);
            final String candidateGuidValue =
                    requireValidGuidValue(handles().guidValue().invoke(guid), "Deformer");
            if (targetGuidValue.equals(candidateGuidValue)) {
                throw new IllegalStateException(
                        "Cubism did not apply the deformer to child elements; target GUID still present after native command.");
            }
        }
    }

    Object requireCurrentApplyToChildrenState(
            final String identity,
            final Object expectedDocument,
            final Object expectedModelSource,
            final Object expectedModel,
            final Object expectedNodeSource,
            final String targetGuidValue) {
        final Object currentApp = handles().appControllerInstance().invokeStatic();
        final Object currentDocument = handles().appControllerCurrentDocument().invoke(currentApp);
        if (currentDocument != expectedDocument) {
            throw new IllegalStateException("Cubism active document changed during apply-to-children selection.");
        }
        final Object currentModelSource =
                handles().modelingDocumentModelSource().invoke(currentDocument);
        if (currentModelSource != expectedModelSource) {
            throw new IllegalStateException("Cubism active model source changed during apply-to-children selection.");
        }
        final Object currentModel = handles().modelSourceCurrentInstance().invoke(currentModelSource);
        if (currentModel != expectedModel) {
            throw new IllegalStateException("Cubism active model changed during apply-to-children selection.");
        }
        currentGuard.requireCurrent(identity, expectedModel);
        requireCurrentDeformerInstance(expectedModelSource, expectedNodeSource, targetGuidValue);
        return currentApp;
    }

    void requireCurrentDeformerInstance(
            final Object modelSource, final Object nodeSource, final String targetGuidValue) {
        boolean targetInstancePresent = false;
        int matchingGuidCount = 0;
        for (Object candidate : iterable(
                handles().modelSourceAllDeformers().invoke(modelSource), "Editor Deformer source collection")) {
            final Object guid = handles().parameterControllableSourceGuid().invoke(candidate);
            final String candidateGuidValue =
                    requireValidGuidValue(handles().guidValue().invoke(guid), "Deformer");
            if (targetGuidValue.equals(candidateGuidValue)) {
                matchingGuidCount++;
                targetInstancePresent |= candidate == nodeSource;
            }
        }
        if (!targetInstancePresent || matchingGuidCount != 1) {
            throw new IllegalStateException(
                    "The selected Deformer instance or GUID changed during apply-to-children selection.");
        }
    }

    // ------------------------------------------------------------------
    // rename — set-local-name on the shared base class
    // ------------------------------------------------------------------

    /**
     * Set name.
     *
     * @param requestedName the requested name
     * @param modelSource the model source
     * @param model the model
     * @param kindLabel the kind label
     * @param nodeSource the node source
     * @param identity the identity
     */
    public void setName(
            final String identity,
            final Object modelSource,
            final Object model,
            final Object nodeSource,
            final String requestedName,
            final String kindLabel) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism hierarchy edit", () -> {
                setName(identity, modelSource, model, nodeSource, requestedName, kindLabel);
                return null;
            });
            return;
        }
        final String name = requireName(requestedName);
        requireRenameAuthorized();
        currentGuard.requireCurrent(identity, model);
        if (name.equals(localName(nodeSource, kindLabel))) return;
        write(
                "cubism.editor-model.complete-pack.update-part-palette",
                kindLabel,
                modelSource,
                nodeSource,
                SET_NAME_ACTION + kindLabel,
                () -> handles().parameterControllableSourceSetLocalName().invoke(nodeSource, name),
                () -> name.equals(localName(nodeSource, kindLabel)));
    }

    /**
     * Renames many objects as one Editor edit.
     *
     * <p>Renaming one object at a time pays a full native edit envelope and a palette refresh per
     * object, so a batch of hundreds is dominated by refresh work rather than by the renames. This
     * path admits one Undo snapshot per changed object inside one edit session and registers a
     * single refresh listener, so the host still groups the whole batch into one Undo step.</p>
     *
     * <p>Every rename is conditional on the expected name. A mismatch refuses the whole batch
     * before any mutation, so a model edited after the caller's preview never receives a name the
     * operator did not see.</p>
     *
     * @param identity the current model binding identity
     * @param modelSource the model source the objects belong to
     * @param model the model instance the objects belong to
     * @param renames the object source and its expected and replacement names, in order
     * @param kindLabel the object kind used in the Undo label and diagnostics
     * @return how many objects were renamed; zero when every name already matched
     * @throws IllegalStateException when an expected name no longer matches
     */
    public int renameAll(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<RenameTarget> renames,
            final String kindLabel) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit", () -> renameAll(identity, modelSource, model, renames, kindLabel));
        }
        final List<RenameTarget> batch = List.copyOf(Objects.requireNonNull(renames, "renames"));
        if (batch.isEmpty()) return 0;
        requireRenameAuthorized();
        currentGuard.requireCurrent(identity, model);

        final ArrayList<RenameTarget> pending = new ArrayList<>(batch.size());
        for (RenameTarget target : batch) {
            final String actual = localName(target.source(), kindLabel);
            if (!actual.equals(target.expectedName())) {
                throw new IllegalStateException(
                        "Editor " + kindLabel + " name changed since the preview: " + target.id());
            }
            if (!target.replacementName().equals(actual)) pending.add(target);
        }
        if (pending.isEmpty()) return 0;

        final ArrayList<Object> undoSources = new ArrayList<>(pending.size());
        for (RenameTarget target : pending) undoSources.add(target.source());
        writeBatch(
                "cubism.editor-model.complete-pack.update-part-palette",
                kindLabel,
                modelSource,
                undoSources,
                SET_NAME_ACTION + kindLabel + " Batch",
                () -> {
                    for (RenameTarget target : pending) {
                        handles()
                                .parameterControllableSourceSetLocalName()
                                .invoke(target.source(), target.replacementName());
                    }
                },
                () -> {
                    for (RenameTarget target : pending) {
                        if (!target.replacementName().equals(localName(target.source(), kindLabel))) {
                            return false;
                        }
                    }
                    return true;
                });
        return pending.size();
    }

    // ------------------------------------------------------------------
    // reparent — native addChild (Part parent) or native target-deformer relation
    // ------------------------------------------------------------------

    /**
     * Set parent.
     *
     * @param kindLabel the kind label
     * @param nodeSource the node source
     * @param identity the identity
     * @param index the index
     * @param parentSource the parent source
     * @param modelSource the model source
     * @param model the model
     * @param parentIsDeformer the parent is deformer
     */
    public void setParent(
            final String identity,
            final Object modelSource,
            final Object model,
            final Object nodeSource,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final String kindLabel) {
        if (!EditorHostThread.isCurrent()) {
            EditorHostThread.dispatch("Cubism hierarchy edit", () -> {
                setParent(identity, modelSource, model, nodeSource, parentSource, parentIsDeformer, index, kindLabel);
                return null;
            });
            return;
        }
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        // Reparenting changes ancestor deformer/Part state that updateInterpolatedForms(false)
        // does not inspect; invalidate the incremental setup window so native setupFormStructure runs.
        dev.turboism.adapter.cubism.optimization.extendedinterpolation.ExtendedInterpolationSetupBridge
                .invalidateNativeEditIntent();
        rejectCycle(nodeSource, parentSource, parentIsDeformer);
        if (!relationCaptureAvailable()) {
            writeLegacyParent(model, modelSource, nodeSource, parentSource, parentIsDeformer, index, kindLabel);
            if (!parentIsDeformer) {
                scheduleExpandTargetPartInPalette(nodeSource, parentSource);
            }
            return;
        }
        final EditorAuthoringTransactionCoordinator.Binding binding =
                Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final var prepared = HierarchyRelationCapture.prepare(
                resolver,
                binding,
                authoringBinding,
                modelSource,
                nodeSource,
                parentSource,
                parentIsDeformer,
                index,
                kindLabel);
        if (prepared.isEmpty()) {
            writeLegacyParent(model, modelSource, nodeSource, parentSource, parentIsDeformer, index, kindLabel);
            if (!parentIsDeformer) {
                scheduleExpandTargetPartInPalette(nodeSource, parentSource);
            }
            return;
        }
        final var plan = prepared.orElseThrow();
        switch (plan.decision()) {
            case NO_CHANGE -> {
                return;
            }
            case REORDER -> {
                writeLegacyParent(model, modelSource, nodeSource, parentSource, parentIsDeformer, index, kindLabel);
                if (!parentIsDeformer) {
                    scheduleExpandTargetPartInPalette(nodeSource, parentSource);
                }
                return;
            }
            case CAPTURE -> {
                final Object parentGuid = parentIsDeformer
                        ? handles().parameterControllableSourceGuid().invoke(parentSource)
                        : null;
                final boolean reparentsNatively =
                        parentIsDeformer && NativeDeformerReparentBridge.isAvailable(model, nodeSource, parentGuid);
                final boolean attachesNatively = plan.attachesThroughPartHandler() || reparentsNatively;
                authoringCoordinator.mutate(
                        binding,
                        plan.contribution(
                                (edit, transactionLabel) -> {
                                    if (reparentsNatively) {
                                        handles().modelSourceUpdateInstances().invoke(modelSource);
                                        NativeDeformerReparentBridge.reparentPreservingWorldSpace(
                                                model, nodeSource, parentGuid, edit);
                                    } else {
                                        admitRelationUndo(
                                                edit, modelSource, nodeSource, plan, transactionLabel, kindLabel);
                                    }
                                },
                                attachesNatively ? () -> {} : plan.nativeMutation()));
                if (!parentIsDeformer) {
                    scheduleExpandTargetPartInPalette(nodeSource, parentSource);
                }
            }
        }
    }

    /** Expands the destination Part in the Parts palette on EDT after reparenting commits. */
    void scheduleExpandTargetPartInPalette(final Object nodeSource, final Object parentSource) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        EdtDispatch.postDeferred("editor-object-creation-support", () -> {
            try {
                final List<Object> guids = new java.util.ArrayList<>(2);
                final Object childGuid =
                        handles().parameterControllableSourceGuid().invoke(nodeSource);
                if (childGuid != null) {
                    guids.add(childGuid);
                }
                final Object partGuid =
                        handles().parameterControllableSourceGuid().invoke(parentSource);
                if (partGuid != null) {
                    guids.add(partGuid);
                }
                if (guids.isEmpty()) {
                    return;
                }
                final Object app = handles().appControllerInstance().invokeStatic();
                final Object updateManager =
                        handles().appControllerUpdateManager().invoke(app);
                if (updateManager == null) {
                    return;
                }
                HostHandleBinder.invokeMethod(
                        HostHandleBinder.publicMethod(
                                updateManager.getClass(), EXPAND_PARTS_PALETTE_METHOD, List.class),
                        updateManager,
                        guids);
            } catch (final ReflectiveOperationException | RuntimeException ignored) {
                // Best-effort UI expansion; never fail a completed hierarchy mutation.
            }
        });
    }

    Object findModelImageByGuid(final Object textureManager, final String targetGuid) {
        for (Object image : iterable(handles().textureManagerAllModelImages().invoke(textureManager), "Model images")) {
            if (!handles().modelImageClass().isInstance(image)) {
                continue;
            }
            final Object guid = handles().modelImageGuid().invoke(image);
            if (guid != null && targetGuid.equals(guidValue(guid, "model image"))) {
                return image;
            }
        }
        return null;
    }

    @Override
    abstract void writeBatch(
            final String paletteAlias,
            final String kindLabel,
            final Object modelSource,
            final List<Object> objectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied);
}
