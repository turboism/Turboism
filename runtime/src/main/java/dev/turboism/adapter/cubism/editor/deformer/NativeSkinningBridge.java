package dev.turboism.adapter.cubism.editor.deformer;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Session-bound bridge invoking the non-interactive Glue Skinning core through {@link EditorAuthoringWriter}. */
public final class NativeSkinningBridge implements SkinningService, DeferredSemanticLifecycleScope.VetoGuarded {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String MESH = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String ROTATION_SOURCE =
            "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource";
    private static final String CONTROLLER_EXT =
            "com.live2d.cubism.doc.model.extension.controller.CControllerExtension";
    private static final String CONTROLLER_CURVE = "com.live2d.cubism.doc.model.extension.controller.CControllerCurve";
    private static final String CURVE_EXTENSION =
            "com.live2d.cubism.doc.model.affecter.glue.deformPathSkinning.CCurveForRotationDeformerExtension";
    private static final String CURVE_EXTENSION_ELEMENT = hostSymbol("nativeSkinningBridge.curveExtensionElementClass");
    private static final String CURVE_ELEMENT_DEFORMER_GUID =
            hostSymbol("nativeSkinningBridge.curveElementDeformerGuid");
    private static final String CURVE_ELEMENT_T = hostSymbol("nativeSkinningBridge.curveElementT");
    private static final String CURVE_ELEMENT_IS_CTRL_PT = hostSymbol("nativeSkinningBridge.curveElementIsCtrlPt");
    private static final String DEFORM_PATH_CURVE_ENTRY = hostSymbol("nativeSkinningBridge.deformPathCurveEntry");
    private static final String DEFORM_PATH_CORE = hostSymbol("nativeSkinningBridge.deformPathCore");
    private static final String DEFORM_PATH_CORE_SINGLETON = hostSymbol("nativeSkinningBridge.deformPathCoreSingleton");
    private static final String DEFORM_PATH_CREATE_METHOD = hostSymbol("nativeSkinningBridge.deformPathCreateMethod");
    private static final String CORE = hostSymbol("nativeSkinningBridge.core");
    private static final String OPTIONS = hostSymbol("nativeSkinningBridge.options");
    private static final String OPTIONS_ALGORITHM_ENUM = hostSymbol("nativeSkinningBridge.optionsAlgorithmEnum");
    private static final String OPTIONS_ALGORITHM_FIELD = hostSymbol("nativeSkinningBridge.optionsAlgorithmField");
    private static final String OPTIONS_POWER_FIELD = hostSymbol("nativeSkinningBridge.optionsPowerField");
    private static final String GROUP = "com.live2d.undo.GroupUndo";
    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String COMPANION = "Companion";
    private static final String SINGLETON = hostSymbol("nativeSkinningBridge.singleton");
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String ALL_DEFORMERS = "getAllDeformers";
    private static final String ALL_GLUES = "getAllGlues";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String GET_GUID = "getGuid";
    private static final String GET_PARENT = "getTargetDeformerSource";
    private static final String GET_MESH = hostSymbol("cModel.getArtMesh");
    private static final String IS_EDITING = "isEditing";
    private static final String IS_LOCKED = "isLockedInHierarchy";
    private static final String POINTS = "getAllPointRefEx";
    private static final String GET_EXTENSIONS = hostSymbol("controllableSource.getExtensions");
    private static final String GET_CURVE_ELEMENTS = hostSymbol("cCurveForRotationDeformerExtension.getCurveElements");
    private static final String GET_EDIT_LEVEL = "getEditLevel";
    private static final String GET_CONTROL_CURVES = "getControlCurves";
    private static final String GET_CURVE_GUID = "getCurveGuid";
    private static final String GET_UUID_STRING = "getUuidString";
    private static final String GET_CURVE_POINTS = "getCurvePoints";
    private static final String OPERATION_ID = "cubism.skinning.apply";
    private static final String OPERATION_ID_DEFORM_PATH = "cubism.skinning.apply-from-deform-path";
    private static final String OPERATION_ID_MULTI = "cubism.skinning.apply-multi";
    private static final String REFUSAL_LABEL = "Skinning.apply";
    private static final String REFUSAL_LABEL_DEFORM_PATH = "Skinning.applyFromDeformPath";
    private static final String REFUSAL_LABEL_MULTI = "Skinning.applyMulti";
    private static final String LABEL = "Turboism Skinning";
    private static final String LABEL_DEFORM_PATH = "Turboism Deform Path Skinning";
    private static final String LABEL_MULTI = "Turboism Multi Skinning";
    private static final String UNAVAILABLE = "Native Skinning is unavailable";
    private static final String WRONG_THREAD = "Skinning requires the Editor UI thread";
    private static final String INVALID_CHAIN =
            "Use a unique parent-first connected rotation chain with at least two members";
    private static final String INVALID_MULTI_MESHES = "Supply at least one unique nonblank ArtMesh identity";
    private static final String INVALID_DEFORM_PATH =
            "Deform path skinning requires an unlocked ArtMesh with a valid deform path curve";
    private static final String AMBIGUOUS_DEFORM_PATH_CURVE =
            "Multiple deform path curves exist on the ArtMesh; specify curveId";
    private static final String MISSING_DEFORM_PATH_CURVE = "The target deform path curveId was not found";
    private static final String INVALID_EDIT_LEVEL = "editLevel must be between 0 and 5";
    private static final String MISSING_TARGET = "The target identity is absent or ambiguous";
    private static final String INVALID_MESH = "Skinning requires an unlocked mesh with existing vertices";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String HOST_FAILURE = "Native Skinning invocation failed";
    private static final int MIN_CHAIN_SIZE = 2;
    private static final int MIN_CURVE_POINTS = 2;
    private static final int MIN_EDIT_LEVEL = 0;
    private static final int MAX_EDIT_LEVEL = 5;

    private static final Set<EditorRefreshRequirement> SKINNING_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private static final ReflectCaches.PerClassLoaderCache<LoaderHandles> HANDLES_CACHE =
            ReflectCaches.perClassLoader(LoaderHandles::new);

    private final ClassLoader hostLoader;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private volatile ModelObjectLifecyclePort modelObjectLifecycle = ModelObjectLifecyclePort.noOp();
    private volatile LoaderHandles cachedHandles;

    /**
     * Creates a session-bound Glue Skinning bridge backed by the verified host classloader and
     * the session's authoring writer and transaction coordinator.
     *
     * @param hostLoader verified host classloader
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     */
    public NativeSkinningBridge(
            final ClassLoader hostLoader,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
    }

    /**
     * Binds the session model-object lifecycle port for four-phase skinning object creation events.
     *
     * @param port the session-owned model-object lifecycle port
     */
    public void bindModelObjectLifecycle(final ModelObjectLifecyclePort port) {
        this.modelObjectLifecycle = Objects.requireNonNull(port, "port");
    }

    static <T> T runWithModelObjectLifecycle(
            final ModelObjectLifecyclePort port,
            final ModelObjectKind primaryKind,
            final String detail,
            final java.util.function.Supplier<T> writeAction,
            final java.util.function.Function<T, List<ModelObjectReference>> createdRefsExtractor) {
        final Optional<String> detailOpt = Optional.of(detail);
        if (port.isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(writeAction, Objects::nonNull);
        }
        final Optional<String> vetoReason = port.veto(
                ModelObjectLifecycleEvent.Operation.CREATE,
                primaryKind,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                detailOpt);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("skinning", vetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    port.before(
                            ModelObjectLifecycleEvent.Operation.CREATE,
                            primaryKind,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            detailOpt);
                    boolean succeeded = false;
                    List<ModelObjectReference> createdRefs = List.of();
                    try {
                        final T result = port.runWithinActiveScope(writeAction);
                        succeeded = true;
                        final List<ModelObjectReference> extracted = createdRefsExtractor.apply(result);
                        createdRefs = extracted == null ? List.of() : extracted;
                        for (final ModelObjectReference ref : createdRefs) {
                            port.on(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    ref.kind(),
                                    Optional.of(ref),
                                    Optional.empty(),
                                    Optional.empty(),
                                    detailOpt);
                        }
                        return result;
                    } finally {
                        if (succeeded && createdRefs.size() == 1) {
                            final ModelObjectReference only = createdRefs.get(0);
                            port.after(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    only.kind(),
                                    Optional.of(only),
                                    Optional.empty(),
                                    Optional.empty(),
                                    true,
                                    detailOpt);
                        } else {
                            port.after(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    primaryKind,
                                    Optional.empty(),
                                    Optional.empty(),
                                    Optional.empty(),
                                    succeeded,
                                    detailOpt);
                        }
                    }
                },
                Objects::nonNull);
    }

    private static List<ModelObjectReference> toRefs(final ModelObjectKind kind, final List<String> createdIds) {
        if (createdIds == null || createdIds.isEmpty()) {
            return List.of();
        }
        final ArrayList<ModelObjectReference> refs = new ArrayList<>(createdIds.size());
        for (final String createdId : createdIds) {
            if (createdId != null && !createdId.isBlank()) {
                refs.add(new ModelObjectReference(kind, createdId));
            }
        }
        return refs;
    }

    private static List<ModelObjectReference> combineRefs(final List<String> rotationIds, final List<String> glueIds) {
        final ArrayList<ModelObjectReference> refs = new ArrayList<>();
        refs.addAll(toRefs(ModelObjectKind.ROTATION_DEFORMER, rotationIds));
        refs.addAll(toRefs(ModelObjectKind.GLUE, glueIds));
        return refs;
    }

    /** Reports connected chains and existing Glues without changing selection or geometry. */
    @Override
    public SkinningService.Inspection inspect() {
        requireUi();
        try {
            final Context context = context();
            final List<?> rotations = list(context.source(), ALL_DEFORMERS).stream()
                    .filter(context.rotationType()::isInstance)
                    .toList();
            final ArrayList<List<String>> chains = new ArrayList<>();
            for (Object rotation : rotations) {
                final ArrayList<String> chain = new ArrayList<>();
                final HashSet<Object> visited = new HashSet<>();
                Object cursor = rotation;
                while (cursor != null && context.rotationType().isInstance(cursor) && visited.add(cursor)) {
                    chain.add(0, id(cursor));
                    cursor = call(cursor, GET_PARENT);
                }
                if (chain.size() >= MIN_CHAIN_SIZE) chains.add(List.copyOf(chain));
            }
            final List<SkinningService.RotationCurveExtension> curveExtensions =
                    collectRotationCurveExtensions(context, rotations);
            return new SkinningService.Inspection(
                    true,
                    ids(list(context.source(), ALL_MESHES)),
                    chains,
                    ids(list(context.source(), ALL_GLUES)),
                    curveExtensions);
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return SkinningService.unavailable().inspect();
        }
    }

    /** Applies Glue Skinning with host default options through the session authoring writer. */
    @Override
    public List<String> apply(final String artMeshId, final List<String> rotationIds) {
        requireUi();
        validateChainInputs(artMeshId, rotationIds);
        return applyValidated(artMeshId, rotationIds, SkinningService.SkinningOptions.defaults());
    }

    /** Applies Glue Skinning with verified native options through the session authoring writer. */
    @Override
    public List<String> apply(final SkinningService.ApplyRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateChainInputs(request.artMeshId(), request.rotationDeformerIds());
        return applyValidated(request.artMeshId(), request.rotationDeformerIds(), request.options());
    }

    /**
     * Generates a rotation deformer chain from an ArtMesh's Deform Path curve, attaches
     * {@code CCurveForRotationDeformerExtension}, and applies non-interactive Glue Skinning inside
     * one Undo group.
     */
    @Override
    public SkinningService.DeformPathSkinningResult applyFromDeformPath(
            final SkinningService.DeformPathSkinningRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateDeformPathInputs(request);
        try {
            final Context context = context();
            if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) {
                throw new IllegalStateException(BUSY);
            }
            final DeformPathHandles dpHandles = context.handles().deformPathHandles();
            final List<?> allMeshes = list(context.source(), ALL_MESHES);
            final ResolvedMesh primaryMesh = resolveAndValidateMesh(context, allMeshes, request.artMeshId());
            final ArrayList<ResolvedMesh> targetMeshes = new ArrayList<>();
            targetMeshes.add(primaryMesh);
            for (final String extraMeshId : request.additionalArtMeshIds()) {
                targetMeshes.add(resolveAndValidateMesh(context, allMeshes, extraMeshId));
            }

            final int targetEditLevel = request.editLevel().isPresent()
                    ? request.editLevel().get()
                    : ((Number) call(context.app(), GET_EDIT_LEVEL)).intValue();
            final Object controllerExtension =
                    findControllerExtension(primaryMesh.source(), dpHandles.controllerExtType(), targetEditLevel);
            if (controllerExtension == null) {
                throw new IllegalArgumentException(INVALID_DEFORM_PATH);
            }
            final List<?> controlCurves = list(controllerExtension, GET_CONTROL_CURVES);
            if (controlCurves == null || controlCurves.isEmpty()) {
                throw new IllegalArgumentException(INVALID_DEFORM_PATH);
            }
            final int selectedCurveIndex = selectCurveIndex(controlCurves, request.curveId());
            final Object selectedCurve = controlCurves.get(selectedCurveIndex);
            final List<?> curvePoints = list(selectedCurve, GET_CURVE_POINTS);
            if (curvePoints == null || curvePoints.size() < MIN_CURVE_POINTS) {
                throw new IllegalArgumentException(INVALID_DEFORM_PATH);
            }

            final Object options = buildNativeOptions(context.loader(), request.options());
            final Object core =
                    context.handles().contextHandles().coreSingletonField().get(null);
            final Method prepare = context.handles().prepareMethod(core.getClass());
            final Method applyMethod = context.handles().applyMethod(core.getClass());
            final Object deformPathCore = dpHandles.coreSingletonField().get(null);

            final ArrayList<Object> curveEntries = new ArrayList<>(controlCurves.size());
            for (final Object curve : controlCurves) {
                curveEntries.add(HostHandleBinder.newInstance(
                        dpHandles.curveEntryCtor(), primaryMesh.mesh(), controllerExtension, curve));
            }

            final Set<String> beforeGlues = new HashSet<>(ids(list(context.source(), ALL_GLUES)));
            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<List<String>> createdRotationsRef = new AtomicReference<>(List.of());
            final AtomicReference<List<String>> createdGluesRef = new AtomicReference<>(List.of());
            final AtomicReference<Optional<SkinningService.RotationCurveExtension>> curveExtRef =
                    new AtomicReference<>(Optional.empty());

            return runWithModelObjectLifecycle(
                    modelObjectLifecycle,
                    ModelObjectKind.ROTATION_DEFORMER,
                    "skinning:create",
                    () -> {
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID_DEFORM_PATH, LABEL_DEFORM_PATH)
                                .subject("art-mesh:" + request.artMeshId())
                                .refusalLabel(REFUSAL_LABEL_DEFORM_PATH)
                                .admit((edit, transactionLabel) -> {
                                    if (edit == null) {
                                        throw new IllegalStateException("Editor authoring edit group is unavailable.");
                                    }
                                    editRef.set(edit);
                                })
                                .mutate(() -> {
                                    try {
                                        final Object rawRotations = invoke(
                                                dpHandles.createRotationsMethod(),
                                                deformPathCore,
                                                curveEntries,
                                                selectedCurveIndex,
                                                context.model(),
                                                primaryMesh.mesh(),
                                                editRef.get());
                                        if (!(rawRotations instanceof List<?> createdRotations)
                                                || createdRotations.size() < MIN_CHAIN_SIZE) {
                                            throw new IllegalStateException(HOST_FAILURE);
                                        }
                                        final Object prepared =
                                                invoke(prepare, core, context.model(), createdRotations);
                                        for (final ResolvedMesh target : targetMeshes) {
                                            invoke(
                                                    applyMethod,
                                                    null,
                                                    core,
                                                    context.model(),
                                                    target.mesh(),
                                                    prepared,
                                                    options,
                                                    editRef.get());
                                        }
                                        final List<String> createdRotationIds = ids(createdRotations);
                                        final List<String> createdGlues =
                                                ids(list(context.source(), ALL_GLUES)).stream()
                                                        .filter(value -> !beforeGlues.contains(value))
                                                        .toList();
                                        final Map<Object, String> guidToId = buildGuidToIdMap(createdRotations);
                                        final Optional<SkinningService.RotationCurveExtension> curveExtension =
                                                readCurveExtensionFromDeformer(
                                                        context, createdRotations.get(0), guidToId);
                                        createdRotationsRef.set(createdRotationIds);
                                        createdGluesRef.set(createdGlues);
                                        curveExtRef.set(curveExtension);
                                    } catch (ReflectiveOperationException | LinkageError failure) {
                                        throw new IllegalStateException(HOST_FAILURE, failure);
                                    }
                                })
                                .verifyApplied(() -> !createdRotationsRef.get().isEmpty()
                                        && !createdGluesRef.get().isEmpty())
                                .restored(() -> gluesRestored(context.source(), createdGluesRef.get())
                                        && deformersRestored(context.source(), createdRotationsRef.get())
                                        && authoringCoordinator.ambientGroupUndoApplied())
                                .refresh(SKINNING_REFRESH)
                                .build());
                        return new SkinningService.DeformPathSkinningResult(
                                request.artMeshId(),
                                createdRotationsRef.get(),
                                createdGluesRef.get(),
                                curveExtRef.get());
                    },
                    result -> combineRefs(result.createdRotationDeformerIds(), result.createdGlueIds()));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    /**
     * Applies non-interactive Glue Skinning to multiple ArtMeshes sharing one parent-first
     * connected rotation chain inside a single Undo group.
     */
    @Override
    public SkinningService.MultiApplyResult applyMulti(final SkinningService.MultiApplyRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateMultiInputs(request.artMeshIds(), request.rotationDeformerIds());
        try {
            final Context context = context();
            if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) {
                throw new IllegalStateException(BUSY);
            }
            final List<?> allMeshes = list(context.source(), ALL_MESHES);
            final ArrayList<ResolvedMesh> targets =
                    new ArrayList<>(request.artMeshIds().size());
            for (final String artMeshId : request.artMeshIds()) {
                targets.add(resolveAndValidateMesh(context, allMeshes, artMeshId));
            }
            final List<Object> chain = resolveAndValidateChain(context, request.rotationDeformerIds());
            final Object options = buildNativeOptions(context.loader(), request.options());
            final Object core =
                    context.handles().contextHandles().coreSingletonField().get(null);
            final Method prepare = context.handles().prepareMethod(core.getClass());
            final Object prepared = invoke(prepare, core, context.model(), chain);
            final Method applyMethod = context.handles().applyMethod(core.getClass());

            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<Map<String, List<String>>> perMeshRef = new AtomicReference<>(Map.of());
            final AtomicReference<List<String>> allCreatedRef = new AtomicReference<>(List.of());

            return runWithModelObjectLifecycle(
                    modelObjectLifecycle,
                    ModelObjectKind.GLUE,
                    "skinning:create",
                    () -> {
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID_MULTI, LABEL_MULTI)
                                .subject("art-meshes:" + String.join(",", request.artMeshIds()))
                                .refusalLabel(REFUSAL_LABEL_MULTI)
                                .admit((edit, transactionLabel) -> {
                                    if (edit == null) {
                                        throw new IllegalStateException("Editor authoring edit group is unavailable.");
                                    }
                                    editRef.set(edit);
                                })
                                .mutate(() -> {
                                    try {
                                        final LinkedHashMap<String, List<String>> perMesh = new LinkedHashMap<>();
                                        final ArrayList<String> allCreated = new ArrayList<>();
                                        for (final ResolvedMesh target : targets) {
                                            final Set<String> beforeMesh =
                                                    new HashSet<>(ids(list(context.source(), ALL_GLUES)));
                                            invoke(
                                                    applyMethod,
                                                    null,
                                                    core,
                                                    context.model(),
                                                    target.mesh(),
                                                    prepared,
                                                    options,
                                                    editRef.get());
                                            final List<String> createdForMesh =
                                                    ids(list(context.source(), ALL_GLUES)).stream()
                                                            .filter(value -> !beforeMesh.contains(value))
                                                            .toList();
                                            perMesh.put(target.id(), createdForMesh);
                                            allCreated.addAll(createdForMesh);
                                        }
                                        perMeshRef.set(Collections.unmodifiableMap(perMesh));
                                        allCreatedRef.set(List.copyOf(allCreated));
                                    } catch (ReflectiveOperationException | LinkageError failure) {
                                        throw new IllegalStateException(HOST_FAILURE, failure);
                                    }
                                })
                                .verifyApplied(() -> !allCreatedRef.get().isEmpty()
                                        && perMeshRef.get().size() == targets.size()
                                        && perMeshRef.get().values().stream().noneMatch(List::isEmpty))
                                .restored(() -> gluesRestored(context.source(), allCreatedRef.get())
                                        && authoringCoordinator.ambientGroupUndoApplied())
                                .refresh(SKINNING_REFRESH)
                                .build());
                        return new SkinningService.MultiApplyResult(perMeshRef.get(), allCreatedRef.get());
                    },
                    result -> toRefs(ModelObjectKind.GLUE, result.allCreatedGlueIds()));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    private List<String> applyValidated(
            final String artMeshId,
            final List<String> rotationIds,
            final SkinningService.SkinningOptions skinningOptions) {
        try {
            final Context context = context();
            if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) {
                throw new IllegalStateException(BUSY);
            }
            final Object meshSource = find(list(context.source(), ALL_MESHES), artMeshId);
            final Object guid = call(meshSource, GET_GUID);
            final Object mesh = invoke(
                    context.handles().getMeshMethod(context.model().getClass(), guid.getClass()),
                    context.model(),
                    guid);
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))
                    || list(mesh, POINTS).isEmpty()) {
                throw new IllegalArgumentException(INVALID_MESH);
            }
            final List<?> deformers = list(context.source(), ALL_DEFORMERS);
            final ArrayList<Object> chain = new ArrayList<>();
            Object previous = null;
            for (String rotationId : rotationIds) {
                final Object rotation = find(deformers, rotationId);
                if (!context.rotationType().isInstance(rotation)
                        || Boolean.TRUE.equals(call(rotation, IS_LOCKED))
                        || (previous != null && call(rotation, GET_PARENT) != previous)) {
                    throw new IllegalArgumentException(INVALID_CHAIN);
                }
                chain.add(rotation);
                previous = rotation;
            }
            final Object options = buildNativeOptions(context.loader(), skinningOptions);
            final Object core =
                    context.handles().contextHandles().coreSingletonField().get(null);
            final Method prepare = context.handles().prepareMethod(core.getClass());
            final Object prepared = invoke(prepare, core, context.model(), chain);
            final Method applyMethod = context.handles().applyMethod(core.getClass());
            final Set<String> before = new HashSet<>(ids(list(context.source(), ALL_GLUES)));
            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<List<String>> createdRef = new AtomicReference<>(List.of());

            return runWithModelObjectLifecycle(
                    modelObjectLifecycle,
                    ModelObjectKind.GLUE,
                    "skinning:create",
                    () -> {
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, LABEL)
                                .subject("art-mesh:" + artMeshId)
                                .refusalLabel(REFUSAL_LABEL)
                                .admit((edit, transactionLabel) -> {
                                    if (edit == null) {
                                        throw new IllegalStateException("Editor authoring edit group is unavailable.");
                                    }
                                    editRef.set(edit);
                                })
                                .mutate(() -> {
                                    try {
                                        invoke(
                                                applyMethod,
                                                null,
                                                core,
                                                context.model(),
                                                mesh,
                                                prepared,
                                                options,
                                                editRef.get());
                                        final List<String> created = ids(list(context.source(), ALL_GLUES)).stream()
                                                .filter(value -> !before.contains(value))
                                                .toList();
                                        createdRef.set(created);
                                    } catch (ReflectiveOperationException | LinkageError failure) {
                                        throw new IllegalStateException(HOST_FAILURE, failure);
                                    }
                                })
                                .verifyApplied(() -> !createdRef.get().isEmpty())
                                .restored(() -> gluesRestored(context.source(), createdRef.get())
                                        && authoringCoordinator.ambientGroupUndoApplied())
                                .refresh(SKINNING_REFRESH)
                                .build());
                        return createdRef.get();
                    },
                    created -> toRefs(ModelObjectKind.GLUE, created));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    /**
     * Instantiates and populates Cubism's native {@code GlueSkinningSetting} using verified
     * {@code host-symbols.json} field and enum mappings. Fails closed with
     * {@link UnsupportedOperationException} if any native signature or enum constant changes.
     *
     * @param loader host class loader
     * @param skinningOptions skinning options to apply (or {@code null} for defaults)
     * @return newly instantiated native {@code GlueSkinningSetting}
     */
    public static Object buildNativeOptions(
            final ClassLoader loader, final SkinningService.SkinningOptions skinningOptions) {
        final SkinningService.SkinningOptions checked =
                skinningOptions == null ? SkinningService.SkinningOptions.defaults() : skinningOptions;
        try {
            final OptionsHandles optionsHandles = handlesFor(loader).optionsHandles();
            final Object nativeOptions = HostHandleBinder.newInstance(optionsHandles.optionsCtor());
            final String algorithmName = checked.weightAlgorithm().name();
            Object algorithmConstant = null;
            final Object[] enumConstants = optionsHandles.algorithmEnumType().getEnumConstants();
            if (enumConstants != null) {
                for (final Object candidate : enumConstants) {
                    if (candidate instanceof Enum<?> enumValue && algorithmName.equals(enumValue.name())) {
                        algorithmConstant = candidate;
                        break;
                    }
                }
            }
            if (algorithmConstant == null) {
                throw new UnsupportedOperationException(
                        "Native Skinning algorithm enum missing constant " + algorithmName);
            }
            optionsHandles.algorithmField().set(nativeOptions, algorithmConstant);
            optionsHandles.powerField().setFloat(nativeOptions, checked.power());
            return nativeOptions;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException("Native Skinning options signature mismatch", failure);
        }
    }

    private static boolean gluesRestored(final Object source, final List<String> createdGlues) {
        if (createdGlues == null || createdGlues.isEmpty()) {
            return true;
        }
        try {
            final Set<String> current = new HashSet<>(ids(list(source, ALL_GLUES)));
            for (String glueId : createdGlues) {
                if (current.contains(glueId)) {
                    return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private static boolean deformersRestored(final Object source, final List<String> createdDeformers) {
        if (createdDeformers == null || createdDeformers.isEmpty()) {
            return true;
        }
        try {
            final Set<String> current = new HashSet<>(ids(list(source, ALL_DEFORMERS)));
            for (String deformerId : createdDeformers) {
                if (current.contains(deformerId)) {
                    return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private static ResolvedMesh resolveAndValidateMesh(
            final Context context, final List<?> allMeshes, final String artMeshId)
            throws ReflectiveOperationException {
        final Object meshSource = find(allMeshes, artMeshId);
        final Object guid = call(meshSource, GET_GUID);
        final Object mesh = invoke(
                context.handles().getMeshMethod(context.model().getClass(), guid.getClass()), context.model(), guid);
        if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))
                || list(mesh, POINTS).isEmpty()) {
            throw new IllegalArgumentException(INVALID_MESH);
        }
        return new ResolvedMesh(artMeshId, meshSource, mesh);
    }

    private static List<Object> resolveAndValidateChain(final Context context, final List<String> rotationIds)
            throws ReflectiveOperationException {
        final List<?> deformers = list(context.source(), ALL_DEFORMERS);
        final ArrayList<Object> chain = new ArrayList<>(rotationIds.size());
        Object previous = null;
        for (final String rotationId : rotationIds) {
            final Object rotation = find(deformers, rotationId);
            if (!context.rotationType().isInstance(rotation)
                    || Boolean.TRUE.equals(call(rotation, IS_LOCKED))
                    || (previous != null && call(rotation, GET_PARENT) != previous)) {
                throw new IllegalArgumentException(INVALID_CHAIN);
            }
            chain.add(rotation);
            previous = rotation;
        }
        return chain;
    }

    private static Object findControllerExtension(
            final Object meshSource, final Class<?> controllerExtType, final int editLevel)
            throws ReflectiveOperationException {
        final List<?> extensions = list(meshSource, GET_EXTENSIONS);
        if (extensions == null) {
            return null;
        }
        for (final Object ext : extensions) {
            if (controllerExtType.isInstance(ext) && ((Number) call(ext, GET_EDIT_LEVEL)).intValue() == editLevel) {
                return ext;
            }
        }
        return null;
    }

    private static int selectCurveIndex(final List<?> controlCurves, final Optional<String> curveId)
            throws ReflectiveOperationException {
        if (curveId.isEmpty()) {
            if (controlCurves.size() > 1) {
                throw new IllegalArgumentException(AMBIGUOUS_DEFORM_PATH_CURVE);
            }
            return 0;
        }
        final String requestedId = curveId.get();
        for (int i = 0; i < controlCurves.size(); i++) {
            final Object curve = controlCurves.get(i);
            final Object guid = call(curve, GET_CURVE_GUID);
            final String uuid = guid == null ? null : (String) call(guid, GET_UUID_STRING);
            if (requestedId.equals(uuid)) {
                return i;
            }
        }
        throw new IllegalArgumentException(MISSING_DEFORM_PATH_CURVE);
    }

    private static List<SkinningService.RotationCurveExtension> collectRotationCurveExtensions(
            final Context context, final List<?> rotations) {
        if (rotations.isEmpty()) {
            return List.of();
        }
        final CurveExtensionHandles curveHandles;
        try {
            curveHandles = context.handles().curveExtensionHandles();
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return List.of();
        }
        try {
            final Map<Object, String> guidToId = buildGuidToIdMap(rotations);
            final ArrayList<SkinningService.RotationCurveExtension> results = new ArrayList<>();
            for (final Object rotation : rotations) {
                readCurveExtensionFromDeformer(context, curveHandles, rotation, guidToId)
                        .ifPresent(results::add);
            }
            return List.copyOf(results);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return List.of();
        }
    }

    private static Optional<SkinningService.RotationCurveExtension> readCurveExtensionFromDeformer(
            final Context context, final Object rotationSource, final Map<Object, String> guidToId)
            throws ReflectiveOperationException {
        final CurveExtensionHandles curveHandles = context.handles().curveExtensionHandles();
        return readCurveExtensionFromDeformer(context, curveHandles, rotationSource, guidToId);
    }

    private static Optional<SkinningService.RotationCurveExtension> readCurveExtensionFromDeformer(
            final Context context,
            final CurveExtensionHandles curveHandles,
            final Object rotationSource,
            final Map<Object, String> guidToId)
            throws ReflectiveOperationException {
        if (HostHandleBinder.findMethod(rotationSource.getClass(), GET_EXTENSIONS) == null) {
            return Optional.empty();
        }
        final List<?> extensions = list(rotationSource, GET_EXTENSIONS);
        if (extensions == null) {
            return Optional.empty();
        }
        for (final Object ext : extensions) {
            if (!curveHandles.extensionType().isInstance(ext)) {
                continue;
            }
            final List<?> rawElements = (List<?>) invoke(curveHandles.getCurveElementsMethod(), ext);
            final ArrayList<SkinningService.CurveExtensionElement> elements = new ArrayList<>();
            if (rawElements != null) {
                for (final Object element : rawElements) {
                    if (!curveHandles.elementType().isInstance(element)) {
                        continue;
                    }
                    final Object deformerGuid = invoke(curveHandles.elementDeformerGuidMethod(), element);
                    final String deformerId =
                            guidToId.getOrDefault(deformerGuid, deformerGuid == null ? "" : deformerGuid.toString());
                    final float t = ((Number) invoke(curveHandles.elementTMethod(), element)).floatValue();
                    final boolean ctrlPt = Boolean.TRUE.equals(invoke(curveHandles.elementIsCtrlPtMethod(), element));
                    elements.add(new SkinningService.CurveExtensionElement(deformerId, t, ctrlPt));
                }
            }
            return Optional.of(new SkinningService.RotationCurveExtension(id(rotationSource), elements));
        }
        return Optional.empty();
    }

    private static Map<Object, String> buildGuidToIdMap(final List<?> rotations) throws ReflectiveOperationException {
        final HashMap<Object, String> map = new HashMap<>(rotations.size() * 2);
        for (final Object rotation : rotations) {
            final Object guid = call(rotation, GET_GUID);
            if (guid != null) {
                map.put(guid, id(rotation));
            }
        }
        return map;
    }

    private static void validateDeformPathInputs(final SkinningService.DeformPathSkinningRequest request) {
        if (request.artMeshId() == null || request.artMeshId().isBlank()) {
            throw new IllegalArgumentException(INVALID_DEFORM_PATH);
        }
        if (request.curveId().isPresent() && request.curveId().get().isBlank()) {
            throw new IllegalArgumentException(MISSING_DEFORM_PATH_CURVE);
        }
        if (request.editLevel().isPresent()) {
            final int level = request.editLevel().get();
            if (level < MIN_EDIT_LEVEL || level > MAX_EDIT_LEVEL) {
                throw new IllegalArgumentException(INVALID_EDIT_LEVEL);
            }
        }
        final HashSet<String> seen = new HashSet<>();
        seen.add(request.artMeshId());
        for (final String extra : request.additionalArtMeshIds()) {
            if (extra == null || extra.isBlank() || !seen.add(extra)) {
                throw new IllegalArgumentException(INVALID_MULTI_MESHES);
            }
        }
    }

    private static void validateMultiInputs(final List<String> artMeshIds, final List<String> rotationIds) {
        if (artMeshIds == null
                || artMeshIds.isEmpty()
                || artMeshIds.stream().anyMatch(v -> v == null || v.isBlank())
                || new HashSet<>(artMeshIds).size() != artMeshIds.size()) {
            throw new IllegalArgumentException(INVALID_MULTI_MESHES);
        }
        if (rotationIds == null
                || rotationIds.size() < MIN_CHAIN_SIZE
                || rotationIds.stream().anyMatch(v -> v == null || v.isBlank())
                || new HashSet<>(rotationIds).size() != rotationIds.size()) {
            throw new IllegalArgumentException(INVALID_CHAIN);
        }
    }

    private static void validateChainInputs(final String artMeshId, final List<String> rotationIds) {
        if (artMeshId == null
                || artMeshId.isBlank()
                || rotationIds == null
                || rotationIds.size() < MIN_CHAIN_SIZE
                || rotationIds.stream().anyMatch(v -> v == null || v.isBlank())
                || new HashSet<>(rotationIds).size() != rotationIds.size()) {
            throw new IllegalArgumentException(INVALID_CHAIN);
        }
    }

    private Context context() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
        final LoaderHandles handles = handles();
        final ContextHandles ctxHandles = handles.contextHandles();
        final Object companion = ctxHandles.appCompanionField().get(null);
        final Object app = call(companion, INSTANCE);
        if (app == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object mode = call(app, CURRENT_MODE);
        if (!ctxHandles.mainModeType().isInstance(mode)) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object model = call(call(app, CURRENT_VIEW), GET_MODEL);
        return new Context(loader, handles, app, mode, model, call(model, GET_SOURCE), ctxHandles.rotationType());
    }

    private LoaderHandles handles() {
        LoaderHandles handles = this.cachedHandles;
        if (handles == null) {
            handles = handlesFor(this.hostLoader);
            this.cachedHandles = handles;
        }
        return handles;
    }

    private static LoaderHandles handlesFor(final ClassLoader loader) {
        return HANDLES_CACHE.get(loader);
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return HostClassCache.load(loader, name, false);
    }

    private static Object call(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Method method = HostHandleBinder.findMethod(receiver.getClass(), name);
        if (method == null) throw new NoSuchMethodException(name);
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... arguments)
            throws ReflectiveOperationException {
        try {
            return HostHandleBinder.invokeMethod(method, receiver, arguments);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }

    private static List<?> list(final Object receiver, final String name) throws ReflectiveOperationException {
        return (List<?>) call(receiver, name);
    }

    private static String id(final Object value) throws ReflectiveOperationException {
        return (String) call(call(value, GET_ID), ID_STRING);
    }

    private static List<String> ids(final List<?> values) throws ReflectiveOperationException {
        final ArrayList<String> result = new ArrayList<>();
        for (Object value : values) result.add(id(value));
        return List.copyOf(result);
    }

    private static Object find(final List<?> values, final String identity) throws ReflectiveOperationException {
        Object found = null;
        for (Object value : values) {
            if (identity.equals(id(value))) {
                if (found != null) throw new IllegalArgumentException(MISSING_TARGET);
                found = value;
            }
        }
        if (found == null) throw new IllegalArgumentException(MISSING_TARGET);
        return found;
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException(WRONG_THREAD);
    }

    private record ContextHandles(
            Field appCompanionField,
            Class<?> mainModeType,
            Class<?> modelType,
            Field coreSingletonField,
            Class<?> rotationType) {}

    private record OptionsHandles(
            Constructor<?> optionsCtor, Class<?> algorithmEnumType, Field algorithmField, Field powerField) {}

    private record DeformPathHandles(
            Class<?> controllerExtType,
            Constructor<?> curveEntryCtor,
            Field coreSingletonField,
            Method createRotationsMethod) {}

    private record CurveExtensionHandles(
            Class<?> extensionType,
            Method getCurveElementsMethod,
            Class<?> elementType,
            Method elementDeformerGuidMethod,
            Method elementTMethod,
            Method elementIsCtrlPtMethod) {}

    private record ResolvedMesh(String id, Object source, Object mesh) {}

    private record GetMeshKey(Class<?> modelType, Class<?> guidType) {}

    private static final class LoaderHandles {
        private final ClassLoader loader;
        private volatile ContextHandles contextHandles;
        private volatile OptionsHandles optionsHandles;
        private volatile DeformPathHandles deformPathHandles;
        private volatile CurveExtensionHandles curveExtensionHandles;
        private final ConcurrentMap<GetMeshKey, Method> getMeshMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> prepareMethods = new ConcurrentHashMap<>();
        private final ConcurrentMap<Class<?>, Method> applyMethods = new ConcurrentHashMap<>();

        LoaderHandles(final ClassLoader loader) {
            this.loader = loader;
        }

        ContextHandles contextHandles() throws ReflectiveOperationException {
            ContextHandles resolved = this.contextHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> appType = type(loader, APP);
            final Field companionField = HostHandleBinder.publicField(appType, COMPANION);
            final Class<?> mainModeType = type(loader, MAIN_MODE);
            final Class<?> modelType = type(loader, MODEL);
            final Class<?> coreType = type(loader, CORE);
            final Field coreSingletonField = HostHandleBinder.publicField(coreType, SINGLETON);
            HostHandleBinder.publicMethod(
                    coreType,
                    SINGLETON,
                    modelType,
                    type(loader, MESH),
                    List.class,
                    type(loader, OPTIONS),
                    type(loader, GROUP));
            final Method applyMethod = HostHandleBinder.open(NonInteractiveSkinningCore.resolve(coreType));
            applyMethods.putIfAbsent(coreType, applyMethod);
            final Class<?> rotationType = type(loader, ROTATION_SOURCE);
            resolved = new ContextHandles(companionField, mainModeType, modelType, coreSingletonField, rotationType);
            this.contextHandles = resolved;
            return resolved;
        }

        OptionsHandles optionsHandles() throws ReflectiveOperationException {
            OptionsHandles resolved = this.optionsHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> optionsType = type(loader, OPTIONS);
            final Class<?> algorithmEnumType = type(loader, OPTIONS_ALGORITHM_ENUM);
            if (!algorithmEnumType.isEnum()) {
                throw new UnsupportedOperationException(
                        "Native Skinning algorithm type is not an enum: " + algorithmEnumType.getName());
            }
            final Constructor<?> optionsCtor = HostHandleBinder.publicConstructor(optionsType);
            final Field algorithmField = HostHandleBinder.declaredField(optionsType, OPTIONS_ALGORITHM_FIELD);
            if (algorithmField.getType() != algorithmEnumType) {
                throw new UnsupportedOperationException("Native Skinning algorithm field type mismatch: "
                        + algorithmField.getType().getName());
            }
            final Field powerField = HostHandleBinder.declaredField(optionsType, OPTIONS_POWER_FIELD);
            if (powerField.getType() != float.class) {
                throw new UnsupportedOperationException("Native Skinning power field type mismatch: "
                        + powerField.getType().getName());
            }
            HostHandleBinder.open(algorithmField);
            HostHandleBinder.open(powerField);
            resolved = new OptionsHandles(optionsCtor, algorithmEnumType, algorithmField, powerField);
            this.optionsHandles = resolved;
            return resolved;
        }

        DeformPathHandles deformPathHandles() throws ReflectiveOperationException {
            DeformPathHandles resolved = this.deformPathHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> meshType = type(loader, MESH);
            final Class<?> modelType = type(loader, MODEL);
            final Class<?> groupType = type(loader, GROUP);
            final Class<?> controllerExtType = type(loader, CONTROLLER_EXT);
            final Class<?> controllerCurveType = type(loader, CONTROLLER_CURVE);
            final Class<?> curveEntryType = type(loader, DEFORM_PATH_CURVE_ENTRY);
            final Constructor<?> curveEntryCtor = HostHandleBinder.publicConstructor(
                    curveEntryType, meshType, controllerExtType, controllerCurveType);
            final Class<?> coreType = type(loader, DEFORM_PATH_CORE);
            final Field coreSingletonField = HostHandleBinder.publicField(coreType, DEFORM_PATH_CORE_SINGLETON);
            final Method createMethod = HostHandleBinder.open(HostHandleBinder.declaredMethodMember(
                    coreType, DEFORM_PATH_CREATE_METHOD, List.class, int.class, modelType, meshType, groupType));
            resolved = new DeformPathHandles(controllerExtType, curveEntryCtor, coreSingletonField, createMethod);
            this.deformPathHandles = resolved;
            return resolved;
        }

        CurveExtensionHandles curveExtensionHandles() throws ReflectiveOperationException {
            CurveExtensionHandles resolved = this.curveExtensionHandles;
            if (resolved != null) {
                return resolved;
            }
            final Class<?> extensionType = type(loader, CURVE_EXTENSION);
            final Method getCurveElementsMethod = HostHandleBinder.publicMethod(extensionType, GET_CURVE_ELEMENTS);
            final Class<?> elementType = type(loader, CURVE_EXTENSION_ELEMENT);
            final Method elementDeformerGuidMethod =
                    HostHandleBinder.publicMethod(elementType, CURVE_ELEMENT_DEFORMER_GUID);
            final Method elementTMethod = HostHandleBinder.publicMethod(elementType, CURVE_ELEMENT_T);
            final Method elementIsCtrlPtMethod = HostHandleBinder.publicMethod(elementType, CURVE_ELEMENT_IS_CTRL_PT);
            resolved = new CurveExtensionHandles(
                    extensionType,
                    getCurveElementsMethod,
                    elementType,
                    elementDeformerGuidMethod,
                    elementTMethod,
                    elementIsCtrlPtMethod);
            this.curveExtensionHandles = resolved;
            return resolved;
        }

        Method getMeshMethod(final Class<?> modelType, final Class<?> guidType) throws NoSuchMethodException {
            final GetMeshKey key = new GetMeshKey(modelType, guidType);
            final Method cached = getMeshMethods.get(key);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(modelType, GET_MESH, guidType);
            final Method existing = getMeshMethods.putIfAbsent(key, resolved);
            return existing == null ? resolved : existing;
        }

        Method prepareMethod(final Class<?> coreClass) throws ReflectiveOperationException {
            final Method cached = prepareMethods.get(coreClass);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.publicMethod(
                    coreClass, SINGLETON, contextHandles().modelType(), List.class);
            final Method existing = prepareMethods.putIfAbsent(coreClass, resolved);
            return existing == null ? resolved : existing;
        }

        Method applyMethod(final Class<?> coreClass) throws ReflectiveOperationException {
            final Method cached = applyMethods.get(coreClass);
            if (cached != null) {
                return cached;
            }
            final Method resolved = HostHandleBinder.open(NonInteractiveSkinningCore.resolve(coreClass));
            final Method existing = applyMethods.putIfAbsent(coreClass, resolved);
            return existing == null ? resolved : existing;
        }
    }

    private record Context(
            ClassLoader loader,
            LoaderHandles handles,
            Object app,
            Object mode,
            Object model,
            Object source,
            Class<?> rotationType) {}
}
