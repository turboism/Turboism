package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.history.HierarchyRelationCapture;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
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
final class EditorObjectHierarchyEditAccess {

    private static final int MAX_OBJECT_ID_LENGTH = 128;

    private static final String OPERATION_ID = "cubism.hierarchy.write";

    private static final String CREATE_PART_ACTION = "Turboism: Create Part";
    private static final String CREATE_ART_MESH_ACTION = "Turboism: Create ArtMesh";
    private static final String CREATE_HIT_TEST_ART_MESH_ACTION = "Turboism: Create Hit-Test ArtMesh";
    private static final String CREATE_WARP_ACTION = "Turboism: Create Warp Deformer";
    private static final String CREATE_ROTATION_ACTION = "Turboism: Create Rotation Deformer";
    private static final String CREATE_GLUE_ACTION = "Turboism: Create Glue";
    private static final String SET_NAME_ACTION = "Turboism: Rename ";
    private static final String SET_PARENT_ACTION = "Turboism: Set Parent ";
    private static final String EXPAND_PARTS_PALETTE_METHOD = "expandByObjectGuidPartsPalette";
    private static final String HIT_TEST_SYSTEM_GROUP_NAME = "System";
    private static final String HIT_TEST_EMPTY_IMAGE_NAME = "EmptyImage";
    private static final float HIT_TEST_DEFAULT_ORIGIN_RATIO = 0.25f;
    private static final float HIT_TEST_DEFAULT_SIZE_RATIO = 0.5f;
    private static final float HIT_TEST_UV_MIN = 0.49f;
    private static final float HIT_TEST_UV_MAX = 0.51f;
    private static final int APPEND_EXTENSION_INDEX = -1;
    private static final String FILTER_VALUE_IMAGE_NAME = "Image";
    private static final String FILTER_VALUE_TRANSFORM_NAME = "Transform";
    /** Minimal valid 16x16 transparent RGBA PNG used to lazily initialize EMPTY_MODEL_IMAGE. */
    private static final byte[] EMPTY_HIT_TEST_PNG_16X16 = new byte[] {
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

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard currentGuard;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> authoringBinding;
    private final EditorAuthoringWriter authoringWriter;

    EditorObjectHierarchyEditAccess(final VerifiedMemberResolver resolver, final EditorModelGuard currentGuard) {
        this(resolver, currentGuard, null, null);
    }

    EditorObjectHierarchyEditAccess(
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

    // ------------------------------------------------------------------
    // create
    // ------------------------------------------------------------------

    CreatedSource createPartSource(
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

    CreatedSource createGlueSource(
            final String identity,
            final Object modelSource,
            final Object model,
            final String requestedName,
            final Object drawableASource,
            final Object drawableBSource) {
        return createGlueSource(
                identity, modelSource, model, requestedName, drawableASource, drawableBSource, List.of());
    }

    CreatedSource createGlueSource(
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

    List<CreatedSource> createPartSources(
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

    List<CreatedSource> createArtMeshSources(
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

    CreatedSource createArtMeshSource(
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

    CreatedSource createArtMeshSource(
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
     */
    CreatedSource createHitTestArtMeshSource(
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

    private void participateOrExecuteHitTest(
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

    private Object resolveHitTestParentPart(final Object modelSource, final Drawables.HitTestArtMeshRequest request) {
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

    private Drawables.HitTestBounds resolveHitTestBounds(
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

    private static ArtMeshGeometry buildHitTestGeometry(final Drawables.HitTestBounds bounds) {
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

    private Object findModelImageByGuid(final Object textureManager, final String targetGuid) {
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

    private Object findModelImageGroupByName(final Object textureManager, final String groupName) {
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

    private Object buildEmptyHitTestModelImage(final Object modelSource, final Object emptyGuid) {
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

    private EditorUndoContribution hitTestEmptyImageContribution(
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

    private String guidValue(final Object guid, final String label) {
        final Object raw = resolver.invoke("cubism.editor-model.guid.value", guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw unavailable("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    private int iterableSize(final Object rawCollection, final String label) {
        int count = 0;
        for (Object ignored : iterable(rawCollection, label)) {
            count++;
        }
        return count;
    }

    CreatedSource createArtPathSource(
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

    private void initializeArtPath(final Object source, final ArtPathGeometry geometry, final Object modelSource) {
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

    void selectArtMeshSources(final String identity, final Object model, final List<Object> sources) {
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

    private void initializePart(final Object source, final Object modelSource) {
        final Object form = resolver.construct("cubism.editor-model.part-form.create", source, null);
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.part-source.keyforms");
    }

    private void initializeGlue(final Object source, final Object modelSource) {
        final Object form = resolver.construct("cubism.editor-model.glue-form.create", source, null);
        initializeKeyformSource(source, form, modelSource, "cubism.editor-model.glue-source.keyforms");
    }

    private Object initializeArtMesh(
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

    private void initializeWarp(final Object source, final Object modelSource, final WarpGrid grid) {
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

    private void initializeRotation(
            final Object source, final Object modelSource, final RotationDeformerForm requestedForm) {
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

    private void initializeKeyformSource(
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

    CreatedSource createWarpSource(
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

    CreatedSource createWarpSource(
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

    CreatedSource createRotationSource(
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

    private void attachToParent(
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

    void remove(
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
    void applyToChildren(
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

    private void requireRemovedByGuid(final Object modelSource, final String targetGuidValue) {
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

    private Object requireCurrentApplyToChildrenState(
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

    private void requireCurrentDeformerInstance(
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

    void setName(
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
    int renameAll(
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

    /**
     * One conditional rename inside a batch.
     *
     * @param id the object identity used in diagnostics
     * @param source the object source to rename
     * @param expectedName the name the caller observed
     * @param replacementName the name to apply
     */
    record RenameTarget(String id, Object source, String expectedName, String replacementName) {
        RenameTarget {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(expectedName, "expectedName");
            Objects.requireNonNull(replacementName, "replacementName");
        }
    }

    private String localName(final Object nodeSource, final String kindLabel) {
        final Object value =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.local-name", nodeSource);
        if (value == null) return "";
        if (!(value instanceof String name)) {
            throw unavailable("Editor " + kindLabel + " display name is invalid.");
        }
        return name;
    }

    // ------------------------------------------------------------------
    // reparent — native addChild (Part parent) or native target-deformer relation
    // ------------------------------------------------------------------

    void setParent(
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
    private void scheduleExpandTargetPartInPalette(final Object nodeSource, final Object parentSource) {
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

    private void writeLegacyParent(
            final Object model,
            final Object modelSource,
            final Object nodeSource,
            final Object parentSource,
            final boolean parentIsDeformer,
            final int index,
            final String kindLabel) {
        write(
                "cubism.editor-model.complete-pack.update-deformer-palette",
                kindLabel,
                modelSource,
                nodeSource,
                SET_PARENT_ACTION + kindLabel,
                () -> {
                    if (parentIsDeformer) {
                        final Object parentGuid =
                                resolver.invoke("cubism.editor-model.parameter-controllable-source.guid", parentSource);
                        if (NativeDeformerReparentBridge.isAvailable(model, nodeSource, parentGuid)) {
                            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                            NativeDeformerReparentBridge.reparentPreservingWorldSpace(
                                    model, nodeSource, parentGuid, null);
                        } else {
                            resolver.invoke(
                                    "cubism.editor-model.parameter-controllable-source.set-target-deformer-guid",
                                    nodeSource,
                                    parentGuid);
                        }
                    } else {
                        resolver.invoke(
                                "cubism.editor-model.part-source.add-child",
                                parentSource,
                                nodeSource,
                                Integer.valueOf(index));
                    }
                },
                () -> parentIsDeformer
                        ? resolver.invoke(
                                        "cubism.editor-model.parameter-controllable-source.target-deformer-source",
                                        nodeSource)
                                == parentSource
                        : resolver.invoke("cubism.editor-model.part-source.parent", nodeSource) == parentSource);
    }

    /**
     * Read-only native ancestor walk. A cycle is rejected by us with a clear exception because
     * the native {@code addChild}/{@code setTargetDeformerGuid} members do not guard against
     * ancestor cycles themselves (javap evidence, 2026-08-05).
     */
    private void rejectCycle(final Object nodeSource, final Object parentSource, final boolean parentIsDeformer) {
        if (parentIsDeformer) {
            final Iterable<?> deformerAncestors = iterable(
                    resolver.invoke(
                            "cubism.editor-model.parameter-controllable-source.all-parent-deformers", parentSource),
                    "Editor Deformer ancestor chain");
            for (Object ancestor : deformerAncestors) {
                if (ancestor == nodeSource) throw cycle(parentSource);
            }
            rejectPartChainCycle(nodeSource, parentSource);
            return;
        }
        rejectPartChainCycle(nodeSource, parentSource);
    }

    private void rejectPartChainCycle(final Object nodeSource, final Object parentSource) {
        Object current = parentSource;
        final java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
        while (current != null && !visited.containsKey(current)) {
            visited.put(current, Boolean.TRUE);
            if (current == nodeSource) throw cycle(parentSource);
            final Object targetDeformer = resolver.invoke(
                    "cubism.editor-model.parameter-controllable-source.target-deformer-source", current);
            if (targetDeformer != null) {
                if (targetDeformer == nodeSource) throw cycle(parentSource);
                for (Object ancestor : iterable(
                        resolver.invoke(
                                "cubism.editor-model.parameter-controllable-source.all-parent-deformers",
                                targetDeformer),
                        "Editor Deformer ancestor chain")) {
                    if (ancestor == nodeSource) throw cycle(parentSource);
                }
            }
            current = resolver.invoke("cubism.editor-model.part-source.parent", current);
        }
    }

    // ------------------------------------------------------------------
    // native Undo skeleton
    // ------------------------------------------------------------------

    private void write(
            final String paletteAlias,
            final String kindLabel,
            final Object modelSource,
            final Object objectSource,
            final String action,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        writeBatch(paletteAlias, kindLabel, modelSource, List.of(objectSource), action, mutation, verifyApplied);
    }

    /**
     * Admits one native Undo snapshot per object inside one edit session.
     *
     * <p>Exact 5.2 and 5.3.02 evidence: handler Undo snapshots are object-scoped, so a batch admits
     * one snapshot per changed object in order inside the single edit session and the host groups
     * those snapshots into one Undo step. One refresh listener rides the last snapshot, so the
     * batch pays one palette refresh instead of one per object.</p>
     */
    private void writeBatch(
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

    /**
     * Admits the native Undo entry for a captured relation.
     *
     * <p>Part membership attaches through the host Part handler, whose
     * {@code addChild}/{@code addPartChild} pair performs the detach/attach and hands back the Undo
     * entry that restores it. A plain {@code CPartSource.addChild} changes both parents without
     * recording restorable state, and a parent-owned all-edit entry does not restore the relation
     * either (verified on exact 5.3.02 hosts). Deformer membership stays on the child, whose
     * target-deformer state Undo does restore.</p>
     */
    private void admitRelationUndo(
            final Object edit,
            final Object modelSource,
            final Object childSource,
            final HierarchyRelationCapture.Plan plan,
            final String transactionLabel,
            final String kindLabel) {
        final String palette = "cubism.editor-model.complete-pack.update-deformer-palette";
        if (!plan.attachesThroughPartHandler()) {
            admitObjectUndo(edit, modelSource, childSource, transactionLabel, palette, kindLabel + " hierarchy");
            return;
        }
        final Object parentSource = plan.requestedMembershipParent().orElseThrow();
        final Object parentHandler = resolver.invoke("cubism.editor-model.part-source.handler", parentSource);
        if (!resolver.isInstance("cubism.editor-model.part-handler.class", parentHandler)) {
            throw unavailable("Editor Part Undo handler is unavailable.");
        }
        final Object attachUndo = resolver.invoke(
                "cubism.editor-model.part-handler.add-part-child",
                parentHandler,
                childSource,
                Integer.valueOf(plan.requestedIndex()));
        requireUndoAccepted(edit, attachUndo, kindLabel + " hierarchy");
        registerUndoListener(attachUndo, modelSource, palette);
    }

    private void admitObjectUndo(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String transactionLabel,
            final String paletteAlias,
            final String operation) {
        final Object objectUndo =
                admitObjectUndoSnapshot(edit, modelSource, objectSource, transactionLabel, paletteAlias, operation);
        registerUndoListener(objectUndo, modelSource, paletteAlias);
    }

    /**
     * Admits one object's Undo snapshot without registering its refresh listener.
     *
     * @return the admitted native Undo object
     */
    private Object admitObjectUndoSnapshot(
            final Object edit,
            final Object modelSource,
            final Object objectSource,
            final String transactionLabel,
            final String paletteAlias,
            final String operation) {
        final Object handler =
                resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", objectSource);
        if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", handler)) {
            throw unavailable("Editor object Undo handler is unavailable.");
        }
        final Object objectUndo = resolver.invoke(
                "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                handler,
                transactionLabel);
        requireUndoAccepted(edit, objectUndo, operation);
        return objectUndo;
    }

    /** Registers the instance refresh a native Undo/Redo of one relation or object entry triggers. */
    private void registerUndoListener(final Object undo, final Object modelSource, final String paletteAlias) {
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, paletteAlias);
            return null;
        });
        resolver.invoke("cubism.editor-model.undo.add-listener", undo, listener);
    }

    /**
     * ArtMesh creation contributes to the ambient authoring root (or opens a standalone
     * transaction when no root is active). The admitted Undo object performs the actual
     * attachment/registration — exactly as the raw skeleton did — while the contribution
     * surface makes the scope record the change so a root transaction commits it once.
     */
    private void writeCreatedArtMeshSource(
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer) {
        writeCreatedSourceThroughCoordinator(
                modelSource,
                objectSource,
                objectId,
                objectName,
                parentSource,
                index,
                action,
                paletteAlias,
                operation,
                parentIsDeformer,
                "cubism.art-mesh.create",
                "art-mesh",
                "cubism.editor-model.model-source.all-art-meshes",
                "Create ArtMesh " + objectName,
                "ART_MESH",
                "artMesh");
    }

    private void writeCreatedSourceThroughCoordinator(
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer,
            final String contributionOperationId,
            final String contributionIdentitySegment,
            final String registeredAlias,
            final String historyLabel,
            final String targetKind,
            final String changeField) {
        writeCreatedSourceThroughCoordinator(
                null,
                modelSource,
                objectSource,
                objectId,
                objectName,
                parentSource,
                index,
                action,
                paletteAlias,
                operation,
                parentIsDeformer,
                null,
                contributionOperationId,
                contributionIdentitySegment,
                registeredAlias,
                historyLabel,
                targetKind,
                changeField);
    }

    private void writeCreatedSourceThroughCoordinator(
            final Object model,
            final Object modelSource,
            final Object objectSource,
            final String objectId,
            final String objectName,
            final Object parentSource,
            final int index,
            final String action,
            final String paletteAlias,
            final String operation,
            final boolean parentIsDeformer,
            final Object nativeReparentTargetGuid,
            final String contributionOperationId,
            final String contributionIdentitySegment,
            final String registeredAlias,
            final String historyLabel,
            final String targetKind,
            final String changeField) {
        final boolean nativePartAttachment = EditorReviewedGeneration.admits(resolver)
                && (CREATE_PART_ACTION.equals(action)
                        || CREATE_ART_MESH_ACTION.equals(action)
                        || CREATE_WARP_ACTION.equals(action)
                        || CREATE_ROTATION_ACTION.equals(action))
                && !parentIsDeformer;
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object modelHandler = resolver.invoke("cubism.editor-model.model-source.handler", modelSource);
        if (modelHandler == null) {
            throw unavailable("Editor model Undo handler is unavailable.");
        }
        final Object parentHandler;
        if (parentSource == null || parentIsDeformer) {
            parentHandler = null;
        } else {
            parentHandler = resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", parentSource);
            if (!resolver.isInstance("cubism.editor-model.parameter-controllable-handler.class", parentHandler)) {
                throw unavailable("Editor parent Undo handler is unavailable.");
            }
        }
        if (nativePartAttachment && !resolver.isInstance("cubism.editor-model.part-handler.class", parentHandler)) {
            throw unavailable("Editor Part attachment Undo handler is unavailable.");
        }
        final Object listener = resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
            refresh(app, paletteAlias);
            return null;
        });
        final EditorAuthoringTransactionCoordinator.Binding binding =
                Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final Object[] admittedUndo = new Object[2];
        authoringCoordinator.mutateCreated(
                binding,
                objectSource,
                new EditorUndoContribution(
                        contributionOperationId,
                        binding.modelIdentity() + ":" + contributionIdentitySegment + ":" + objectId,
                        action,
                        (edit, transactionLabel) -> {
                            final Object addUndo = nativePartAttachment
                                    ? resolver.invoke(
                                            "cubism.editor-model.part-handler.add-part-child",
                                            parentHandler,
                                            objectSource,
                                            Integer.valueOf(index))
                                    : resolver.invoke(
                                            "cubism.editor-model.model-handler.add-source-undo",
                                            modelHandler,
                                            objectSource,
                                            Integer.valueOf(index));
                            admittedUndo[0] = addUndo;
                            // The scope already owns this contribution: a rejected
                            // admission is reverted by recovery (compensation below),
                            // not here.
                            requireUndoAccepted(edit, addUndo, operation);
                            if (nativeReparentTargetGuid != null && model != null) {
                                resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                                NativeDeformerReparentBridge.reparentPreservingWorldSpace(
                                        model, objectSource, nativeReparentTargetGuid, edit);
                            }
                            if (!nativePartAttachment && parentHandler != null) {
                                final Object parentUndo = resolver.invoke(
                                        "cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit",
                                        parentHandler,
                                        action);
                                admittedUndo[1] = parentUndo;
                                requireUndoAccepted(edit, parentUndo, operation + " parent attachment");
                            }
                            resolver.invoke("cubism.editor-model.undo.add-listener", addUndo, listener);
                        },
                        () -> {
                            if (!nativePartAttachment && parentSource != null) {
                                attachToParent(objectSource, parentSource, parentIsDeformer, index);
                            }
                            resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource);
                        },
                        () -> registered(registeredAlias, modelSource, objectSource),
                        () -> {
                            // undo.execute-undo is verified only on 5.3.02 (mapped in the
                            // Part-create alias set, which authorizes every 5.3.02
                            // ArtMesh create). On 5.2.03 there is no verified revert
                            // primitive, so a residue left by a broken native abort is
                            // reported as RECOVERY_FAILED instead of a false ROLLED_BACK.
                            if (admittedUndo[0] != null && EditorReviewedGeneration.admits(resolver)) {
                                if (admittedUndo[1] != null) {
                                    resolver.invoke("cubism.editor-model.undo.execute-undo", admittedUndo[1]);
                                }
                                resolver.invoke("cubism.editor-model.undo.execute-undo", admittedUndo[0]);
                            }
                        },
                        () -> !registered(registeredAlias, modelSource, objectSource)
                                && (parentSource == null
                                        || parentIsDeformer
                                        || !registered(
                                                "cubism.editor-model.part-source.children",
                                                parentSource,
                                                objectSource)),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                historyLabel,
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.turboism(binding.pluginId(), contributionOperationId),
                                List.of(new HistoryTarget(targetKind, Optional.of(objectId), Optional.of(objectName))),
                                List.of(new HistoryChange(
                                        HistoryChange.Operation.ADD,
                                        Optional.of(0),
                                        Optional.of(changeField),
                                        Optional.empty(),
                                        Optional.of(objectId),
                                        new HistoryEditContext(
                                                HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                                Optional.empty(),
                                Optional.empty())));
    }

    private void publishCreatedBatch(
            final Object modelSource,
            final List<CreatedSource> created,
            final List<String> names,
            final List<Object> parents,
            final String family,
            final String targetKind,
            final String registeredAlias) {
        final String operationId = "cubism." + (family.equals("Part") ? "part" : "art-mesh") + ".create-many";
        final var handlers = new java.util.IdentityHashMap<Object, Object>();
        for (Object parent : parents) {
            if (handlers.containsKey(parent)) continue;
            Object handler = resolver.invoke("cubism.editor-model.parameter-controllable-source.handler", parent);
            if (!resolver.isInstance("cubism.editor-model.part-handler.class", handler))
                throw unavailable("Editor Part attachment Undo handler is unavailable.");
            handlers.put(parent, handler);
        }
        final var binding = Objects.requireNonNull(authoringBinding.get(), "authoring binding");
        final var admitted = new ArrayList<Object>();
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final var targets = new ArrayList<HistoryTarget>();
        final var changes = new ArrayList<HistoryChange>();
        for (int index = 0; index < Math.min(created.size(), 64); index++) {
            targets.add(
                    new HistoryTarget(targetKind, Optional.of(created.get(index).id()), Optional.of(names.get(index))));
            changes.add(new HistoryChange(
                    HistoryChange.Operation.ADD,
                    Optional.of(index),
                    Optional.of(family.equals("Part") ? "part" : "artMesh"),
                    Optional.empty(),
                    Optional.of(created.get(index).id()),
                    new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())));
        }
        authoringCoordinator.mutateCreatedMany(
                binding,
                created.stream().map(CreatedSource::source).toList(),
                new EditorUndoContribution(
                        operationId,
                        binding.modelIdentity() + ":batch:" + created.get(0).id(),
                        "Turboism: Create " + family + " batch",
                        (edit, label) -> {
                            for (int index = 0; index < created.size(); index++) {
                                var item = created.get(index);
                                final Object undo = resolver.invoke(
                                        "cubism.editor-model.part-handler.add-part-child",
                                        handlers.get(parents.get(index)),
                                        item.source(),
                                        Integer.valueOf(-1));
                                // Own eager insertion even if Undo admission rejects this item.
                                admitted.add(undo);
                                requireUndoAccepted(edit, undo, "Batch " + family + " creation");
                            }
                            if (authoringCoordinator.claimRootUndoListener(
                                    binding, edit, "hierarchy.create-many.refresh")) {
                                final Object listener = resolver.createFunctionalProxy(
                                        "cubism.editor-model.undo-listener.class", ignored -> {
                                            resolver.invoke(
                                                    "cubism.editor-model.model-source.update-instances", modelSource);
                                            refresh(app, "cubism.editor-model.complete-pack.update-part-palette");
                                            return null;
                                        });
                                if (Boolean.FALSE.equals(
                                        resolver.invoke("cubism.editor-model.undo.add-listener", edit, listener)))
                                    throw unavailable("Editor rejected batch insertion Undo listener.");
                            }
                        },
                        () -> resolver.invoke("cubism.editor-model.model-source.update-instances", modelSource),
                        () -> createdBatchMembership(modelSource, parents, created, registeredAlias, true),
                        () -> {
                            for (int index = admitted.size() - 1; index >= 0; index--)
                                if (admitted.get(index) != null)
                                    resolver.invoke("cubism.editor-model.undo.execute-undo", admitted.get(index));
                        },
                        () -> createdBatchMembership(modelSource, parents, created, registeredAlias, false),
                        EnumSet.of(
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY),
                        new HistoryEntryDetail(
                                "Create " + created.size() + " " + family + " objects",
                                created.size() <= 64
                                        ? HistoryAction.DetailLevel.FULL
                                        : HistoryAction.DetailLevel.PARTIAL,
                                HistoryOrigin.turboism(binding.pluginId(), operationId),
                                targets,
                                changes,
                                Optional.empty(),
                                created.size() <= 64
                                        ? Optional.empty()
                                        : Optional.of("history.detail.transaction-limit"))));
    }

    private boolean createdBatchMembership(
            final Object modelSource,
            final List<Object> parents,
            final List<CreatedSource> created,
            final String registeredAlias,
            final boolean present) {
        final Set<Object> sources = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Object item : iterable(resolver.invoke(registeredAlias, modelSource), "Created source set"))
            sources.add(item);
        final var children = new java.util.IdentityHashMap<Object, Set<Object>>();
        for (Object parent : parents) {
            if (children.containsKey(parent)) continue;
            final Set<Object> items = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (Object item :
                    iterable(resolver.invoke("cubism.editor-model.part-source.children", parent), "Part children"))
                items.add(item);
            children.put(parent, items);
        }
        for (int index = 0; index < created.size(); index++) {
            Object item = created.get(index).source();
            if (sources.contains(item) != present
                    || children.get(parents.get(index)).contains(item) != present) return false;
        }
        return true;
    }

    private boolean registered(final String alias, final Object modelSource, final Object objectSource) {
        for (Object existing : iterable(resolver.invoke(alias, modelSource), "Editor source collection")) {
            if (existing == objectSource) return true;
        }
        return false;
    }

    private static EditorRefreshRequirement paletteRequirement(final String paletteAlias) {
        return "cubism.editor-model.complete-pack.update-part-palette".equals(paletteAlias)
                ? EditorRefreshRequirement.PART_PALETTE
                : EditorRefreshRequirement.DEFORMER_PALETTE;
    }

    private void requireUndoAccepted(final Object edit, final Object undo, final String operation) {
        final Object accepted = resolver.invoke("cubism.editor-model.undo.add", edit, undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + operation + " Undo entry.");
        }
    }

    private void refresh(final Object app, final String paletteAlias) {
        final Object completePack = resolver.invoke("cubism.editor-model.app-controller.complete-pack", app);
        resolver.invoke(paletteAlias, completePack, Boolean.TRUE);
        resolver.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
    }

    // ------------------------------------------------------------------
    // gates and helpers
    // ------------------------------------------------------------------

    private boolean editAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.REQUIRED_ALIASES);
    }

    private boolean applyToChildrenAuthorized() {
        if (resolver.isCompatibilityBinding()) {
            return false;
        }
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.APPLY_TO_CHILDREN_CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.APPLY_TO_CHILDREN_REQUIRED_ALIASES);
    }

    private void requireApplyToChildrenAuthorized() {
        if (!applyToChildrenAuthorized()) {
            throw new UnsupportedOperationException(
                    "Apply deformer to child elements is unavailable without exact verified host evidence.");
        }
    }

    boolean relationCaptureAvailable() {
        return authoringCoordinator != null
                && authoringBinding != null
                && editAuthorized()
                && resolver.authorizesFeature(
                        EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorHistoryReadSelectorContract.CAPABILITY_ID,
                        EditorHistoryReadSelectorContract.REQUIRED_ALIASES);
    }

    private boolean renameAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.RENAME_REQUIRED_ALIASES);
    }

    private boolean artMeshCreateAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID,
                EditorReviewedGeneration.admits(resolver)
                        ? EditorObjectHierarchyEditSelectorContract.ART_MESH_PART_CREATE_5302_REQUIRED_ALIASES
                        : EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_REQUIRED_ALIASES);
    }

    private boolean hitTestArtMeshCreateAuthorized() {
        return authoringCoordinator != null
                && authoringBinding != null
                && EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectHierarchyEditSelectorContract.ART_MESH_CREATE_CAPABILITY_ID,
                        EditorObjectHierarchyEditSelectorContract.HIT_TEST_ART_MESH_CREATE_REQUIRED_ALIASES);
    }

    private void requireHitTestArtMeshCreateAuthorized() {
        if (!hitTestArtMeshCreateAuthorized()) {
            throw unavailable("Hit-Test ArtMesh creation is unavailable without exact verified host evidence.");
        }
    }

    private boolean glueCreateAuthorized() {
        return resolver.authorizesFeature(
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                EditorObjectHierarchyEditSelectorContract.GLUE_CREATE_REQUIRED_ALIASES);
    }

    void requireCreateSupported(final ModelObjectCreateRequest request) {
        final ModelObjectCreateRequest checked = Objects.requireNonNull(request, "request");
        if (checked instanceof ModelObjectCreateRequest.ArtMesh artMesh) {
            Objects.requireNonNull(artMesh.geometry(), "geometry");
            flatten(artMesh.geometry().positions());
            flatten(artMesh.geometry().uvs());
            requireArtMeshCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.ArtPath artPath) {
            Objects.requireNonNull(artPath.geometry(), "geometry");
            requireArtPathCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.Glue glue) {
            Objects.requireNonNull(glue.drawableA(), "drawableA");
            Objects.requireNonNull(glue.drawableB(), "drawableB");
            if (glue.drawableA().equals(glue.drawableB())) {
                throw new IllegalArgumentException("Glue targets drawableA and drawableB must be distinct ArtMeshes.");
            }
            requireGlueCreateAuthorized();
            return;
        }
        if (checked instanceof ModelObjectCreateRequest.WarpDeformer warp) {
            requireGrid(warp.grid());
        } else if (checked instanceof ModelObjectCreateRequest.RotationDeformer rotation) {
            Objects.requireNonNull(rotation.form(), "form");
        }
        requireEditAuthorized();
    }

    private void requireEditAuthorized() {
        if (!editAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor object-hierarchy editing is unavailable without exact verified host evidence.");
        }
    }

    private void requireRenameAuthorized() {
        if (!renameAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor object renaming is unavailable without exact verified host evidence.");
        }
    }

    private void requireArtMeshCreateAuthorized() {
        if (!artMeshCreateAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor ArtMesh creation is unavailable without exact verified host evidence.");
        }
    }

    private void requireArtPathCreateAuthorized() {
        if (!editAuthorized()
                || !resolver.authorizesFeature(
                        EditorArtPathSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathSelectorContract.CAPABILITY_ID,
                        EditorArtPathSelectorContract.REQUIRED_ALIASES)
                || !resolver.authorizesFeature(
                        EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathAuthoringSelectorContract.CAPABILITY_ID,
                        EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor ArtPath creation requires exact verified Cubism 5.0+ host evidence.");
        }
    }

    private void requireGlueCreateAuthorized() {
        if (!glueCreateAuthorized()) {
            throw new UnsupportedOperationException(
                    "Editor Glue creation is unavailable without exact verified host evidence.");
        }
    }

    private String nextObjectId(final Object modelSource, final String prefix, final String name) {
        final Set<String> existing = new HashSet<>();
        for (Object source : iterable(
                resolver.invoke("cubism.editor-model.model-source.all-objects", modelSource),
                "Editor object collection")) {
            existing.add(objectId(source));
        }
        return nextObjectId(existing, prefix, name);
    }

    private String nextObjectId(final Set<String> existing, final String prefix, final String name) {
        final String base = truncate(prefix + slug(name), MAX_OBJECT_ID_LENGTH - 8);
        if (!existing.contains(base)) return base;
        for (int suffix = 2; suffix < 1_000_000; suffix++) {
            final String candidate = truncate(base, MAX_OBJECT_ID_LENGTH - 8) + "_" + suffix;
            if (!existing.contains(candidate)) return candidate;
        }
        throw new IllegalStateException("Could not allocate a unique Cubism ArtMesh ID.");
    }

    private void setObjectId(final Object source, final String family, final String id) {
        final String idAlias;
        final String setterAlias;
        switch (family) {
            case "Part" -> {
                idAlias = "cubism.editor-model.part-id.create";
                setterAlias = "cubism.editor-model.part-source.set-id";
            }
            case "ArtMesh", "ArtPath" -> {
                idAlias = "cubism.editor-model.drawable-id.create";
                setterAlias = "cubism.editor-model.drawable-source.set-id";
            }
            case "Deformer" -> {
                idAlias = "cubism.editor-model.deformer-id.create";
                setterAlias = "cubism.editor-model.deformer-source.set-id";
            }
            case "Glue" -> {
                idAlias = "cubism.editor-model.glue-id.create";
                setterAlias = "cubism.editor-model.glue-source.set-id";
            }
            default -> throw new IllegalArgumentException("Unsupported Editor object ID family: " + family);
        }
        resolver.invoke(setterAlias, source, resolver.construct(idAlias, id));
    }

    private String objectId(final Object source) {
        final Object id = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", source);
        final Object value = resolver.invoke("cubism.editor-model.id.value", id);
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Editor object ID is invalid.");
        }
        return text;
    }

    static WarpGrid defaultWarpGrid(final int rows, final int columns) {
        if (rows <= 0 || columns <= 0) {
            throw new IllegalArgumentException("rows and columns must be positive");
        }
        final int pointCount = Math.multiplyExact(Math.addExact(rows, 1), Math.addExact(columns, 1));
        final ArrayList<Point2> points = new ArrayList<>(pointCount);
        for (int row = 0; row <= rows; row++) {
            for (int column = 0; column <= columns; column++) {
                points.add(new Point2(column / (float) columns - 0.5F, row / (float) rows - 0.5F));
            }
        }
        return new WarpGrid(rows, columns, false, points);
    }

    private static float[] flatten(final List<Point2> points) {
        final List<Point2> checked = Objects.requireNonNull(points, "points");
        final float[] values = new float[Math.multiplyExact(checked.size(), 2)];
        for (int index = 0; index < points.size(); index++) {
            values[index * 2] = points.get(index).x();
            values[index * 2 + 1] = points.get(index).y();
        }
        return values;
    }

    private static String slug(final String name) {
        final StringBuilder result = new StringBuilder();
        boolean upper = true;
        for (int offset = 0; offset < name.length(); ) {
            final int codePoint = name.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint < 128 && Character.isLetterOrDigit(codePoint)) {
                final char value = (char) codePoint;
                result.append(upper ? Character.toUpperCase(value) : value);
                upper = false;
            } else {
                upper = true;
            }
        }
        return result.isEmpty() ? "Object" : result.toString();
    }

    private static String truncate(final String value, final int maximum) {
        return value.length() <= maximum ? value : value.substring(0, maximum);
    }

    private static String requireName(final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        return name;
    }

    private static WarpGrid requireGrid(final WarpGrid value) {
        final WarpGrid grid = Objects.requireNonNull(value, "grid");
        final long rows = Math.addExact((long) grid.rows(), 1L);
        final long columns = Math.addExact((long) grid.columns(), 1L);
        final long expected = Math.multiplyExact(rows, columns);
        if (expected != grid.controlPoints().size()) {
            throw new IllegalArgumentException("controlPoints size must equal (rows + 1) * (columns + 1)");
        }
        flatten(grid.controlPoints());
        return grid;
    }

    private static String requireValidGuidValue(final Object rawValue, final String subject) {
        if (!(rawValue instanceof String value) || value.isBlank()) {
            throw new IllegalStateException(subject + " GUID value is invalid; the Apply deformer to child elements "
                    + "operation must not proceed or report success.");
        }
        return value;
    }

    private static Iterable<?> iterable(final Object value, final String label) {
        if (!(value instanceof Iterable<?> iterable)) {
            throw unavailable(label + " is unavailable.");
        }
        final ArrayList<Object> copy = new ArrayList<>();
        iterable.forEach(copy::add);
        return List.copyOf(copy);
    }

    private static IllegalArgumentException cycle(final Object parentSource) {
        return new IllegalArgumentException(
                "Cycle rejected: the requested parent is inside the node's own subtree (native source "
                        + parentSource.getClass().getName() + ").");
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    record CreatedSource(String id, Object source) {
        CreatedSource {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
            Objects.requireNonNull(source, "source");
        }
    }
}
