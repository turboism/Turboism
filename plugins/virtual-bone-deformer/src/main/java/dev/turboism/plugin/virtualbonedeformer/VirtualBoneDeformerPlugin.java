package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompilationPlan;
import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompiler;
import dev.turboism.plugin.virtualbonedeformer.baking.SdkWarpDeformerBakeExecutor;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.export.IsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.SdkIsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.VirtualBoneExportOrchestrator;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneTargetBinder;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayInteractionController;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayScene;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.plugin.virtualbonedeformer.solver.SkeletalPhysicsState;
import dev.turboism.plugin.virtualbonedeformer.storage.BoneDeformerProjectRecognizer;
import dev.turboism.plugin.virtualbonedeformer.storage.VirtualBoneRigStore;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.Location;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObject;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectAction;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectHandler;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectStatus;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectType;
import dev.turboism.sdk.ui.deformertree.DeformerTreeParentTarget;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectHandler;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Official Turboism plugin delivering a Spine 2D-style Virtual Bone Deformer ("骨骼变形器") as
 * non-intrusive syntactic sugar over Live2D Cubism Editor.
 *
 * <p>Architecture highlights:</p>
 * <ul>
 *   <li><strong>Zero-Intrusion External Data</strong>: all bone hierarchies, skinning weights,
 *       FK/IK/Transform constraints, and 4-DOF skeletal physics configs are stored strictly in
 *       external sidecar JSON keyed by {@code modelGuid}; nothing is persisted into {@code .cmo3}
 *       files.</li>
 *   <li><strong>Strictly Event-Driven</strong>: reacts exclusively to Cubism document, parameter,
 *       selection, Inspector, overlay pointer, and export lifecycle events — zero timers or
 *       polling loops.</li>
 *   <li><strong>Isolated Export Baking</strong>: intercepts {@code .moc3} / {@code .motion3}
 *       exports via {@link ExportLifecycleEvent} and bakes virtual bone deformations on an
 *       isolated copy without mutating the source {@code .cmo3} document or host Undo stack.</li>
 * </ul>
 */
public final class VirtualBoneDeformerPlugin implements CubismPlugin {

    /** Custom Parts tree object type identifier for virtual bone nodes. */
    public static final String CUSTOM_TYPE_ID = "dev.turboism.virtual-bone";

    /** Canvas overlay contribution identifier. */
    public static final String OVERLAY_ID = "virtual-bone-deformer.canvas-overlay";

    /** Context-menu action identifier for creating a new virtual bone rig. */
    public static final String ACTION_CREATE_RIG = "virtual-bone-deformer.create-rig";

    static final String NODE_ACTION_CREATE_CHILD = "create-child-bone";
    static final String NODE_ACTION_EDIT = "edit-bone";
    static final String NODE_ACTION_BIND_TARGET = "bind-target";
    static final String NODE_ACTION_ADD_IK = "add-ik-constraint";
    static final String NODE_ACTION_ADD_TRANSFORM = "add-transform-constraint";
    static final String NODE_ACTION_CONFIGURE_PHYSICS = "configure-physics";
    static final String NODE_ACTION_BAKE_WARP = "bake-to-warp";
    static final String NODE_ACTION_COMPILE_NATIVE = "compile-native";
    static final String NODE_ACTION_RESET_POSE = "reset-pose";
    static final String NODE_ACTION_TOGGLE_ENABLED = "toggle-enabled";
    static final String NODE_ACTION_DETACH_PARENT = "detach-parent";
    static final String NODE_ACTION_CLEAR_NATIVE_CHILDREN = "clear-native-children";
    static final String NODE_ACTION_DELETE = "delete-bone";

    private static final String STATUS_ID = "virtual-bone-deformer.status";
    private static final int MENU_PRIORITY_CREATE_RIG = 220;
    private static final int OVERLAY_PRIORITY = 100;
    private static final double DEFAULT_BONE_LENGTH = 80.0;
    private static final long STORAGE_TIMEOUT_SECONDS = 5L;
    private static final String NODE_ID_SEPARATOR = "::";

    private static final Set<ObjectKind> SUPPORTED_MENU_KINDS =
            Set.of(ObjectKind.ART_MESH, ObjectKind.WARP_DEFORMER, ObjectKind.ROTATION_DEFORMER);
    private static final List<Location> MENU_LOCATIONS =
            List.of(Location.PART_TAB, Location.DEFORMER_TAB, Location.WORKSPACE_OBJECT);

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n;
    private PartsTreeCustomObjectRegistry partsTreeRegistry;
    private DeformerTreeCustomObjectRegistry deformerTreeRegistry;
    private UiHostCapabilityService uiHost;
    private VirtualBoneExportOrchestrator exportOrchestrator;

    private final Map<String, Map<String, VirtualBoneRig>> rigsByModel = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> recognizedBoneDeformerIdsByModel = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Double>> liveParamValuesByModel = new ConcurrentHashMap<>();
    private final Map<String, SkeletalPhysicsState> physicsStateByModel = new ConcurrentHashMap<>();
    private final LazyOverlayCache overlayCache = new LazyOverlayCache();
    private final Map<String, SelectionSummary> lastSelectionByModel = new ConcurrentHashMap<>();
    private final Map<String, String> documentIdToModelGuid = new ConcurrentHashMap<>();
    private final List<Registration> registrations = new ArrayList<>();
    private final AtomicBoolean enabled = new AtomicBoolean();
    private volatile String selectedBoneNodeId;
    private volatile VirtualBoneExportOrchestrator.ExportBakeReport lastExportReport;
    private volatile boolean lastCompilationSucceeded;
    private volatile CanvasOverlaySurface overlaySurface;
    private volatile boolean canvasOverlayReady;
    private volatile ActiveBoneDrag activeBoneDrag;

    private record ActiveBoneDrag(
            String modelGuid, BoneOverlayScene.ManipulationHandle handle, VirtualBoneRig initialRig) {}

    /** Creates a new {@code VirtualBoneDeformerPlugin} instance. */
    public VirtualBoneDeformerPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.i18n = context.localization();
    }

    @Override
    public void enable() {
        this.partsTreeRegistry =
                context.services().find(PartsTreeCustomObjectRegistry.class).orElse(null);
        this.deformerTreeRegistry =
                context.services().find(DeformerTreeCustomObjectRegistry.class).orElse(null);
        this.uiHost = context.services().find(UiHostCapabilityService.class).orElse(null);
        if (this.exportOrchestrator == null) {
            this.exportOrchestrator =
                    new VirtualBoneExportOrchestrator(new SdkIsolatedExportHostOperations(context, logger));
        }
        enabled.set(true);

        registerPartsTreeType();
        registerDeformerTreeType();
        registerCanvasOverlay();
        registerActionsAndContextMenus();
        loadActiveModelRigsIfPresent();
        logger.info("VirtualBoneDeformerPlugin enabled");
    }

    @Override
    public void disable() {
        enabled.set(false);
        for (final String modelGuid : List.copyOf(rigsByModel.keySet())) {
            unloadModelRigs(modelGuid);
        }
        for (final Registration registration : registrations) {
            try {
                registration.close();
            } catch (final RuntimeException ignored) {
                // Best-effort cleanup during plugin shutdown.
            }
        }
        registrations.clear();
        rigsByModel.clear();
        recognizedBoneDeformerIdsByModel.clear();
        liveParamValuesByModel.clear();
        physicsStateByModel.clear();
        overlayCache.clear();
        lastSelectionByModel.clear();
        documentIdToModelGuid.clear();
        selectedBoneNodeId = null;
        exportOrchestrator = null;
        lastCompilationSucceeded = false;
        activeBoneDrag = null;
        overlaySurface = null;
        canvasOverlayReady = false;
        logger.info("VirtualBoneDeformerPlugin disabled");
    }

    /**
     * Installs an {@link IsolatedExportHostOperations} adapter for isolated-copy {@code .moc3} /
     * {@code .motion3} export baking.
     *
     * @param hostOperations isolated export host operations
     */
    public void setExportHostOperations(final IsolatedExportHostOperations hostOperations) {
        this.exportOrchestrator = hostOperations == null ? null : new VirtualBoneExportOrchestrator(hostOperations);
    }

    /**
     * Returns the most recent export bake report produced by {@link #onExportLifecycle}.
     *
     * @return last export bake report, if any
     */
    public Optional<VirtualBoneExportOrchestrator.ExportBakeReport> lastExportReport() {
        return Optional.ofNullable(lastExportReport);
    }

    /**
     * Returns the currently loaded rigs for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable list of virtual bone rigs
     */
    public List<VirtualBoneRig> rigsForModel(final String modelGuid) {
        final Map<String, VirtualBoneRig> map = rigsByModel.get(modelGuid);
        return map == null ? List.of() : List.copyOf(map.values());
    }

    /**
     * Returns the latest evaluated canvas overlay scene for {@code modelGuid}, lazily refreshing
     * any dirty rig slices on demand.
     *
     * @param modelGuid owning model GUID
     * @return overlay scene when rigs are loaded for {@code modelGuid}
     */
    public Optional<BoneOverlayScene> overlaySceneForModel(final String modelGuid) {
        return Optional.ofNullable(ensureOverlayUpToDate(modelGuid));
    }

    long overlayEvaluationCount() {
        return overlayCache.evaluationCount();
    }

    Set<String> dirtyRigIdsForModel(final String modelGuid) {
        return overlayCache.dirtyRigIdsForModel(modelGuid);
    }

    /**
     * Returns whether the native host canvas overlay rendering and pointer bridge is currently
     * admitted and active for this plugin.
     *
     * @return {@code true} when a live {@link CanvasOverlaySurface} is attached
     */
    public boolean isCanvasOverlayReady() {
        return canvasOverlayReady;
    }

    /**
     * Returns whether {@code deformerId} is recognized as a Virtual Bone Deformer using the
     * shared {@value BoneDeformerIdentity#DEFORMER_ID_PREFIX} prefix convention.
     *
     * @param deformerId candidate Cubism deformer ID
     * @return {@code true} when {@code deformerId} identifies a bone deformer
     */
    public static boolean isRecognizedBoneDeformerId(final String deformerId) {
        return BoneDeformerIdentity.isBoneDeformerId(deformerId);
    }

    /**
     * Returns the set of {@code turboism_bone_deformer_*} deformer IDs recognized in the loaded
     * project for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @return immutable set of recognized bone deformer IDs
     */
    public Set<String> recognizedProjectBoneDeformerIds(final String modelGuid) {
        final Set<String> ids = recognizedBoneDeformerIdsByModel.get(modelGuid);
        return ids == null ? Set.of() : Set.copyOf(ids);
    }

    /**
     * Loads virtual bone rigs for {@code modelGuid} from external plugin sidecar storage and
     * reconciles them with any {@code turboism_bone_deformer_*} deformers present in the active
     * Cubism project.
     *
     * @param modelGuid owning model GUID
     */
    public void loadModelRigs(final String modelGuid) {
        if (!enabled.get() || modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        List<VirtualBoneRig> sidecarRigs = List.of();
        try {
            final StorageReadResult<String> readResult = context.storage()
                    .readUtf8(VirtualBoneRigStore.storagePathForModel(modelGuid), VirtualBoneRigStore.MAX_STORE_BYTES)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (readResult != null && readResult.value().isPresent()) {
                sidecarRigs = VirtualBoneRigStore.parse(readResult.value().get());
            }
        } catch (final Exception failure) {
            logger.warn("Failed to load virtual bone sidecar for model " + modelGuid + ": " + failure.getMessage());
        }

        final List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> projectDeformers =
                scanActiveModelIfMatching(modelGuid);
        final BoneDeformerProjectRecognizer.ReconciliationResult reconciled =
                BoneDeformerProjectRecognizer.reconcile(modelGuid, sidecarRigs, projectDeformers);
        recognizedBoneDeformerIdsByModel.put(modelGuid, reconciled.recognizedDeformerIds());

        if (reconciled.rigs().isEmpty()) {
            return;
        }
        final Map<String, VirtualBoneRig> modelMap = new ConcurrentHashMap<>();
        for (final VirtualBoneRig rig : reconciled.rigs()) {
            modelMap.put(rig.rigId(), rig);
        }
        rigsByModel.put(modelGuid, modelMap);
        physicsStateByModel
                .computeIfAbsent(modelGuid, ignored -> new SkeletalPhysicsState())
                .resetAll();
        overlayCache.rebuildModelIndexAndMarkAllDirty(modelGuid, modelMap);
        syncPartsTreeAndDeformerTree(modelGuid);
        publishActiveOverlayScene(modelGuid);
    }

    /**
     * Persists all in-memory virtual bone rigs for {@code modelGuid} to external sidecar storage.
     *
     * @param modelGuid owning model GUID
     */
    public void persistModelRigs(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final List<VirtualBoneRig> rigs = rigsForModel(modelGuid);
        final String json = VirtualBoneRigStore.serialize(rigs);
        try {
            context.storage()
                    .writeUtf8Atomic(VirtualBoneRigStore.storagePathForModel(modelGuid), json)
                    .toCompletableFuture()
                    .get(STORAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final Exception failure) {
            logger.warn("Failed to persist virtual bone sidecar for model " + modelGuid + ": " + failure.getMessage());
        }
    }

    /**
     * Unloads all in-memory virtual bone rigs and removes synthetic Parts tree nodes for
     * {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     */
    public void unloadModelRigs(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final Map<String, VirtualBoneRig> removed = rigsByModel.remove(modelGuid);
        recognizedBoneDeformerIdsByModel.remove(modelGuid);
        liveParamValuesByModel.remove(modelGuid);
        physicsStateByModel.remove(modelGuid);
        overlayCache.removeModel(modelGuid);
        lastSelectionByModel.remove(modelGuid);
        if (activeBoneDrag != null && modelGuid.equals(activeBoneDrag.modelGuid())) {
            activeBoneDrag = null;
        }
        publishActiveOverlayScene(modelGuid);
        if (removed != null) {
            for (final VirtualBoneRig rig : removed.values()) {
                for (final BoneDefinition bone : rig.bones()) {
                    final String nodeId = encodeNodeId(rig.rigId(), bone.boneId());
                    if (partsTreeRegistry != null) {
                        partsTreeRegistry.removeObject(modelGuid, nodeId);
                    }
                    if (deformerTreeRegistry != null) {
                        deformerTreeRegistry.removeObject(modelGuid, nodeId);
                    }
                }
            }
        }
    }

    /**
     * Adds or replaces a {@link VirtualBoneRig} in memory, updates Parts tree &amp; overlay, and
     * persists the external sidecar JSON.
     *
     * @param rig rig to upsert
     */
    public void upsertRig(final VirtualBoneRig rig) {
        Objects.requireNonNull(rig, "rig");
        if (!enabled.get()) {
            return;
        }
        rigsByModel
                .computeIfAbsent(rig.modelGuid(), ignored -> new ConcurrentHashMap<>())
                .put(rig.rigId(), rig);
        overlayCache.indexAndMarkRigDirty(rig);
        syncPartsTreeAndDeformerTree(rig.modelGuid());
        publishActiveOverlayScene(rig.modelGuid());
        persistModelRigs(rig.modelGuid());
    }

    /**
     * Applies an interactive canvas pointer drag event on a manipulation handle (bone joint,
     * rotation tip, or IK target) for {@code modelGuid}.
     *
     * @param modelGuid owning model GUID
     * @param canvasX pointer X in canvas coordinates
     * @param canvasY pointer Y in canvas coordinates
     * @param deltaX drag delta X in canvas coordinates
     * @param deltaY drag delta Y in canvas coordinates
     * @return {@code true} if a handle was hit and dragged
     */
    public boolean handleCanvasDrag(
            final String modelGuid,
            final double canvasX,
            final double canvasY,
            final double deltaX,
            final double deltaY) {
        if (!enabled.get()) {
            return false;
        }
        final BoneOverlayScene scene = ensureOverlayUpToDate(modelGuid);
        if (scene == null) {
            return false;
        }
        final Optional<BoneOverlayScene.ManipulationHandle> hit =
                BoneOverlayInteractionController.hitTest(scene, canvasX, canvasY);
        if (hit.isEmpty()) {
            return false;
        }
        final BoneOverlayScene.ManipulationHandle handle = hit.get();
        final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
        if (modelMap == null) {
            return false;
        }
        final VirtualBoneRig rig = modelMap.get(handle.rigId());
        if (rig == null) {
            return false;
        }
        final Map<String, Double> paramValues = liveParamValuesByModel.getOrDefault(modelGuid, Map.of());
        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, paramValues);
        final VirtualBoneRig updated =
                BoneOverlayInteractionController.applyHandleDrag(rig, pose, handle, canvasX + deltaX, canvasY + deltaY);
        upsertRig(updated);
        return true;
    }

    /**
     * Handles editor startup completion by loading external rigs for any already-open model.
     *
     * @param event editor startup event
     */
    @SubscribeEvent
    public void onEditorStartup(final EditorStartupEvent.On event) {
        if (!enabled.get()) {
            return;
        }
        loadActiveModelRigsIfPresent();
    }

    /**
     * Handles document open, create, switch, save, and close lifecycle events.
     *
     * @param event project document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (!enabled.get() || !(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        final String docId = after.documentId().orElse(null);
        switch (after.operation()) {
            case OPEN, CREATE, SWITCH_ACTIVE -> {
                final String modelGuid = activeModelGuid().orElse(docId);
                if (modelGuid != null && !modelGuid.isBlank()) {
                    if (docId != null && !docId.isBlank()) {
                        documentIdToModelGuid.put(docId, modelGuid);
                    }
                    loadModelRigs(modelGuid);
                }
            }
            case SAVE -> {
                final String modelGuid = resolveModelGuid(docId);
                if (modelGuid != null) {
                    persistModelRigs(modelGuid);
                }
            }
            case CLOSE -> {
                final String modelGuid = resolveModelGuid(docId);
                if (docId != null) {
                    documentIdToModelGuid.remove(docId);
                }
                if (modelGuid != null) {
                    unloadModelRigs(modelGuid);
                }
            }
        }
    }

    /**
     * Reacts to live parameter value changes by recording the latest parameter value and marking
     * only dependent enabled rigs dirty for on-demand lazy overlay evaluation.
     *
     * @param event post-write parameter value event
     */
    @SubscribeEvent
    public void onParameterValue(final ParameterValueEvent.After event) {
        if (!enabled.get() || event == null) {
            return;
        }
        final String paramId = event.parameter().id().value();
        final String modelGuid = activeModelGuid().orElse(null);
        if (modelGuid == null || !rigsByModel.containsKey(modelGuid)) {
            return;
        }
        overlayCache.onParameterValueChanged(
                modelGuid, paramId, event.finalValue(), liveParamValuesByModel, rigsByModel.get(modelGuid));
        if (this.overlaySurface != null
                && !overlayCache.dirtyRigIdsForModel(modelGuid).isEmpty()) {
            publishActiveOverlayScene(modelGuid);
        }
    }

    /**
     * Reacts to host selection changes by marking only affected rig overlay slices dirty.
     *
     * @param event selection changed event
     */
    @SubscribeEvent
    public void onSelectionChanged(final SelectionChangedEvent event) {
        if (!enabled.get()) {
            return;
        }
        activeModelGuid().ifPresent(modelGuid -> {
            String nextSelected = selectedBoneNodeId;
            if (event != null && event.currentSelection() != null) {
                lastSelectionByModel.put(modelGuid, event.currentSelection());
                for (final DeformerId deformerId : event.currentSelection().selectedDeformerIds()) {
                    if (BoneDeformerIdentity.isBoneDeformerId(deformerId.value())) {
                        final Optional<String> found = findNodeIdByBackingDeformerId(modelGuid, deformerId.value());
                        if (found.isPresent()) {
                            nextSelected = found.get();
                        }
                        break;
                    }
                }
            }
            updateSelectedBoneNode(modelGuid, nextSelected);
        });
    }

    /**
     * Hooks Cubism {@code .moc3} and {@code .motion3} export lifecycle events to perform
     * isolated-copy baking without mutating the source {@code .cmo3} document or host Undo stack.
     *
     * @param event export lifecycle event
     */
    @SubscribeEvent
    public void onExportLifecycle(final ExportLifecycleEvent event) {
        if (!enabled.get() || exportOrchestrator == null) {
            return;
        }
        if (!(event instanceof ExportLifecycleEvent.BeforeVeto veto)) {
            return;
        }
        final ExportLifecycleEvent.Descriptor descriptor = veto.descriptor();
        if (!VirtualBoneExportOrchestrator.supportsExportKind(descriptor.kind())) {
            return;
        }
        if (exportOrchestrator.isInExportWindow()) {
            return;
        }
        final String modelGuid = descriptor.modelId().or(this::activeModelGuid).orElse(null);
        if (modelGuid == null) {
            return;
        }
        final List<VirtualBoneRig> rigs = rigsForModel(modelGuid);
        final boolean hasActiveBindings = rigs.stream()
                .anyMatch(r -> r.enabled()
                        && !VirtualBoneExportOrchestrator.effectiveWarpBindings(r)
                                .isEmpty());
        if (!hasActiveBindings) {
            return;
        }
        if (!exportOrchestrator.canDeliverNativeExport(descriptor)) {
            this.lastExportReport = new VirtualBoneExportOrchestrator.ExportBakeReport(
                    false,
                    true,
                    true,
                    true,
                    0,
                    "Direct native export delivery unavailable; passing through without cancelling");
            notifyStatus("WARNING", i18n.text("status.export_passthrough_bake_required"));
            return;
        }
        final VirtualBoneExportOrchestrator.ExportBakeReport report =
                exportOrchestrator.executeIsolatedExport(descriptor, modelGuid, rigs);
        this.lastExportReport = report;
        if (report.handled() && report.succeeded() && report.sourceIntact()) {
            veto.cancel("VirtualBoneDeformerPlugin completed isolated-copy export baking");
            notifyStatus("INFO", i18n.text("status.export_baked"));
        } else if (report.handled() && !report.succeeded()) {
            veto.cancel("VirtualBoneDeformerPlugin isolated export baking failed: " + report.failureReason());
            notifyStatus("WARNING", report.failureReason());
        }
    }

    /**
     * Returns whether the most recent {@link #compileRigToNativeObjects} call succeeded against
     * the host SDK services.
     *
     * @return {@code true} if the last native compilation committed cleanly
     */
    public boolean lastCompilationSucceeded() {
        return lastCompilationSucceeded;
    }

    /**
     * Bakes a rig's bound {@code WarpDeformer}s at real keyforms using {@link WarpDeformerBaker}
     * inside a single undoable {@link AuthoringTransactionService} transaction.
     *
     * @param rig target virtual bone rig
     * @return list of executed bake plans (empty when no active model, no bound deformers, or transaction fails)
     */
    public List<WarpDeformerBaker.WarpBakePlan> bakeRigToWarpDeformers(final VirtualBoneRig rig) {
        Objects.requireNonNull(rig, "rig");
        final List<WarpBindingDefinition> bindings = VirtualBoneExportOrchestrator.effectiveWarpBindings(rig);
        if (bindings.isEmpty()) {
            notifyStatus("WARNING", i18n.text("status.bake_no_bindings"));
            return List.of();
        }
        final Optional<CubismModel> activeModelOpt = activeModel();
        if (activeModelOpt.isEmpty()) {
            notifyStatus("WARNING", i18n.text("status.bake_no_active_model"));
            return List.of();
        }
        final CubismModel model = activeModelOpt.get();
        final AuthoringTransactionService tx = authoringTransactions();
        if (tx == null || tx == AuthoringTransactionService.Unavailable.INSTANCE) {
            notifyStatus("WARNING", i18n.format("status.bake_failed", "AuthoringTransactionService unavailable"));
            return List.of();
        }
        final Map<String, Double> liveParams = liveParamValuesByModel.getOrDefault(rig.modelGuid(), Map.of());
        final List<String> missingDeformers = new ArrayList<>();
        final AuthoringTransactionResult<List<WarpDeformerBaker.WarpBakePlan>> txResult;
        try {
            txResult = tx.execute(AuthoringTransactionOptions.of("Bake Virtual Bone Deformer"), () -> {
                final List<WarpDeformerBaker.WarpBakePlan> executedPlans = new ArrayList<>();
                for (final WarpBindingDefinition binding : bindings) {
                    final Optional<WarpDeformer> warpOpt = SdkWarpDeformerBakeExecutor.findWarpDeformer(model, binding);
                    if (warpOpt.isEmpty()) {
                        missingDeformers.add(binding.warpDeformerId());
                        continue;
                    }
                    executedPlans.addAll(SdkWarpDeformerBakeExecutor.bakeBindingOnWarp(
                            model, rig, binding, warpOpt.get(), liveParams));
                }
                if (executedPlans.isEmpty()) {
                    throw new IllegalStateException(
                            "No bound WarpDeformer found in active model: " + String.join(", ", missingDeformers));
                }
                return List.copyOf(executedPlans);
            });
        } catch (final RuntimeException failure) {
            final String reason =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            logger.warn("Virtual bone WarpDeformer bake failed: " + reason);
            notifyStatus("WARNING", i18n.format("status.bake_failed", reason));
            return List.of();
        }

        if (txResult == null || !txResult.successful()) {
            final String diagnostic = txResult == null
                    ? "transaction unavailable"
                    : txResult.outcome() + ": " + txResult.diagnosticId().orElse("unknown");
            logger.warn("Virtual bone WarpDeformer bake did not commit: " + diagnostic);
            notifyStatus("WARNING", i18n.format("status.bake_failed", diagnostic));
            return List.of();
        }

        final List<WarpDeformerBaker.WarpBakePlan> plans = txResult.value().orElse(List.of());
        if (plans.isEmpty()) {
            notifyStatus("WARNING", i18n.text("status.bake_no_bindings"));
            return List.of();
        }
        if (!missingDeformers.isEmpty()) {
            logger.warn("Skipped missing bound WarpDeformer(s) during bake: " + String.join(", ", missingDeformers));
        }
        final int totalKeyforms =
                plans.stream().mapToInt(p -> p.samples().size()).sum();
        notifyStatus("INFO", i18n.format("status.baked", String.valueOf(totalKeyforms)));
        return plans;
    }

    /**
     * Compiles a rig into a native Cubism {@link NativeRigCompilationPlan} and executes it against
     * the active {@link CubismModel} inside a single undoable {@link AuthoringTransactionService}
     * transaction (creating the parent-first {@code RotationDeformer} hierarchy, applying
     * {@link SkinningService} requests, and replacing {@code PhysicsSettings}).
     *
     * <p>Fails closed without notifying {@code status.compiled} if no active model is present or
     * any required SDK authoring service is unavailable.</p>
     *
     * @param rig target virtual bone rig
     * @param targetArtMeshIds optional native ArtMesh IDs for Glue Skinning
     * @return immutable native compilation plan
     */
    public NativeRigCompilationPlan compileRigToNativeObjects(
            final VirtualBoneRig rig, final List<String> targetArtMeshIds) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(targetArtMeshIds, "targetArtMeshIds");
        lastCompilationSucceeded = false;
        final NativeRigCompilationPlan plan = NativeRigCompiler.compile(rig, targetArtMeshIds);

        final Optional<CubismModel> activeModelOpt = activeModel();
        if (activeModelOpt.isEmpty()) {
            notifyStatus("WARNING", i18n.format("status.compile_failed", "No active Cubism model"));
            return plan;
        }
        final CubismModel model = activeModelOpt.get();
        final AuthoringTransactionService tx = authoringTransactions();
        if (tx == null || tx == AuthoringTransactionService.Unavailable.INSTANCE) {
            notifyStatus("WARNING", i18n.format("status.compile_failed", "AuthoringTransactionService unavailable"));
            return plan;
        }
        final SkinningService skinning = resolveSkinningService();
        if (!plan.skinningRequests().isEmpty()
                && (skinning == null
                        || skinning.inspect() == null
                        || !skinning.inspect().available())) {
            notifyStatus("WARNING", i18n.format("status.compile_failed", "SkinningService unavailable"));
            return plan;
        }

        final AuthoringTransactionResult<NativeRigCompilationPlan> txResult;
        try {
            txResult = tx.execute(AuthoringTransactionOptions.of("Compile Virtual Bone Rig"), () -> {
                final Part parentPart = resolveParentPart(model, rig.parentPartId());
                final Map<String, RotationDeformer> createdById = new LinkedHashMap<>();
                for (final NativeRigCompilationPlan.RotationDeformerSpec spec : plan.rotationDeformers()) {
                    final RotationDeformer rotation = model.deformers().createRotation(spec.name(), parentPart, -1);
                    if (rotation == null) {
                        throw new IllegalStateException("Host createRotation returned null for " + spec.deformerId());
                    }
                    rotation.setId(new DeformerId(spec.deformerId()));
                    rotation.setBaseAngle(spec.baseAngleDeg());
                    rotation.replaceForm(
                            new RotationDeformerForm(0.0f, spec.originX(), spec.originY(), 1.0f, false, false));
                    if (spec.parentDeformerId().isPresent()) {
                        final RotationDeformer parentRot =
                                createdById.get(spec.parentDeformerId().get());
                        if (parentRot != null) {
                            rotation.setParent(parentRot, -1);
                        }
                    }
                    rotation.addRotationParameter(
                            spec.name() + " Rot",
                            new ParameterId(spec.rotationParameterId()),
                            spec.maxRotationAngleDeg());
                    createdById.put(spec.deformerId(), rotation);
                }
                for (final SkinningService.ApplyRequest request : plan.skinningRequests()) {
                    skinning.apply(request);
                }
                if (plan.physicsDocument().isPresent()) {
                    PhysicsSettings existingPhysics = null;
                    try {
                        existingPhysics = model.physicsSettings();
                    } catch (final RuntimeException ignored) {
                        // Fall back to generated physics defaults if reading existing settings is unsupported.
                    }
                    final PhysicsSettings.DocumentSpec mergedPhysics = NativeRigCompiler.mergePhysicsSettings(
                            existingPhysics, plan.physicsDocument().get());
                    model.replacePhysicsSettings(mergedPhysics);
                }
                return plan;
            });
        } catch (final RuntimeException failure) {
            final String reason =
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            logger.warn("Virtual bone native compilation failed: " + reason);
            notifyStatus("WARNING", i18n.format("status.compile_failed", reason));
            return plan;
        }

        if (txResult == null || !txResult.successful()) {
            final String diagnostic = txResult == null
                    ? "transaction unavailable"
                    : txResult.outcome() + ": " + txResult.diagnosticId().orElse("unknown");
            logger.warn("Virtual bone native compilation did not commit: " + diagnostic);
            notifyStatus("WARNING", i18n.format("status.compile_failed", diagnostic));
            return plan;
        }

        lastCompilationSucceeded = true;
        if (!plan.skinningRequests().isEmpty()) {
            notifyStatus("INFO", i18n.text("status.compiled"));
        } else if (plan.rotationDeformers().size() < 2) {
            notifyStatus("INFO", i18n.text("status.compiled_skinning_skipped_short_chain"));
        } else {
            notifyStatus("INFO", i18n.text("status.compiled_skinning_skipped_no_mesh"));
        }
        return plan;
    }

    private Optional<CubismModel> activeModel() {
        try {
            return Optional.ofNullable(context.cubism().model().active());
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private AuthoringTransactionService authoringTransactions() {
        try {
            return context.cubism().authoringTransactions();
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private SkinningService resolveSkinningService() {
        final Optional<SkinningService> fromServices = context.services().find(SkinningService.class);
        if (fromServices.isPresent()) {
            return fromServices.get();
        }
        try {
            return context.cubism().skinning();
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private static Part resolveParentPart(final CubismModel model, final Optional<PartId> parentPartId) {
        if (parentPartId.isEmpty()) {
            return null;
        }
        try {
            final var parts = model.parts();
            return parts == null ? null : parts.find(parentPartId.get());
        } catch (final RuntimeException unavailable) {
            return null;
        }
    }

    private void registerPartsTreeType() {
        if (partsTreeRegistry == null || !partsTreeRegistry.isAvailable()) {
            return;
        }
        final List<PartsTreeCustomObjectAction> actions = List.of(
                PartsTreeCustomObjectAction.item(NODE_ACTION_CREATE_CHILD, i18n.text("action.create_child_bone")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("action.edit_bone")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_BIND_TARGET, i18n.text("action.bind_target")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_ADD_IK, i18n.text("action.add_ik_constraint")),
                PartsTreeCustomObjectAction.item(
                        NODE_ACTION_ADD_TRANSFORM, i18n.text("action.add_transform_constraint")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_CONFIGURE_PHYSICS, i18n.text("action.configure_physics")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_BAKE_WARP, i18n.text("action.bake_to_warp")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_COMPILE_NATIVE, i18n.text("action.compile_native")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_RESET_POSE, i18n.text("action.reset_pose")),
                PartsTreeCustomObjectAction.item(NODE_ACTION_TOGGLE_ENABLED, i18n.text("action.toggle_enabled")),
                PartsTreeCustomObjectAction.separatedItem(NODE_ACTION_DELETE, i18n.text("action.delete_bone")));
        final PartsTreeCustomObjectType type = new PartsTreeCustomObjectType(
                CUSTOM_TYPE_ID,
                i18n.text("type.virtual_bone"),
                Optional.of(VirtualBoneIcons.forStatus(PartsTreeCustomObjectStatus.ACTIVE)),
                actions,
                new BonePartsTreeHandler());
        registrations.add(partsTreeRegistry.registerType(type));
    }

    private void registerDeformerTreeType() {
        if (deformerTreeRegistry == null || !deformerTreeRegistry.isAvailable()) {
            return;
        }
        final List<DeformerTreeCustomObjectAction> actions = List.of(
                DeformerTreeCustomObjectAction.item(NODE_ACTION_CREATE_CHILD, i18n.text("action.create_child_bone")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_EDIT, i18n.text("action.edit_bone")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_BIND_TARGET, i18n.text("action.bind_target")),
                DeformerTreeCustomObjectAction.separatedItem(
                        NODE_ACTION_DETACH_PARENT, i18n.text("action.detach_parent")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_CLEAR_NATIVE_CHILDREN, i18n.text("action.clear_native_children")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_ADD_IK, i18n.text("action.add_ik_constraint")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_ADD_TRANSFORM, i18n.text("action.add_transform_constraint")),
                DeformerTreeCustomObjectAction.item(
                        NODE_ACTION_CONFIGURE_PHYSICS, i18n.text("action.configure_physics")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_BAKE_WARP, i18n.text("action.bake_to_warp")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_COMPILE_NATIVE, i18n.text("action.compile_native")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_RESET_POSE, i18n.text("action.reset_pose")),
                DeformerTreeCustomObjectAction.item(NODE_ACTION_TOGGLE_ENABLED, i18n.text("action.toggle_enabled")),
                DeformerTreeCustomObjectAction.separatedItem(NODE_ACTION_DELETE, i18n.text("action.delete_bone")));
        final DeformerTreeCustomObjectType type = new DeformerTreeCustomObjectType(
                CUSTOM_TYPE_ID,
                i18n.text("type.virtual_bone"),
                Optional.of(VirtualBoneIcons.forStatus(DeformerTreeCustomObjectStatus.ACTIVE)),
                actions,
                new BoneDeformerTreeHandler());
        registrations.add(deformerTreeRegistry.registerType(type));
    }

    private void registerCanvasOverlay() {
        if (uiHost == null || !uiHost.isAvailable()) {
            canvasOverlayReady = false;
            return;
        }
        final OverlayContribution contribution = new OverlayContribution(OVERLAY_ID, "canvas", OVERLAY_PRIORITY);
        try {
            final CanvasOverlayCapabilityStatus capabilities = uiHost.canvasOverlayCapabilities();
            if (capabilities != null && capabilities.isReady()) {
                final CanvasOverlaySurface surface = uiHost.openCanvasOverlay(contribution);
                surface.setPointerListener(new BoneCanvasPointerListener());
                this.overlaySurface = surface;
                this.canvasOverlayReady = true;
                registrations.add(surface);
                return;
            }
        } catch (final UnsupportedOperationException | IllegalStateException ex) {
            this.overlaySurface = null;
            this.canvasOverlayReady = false;
            logger.info("Interactive canvas overlay surface unavailable; falling back: " + ex.getMessage());
        }
        this.canvasOverlayReady = false;
        try {
            registrations.add(uiHost.contributeOverlay(contribution));
            notifyStatus(
                    "INFO",
                    i18n.text(
                            "status.canvas_overlay_unavailable",
                            "Canvas overlay bridge is unavailable; tree and Inspector controls remain active."));
        } catch (final UnsupportedOperationException ignored) {
            logger.info("Canvas overlay host surface is unavailable in this environment");
        }
    }

    private void publishActiveOverlayScene(final String modelGuid) {
        final CanvasOverlaySurface surface = this.overlaySurface;
        if (surface == null) {
            return;
        }
        final BoneOverlayScene scene = ensureOverlayUpToDate(modelGuid);
        try {
            surface.setScene(scene == null ? CanvasOverlayScene.EMPTY : scene.toCanvasOverlayScene());
        } catch (final RuntimeException failure) {
            logger.warn("Failed to publish virtual bone overlay scene: " + failure.getMessage());
        }
    }

    private Optional<String> resolveOverlayTargetModelGuid() {
        final Optional<String> active = activeModelGuid();
        if (active.isPresent() && rigsByModel.containsKey(active.get())) {
            return active;
        }
        if (rigsByModel.size() == 1) {
            return Optional.of(rigsByModel.keySet().iterator().next());
        }
        return active;
    }

    private final class BoneCanvasPointerListener implements CanvasOverlayPointerListener {

        @Override
        public CanvasPointerDisposition onPointerPress(final CanvasPointerEvent event) {
            if (!enabled.get() || event.button() != CanvasPointerButton.PRIMARY) {
                return CanvasPointerDisposition.IGNORED;
            }
            final Optional<String> modelGuidOpt = resolveOverlayTargetModelGuid();
            if (modelGuidOpt.isEmpty()) {
                return CanvasPointerDisposition.IGNORED;
            }
            final String modelGuid = modelGuidOpt.get();
            final BoneOverlayScene scene = ensureOverlayUpToDate(modelGuid);
            if (scene == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final double x = event.canvasPosition().x();
            final double y = event.canvasPosition().y();
            final Optional<BoneOverlayScene.ManipulationHandle> hit =
                    BoneOverlayInteractionController.hitTest(scene, x, y);
            if (hit.isEmpty()) {
                return CanvasPointerDisposition.IGNORED;
            }
            final BoneOverlayScene.ManipulationHandle handle = hit.get();
            final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
            if (modelMap == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final VirtualBoneRig rig = modelMap.get(handle.rigId());
            if (rig == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            activeBoneDrag = new ActiveBoneDrag(modelGuid, handle, rig);
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public CanvasPointerDisposition onPointerMove(final CanvasPointerEvent event) {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (!enabled.get() || drag == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(drag.modelGuid());
            if (modelMap == null) {
                activeBoneDrag = null;
                return CanvasPointerDisposition.IGNORED;
            }
            final VirtualBoneRig currentRig = modelMap.get(drag.handle().rigId());
            if (currentRig == null) {
                activeBoneDrag = null;
                return CanvasPointerDisposition.IGNORED;
            }
            final Map<String, Double> paramValues = liveParamValuesByModel.getOrDefault(drag.modelGuid(), Map.of());
            final RigPoseState pose = RigEvaluator.evaluateKinematic(currentRig, paramValues);
            final VirtualBoneRig updated = BoneOverlayInteractionController.applyHandleDrag(
                    currentRig,
                    pose,
                    drag.handle(),
                    event.canvasPosition().x(),
                    event.canvasPosition().y());
            modelMap.put(updated.rigId(), updated);
            overlayCache.indexAndMarkRigDirty(updated);
            publishActiveOverlayScene(drag.modelGuid());
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public CanvasPointerDisposition onPointerRelease(final CanvasPointerEvent event) {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (!enabled.get() || drag == null) {
                return CanvasPointerDisposition.IGNORED;
            }
            activeBoneDrag = null;
            final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(drag.modelGuid());
            if (modelMap == null) {
                return CanvasPointerDisposition.CONSUMED;
            }
            final VirtualBoneRig currentRig = modelMap.get(drag.handle().rigId());
            if (currentRig == null) {
                return CanvasPointerDisposition.CONSUMED;
            }
            final Map<String, Double> paramValues = liveParamValuesByModel.getOrDefault(drag.modelGuid(), Map.of());
            final RigPoseState pose = RigEvaluator.evaluateKinematic(currentRig, paramValues);
            final VirtualBoneRig updated = BoneOverlayInteractionController.applyHandleDrag(
                    currentRig,
                    pose,
                    drag.handle(),
                    event.canvasPosition().x(),
                    event.canvasPosition().y());
            upsertRig(updated);
            return CanvasPointerDisposition.CONSUMED;
        }

        @Override
        public boolean onDragCancel() {
            final ActiveBoneDrag drag = activeBoneDrag;
            if (drag == null) {
                return false;
            }
            activeBoneDrag = null;
            final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(drag.modelGuid());
            if (modelMap != null) {
                modelMap.put(drag.initialRig().rigId(), drag.initialRig());
                overlayCache.indexAndMarkRigDirty(drag.initialRig());
                syncPartsTreeAndDeformerTree(drag.modelGuid());
                publishActiveOverlayScene(drag.modelGuid());
            }
            return true;
        }
    }

    private void registerActionsAndContextMenus() {
        final Consumer<ActionRegistry.ActionContext> createHandler = this::handleCreateRigAction;
        registrations.add(context.actions().register(ACTION_CREATE_RIG, new ActionRegistry.Action() {
            @Override
            public String id() {
                return ACTION_CREATE_RIG;
            }

            @Override
            public String label() {
                return i18n.text("action.create_rig");
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return createHandler;
            }
        }));
        context.services().find(ContextMenuRegistry.class).ifPresent(menus -> {
            for (final Location location : MENU_LOCATIONS) {
                try {
                    registrations.add(menus.contribute(new ContextMenuContribution(
                            "virtual-bone-deformer." + location.name().toLowerCase(Locale.ROOT) + ".create-rig",
                            ACTION_CREATE_RIG,
                            i18n.text("action.create_rig"),
                            null,
                            location,
                            SUPPORTED_MENU_KINDS,
                            MENU_PRIORITY_CREATE_RIG)));
                } catch (final UnsupportedOperationException ignored) {
                    // Host environment does not expose context menus.
                }
            }
        });
    }

    private void handleCreateRigAction(final ActionRegistry.ActionContext actionContext) {
        final String modelGuid = activeModelGuid().orElse("default-model");
        final String rigId = "rig_" + UUID.randomUUID().toString().substring(0, 8);
        final String backingDeformerId = BoneDeformerIdentity.forRig(rigId);
        createBackingWarpDeformerIfSupported("RootBone", backingDeformerId);
        final BoneDefinition rootBone = new BoneDefinition(
                "bone_root",
                "RootBone",
                Optional.empty(),
                DEFAULT_BONE_LENGTH,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final VirtualBoneRig rig = new VirtualBoneRig(
                rigId,
                modelGuid,
                "VirtualBoneRig",
                Optional.empty(),
                List.of(rootBone),
                List.of(),
                List.of(),
                List.of(),
                List.of(WarpBindingDefinition.defaults(backingDeformerId, backingDeformerId)),
                List.of(),
                true);
        upsertRig(rig);
        notifyStatus("INFO", i18n.format("status.created", rig.displayName()));
    }

    private void syncPartsTreeAndDeformerTree(final String modelGuid) {
        final Map<String, VirtualBoneRig> modelRigs = rigsByModel.getOrDefault(modelGuid, Map.of());
        if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
            for (final VirtualBoneRig rig : modelRigs.values()) {
                final List<String> linkedTargets = rig.warpBindings().stream()
                        .map(wb -> wb.warpDeformerGuid().isBlank() ? wb.warpDeformerId() : wb.warpDeformerGuid())
                        .toList();
                final PartsTreeCustomObjectStatus status =
                        rig.enabled() ? PartsTreeCustomObjectStatus.ACTIVE : PartsTreeCustomObjectStatus.PAUSED;
                for (final BoneDefinition bone : rig.bones()) {
                    final String nodeId = encodeNodeId(rig.rigId(), bone.boneId());
                    final List<String> targets = mergeLinkedTargets(bone, linkedTargets);
                    final PartsTreeCustomObject customObject = PartsTreeCustomObject.builder(
                                    modelGuid, nodeId, CUSTOM_TYPE_ID, bone.name())
                            .parentPartId(rig.parentPartId())
                            .status(status)
                            .statusBadge(badgeForBone(rig, bone))
                            .tooltip(tooltipForBone(rig, bone))
                            .visible(bone.visible())
                            .locked(bone.locked())
                            .iconOverride(Optional.of(VirtualBoneIcons.forStatus(status)))
                            .linkedTargetGuids(targets)
                            .build();
                    partsTreeRegistry.upsertObject(customObject);
                }
            }
        }
        if (deformerTreeRegistry != null && deformerTreeRegistry.isAvailable()) {
            for (final VirtualBoneRig rig : modelRigs.values()) {
                final List<String> linkedTargets = rig.warpBindings().stream()
                        .map(wb -> wb.warpDeformerGuid().isBlank() ? wb.warpDeformerId() : wb.warpDeformerGuid())
                        .toList();
                final DeformerTreeCustomObjectStatus status =
                        rig.enabled() ? DeformerTreeCustomObjectStatus.ACTIVE : DeformerTreeCustomObjectStatus.PAUSED;
                for (final BoneDefinition bone : rig.bones()) {
                    final String nodeId = encodeNodeId(rig.rigId(), bone.boneId());
                    final Optional<String> parentObjectId =
                            bone.parentBoneId().map(parentBoneId -> encodeNodeId(rig.rigId(), parentBoneId));
                    final Optional<String> parentNativeGuid =
                            parentObjectId.isPresent() ? Optional.empty() : bone.parentNativeDeformerGuid();
                    final List<String> targets = mergeLinkedTargets(bone, linkedTargets);
                    final DeformerTreeCustomObject customObject = DeformerTreeCustomObject.builder(
                                    modelGuid, nodeId, CUSTOM_TYPE_ID, bone.name())
                            .parentObjectId(parentObjectId)
                            .parentNativeDeformerGuid(parentNativeGuid)
                            .childNativeObjectGuids(bone.childNativeObjectGuids())
                            .status(status)
                            .statusBadge(badgeForBone(rig, bone))
                            .tooltip(tooltipForBone(rig, bone))
                            .visible(bone.visible())
                            .locked(bone.locked())
                            .iconOverride(Optional.of(VirtualBoneIcons.forStatus(status)))
                            .linkedTargetGuids(targets)
                            .build();
                    deformerTreeRegistry.upsertObject(customObject);
                }
            }
        }
    }

    private void updateSelectedBoneNode(final String modelGuid, final String nextSelectedNodeId) {
        final String previousSelected = selectedBoneNodeId;
        selectedBoneNodeId = nextSelectedNodeId;
        if (Objects.equals(previousSelected, nextSelectedNodeId)) {
            return;
        }
        overlayCache.markSelectionChanged(modelGuid, previousSelected, nextSelectedNodeId, rigsByModel.get(modelGuid));
        publishActiveOverlayScene(modelGuid);
    }

    private BoneOverlayScene ensureOverlayUpToDate(final String modelGuid) {
        return overlayCache.ensureUpToDate(
                modelGuid, rigsByModel.get(modelGuid), liveParamValuesByModel, selectedBoneNodeId);
    }

    private void loadActiveModelRigsIfPresent() {
        activeModelGuid().ifPresent(this::loadModelRigs);
    }

    private List<BoneDeformerProjectRecognizer.RecognizedProjectDeformer> scanActiveModelIfMatching(
            final String modelGuid) {
        try {
            final CubismModel model = context.cubism().model().active();
            if (model == null
                    || model.id() == null
                    || !modelGuid.equals(model.id().value())) {
                return List.of();
            }
            return BoneDeformerProjectRecognizer.scanModel(model);
        } catch (final RuntimeException unavailable) {
            return List.of();
        }
    }

    private void createBackingWarpDeformerIfSupported(final String displayName, final String backingDeformerId) {
        try {
            final CubismModel model = context.cubism().model().active();
            if (model == null || model.deformers() == null) {
                return;
            }
            final WarpDeformer warp = model.deformers().createWarp(displayName, null, -1, 2, 2);
            if (warp != null) {
                warp.setId(new DeformerId(backingDeformerId));
            }
        } catch (final RuntimeException unavailable) {
            // Host environment or headless test stub does not expose native WarpDeformer creation.
        }
    }

    private Optional<String> findNodeIdByBackingDeformerId(final String modelGuid, final String deformerId) {
        final Map<String, VirtualBoneRig> modelRigs = rigsByModel.get(modelGuid);
        if (modelRigs == null || !BoneDeformerIdentity.isBoneDeformerId(deformerId)) {
            return Optional.empty();
        }
        for (final VirtualBoneRig rig : modelRigs.values()) {
            for (final BoneDefinition bone : rig.bones()) {
                if (bone.backingDeformerId().filter(deformerId::equals).isPresent()
                        || bone.linkedTargetGuids().contains(deformerId)) {
                    return Optional.of(encodeNodeId(rig.rigId(), bone.boneId()));
                }
            }
        }
        return Optional.empty();
    }

    private static List<String> mergeLinkedTargets(final BoneDefinition bone, final List<String> rigWarpTargets) {
        final Set<String> merged = new LinkedHashSet<>();
        if (bone.linkedTargetGuids().isEmpty()) {
            merged.addAll(rigWarpTargets);
        } else {
            merged.addAll(bone.linkedTargetGuids());
        }
        bone.backingDeformerId().ifPresent(merged::add);
        return List.copyOf(merged);
    }

    private static String tooltipForBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String base = rig.displayName() + " / " + bone.name();
        return bone.backingDeformerId().map(id -> base + " [" + id + "]").orElse(base);
    }

    private Optional<String> activeModelGuid() {
        try {
            final CubismModel model = context.cubism().model().active();
            if (model == null) {
                return Optional.empty();
            }
            final String value = model.id().value();
            return (value == null || value.isBlank()) ? Optional.empty() : Optional.of(value);
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private String resolveModelGuid(final String docId) {
        if (docId != null && documentIdToModelGuid.containsKey(docId)) {
            return documentIdToModelGuid.get(docId);
        }
        return activeModelGuid().orElse(docId);
    }

    private void notifyStatus(final String severity, final String message) {
        if (uiHost == null || !uiHost.isAvailable() || message == null || message.isBlank()) {
            return;
        }
        try {
            uiHost.notifyStatus(new StatusNotification(STATUS_ID, severity, message));
        } catch (final UnsupportedOperationException ignored) {
            // Headless or test host without status bar surface.
        }
    }

    private static String badgeForBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final boolean hasIk = rig.ikConstraints().stream()
                .anyMatch(ik -> ik.parentBoneId().equals(bone.boneId())
                        || ik.childBoneId().filter(bone.boneId()::equals).isPresent());
        final boolean hasPhysics =
                rig.physicsConfigs().stream().anyMatch(p -> p.boneId().equals(bone.boneId()) && p.enabled());
        if (hasIk && hasPhysics) {
            return "IK+4DOF";
        }
        if (hasIk) {
            return "IK";
        }
        if (hasPhysics) {
            return "4DOF";
        }
        return "FK";
    }

    static String encodeNodeId(final String rigId, final String boneId) {
        return rigId + NODE_ID_SEPARATOR + boneId;
    }

    static Optional<String> decodeRigId(final String nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep <= 0 ? Optional.empty() : Optional.of(nodeId.substring(0, sep));
    }

    private static Optional<String> decodeBoneId(final String nodeId) {
        if (nodeId == null) {
            return Optional.empty();
        }
        final int sep = nodeId.indexOf(NODE_ID_SEPARATOR);
        return sep < 0 || sep + NODE_ID_SEPARATOR.length() >= nodeId.length()
                ? Optional.empty()
                : Optional.of(nodeId.substring(sep + NODE_ID_SEPARATOR.length()));
    }

    static Optional<String> decodeBoneIdForRig(final String nodeId, final String rigId) {
        if (decodeRigId(nodeId).filter(rigId::equals).isEmpty()) {
            return Optional.empty();
        }
        return decodeBoneId(nodeId);
    }

    private final class BonePartsTreeHandler implements PartsTreeCustomObjectHandler {

        @Override
        public void onSelected(final PartsTreeCustomObject object) {
            updateSelectedBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onVisibilityToggled(final PartsTreeCustomObject object, final boolean visible) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withVisible(visible));
        }

        @Override
        public void onLockToggled(final PartsTreeCustomObject object, final boolean locked) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withLocked(locked));
        }

        @Override
        public void onReparentRequested(final PartsTreeCustomObject object, final Optional<PartId> targetPartId) {
            lookupRigAndBone(object.modelGuid(), object.objectId())
                    .ifPresent(pair -> upsertRig(pair.rig.withParentPartId(targetPartId)));
        }

        @Override
        public void onDeleteRequested(final PartsTreeCustomObject object) {
            deleteBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onAction(final PartsTreeCustomObject object, final String actionId) {
            handleBoneAction(object.modelGuid(), object.objectId(), actionId);
        }

        @Override
        public Optional<PanelView> buildInspectorView(final PartsTreeCustomObject object) {
            return lookupRigAndBone(object.modelGuid(), object.objectId())
                    .map(pair -> VirtualBoneInspectorView.build(pair.rig, pair.bone, i18n));
        }

        @Override
        public void onInspectorAction(
                final PartsTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {
            handleBoneInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
        }
    }

    private final class BoneDeformerTreeHandler implements DeformerTreeCustomObjectHandler {

        @Override
        public void onSelected(final DeformerTreeCustomObject object) {
            updateSelectedBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onVisibilityToggled(final DeformerTreeCustomObject object, final boolean visible) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withVisible(visible));
        }

        @Override
        public void onLockToggled(final DeformerTreeCustomObject object, final boolean locked) {
            mutateBone(object.modelGuid(), object.objectId(), bone -> bone.withLocked(locked));
        }

        @Override
        public void onReparentRequested(final DeformerTreeCustomObject object, final DeformerTreeParentTarget target) {
            reparentBoneInDeformerTree(object.modelGuid(), object.objectId(), target);
        }

        @Override
        public void onNativeChildAttachRequested(
                final DeformerTreeCustomObject parentObject, final String nativeObjectGuid) {
            attachNativeChildToBone(parentObject.modelGuid(), parentObject.objectId(), nativeObjectGuid);
        }

        @Override
        public void onDeleteRequested(final DeformerTreeCustomObject object) {
            deleteBoneNode(object.modelGuid(), object.objectId());
        }

        @Override
        public void onAction(final DeformerTreeCustomObject object, final String actionId) {
            handleBoneAction(object.modelGuid(), object.objectId(), actionId);
        }

        @Override
        public Optional<PanelView> buildInspectorView(final DeformerTreeCustomObject object) {
            return lookupRigAndBone(object.modelGuid(), object.objectId())
                    .map(pair -> VirtualBoneInspectorView.build(pair.rig, pair.bone, i18n));
        }

        @Override
        public void onInspectorAction(
                final DeformerTreeCustomObject object, final String actionId, final Optional<UiActionEvent> event) {
            handleBoneInspectorAction(object.modelGuid(), object.objectId(), actionId, event);
        }
    }

    private void handleBoneAction(final String modelGuid, final String objectId, final String actionId) {
        lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            switch (actionId) {
                case NODE_ACTION_CREATE_CHILD -> addChildBone(pair.rig, pair.bone);
                case NODE_ACTION_EDIT -> editBoneTransform(modelGuid, objectId, pair.bone);
                case NODE_ACTION_BIND_TARGET -> bindSelectedTargetsToBone(modelGuid, pair.rig, pair.bone);
                case NODE_ACTION_ADD_IK -> addIkConstraint(pair.rig, pair.bone);
                case NODE_ACTION_ADD_TRANSFORM -> addTransformConstraint(pair.rig, pair.bone);
                case NODE_ACTION_CONFIGURE_PHYSICS -> enablePhysicsOnBone(pair.rig, pair.bone);
                case NODE_ACTION_BAKE_WARP -> bakeRigToWarpDeformers(pair.rig);
                case NODE_ACTION_COMPILE_NATIVE ->
                    compileRigToNativeObjects(pair.rig, resolveTargetArtMeshIds(pair.rig));
                case NODE_ACTION_RESET_POSE -> resetRigPose(pair.rig);
                case NODE_ACTION_TOGGLE_ENABLED -> upsertRig(pair.rig.withEnabled(!pair.rig.enabled()));
                case NODE_ACTION_DETACH_PARENT ->
                    reparentBoneInDeformerTree(modelGuid, objectId, DeformerTreeParentTarget.root());
                case NODE_ACTION_CLEAR_NATIVE_CHILDREN ->
                    mutateBone(modelGuid, objectId, b -> b.withChildNativeObjectGuids(List.of()));
                case NODE_ACTION_DELETE -> deleteBoneNode(modelGuid, objectId);
                default -> {}
            }
        });
    }

    private void handleBoneInspectorAction(
            final String modelGuid, final String objectId, final String actionId, final Optional<UiActionEvent> event) {
        lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            switch (actionId) {
                case VirtualBoneInspectorView.ACTION_DETACH_PARENT ->
                    reparentBoneInDeformerTree(modelGuid, objectId, DeformerTreeParentTarget.root());
                case VirtualBoneInspectorView.ACTION_BAKE -> bakeRigToWarpDeformers(pair.rig);
                case VirtualBoneInspectorView.ACTION_COMPILE ->
                    compileRigToNativeObjects(pair.rig, resolveTargetArtMeshIds(pair.rig));
                case VirtualBoneInspectorView.ACTION_RESET -> resetRigPose(pair.rig);
                default -> {
                    final VirtualBoneInspectorActions.ActionOutcome outcome =
                            VirtualBoneInspectorActions.apply(pair.rig, pair.bone, actionId, event);
                    outcome.updatedRig().ifPresent(this::upsertRig);
                    outcome.warning()
                            .ifPresent(warning -> notifyStatus(
                                    "WARNING", i18n.format(warning.messageKey(), i18n.text(warning.fieldKey()))));
                }
            }
        });
    }

    private void editBoneTransform(final String modelGuid, final String objectId, final BoneDefinition bone) {
        updateSelectedBoneNode(modelGuid, objectId);
        if (bone.locked()) {
            notifyStatus("WARNING", i18n.format("status.edit_bone_locked", bone.name()));
        } else {
            notifyStatus("INFO", i18n.format("status.edit_bone_ready", bone.name()));
        }
    }

    private void bindSelectedTargetsToBone(
            final String modelGuid, final VirtualBoneRig rig, final BoneDefinition bone) {
        final SelectionSummary selection = lastSelectionByModel.getOrDefault(modelGuid, SelectionSummary.empty());
        final Optional<VirtualBoneTargetBinder.BindResult> result =
                VirtualBoneTargetBinder.bindSelectedTargets(rig, bone, selection, activeModel());
        if (result.isEmpty()) {
            notifyStatus("WARNING", i18n.text("status.bind_target_none_selected"));
            return;
        }
        upsertRig(result.get().updatedRig());
        notifyStatus(
                "INFO",
                i18n.format(
                        "status.bind_target_updated",
                        bone.name(),
                        String.valueOf(result.get().boundCount())));
    }

    private List<String> resolveTargetArtMeshIds(final VirtualBoneRig rig) {
        return VirtualBoneTargetBinder.resolveTargetArtMeshIds(
                rig, lastSelectionByModel.get(rig.modelGuid()), activeModel());
    }

    private void reparentBoneInDeformerTree(
            final String modelGuid, final String objectId, final DeformerTreeParentTarget target) {
        if (target == null) {
            return;
        }
        lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            if (target instanceof DeformerTreeParentTarget.Root) {
                mutateBone(
                        modelGuid,
                        objectId,
                        b -> b.withParentBoneId(Optional.empty()).withParentNativeDeformerGuid(Optional.empty()));
            } else if (target instanceof DeformerTreeParentTarget.NativeObject nativeTarget) {
                final String nativeGuid = nativeTarget.guid();
                mutateBone(modelGuid, objectId, b -> {
                    final List<String> filteredChildren = b.childNativeObjectGuids().stream()
                            .filter(g -> !g.equals(nativeGuid))
                            .toList();
                    return b.withParentBoneId(Optional.empty())
                            .withParentNativeDeformerGuid(Optional.of(nativeGuid))
                            .withChildNativeObjectGuids(filteredChildren);
                });
            } else if (target instanceof DeformerTreeParentTarget.CustomObject customTarget) {
                final Optional<String> targetRigId = decodeRigId(customTarget.objectId());
                final Optional<String> targetBoneId = decodeBoneId(customTarget.objectId());
                if (targetRigId.isEmpty()
                        || targetBoneId.isEmpty()
                        || !targetRigId.get().equals(pair.rig.rigId())) {
                    return;
                }
                final String newParentBoneId = targetBoneId.get();
                if (newParentBoneId.equals(pair.bone.boneId())
                        || isDescendantBone(pair.rig, pair.bone.boneId(), newParentBoneId)) {
                    return;
                }
                mutateBone(
                        modelGuid,
                        objectId,
                        b -> b.withParentBoneId(Optional.of(newParentBoneId))
                                .withParentNativeDeformerGuid(Optional.empty()));
            }
        });
    }

    private void attachNativeChildToBone(
            final String modelGuid, final String parentObjectId, final String nativeObjectGuid) {
        if (nativeObjectGuid == null || nativeObjectGuid.isBlank()) {
            return;
        }
        lookupRigAndBone(modelGuid, parentObjectId).ifPresent(pair -> {
            // Prevent cycles: a bone cannot adopt its own native parent (or an ancestor bone's native parent) as child.
            if (hasAncestorNativeParent(pair.rig, pair.bone, nativeObjectGuid)) {
                return;
            }
            // Detach nativeObjectGuid from any other bone in the model so each native object has at most one bone
            // parent.
            final Map<String, VirtualBoneRig> modelRigs = rigsByModel.getOrDefault(modelGuid, Map.of());
            for (final VirtualBoneRig otherRig : List.copyOf(modelRigs.values())) {
                if (otherRig.rigId().equals(pair.rig.rigId())) {
                    continue;
                }
                boolean changed = false;
                final List<BoneDefinition> updatedOtherBones =
                        new ArrayList<>(otherRig.bones().size());
                for (final BoneDefinition otherBone : otherRig.bones()) {
                    if (otherBone.childNativeObjectGuids().contains(nativeObjectGuid)) {
                        changed = true;
                        updatedOtherBones.add(
                                otherBone.withChildNativeObjectGuids(otherBone.childNativeObjectGuids().stream()
                                        .filter(g -> !g.equals(nativeObjectGuid))
                                        .toList()));
                    } else {
                        updatedOtherBones.add(otherBone);
                    }
                }
                if (changed) {
                    upsertRig(otherRig.withBones(updatedOtherBones));
                }
            }
            final List<BoneDefinition> updatedBones =
                    new ArrayList<>(pair.rig.bones().size());
            for (final BoneDefinition b : pair.rig.bones()) {
                if (b.boneId().equals(pair.bone.boneId())) {
                    if (b.childNativeObjectGuids().contains(nativeObjectGuid)) {
                        updatedBones.add(b);
                    } else {
                        final List<String> nextChildren = new ArrayList<>(b.childNativeObjectGuids());
                        nextChildren.add(nativeObjectGuid);
                        updatedBones.add(b.withChildNativeObjectGuids(nextChildren));
                    }
                } else if (b.childNativeObjectGuids().contains(nativeObjectGuid)) {
                    updatedBones.add(b.withChildNativeObjectGuids(b.childNativeObjectGuids().stream()
                            .filter(g -> !g.equals(nativeObjectGuid))
                            .toList()));
                } else {
                    updatedBones.add(b);
                }
            }
            upsertRig(pair.rig.withBones(updatedBones));
        });
    }

    private static boolean isDescendantBone(
            final VirtualBoneRig rig, final String ancestorBoneId, final String candidateBoneId) {
        String cursor = candidateBoneId;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            final Optional<BoneDefinition> found = rig.findBone(cursor);
            if (found.isEmpty()) {
                return false;
            }
            final Optional<String> parent = found.get().parentBoneId();
            if (parent.isEmpty()) {
                return false;
            }
            if (ancestorBoneId.equals(parent.get())) {
                return true;
            }
            cursor = parent.get();
        }
        return true;
    }

    private static boolean hasAncestorNativeParent(
            final VirtualBoneRig rig, final BoneDefinition startBone, final String nativeGuid) {
        BoneDefinition cursor = startBone;
        for (int depth = 0; depth < rig.bones().size() + 1 && cursor != null; depth++) {
            if (cursor.parentNativeDeformerGuid().filter(nativeGuid::equals).isPresent()) {
                return true;
            }
            final Optional<String> parentBoneId = cursor.parentBoneId();
            if (parentBoneId.isEmpty()) {
                return false;
            }
            cursor = rig.findBone(parentBoneId.get()).orElse(null);
        }
        return false;
    }

    private void addChildBone(final VirtualBoneRig rig, final BoneDefinition parent) {
        final String childId = "bone_" + UUID.randomUUID().toString().substring(0, 6);
        final String backingDeformerId = BoneDeformerIdentity.forRigBone(rig.rigId(), childId);
        final BoneDefinition child = new BoneDefinition(
                childId,
                parent.name() + "_Child",
                Optional.of(parent.boneId()),
                Math.max(20.0, parent.length() * 0.8),
                new BoneTransform(parent.length(), 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of(backingDeformerId),
                Optional.empty(),
                List.of(),
                Optional.of(backingDeformerId));
        final List<BoneDefinition> bones = new ArrayList<>(rig.bones());
        bones.add(child);
        upsertRig(rig.withBones(bones));
    }

    private void addIkConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String parentBoneId = bone.parentBoneId().orElse(bone.boneId());
        final Optional<String> childBoneId =
                bone.parentBoneId().isPresent() ? Optional.of(bone.boneId()) : Optional.empty();
        final IkConstraintDefinition ik = new IkConstraintDefinition(
                "ik_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " IK",
                rig.ikConstraints().size(),
                parentBoneId,
                childBoneId,
                Optional.empty(),
                bone.restTransform().x() + bone.length(),
                bone.restTransform().y(),
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final List<IkConstraintDefinition> list = new ArrayList<>(rig.ikConstraints());
        list.add(ik);
        upsertRig(rig.withIkConstraints(list));
    }

    private void addTransformConstraint(final VirtualBoneRig rig, final BoneDefinition bone) {
        final String targetBoneId = bone.parentBoneId().orElse(bone.boneId());
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc_" + UUID.randomUUID().toString().substring(0, 6),
                bone.name() + " Transform",
                rig.transformConstraints().size(),
                targetBoneId,
                List.of(bone.boneId()),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                1.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);
        final List<TransformConstraintDefinition> list = new ArrayList<>(rig.transformConstraints());
        list.add(tc);
        upsertRig(rig.withTransformConstraints(list));
    }

    private void enablePhysicsOnBone(final VirtualBoneRig rig, final BoneDefinition bone) {
        final boolean alreadyExists =
                rig.physicsConfigs().stream().anyMatch(p -> p.boneId().equals(bone.boneId()));
        if (alreadyExists) {
            return;
        }
        final List<SkeletalPhysicsConfig> list = new ArrayList<>(rig.physicsConfigs());
        list.add(SkeletalPhysicsConfig.defaults(
                "phys_" + UUID.randomUUID().toString().substring(0, 6), bone.name() + " 4-DOF", bone.boneId()));
        upsertRig(rig.withPhysicsConfigs(list));
    }

    private void resetRigPose(final VirtualBoneRig rig) {
        final List<BoneDefinition> resetBones = rig.bones().stream()
                .map(b -> b.withPoseTransform(BoneTransform.IDENTITY))
                .toList();
        physicsStateByModel
                .computeIfAbsent(rig.modelGuid(), ignored -> new SkeletalPhysicsState())
                .resetAll();
        upsertRig(rig.withBones(resetBones));
        notifyStatus("INFO", i18n.text("status.reset"));
    }

    private void deleteBoneNode(final String modelGuid, final String objectId) {
        lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            final List<BoneDefinition> remaining = pair.rig.bones().stream()
                    .filter(b -> !b.boneId().equals(pair.bone.boneId()))
                    .map(b ->
                            b.parentBoneId().filter(pair.bone.boneId()::equals).isPresent()
                                    ? b.withParentBoneId(pair.bone.parentBoneId())
                                    : b)
                    .toList();
            if (partsTreeRegistry != null && partsTreeRegistry.isAvailable()) {
                partsTreeRegistry.removeObject(modelGuid, objectId);
            }
            if (deformerTreeRegistry != null && deformerTreeRegistry.isAvailable()) {
                deformerTreeRegistry.removeObject(modelGuid, objectId);
            }
            if (remaining.isEmpty()) {
                final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
                if (modelMap != null) {
                    modelMap.remove(pair.rig.rigId());
                }
                overlayCache.removeRig(modelGuid, pair.rig.rigId());
                publishActiveOverlayScene(modelGuid);
                persistModelRigs(modelGuid);
            } else {
                upsertRig(pair.rig.withBones(remaining));
            }
            notifyStatus("INFO", i18n.format("status.deleted", pair.bone.name()));
        });
    }

    private void mutateBone(
            final String modelGuid, final String objectId, final UnaryOperator<BoneDefinition> mutator) {
        lookupRigAndBone(modelGuid, objectId).ifPresent(pair -> {
            final List<BoneDefinition> updated =
                    new ArrayList<>(pair.rig.bones().size());
            for (final BoneDefinition bone : pair.rig.bones()) {
                updated.add(bone.boneId().equals(pair.bone.boneId()) ? mutator.apply(bone) : bone);
            }
            upsertRig(pair.rig.withBones(updated));
        });
    }

    private Optional<RigBonePair> lookupRigAndBone(final String modelGuid, final String objectId) {
        final Optional<String> rigId = decodeRigId(objectId);
        final Optional<String> boneId = decodeBoneId(objectId);
        if (rigId.isEmpty() || boneId.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, VirtualBoneRig> modelMap = rigsByModel.get(modelGuid);
        if (modelMap == null) {
            return Optional.empty();
        }
        final VirtualBoneRig rig = modelMap.get(rigId.get());
        if (rig == null) {
            return Optional.empty();
        }
        return rig.findBone(boneId.get()).map(bone -> new RigBonePair(rig, bone));
    }

    private record RigBonePair(VirtualBoneRig rig, BoneDefinition bone) {}
}
