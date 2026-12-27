package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.bridge.NativeDeformerReparentBridge;
import dev.turboism.adapter.cubism.editor.bridge.NativeWarpBezierBridge;
import dev.turboism.adapter.cubism.editor.history.HierarchyRelationCapture;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess.CreatedSource;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess.RenameTarget;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Object creation and reparenting helpers for {@link EditorObjectHierarchyEditAccess}. */
abstract class EditorObjectCreationSupport extends EditorObjectHierarchyLowLevelSupport {

    Object findModelImageGroupByName(final Object textureManager, final String groupName) {
        for (Object group : iterable(
                resolver.invoke("cubism.editor-model.texture-manager.model-image-groups", textureManager),
                "Model image groups")) {
            if (!resolver.isInstance("cubism.editor-model.model-image-group.class", group)) {
                continue;
            }
            final Object name = resolver.invoke("cubism.editor-model.model-image-group.group-name", group);
            if (groupName.equals(name)) {
                return group;
            }
        }
        return null;
    }

    String guidValue(final Object guid, final String label) {
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", guid);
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
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", attachmentParent)) {
                throw unavailable("Editor root Part is unavailable.");
            }
        } else {
            attachmentParent = parentSource;
        }
        final Object created = resolver.construct("cubism.editor-model.art-path-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.art-path-source.class", created)) {
            throw unavailable("Editor ArtPath source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "ArtPath", name);
        setObjectId(created, "ArtPath", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        initializeArtPath(created, checkedGeometry, modelSource);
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
            final Object brushGuid = resolver.construct(
                    "cubism.editor-model.art-path-brush-guid.create",
                    geometry.brushGuid().orElseThrow());
            resolver.invoke("cubism.editor-model.art-path-source.set-brush-guid", source, brushGuid);
        }
        if (geometry.curveType().isPresent()) {
            final String requestedCurve = geometry.curveType().orElseThrow().trim();
            final Object algorithm;
            try {
                algorithm = resolver.invokeStatic(
                        "cubism.editor-model.art-path-line-algorithm.value-of",
                        requestedCurve.toUpperCase(java.util.Locale.ROOT));
            } catch (RuntimeException exception) {
                throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requestedCurve);
            }
            resolver.invoke("cubism.editor-model.art-path-source.set-line-algorithm", source, algorithm);
        }
        if (geometry.lineAlignment().isPresent()) {
            final Object nativeAlignment = resolver.invokeStatic(
                    "cubism.editor-model.art-path-line-alignment.value-of",
                    geometry.lineAlignment().orElseThrow().name());
            resolver.invoke("cubism.editor-model.art-path-source.set-line-alignment", source, nativeAlignment);
        }
        final Object form = resolver.construct(
                "cubism.editor-model.art-path-form.create",
                source,
                null,
                resolver.invokeStatic("cubism.editor-model.coord-type.canvas"));
        final Object drawableGuid = resolver.invoke("cubism.editor-model.art-mesh-source.guid", source);
        final Object nativePoints = resolver.construct("cubism.editor-model.c-array-list.create");
        for (ArtPathPoint point : geometry.controlPoints()) {
            final Object nativePoint = resolver.construct("cubism.editor-model.art-path-point.create", drawableGuid);
            final Object curvePos = resolver.invoke("cubism.editor-model.art-path-point.curve-position", nativePoint);
            final Object vec = resolver.construct(
                    "cubism.editor-model.vector.create",
                    Float.valueOf(point.position().x()),
                    Float.valueOf(point.position().y()));
            resolver.invoke("cubism.editor-model.spline-curve-point.set-point", curvePos, vec);
            resolver.invoke("cubism.editor-model.art-path-point.set-width", nativePoint, Float.valueOf(point.width()));
            resolver.invoke(
                    "cubism.editor-model.art-path-point.set-opacity", nativePoint, Float.valueOf(point.opacity()));
            final Object color = resolver.invoke("cubism.editor-model.art-path-point.color", nativePoint);
            resolver.invoke(
                    "cubism.editor-model.float-color.set-red",
                    color,
                    Float.valueOf(point.color().red()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-green",
                    color,
                    Float.valueOf(point.color().green()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-blue",
                    color,
                    Float.valueOf(point.color().blue()));
            resolver.invoke(
                    "cubism.editor-model.float-color.set-alpha",
                    color,
                    Float.valueOf(point.color().alpha()));
            resolver.invoke(
                    "cubism.editor-model.art-path-point.set-corner", nativePoint, Boolean.valueOf(point.corner()));
            resolver.invoke("cubism.editor-model.c-array-list.add", nativePoints, nativePoint);
        }
        resolver.invoke("cubism.editor-model.art-path-form.set-positions", form, nativePoints);
        resolver.invoke("cubism.editor-model.art-path-source.set-closed", source, Boolean.valueOf(geometry.closed()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.art-path-source.keyforms");
    }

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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (EditorReviewedGeneration.admits(resolver)) {
            if (!resolver.authorizesFeature(
                    EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                    EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                    EditorObjectHierarchyEditSelectorContract.ART_MESH_SELECT_5302_ALIASES)) {
                throw unavailable("Editor ArtMesh selector is unavailable.");
            }
            final Object selector = resolver.invoke("cubism.editor-model.modeling-document.selector", document);
            final List<Object> selections = sources.stream()
                    .map(source ->
                            resolver.invoke("cubism.editor-model.parameter-controllable-source.selection", source))
                    .toList();
            resolver.invoke("cubism.editor-model.selector.replace-selected", selector, selections, Integer.valueOf(-1));
            if (!selections.equals(resolver.invoke("cubism.editor-model.selector.selected", selector))) {
                throw new IllegalStateException("Cubism did not select the requested ArtMeshes in its editor.");
            }
        }
        final List<Object> guids = sources.stream()
                .map(source -> resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", source))
                .toList();
        // The first boolean publishes native selector notifications; it is not append.
        resolver.invoke(
                "cubism.editor-model.update-manager.set-selection",
                resolver.invoke("cubism.editor-model.app-controller.update-manager", app),
                document,
                guids,
                Boolean.TRUE,
                Boolean.TRUE);
    }

    void initializePart(final Object source, final Object modelSource) {
        final Object form = resolver.construct("cubism.editor-model.part-form.create", source, null);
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
        resolver.invoke("cubism.editor-model.art-mesh-source.set-positions", source, positions);
        resolver.invoke("cubism.editor-model.art-mesh-source.set-uvs", source, uvs);
        resolver.invoke("cubism.editor-model.art-mesh-source.set-indices", source, indices);
        if (EditorReviewedGeneration.admits(resolver)) {
            // The source plane can differ from the folded neutral form. Mesh editing
            // requires the original source topology, not its projected keyform.
            final Object extension = resolver.construct("cubism.editor-model.editable-mesh-extension.create", source);
            if (!resolver.isInstance("cubism.editor-model.editable-mesh-extension.class", extension)
                    || resolver.invoke("cubism.editor-model.editable-mesh-extension.owner", extension) != source
                    || !Boolean.FALSE.equals(
                            resolver.invoke("cubism.editor-model.editable-mesh-extension.locked", extension))) {
                throw unavailable("Editor editable mesh extension construction is invalid.");
            }
            resolver.invoke(
                    "cubism.editor-model.editable-mesh.init-by-indices",
                    resolver.invoke("cubism.editor-model.editable-mesh-extension.mesh", extension),
                    positions.clone(),
                    indices.clone(),
                    resolver.invokeStatic("cubism.editor-model.coord-type.canvas"));
            resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.add-extension",
                    source,
                    extension,
                    Integer.valueOf(-1));
        }
        final Object form = resolver.construct(
                "cubism.editor-model.art-mesh-form.create",
                source,
                null,
                resolver.invokeStatic("cubism.editor-model.coord-type.canvas"));
        resolver.invoke("cubism.editor-model.art-mesh-form.set-positions", form, flatten(defaultPositions));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.art-mesh-source.keyforms");
        return form;
    }

    void initializeWarp(final Object source, final Object modelSource, final WarpGrid grid) {
        resolver.invoke("cubism.editor-model.warp-source.set-row", source, Integer.valueOf(grid.rows()));
        resolver.invoke("cubism.editor-model.warp-source.set-col", source, Integer.valueOf(grid.columns()));
        resolver.invoke(
                "cubism.editor-model.warp-source.set-quad-transform", source, Boolean.valueOf(grid.quadTransform()));
        NativeWarpBezierBridge.attachDefaultBezierExtensions(source, grid.columns(), grid.rows());
        final Object form = resolver.construct(
                "cubism.editor-model.warp-form.create",
                source,
                null,
                resolver.invokeStatic("cubism.editor-model.coord-type.canvas"));
        resolver.invoke("cubism.editor-model.warp-form.set-positions", form, flatten(grid.controlPoints()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.warp-source.keyforms");
    }

    void initializeRotation(final Object source, final Object modelSource, final RotationDeformerForm requestedForm) {
        final RotationDeformerForm checkedForm = Objects.requireNonNull(requestedForm, "form");
        final Object form = resolver.construct(
                "cubism.editor-model.rotation-form.create",
                source,
                null,
                resolver.invokeStatic("cubism.editor-model.coord-type.canvas"));
        resolver.invoke("cubism.editor-model.rotation-form.set-angle", form, Float.valueOf(checkedForm.angle()));
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-x", form, Float.valueOf(checkedForm.originX()));
        resolver.invoke("cubism.editor-model.rotation-form.set-origin-y", form, Float.valueOf(checkedForm.originY()));
        resolver.invoke("cubism.editor-model.rotation-form.set-scale", form, Float.valueOf(checkedForm.scale()));
        resolver.invoke(
                "cubism.editor-model.rotation-form.set-reflect-x", form, Boolean.valueOf(checkedForm.reflectedX()));
        resolver.invoke(
                "cubism.editor-model.rotation-form.set-reflect-y", form, Boolean.valueOf(checkedForm.reflectedY()));
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.rotation-source.keyforms");
    }

    @Override
    void initializeKeyformSource(
            final Object source, final Object form, final Object modelSource, final String keyformsAlias) {
        final Object formGuid = resolver.construct("cubism.editor-model.form-guid.create");
        resolver.invoke("cubism.editor-model.form.set-guid", form, formGuid);
        final Object keyforms = resolver.invoke(keyformsAlias, source);
        resolver.invoke("cubism.editor-model.c-array-list.add", keyforms, form);
        final Object keyformGrid = resolver.construct("cubism.editor-model.keyform-grid-source.create", source);
        resolver.invoke(
                "cubism.editor-model.keyform-grid-source.import-cubism21",
                keyformGrid,
                modelSource,
                List.of(),
                List.of(formGuid),
                null);
        resolver.invoke(
                "cubism.editor-model.parameter-controllable-source.set-keyform-grid-source", source, keyformGrid);
    }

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
        final Object created = resolver.construct("cubism.editor-model.warp-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.warp-source.class", created)) {
            throw unavailable("Editor Warp Deformer source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "WarpDeformer", name);
        setObjectId(created, "Deformer", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        initializeWarp(created, modelSource, grid);
        final Object effectiveTargetDeformer =
                targetDeformerSource != null ? targetDeformerSource : (parentIsDeformer ? parentSource : null);
        final Object targetDeformerGuid = effectiveTargetDeformer != null
                ? resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", effectiveTargetDeformer)
                : null;
        final boolean nativeReparent = targetDeformerGuid != null
                && NativeDeformerReparentBridge.isAvailable(model, created, targetDeformerGuid);
        final Object attachmentParent;
        if (nativeReparent && parentIsDeformer) {
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", attachmentParent)) {
                throw unavailable("Editor root Part is unavailable.");
            }
        } else if (parentSource == null && !parentIsDeformer && EditorReviewedGeneration.admits(resolver)) {
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", attachmentParent)) {
                throw unavailable("Editor root Part is unavailable.");
            }
        } else {
            attachmentParent = parentSource;
        }
        if (targetDeformerSource != null && !nativeReparent) {
            resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                    created,
                    targetDeformerGuid);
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
        final Object created = resolver.construct("cubism.editor-model.rotation-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.rotation-source.class", created)) {
            throw unavailable("Editor Rotation Deformer source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "RotationDeformer", name);
        setObjectId(created, "Deformer", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        initializeRotation(created, modelSource, form);
        final Object targetDeformerGuid = parentIsDeformer && parentSource != null
                ? resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", parentSource)
                : null;
        final boolean nativeReparent = targetDeformerGuid != null
                && NativeDeformerReparentBridge.isAvailable(model, created, targetDeformerGuid);
        final Object attachmentParent;
        if (nativeReparent) {
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
        } else if (parentSource == null && !parentIsDeformer && EditorReviewedGeneration.admits(resolver)) {
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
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
                    resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", parentSource);
            resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                    nodeSource,
                    parentGuid);
            return;
        }
        resolver.invoke("cubism.editor-model.part-source.add-child", parentSource, nodeSource, Integer.valueOf(index));
    }

    // ------------------------------------------------------------------
    // delete — NATIVE path: selection + native DELETE command
    // ------------------------------------------------------------------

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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (EditorReviewedGeneration.admits(resolver)) {
            // Native DELETE reads the document selector, not the update-manager notification.
            selectArtMeshSources(identity, model, List.of(nodeSource));
        } else {
            final Object guid = resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", nodeSource);
            final Object updateManager = resolver.invoke("cubism.editor-model.app-controller.update-manager", app);
            resolver.invoke(
                    "cubism.editor-model.update-manager.set-selection",
                    updateManager,
                    document,
                    List.of(guid),
                    Boolean.FALSE,
                    Boolean.TRUE);
        }
        resolver.invoke("cubism.editor-model.app-controller.command-delete", app);
    }

    /**
     * Executes the exact native apply-to-children command after selecting the target deformer.
     * Child semantics remain owned by Cubism; this path deliberately avoids generic DELETE,
     * Undo, and refresh/dirty envelopes used by ordinary hierarchy edits.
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
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        final Object guid = resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", nodeSource);
        final String targetGuidValue =
                requireValidGuidValue(resolver.invoke("cubism.editor-model.guid.value", guid), "Target Deformer");
        final Object updateManager = resolver.invoke("cubism.editor-model.app-controller.update-manager", app);
        resolver.invoke(
                "cubism.editor-model.update-manager.set-selection",
                updateManager,
                document,
                List.of(guid),
                Boolean.FALSE,
                Boolean.TRUE);
        // sendEvent=true may synchronously re-enter the host; re-run the caller's exact source and
        // identity guard before using the one-shot native command.
        checkedCurrentDeformer.run();
        final Object currentApp =
                requireCurrentApplyToChildrenState(identity, document, modelSource, model, nodeSource, targetGuidValue);
        resolver.invoke("cubism.editor-model.app-controller.command-delete-deformer-and-set-param", currentApp);
        requireRemovedByGuid(modelSource, targetGuidValue);
    }

    void requireRemovedByGuid(final Object modelSource, final String targetGuidValue) {
        for (Object candidate : iterable(
                resolver.invoke("cubism.editor-model.model-source.all-deformers", modelSource),
                "Editor Deformer source collection")) {
            final Object guid = resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", candidate);
            final String candidateGuidValue =
                    requireValidGuidValue(resolver.invoke("cubism.editor-model.guid.value", guid), "Deformer");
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
        final Object currentApp = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object currentDocument =
                resolver.invoke("cubism.editor-model.app-controller.current-document", currentApp);
        if (currentDocument != expectedDocument) {
            throw new IllegalStateException("Cubism active document changed during apply-to-children selection.");
        }
        final Object currentModelSource =
                resolver.invoke("cubism.editor-model.modeling-document.model-source", currentDocument);
        if (currentModelSource != expectedModelSource) {
            throw new IllegalStateException("Cubism active model source changed during apply-to-children selection.");
        }
        final Object currentModel =
                resolver.invoke("cubism.editor-model.model-source.current-instance", currentModelSource);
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
                resolver.invoke("cubism.editor-model.model-source.all-deformers", modelSource),
                "Editor Deformer source collection")) {
            final Object guid = resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", candidate);
            final String candidateGuidValue =
                    requireValidGuidValue(resolver.invoke("cubism.editor-model.guid.value", guid), "Deformer");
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
                () -> resolver.invoke(
                        "cubism.editor-model.parameter-controllable-source.set-local-name", nodeSource, name),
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
                        resolver.invoke(
                                "cubism.editor-model.parameter-controllable-source.set-local-name",
                                target.source(),
                                target.replacementName());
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
                        ? resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", parentSource)
                        : null;
                final boolean reparentsNatively =
                        parentIsDeformer && NativeDeformerReparentBridge.isAvailable(model, nodeSource, parentGuid);
                final boolean attachesNatively = plan.attachesThroughPartHandler() || reparentsNatively;
                authoringCoordinator.mutate(
                        binding,
                        plan.contribution(
                                (edit, transactionLabel) -> {
                                    if (reparentsNatively) {
                                        resolver.invoke(
                                                "cubism.editor-model.model-source.update-instances", modelSource);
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
        javax.swing.SwingUtilities.invokeLater(() -> {
            try {
                final List<Object> guids = new java.util.ArrayList<>(2);
                final Object childGuid =
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", nodeSource);
                if (childGuid != null) {
                    guids.add(childGuid);
                }
                final Object partGuid =
                        resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", parentSource);
                if (partGuid != null) {
                    guids.add(partGuid);
                }
                if (guids.isEmpty()) {
                    return;
                }
                final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
                final Object updateManager = resolver.invoke("cubism.editor-model.app-controller.update-manager", app);
                if (updateManager == null) {
                    return;
                }
                ReflectAccess.publicMethod(updateManager.getClass(), EXPAND_PARTS_PALETTE_METHOD, List.class)
                        .invoke(updateManager, guids);
            } catch (final ReflectiveOperationException | RuntimeException ignored) {
                // Best-effort UI expansion; never fail a completed hierarchy mutation.
            }
        });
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
