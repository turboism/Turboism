package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Exact, generation-bound Editor authoring projection for object-hierarchy editing:
 * Part/Deformer/Drawable create, delete, rename, and reparent.
 *
 * <p>Every mutation is admitted through the native Undo skeleton (editMode begin/end,
 * create-undo-for-all-edit, undo.add, undo listener → update-instances + palette refresh +
 * repaint + markDirty). Delete uses the NATIVE delete path: {@code CEUpdateManager.setSelection}
 * with the object's GUID followed by {@code CEAppCtrl.command_delete()} — child semantics
 * (Part cascade, Deformer child re-parent, Drawable leaf) are owned by Cubism itself and are
 * never re-implemented here. Reparent under a Part uses the native {@code addChild} (which
 * natively detaches from the old parent and calls {@code internal_setParent}); reparent under a
 * Deformer uses the native target-deformer relation ({@code setTargetDeformerGuid}).</p>
 */
public final class EditorObjectHierarchyEditAccess extends EditorObjectCreationSupport {

    static final String OPERATION_ID = "cubism.hierarchy.write";

    /**
     * One conditional rename inside a batch.
     *
     * @param id the object identity used in diagnostics
     * @param source the object source to rename
     * @param expectedName the name the caller observed
     * @param replacementName the name to apply
     */
    public record RenameTarget(String id, Object source, String expectedName, String replacementName) {
        /**
         * Creates a new rename target instance.
         *
         * @param id id
         * @param source source
         * @param expectedName expected name
         * @param replacementName replacement name
         */
        public RenameTarget {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(expectedName, "expectedName");
            Objects.requireNonNull(replacementName, "replacementName");
        }
    }

    /**
     * Performs created source on the active editor adapter.
     *
     * @param id id
     * @param source source
     * @return created source result
     */
    public record CreatedSource(String id, Object source) {
        /**
         * Creates a new created source instance.
         *
         * @param id id
         * @param source source
         */
        public CreatedSource {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
            Objects.requireNonNull(source, "source");
        }
    }

    /**
     * Creates a new editor object hierarchy edit access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     */
    public EditorObjectHierarchyEditAccess(final VerifiedMemberResolver resolver, final EditorModelGuard currentGuard) {
        this(resolver, currentGuard, null, null);
    }

    /**
     * Creates a new editor object hierarchy edit access instance.
     *
     * @param resolver resolver
     * @param currentGuard current guard
     * @param authoringCoordinator authoring coordinator
     * @param authoringBinding authoring binding
     */
    public EditorObjectHierarchyEditAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard currentGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.currentGuard = Objects.requireNonNull(currentGuard, "currentGuard");
        if ((authoringCoordinator == null) != (authoringBinding == null)) {
            throw new IllegalArgumentException("authoringCoordinator and authoringBinding must be supplied together");
        }
        this.authoringCoordinator = authoringCoordinator;
        this.authoringBinding = authoringBinding;
        this.authoringWriter = authoringCoordinator == null
                ? null
                : new CoordinatorAuthoringWriter(authoringCoordinator, resolver, authoringBinding);
    }

    /** Minimal valid 16x16 transparent RGBA PNG used to lazily initialize EMPTY_MODEL_IMAGE. */
    static final byte[] EMPTY_HIT_TEST_PNG_16X16 = new byte[] {
        (byte) 0x89, (byte) 0x50, (byte) 0x4e, (byte) 0x47, (byte) 0x0d, (byte) 0x0a, (byte) 0x1a, (byte) 0x0a,
        (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x0d, (byte) 0x49, (byte) 0x48, (byte) 0x44, (byte) 0x52,
        (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x10, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x10,
        (byte) 0x08, (byte) 0x06, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x1f, (byte) 0xf3, (byte) 0xff,
        (byte) 0x61, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x12, (byte) 0x49, (byte) 0x44, (byte) 0x41,
        (byte) 0x54, (byte) 0x78, (byte) 0xda, (byte) 0x63, (byte) 0x60, (byte) 0x18, (byte) 0x05, (byte) 0xa3,
        (byte) 0x60, (byte) 0x14, (byte) 0x8c, (byte) 0x02, (byte) 0x08, (byte) 0x00, (byte) 0x00, (byte) 0x04,
        (byte) 0x10, (byte) 0x00, (byte) 0x01, (byte) 0xaf, (byte) 0x45, (byte) 0x88, (byte) 0x2c, (byte) 0x00,
        (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x49, (byte) 0x45, (byte) 0x4e, (byte) 0x44, (byte) 0xae,
        (byte) 0x42, (byte) 0x60, (byte) 0x82
    };

    // ------------------------------------------------------------------
    // create
    // ------------------------------------------------------------------

    /**
     * Performs create part source on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedName requested name
     * @param parentSource parent source
     * @param index index
     * @return create part source result
     */
    public CreatedSource createPartSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final int index) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createPartSource(identity, modelSource, model, requestedName, parentSource, index));
        }
        final String name = requireName(requestedName);
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        if (EditorReviewedGeneration.admits(resolver)
                && !resolver.authorizesFeature(
                        EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                        EditorObjectHierarchyEditSelectorContract.PART_CREATE_5302_REQUIRED_ALIASES)) {
            throw unavailable("Editor Part insertion is not verified.");
        }
        final Object attachmentParent;
        if (parentSource == null && EditorReviewedGeneration.admits(resolver)) {
            attachmentParent = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", attachmentParent)) {
                throw unavailable("Editor root Part is unavailable.");
            }
        } else {
            attachmentParent = parentSource;
        }
        final Object created = resolver.construct("cubism.editor-model.part-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.part-source.class", created)) {
            throw unavailable("Editor Part source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "Part", name);
        setObjectId(created, "Part", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        initializePart(created, modelSource);
        writeCreatedSourceThroughCoordinator(
                modelSource,
                created,
                id,
                name,
                attachmentParent,
                index,
                CREATE_PART_ACTION,
                "cubism.editor-model.complete-pack.update-part-palette",
                "Part creation",
                false,
                "cubism.part.create",
                "part",
                "cubism.editor-model.model-source.parts",
                "Create Part " + name,
                "PART",
                "part");
        return new CreatedSource(id, created);
    }

    /**
     * Performs create glue source on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedName requested name
     * @param drawableASource drawable a source
     * @param drawableBSource drawable b source
     * @return create glue source result
     */
    public CreatedSource createGlueSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object drawableASource,
            final Object drawableBSource) {
        return createGlueSource(
                identity, modelSource, model, requestedName, drawableASource, drawableBSource, List.of());
    }

    /**
     * Performs create glue source on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedName requested name
     * @param drawableASource drawable a source
     * @param drawableBSource drawable b source
     * @param vertexBindings vertex bindings
     * @return create glue source result
     */
    public CreatedSource createGlueSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object drawableASource,
            final Object drawableBSource,
            final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> vertexBindings) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createGlueSource(
                            identity,
                            modelSource,
                            model,
                            requestedName,
                            drawableASource,
                            drawableBSource,
                            vertexBindings));
        }
        final String name = requireName(requestedName);
        Objects.requireNonNull(drawableASource, "drawableA");
        Objects.requireNonNull(drawableBSource, "drawableB");
        final List<dev.turboism.sdk.cubism.model.GlueVertexBinding> bindings =
                List.copyOf(Objects.requireNonNull(vertexBindings, "vertexBindings"));
        if (drawableASource == drawableBSource) {
            throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
        }
        requireGlueCreateAuthorized();
        currentGuard.requireCurrent(identity, model);
        final EditorGlueVertexBindingCodec codec =
                bindings.isEmpty() ? null : new EditorGlueVertexBindingCodec(resolver);
        final EditorGlueVertexBindingCodec.Encoded encoded;
        if (codec != null) {
            codec.requireWriteAuthorized();
            encoded = codec.encode(drawableASource, drawableBSource, bindings);
        } else {
            encoded = null;
        }
        final Object created = resolver.construct(
                "cubism.editor-model.glue-source.create", modelSource, drawableASource, drawableBSource);
        if (!resolver.isInstance("cubism.editor-model.glue-source.class", created)) {
            throw unavailable("Editor Glue source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "Glue", name);
        setObjectId(created, "Glue", id);
        resolver.invoke("cubism.editor-model.glue-source.set-local-name", created, name);
        initializeGlue(created, modelSource);
        if (codec != null && encoded != null) {
            codec.writeRaw(created, encoded);
        }
        writeCreatedSourceThroughCoordinator(
                modelSource,
                created,
                id,
                name,
                null,
                -1,
                CREATE_GLUE_ACTION,
                "cubism.editor-model.complete-pack.update-part-palette",
                "Glue creation",
                false,
                "cubism.glue.create",
                "glue",
                "cubism.editor-model.model-source.all-glues",
                "Create Glue " + name,
                "GLUE",
                "glue");
        return new CreatedSource(id, created);
    }

    /**
     * Performs create part sources on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedNames requested names
     * @param parentSource parent source
     * @return create part sources result
     */
    public List<CreatedSource> createPartSources(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<String> requestedNames,
            final Object parentSource) {
        final List<String> names = List.copyOf(requestedNames).stream()
                .map(EditorObjectHierarchyEditAccess::requireName)
                .toList();
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Create sibling Parts", () -> createPartSources(identity, modelSource, model, names, parentSource));
        }
        requireEditAuthorized();
        currentGuard.requireCurrent(identity, model);
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                        EditorObjectHierarchyEditSelectorContract.PART_CREATE_5302_REQUIRED_ALIASES)) {
            throw unavailable("Editor batch Part insertion is not verified.");
        }
        if (names.isEmpty()) return List.of();
        final Object parent = parentSource == null
                ? resolver.invoke("cubism.editor-model.model-source.root-part", modelSource)
                : parentSource;
        if (!resolver.isInstance("cubism.editor-model.part-source.class", parent))
            throw unavailable("Editor parent Part is unavailable.");
        final Object parentHandler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", parent);
        if (!resolver.isInstance("cubism.editor-model.part-handler.class", parentHandler))
            throw unavailable("Editor Part attachment Undo handler is unavailable.");
        final Set<String> reserved = new HashSet<>();
        for (Object source : iterable(
                resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource),
                "Editor object collection")) reserved.add(objectId(source));
        final List<CreatedSource> created = new ArrayList<>();
        for (String name : names) {
            final Object source = resolver.construct("cubism.editor-model.part-source.create", modelSource);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", source))
                throw unavailable("Editor Part source construction is invalid.");
            final String id = nextObjectId(reserved, "Part", name);
            reserved.add(id);
            setObjectId(source, "Part", id);
            resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", source, name);
            initializePart(source, modelSource);
            created.add(new CreatedSource(id, source));
        }
        publishCreatedBatch(
                modelSource,
                created,
                names,
                java.util.Collections.nCopies(created.size(), parent),
                "Part",
                "PART",
                "cubism.editor-model.model-source.parts");
        return List.copyOf(created);
    }

    /**
     * Performs create art mesh sources on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requested requested
     * @return create art mesh sources result
     */
    public List<CreatedSource> createArtMeshSources(
            final String identity,
            final Object modelSource,
            final Object model,
            final List<dev.turboism.sdk.cubism.model.Drawables.SourceGeometryRequest> requested) {
        final var requests = List.copyOf(requested);
        if (!EditorHostThread.isCurrent())
            return EditorHostThread.dispatch(
                    "Create ArtMesh batch", () -> createArtMeshSources(identity, modelSource, model, requests));
        requireArtMeshCreateAuthorized();
        currentGuard.requireCurrent(identity, model);
        if (!EditorReviewedGeneration.admits(resolver))
            throw unavailable("Batch ArtMesh insertion requires a verified reviewed Cubism host.");
        if (requests.isEmpty()) return List.of();
        final var parts = new java.util.HashMap<String, Object>();
        for (Object part : iterable(resolver.invoke("cubism.editor-model.model-source.parts", modelSource), "Parts"))
            parts.put(objectId(part), part);
        final Object root = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
        final var parents = new ArrayList<Object>();
        final var names = new ArrayList<String>();
        for (var request : requests) {
            names.add(requireName(request.name()));
            final Object parent = request.parentPartId()
                    .map(id -> {
                        Object part = parts.get(id.value());
                        if (part == null)
                            throw new java.util.NoSuchElementException("ArtMesh parent Part is absent: " + id.value());
                        return part;
                    })
                    .orElse(root);
            if (!resolver.isInstance("cubism.editor-model.part-source.class", parent))
                throw unavailable("Editor parent Part is unavailable.");
            parents.add(parent);
        }
        final Set<String> reserved = new HashSet<>();
        for (Object item :
                iterable(resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource), "Objects"))
            reserved.add(objectId(item));
        final var created = new ArrayList<CreatedSource>();
        for (int index = 0; index < requests.size(); index++) {
            var request = requests.get(index);
            Object mesh = resolver.construct("cubism.editor-model.art-mesh-source.create", modelSource);
            if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", mesh))
                throw unavailable("Editor ArtMesh source construction is invalid.");
            String id = nextObjectId(reserved, "ArtMesh", names.get(index));
            reserved.add(id);
            setObjectId(mesh, "ArtMesh", id);
            resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", mesh, names.get(index));
            initializeArtMesh(mesh, request.sourceGeometry(), request.defaultPositions(), modelSource);
            created.add(new CreatedSource(id, mesh));
        }
        publishCreatedBatch(
                modelSource,
                created,
                names,
                parents,
                "ArtMesh",
                "ART_MESH",
                "cubism.editor-model.model-source.all-art-meshes");
        return List.copyOf(created);
    }

    /**
     * Performs create art mesh source on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedName requested name
     * @param parentSource parent source
     * @param parentIsDeformer parent is deformer
     * @param index index
     * @param geometry geometry
     * @return create art mesh source result
     */
    public CreatedSource createArtMeshSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final ArtMeshGeometry geometry) {
        return createArtMeshSource(
                identity,
                modelSource,
                model,
                requestedName,
                parentSource,
                parentIsDeformer,
                index,
                geometry,
                Objects.requireNonNull(geometry, "geometry").positions());
    }

    /**
     * Performs create art mesh source on the active editor adapter.
     *
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param requestedName requested name
     * @param parentSource parent source
     * @param parentIsDeformer parent is deformer
     * @param index index
     * @param geometry geometry
     * @param defaultPositions default positions
     * @return create art mesh source result
     */
    public CreatedSource createArtMeshSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final ArtMeshGeometry geometry,
            final List<Point2> defaultPositions) {
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Cubism hierarchy edit",
                    () -> createArtMeshSource(
                            identity,
                            modelSource,
                            model,
                            requestedName,
                            parentSource,
                            parentIsDeformer,
                            index,
                            geometry,
                            defaultPositions));
        }
        final String name = requireName(requestedName);
        final ArtMeshGeometry checkedGeometry = Objects.requireNonNull(geometry, "geometry");
        final List<Point2> checkedDefault = List.copyOf(Objects.requireNonNull(defaultPositions, "defaultPositions"));
        if (checkedDefault.size() != checkedGeometry.positions().size()) {
            throw new IllegalArgumentException("Default and source positions must have the same vertex count.");
        }
        if (!checkedDefault.equals(checkedGeometry.positions()) && !EditorReviewedGeneration.admits(resolver)) {
            throw unavailable("Separate ArtMesh source geometry requires a verified reviewed Cubism host.");
        }
        requireArtMeshCreateAuthorized();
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
        final Object created = resolver.construct("cubism.editor-model.art-mesh-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", created)) {
            throw unavailable("Editor ArtMesh source construction is invalid.");
        }
        final String id = nextObjectId(modelSource, "ArtMesh", name);
        setObjectId(created, "ArtMesh", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        initializeArtMesh(created, checkedGeometry, checkedDefault, modelSource);
        writeCreatedArtMeshSource(
                modelSource,
                created,
                id,
                name,
                attachmentParent,
                index,
                CREATE_ART_MESH_ACTION,
                "cubism.editor-model.complete-pack.update-part-palette",
                "ArtMesh creation",
                parentIsDeformer);
        return new CreatedSource(id, created);
    }

    /**
     * Headlessly creates a Hit-Test ArtMesh backed by {@code CModelImageGuid.EMPTY_MODEL_IMAGE}
     * inside a single native {@code GroupUndo} transaction without touching UI selection or dialogs.
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param request request
     * @return create hit test art mesh source result
     */
    public CreatedSource createHitTestArtMeshSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final Drawables.HitTestArtMeshRequest request) {
        final Drawables.HitTestArtMeshRequest checked = Objects.requireNonNull(request, "request");
        if (!EditorHostThread.isCurrent()) {
            return EditorHostThread.dispatch(
                    "Create Hit-Test ArtMesh", () -> createHitTestArtMeshSource(identity, modelSource, model, checked));
        }
        // Pre-validate all arguments, capabilities, parent Part, ID uniqueness, and bounds BEFORE
        // opening any native GroupUndo so invalid requests fail closed without mutating the model.
        final String name = requireName(checked.name());
        requireHitTestArtMeshCreateAuthorized();
        currentGuard.requireCurrent(identity, model);

        final Object parentPart = resolveHitTestParentPart(modelSource, checked);
        final Object parentHandler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", parentPart);
        if (!resolver.isInstance("cubism.editor-model.part-handler.class", parentHandler)) {
            throw unavailable("Editor Part attachment Undo handler is unavailable.");
        }
        final int existingChildCount =
                iterableSize(resolver.invoke("cubism.editor-model.part-source.children", parentPart), "Part children");
        final int insertIndex = checked.index();
        if (insertIndex > existingChildCount) {
            throw new IllegalArgumentException("Hit-test ArtMesh insertion index out of range: " + insertIndex
                    + " (size " + existingChildCount + ").");
        }

        final Set<String> reserved = new HashSet<>();
        for (Object item :
                iterable(resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource), "Objects")) {
            reserved.add(objectId(item));
        }
        final String id;
        if (checked.id().isPresent()) {
            final String customId = checked.id().orElseThrow().value().trim();
            if (customId.isEmpty() || customId.length() > MAX_OBJECT_ID_LENGTH) {
                throw new IllegalArgumentException("Hit-test ArtMesh ID must be non-blank and <= 128 characters.");
            }
            if (reserved.contains(customId)) {
                throw new IllegalArgumentException("Hit-test ArtMesh ID already exists: " + customId);
            }
            id = customId;
        } else {
            id = nextObjectId(reserved, "ArtMesh", name);
        }

        final Drawables.HitTestBounds bounds = resolveHitTestBounds(modelSource, checked);
        final ArtMeshGeometry geometry = buildHitTestGeometry(bounds);

        final Object textureManager = resolver.invoke("cubism.editor-model.model-source.texture-manager", modelSource);
        if (textureManager == null) {
            throw unavailable("Editor texture manager is unavailable.");
        }
        final Object emptyGuid = resolver.invokeStatic("cubism.editor-model.model-image-guid.empty");
        if (emptyGuid == null) {
            throw unavailable("Editor EMPTY_MODEL_IMAGE GUID is unavailable.");
        }
        final String emptyGuidValue = guidValue(emptyGuid, "empty model image");

        Object emptyModelImage = findModelImageByGuid(textureManager, emptyGuidValue);
        final boolean needsImageCreate = emptyModelImage == null;
        Object systemGroup = null;
        boolean needsGroupCreate = false;
        if (needsImageCreate) {
            systemGroup = findModelImageGroupByName(textureManager, HIT_TEST_SYSTEM_GROUP_NAME);
            if (systemGroup == null) {
                systemGroup =
                        resolver.construct("cubism.editor-model.model-image-group.create", HIT_TEST_SYSTEM_GROUP_NAME);
                if (!resolver.isInstance("cubism.editor-model.model-image-group.class", systemGroup)) {
                    throw unavailable("Editor System model-image group construction is invalid.");
                }
                needsGroupCreate = true;
            }
            emptyModelImage = buildEmptyHitTestModelImage(modelSource, emptyGuid);
        }

        final Object created = resolver.construct("cubism.editor-model.art-mesh-source.create", modelSource);
        if (!resolver.isInstance("cubism.editor-model.art-mesh-source.class", created)) {
            throw unavailable("Editor ArtMesh source construction is invalid.");
        }
        setObjectId(created, "ArtMesh", id);
        resolver.invoke("cubism.editor-model.parameter-controllable-source.set-local-name", created, name);
        final Object defaultForm = initializeArtMesh(created, geometry, geometry.positions(), modelSource);
        resolver.invoke(
                "cubism.editor-model.drawable-form.set-draw-order",
                defaultForm,
                Integer.valueOf(checked.effectiveDrawOrder()));
        resolver.invoke(
                "cubism.editor-model.drawable-form.set-opacity",
                defaultForm,
                Float.valueOf(checked.effectiveOpacity()));

        final Object textureInputExtension =
                resolver.construct("cubism.editor-model.texture-input-extension.create", created);
        if (!resolver.isInstance("cubism.editor-model.texture-input-extension.class", textureInputExtension)) {
            throw unavailable("Editor texture-input extension construction is invalid.");
        }
        final Object textureInput = resolver.construct(
                "cubism.editor-model.texture-input-model-image.create", textureInputExtension, emptyModelImage);
        resolver.invoke("cubism.editor-model.texture-input-extension.add-input", textureInputExtension, textureInput);
        resolver.invoke(
                "cubism.editor-model.texture-input-extension.set-current-input", textureInputExtension, textureInput);
        resolver.invoke(
                "cubism.editor-model.parameter-controllable-source.add-extension",
                created,
                textureInputExtension,
                Integer.valueOf(APPEND_EXTENSION_INDEX));
        final Object modelImageTextureState = resolver.readStaticField("cubism.editor-model.texture-state.model-image");

        final EditorAuthoringTransactionCoordinator.Binding binding =
                Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final Object finalSystemGroup = systemGroup;
        final boolean finalNeedsGroupCreate = needsGroupCreate;
        final Object finalEmptyModelImage = emptyModelImage;
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object undoListener =
                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                    resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                    refresh(app, "cubism.editor-model.complete-pack.update-part-palette");
                    return null;
                });

        participateOrExecuteHitTest(binding, () -> {
            if (needsImageCreate) {
                authoringCoordinator.mutate(
                        binding,
                        hitTestEmptyImageContribution(
                                binding,
                                modelSource,
                                textureManager,
                                finalSystemGroup,
                                finalNeedsGroupCreate,
                                finalEmptyModelImage,
                                emptyGuidValue));
            }
            final Object[] admittedUndo = new Object[1];
            authoringCoordinator.mutateCreated(
                    binding,
                    created,
                    new EditorUndoContribution(
                            "cubism.art-mesh.create-hit-test",
                            binding.modelIdentity() + ":hit-test-art-mesh:" + id,
                            CREATE_HIT_TEST_ART_MESH_ACTION,
                            (edit, transactionLabel) -> {
                                final Object addUndo = resolver.invoke(
                                        "cubism.editor-model.part-handler.add-part-child",
                                        parentHandler,
                                        created,
                                        Integer.valueOf(insertIndex));
                                admittedUndo[0] = addUndo;
                                requireUndoAccepted(edit, addUndo, "Hit-Test ArtMesh creation");
                                resolver.invoke("cubism.editor-model.undo.add-listener", addUndo, undoListener);
                            },
                            () -> {
                                final Object defaultParam = resolver.invoke(
                                        "cubism.editor-model.cached-image-param.default",
                                        resolver.readStaticField("cubism.editor-model.cached-image-param.companion"));
                                final Object cachedImage = resolver.invoke(
                                        "cubism.editor-model.texture-input-model-image.cached-image",
                                        textureInput,
                                        defaultParam);
                                final Object texture = Objects.requireNonNull(
                                        resolver.invoke("cubism.editor-model.cached-image.texture", cachedImage),
                                        "hit-test bound texture");
                                resolver.invoke("cubism.editor-model.art-mesh-source.set-texture", created, texture);
                                resolver.invoke(
                                        "cubism.editor-model.art-mesh-source.set-texture-state",
                                        created,
                                        modelImageTextureState);
                            },
                            () -> registered("cubism.editor-model.model-source.all-art-meshes", modelSource, created)
                                    && registered("cubism.editor-model.part-source.children", parentPart, created),
                            () -> {
                                if (admittedUndo[0] != null) {
                                    resolver.invoke("cubism.editor-model.undo.execute-undo", admittedUndo[0]);
                                }
                            },
                            () -> !registered("cubism.editor-model.model-source.all-art-meshes", modelSource, created)
                                    && !registered("cubism.editor-model.part-source.children", parentPart, created),
                            EnumSet.of(
                                    EditorRefreshRequirement.MODEL_INSTANCES,
                                    EditorRefreshRequirement.PART_PALETTE,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY),
                            new HistoryEntryDetail(
                                    "Create Hit-Test ArtMesh " + name,
                                    HistoryAction.DetailLevel.FULL,
                                    HistoryOrigin.turboism(binding.pluginId(), "cubism.art-mesh.create-hit-test"),
                                    List.of(new HistoryTarget("ART_MESH", Optional.of(id), Optional.of(name))),
                                    List.of(new HistoryChange(
                                            HistoryChange.Operation.ADD,
                                            Optional.of(0),
                                            Optional.empty(),
                                            Optional.empty(),
                                            Optional.of(id),
                                            new HistoryEditContext(
                                                    HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                                    Optional.empty(),
                                    Optional.empty())));
            return null;
        });

        return new CreatedSource(id, created);
    }

    void participateOrExecuteHitTest(
            final EditorAuthoringTransactionCoordinator.Binding binding, final Supplier<Void> work) {
        if (authoringCoordinator.ambientScopeActive()) {
            work.get();
            return;
        }
        final AuthoringTransactionResult<Void> result = authoringCoordinator.execute(
                binding, AuthoringTransactionOptions.of(CREATE_HIT_TEST_ART_MESH_ACTION), work::get);
        if (!result.successful()) {
            throw new IllegalStateException("Cubism Hit-Test ArtMesh creation transaction failed: "
                    + result.outcome()
                    + result.diagnosticId().map(diag -> " [" + diag + "]").orElse(""));
        }
    }

    Object resolveHitTestParentPart(final Object modelSource, final Drawables.HitTestArtMeshRequest request) {
        final Object parentPart;
        if (request.parentPartId().isPresent()) {
            final String targetPartId = request.parentPartId().orElseThrow().value();
            Object found = null;
            for (Object part :
                    iterable(resolver.invoke("cubism.editor-model.model-source.parts", modelSource), "Parts")) {
                if (targetPartId.equals(objectId(part))) {
                    found = part;
                    break;
                }
            }
            if (found == null) {
                throw new java.util.NoSuchElementException("Hit-test ArtMesh parent Part is absent: " + targetPartId);
            }
            parentPart = found;
        } else {
            parentPart = resolver.invoke("cubism.editor-model.model-source.root-part", modelSource);
        }
        if (!resolver.isInstance("cubism.editor-model.part-source.class", parentPart)) {
            throw unavailable("Editor parent Part is unavailable.");
        }
        return parentPart;
    }

    Drawables.HitTestBounds resolveHitTestBounds(
            final Object modelSource, final Drawables.HitTestArtMeshRequest request) {
        if (request.bounds().isPresent()) {
            return request.bounds().orElseThrow();
        }
        final Object canvas = resolver.invoke("cubism.editor-model.model-source.canvas", modelSource);
        if (canvas == null) {
            throw unavailable("Editor model canvas is unavailable.");
        }
        final Object rawWidth = resolver.invoke("cubism.editor-model.image-canvas.width", canvas);
        final Object rawHeight = resolver.invoke("cubism.editor-model.image-canvas.height", canvas);
        if (!(rawWidth instanceof Number wNum) || !(rawHeight instanceof Number hNum)) {
            throw unavailable("Editor model canvas dimensions are invalid.");
        }
        final float canvasW = wNum.floatValue();
        final float canvasH = hNum.floatValue();
        if (!Float.isFinite(canvasW) || !Float.isFinite(canvasH) || canvasW <= 0.0f || canvasH <= 0.0f) {
            throw new IllegalStateException("Editor model canvas dimensions must be positive.");
        }
        return new Drawables.HitTestBounds(
                canvasW * HIT_TEST_DEFAULT_ORIGIN_RATIO,
                canvasH * HIT_TEST_DEFAULT_ORIGIN_RATIO,
                canvasW * HIT_TEST_DEFAULT_SIZE_RATIO,
                canvasH * HIT_TEST_DEFAULT_SIZE_RATIO);
    }

    static ArtMeshGeometry buildHitTestGeometry(final Drawables.HitTestBounds bounds) {
        final float x0 = bounds.x();
        final float y0 = bounds.y();
        final float x1 = x0 + bounds.width();
        final float y1 = y0 + bounds.height();
        return new ArtMeshGeometry(
                List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1)),
                List.of(
                        new Point2(HIT_TEST_UV_MIN, HIT_TEST_UV_MIN),
                        new Point2(HIT_TEST_UV_MAX, HIT_TEST_UV_MIN),
                        new Point2(HIT_TEST_UV_MAX, HIT_TEST_UV_MAX),
                        new Point2(HIT_TEST_UV_MIN, HIT_TEST_UV_MAX)),
                List.of(0, 1, 2, 0, 2, 3));
    }

    Object findModelImageByGuid(final Object textureManager, final String targetGuid) {
        for (Object image : iterable(
                resolver.invoke("cubism.editor-model.texture-manager.all-model-images", textureManager),
                "Model images")) {
            if (!resolver.isInstance("cubism.editor-model.model-image.class", image)) {
                continue;
            }
            final Object guid = resolver.invoke("cubism.editor-model.model-image.guid", image);
            if (guid != null && targetGuid.equals(guidValue(guid, "model image"))) {
                return image;
            }
        }
        return null;
    }

    Object buildEmptyHitTestModelImage(final Object modelSource, final Object emptyGuid) {
        final Object colorType = resolver.readStaticField("cubism.editor-model.image-color-type.int-argb");
        final Object resource = resolver.construct(
                "cubism.editor-model.image-resource.create", EMPTY_HIT_TEST_PNG_16X16.clone(), colorType, Boolean.TRUE);
        final Object decoded = resolver.invoke("cubism.editor-model.image-resource.image", resource);
        if (decoded == null) {
            throw new IllegalStateException("Cubism empty hit-test image decode produced no image.");
        }
        final Object modelImage = resolver.construct(
                "cubism.editor-model.model-image.create", modelSource, HIT_TEST_EMPTY_IMAGE_NAME, emptyGuid);
        if (!resolver.isInstance("cubism.editor-model.model-image.class", modelImage)) {
            throw unavailable("Editor empty model-image construction is invalid.");
        }
        final Object companion = resolver.readStaticField("cubism.editor-model.model-image-filter-env.companion");
        final Object imageOutput =
                resolver.invoke("cubism.editor-model.model-image-filter-env.output-image", companion);
        final Object transformOutput =
                resolver.invoke("cubism.editor-model.model-image-filter-env.output-transform", companion);
        final Object filter = resolver.invoke("cubism.editor-model.model-image.input-filter", modelImage);
        final Object imageValue = resolver.construct(
                "cubism.editor-model.filter-value.create",
                FILTER_VALUE_IMAGE_NAME,
                resolver.invoke("cubism.editor-model.filter-value.id", imageOutput),
                null);
        final Object imageInstance = resolver.invoke(
                "cubism.editor-model.filter-set.add-filter",
                filter,
                resolver.construct("cubism.editor-model.empty-filter.create", imageValue),
                null);
        resolver.invoke(
                "cubism.editor-model.filter-instance.set-input",
                imageInstance,
                imageValue,
                resolver.construct("cubism.editor-model.const-value-connector.create", resource));
        resolver.invoke(
                "cubism.editor-model.filter-set.connect-env-output", filter, imageInstance, imageValue, imageOutput);
        final Object transformValue = resolver.construct(
                "cubism.editor-model.filter-value.create",
                FILTER_VALUE_TRANSFORM_NAME,
                resolver.invoke("cubism.editor-model.filter-value.id", transformOutput),
                null);
        final Object transformInstance = resolver.invoke(
                "cubism.editor-model.filter-set.add-filter",
                filter,
                resolver.construct("cubism.editor-model.empty-filter.create", transformValue),
                null);
        resolver.invoke(
                "cubism.editor-model.filter-instance.set-input",
                transformInstance,
                transformValue,
                resolver.construct(
                        "cubism.editor-model.const-value-connector.create",
                        resolver.construct("cubism.editor-model.caffine.create")));
        resolver.invoke(
                "cubism.editor-model.filter-set.connect-env-output",
                filter,
                transformInstance,
                transformValue,
                transformOutput);
        resolver.invoke(
                "cubism.editor-model.filter-set.verify",
                filter,
                Boolean.TRUE,
                resolver.construct("cubism.editor-model.verify-collector.create"));
        return modelImage;
    }

    EditorUndoContribution hitTestEmptyImageContribution(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Object modelSource,
            final Object textureManager,
            final Object systemGroup,
            final boolean ownsGroup,
            final Object emptyModelImage,
            final String emptyGuidValue) {
        final Object[] undoables = new Object[2];
        return new EditorUndoContribution(
                "cubism.art-mesh.hit-test.init-empty-image",
                binding.modelIdentity() + ":model-image:" + emptyGuidValue,
                CREATE_HIT_TEST_ART_MESH_ACTION,
                (edit, transactionLabel) -> {
                    if (ownsGroup) {
                        final int groupIndex = iterableSize(
                                resolver.invoke(
                                        "cubism.editor-model.texture-manager.model-image-groups", textureManager),
                                "Model image groups");
                        final Object groupUndo = resolver.construct(
                                "cubism.editor-model.undo-add-remove-model-image-group.create",
                                modelSource,
                                systemGroup,
                                Integer.valueOf(groupIndex),
                                Boolean.TRUE);
                        undoables[0] = groupUndo;
                        resolver.invoke("cubism.texture-atlas.undo.force-redo", groupUndo);
                        requireUndoAccepted(edit, groupUndo, "Hit-Test System group creation");
                    }
                    final int imageIndex = iterableSize(
                            resolver.invoke("cubism.editor-model.model-image-group.model-images", systemGroup),
                            "System group model images");
                    final Object imageUndo = resolver.construct(
                            "cubism.editor-model.undo-add-remove-model-image.create",
                            systemGroup,
                            emptyModelImage,
                            Integer.valueOf(imageIndex),
                            Boolean.TRUE);
                    undoables[1] = imageUndo;
                    resolver.invoke("cubism.texture-atlas.undo.force-redo", imageUndo);
                    requireUndoAccepted(edit, imageUndo, "Hit-Test empty model image creation");
                },
                () -> {},
                () -> registered("cubism.editor-model.texture-manager.model-image-groups", textureManager, systemGroup)
                        && registered(
                                "cubism.editor-model.model-image-group.model-images", systemGroup, emptyModelImage),
                () -> {
                    if (undoables[1] != null
                            && registered(
                                    "cubism.editor-model.model-image-group.model-images",
                                    systemGroup,
                                    emptyModelImage)) {
                        resolver.invoke("cubism.editor-model.undo.execute-undo", undoables[1]);
                    }
                    if (ownsGroup
                            && undoables[0] != null
                            && registered(
                                    "cubism.editor-model.texture-manager.model-image-groups",
                                    textureManager,
                                    systemGroup)) {
                        resolver.invoke("cubism.editor-model.undo.execute-undo", undoables[0]);
                    }
                },
                () -> !registered("cubism.editor-model.model-image-group.model-images", systemGroup, emptyModelImage)
                        && (!ownsGroup
                                || !registered(
                                        "cubism.editor-model.texture-manager.model-image-groups",
                                        textureManager,
                                        systemGroup)),
                EnumSet.of(EditorRefreshRequirement.MARK_DIRTY),
                new HistoryEntryDetail(
                        "Initialize empty hit-test model image",
                        HistoryAction.DetailLevel.FULL,
                        HistoryOrigin.turboism(binding.pluginId(), "cubism.art-mesh.hit-test.init-empty-image"),
                        List.of(new HistoryTarget("MODEL_IMAGE", Optional.of(emptyGuidValue), Optional.empty())),
                        List.of(new HistoryChange(
                                HistoryChange.Operation.ADD,
                                Optional.of(0),
                                Optional.of("modelImage"),
                                Optional.empty(),
                                Optional.of(emptyGuidValue),
                                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                        Optional.empty(),
                        Optional.empty()));
    }

    /**
     * Admits one native Undo snapshot per object inside one edit session.
     *
     * <p>Exact 5.2 and 5.3.02 evidence: handler Undo snapshots are object-scoped, so a batch admits
     * one snapshot per changed object in order inside the single edit session and the host groups
     * those snapshots into one Undo step. One refresh listener rides the last snapshot, so the
     * batch pays one palette refresh instead of one per object.</p>
     */
    @Override
    void writeBatch(
            final String paletteAlias,
            final String kindLabel,
            final Object modelSource,
            final List<Object> objectSources,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism hierarchy edit");
        HostReadEpoch.noteHostWrite();
        final List<Object> sources = List.copyOf(objectSources);
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, action)
                .subject("hierarchy:" + Integer.toHexString(System.identityHashCode(sources.get(0))) + ":" + action)
                .refusalLabel(action)
                .admit((edit, transactionLabel) -> {
                    Object lastUndo = null;
                    for (Object objectSource : sources) {
                        lastUndo = admitObjectUndoSnapshot(
                                edit, modelSource, objectSource, action, paletteAlias, kindLabel);
                    }
                    registerUndoListener(lastUndo, modelSource, paletteAlias);
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        paletteRequirement(paletteAlias),
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }
}
