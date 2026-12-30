package dev.turboism.plugin.virtualbonedeformer;

import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompilationPlan;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.export.IsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.SdkIsolatedExportHostOperations;
import dev.turboism.plugin.virtualbonedeformer.export.VirtualBoneExportOrchestrator;
import dev.turboism.plugin.virtualbonedeformer.export.VirtualBoneRigCompilerFacade;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDeformerIdentity;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneTargetBinder;
import dev.turboism.plugin.virtualbonedeformer.overlay.BoneOverlayScene;
import dev.turboism.plugin.virtualbonedeformer.overlay.VirtualBoneCanvasOverlayCoordinator;
import dev.turboism.plugin.virtualbonedeformer.ui.VirtualBoneSessionState;
import dev.turboism.plugin.virtualbonedeformer.ui.VirtualBoneTreeCoordinator;
import dev.turboism.plugin.virtualbonedeformer.ui.VirtualBoneUiRegistrations;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.deformertree.DeformerTreeCustomObjectRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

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

    static final String NODE_ACTION_CREATE_CHILD = VirtualBoneTreeCoordinator.NODE_ACTION_CREATE_CHILD;
    static final String NODE_ACTION_EDIT = VirtualBoneTreeCoordinator.NODE_ACTION_EDIT;
    static final String NODE_ACTION_BIND_TARGET = VirtualBoneTreeCoordinator.NODE_ACTION_BIND_TARGET;
    static final String NODE_ACTION_ADD_IK = VirtualBoneTreeCoordinator.NODE_ACTION_ADD_IK;
    static final String NODE_ACTION_ADD_TRANSFORM = VirtualBoneTreeCoordinator.NODE_ACTION_ADD_TRANSFORM;
    static final String NODE_ACTION_CONFIGURE_PHYSICS = VirtualBoneTreeCoordinator.NODE_ACTION_CONFIGURE_PHYSICS;
    static final String NODE_ACTION_BAKE_WARP = VirtualBoneTreeCoordinator.NODE_ACTION_BAKE_WARP;
    static final String NODE_ACTION_COMPILE_NATIVE = VirtualBoneTreeCoordinator.NODE_ACTION_COMPILE_NATIVE;
    static final String NODE_ACTION_RESET_POSE = VirtualBoneTreeCoordinator.NODE_ACTION_RESET_POSE;
    static final String NODE_ACTION_TOGGLE_ENABLED = VirtualBoneTreeCoordinator.NODE_ACTION_TOGGLE_ENABLED;
    static final String NODE_ACTION_DETACH_PARENT = VirtualBoneTreeCoordinator.NODE_ACTION_DETACH_PARENT;
    static final String NODE_ACTION_CLEAR_NATIVE_CHILDREN =
            VirtualBoneTreeCoordinator.NODE_ACTION_CLEAR_NATIVE_CHILDREN;
    static final String NODE_ACTION_DELETE = VirtualBoneTreeCoordinator.NODE_ACTION_DELETE;

    private static final String STATUS_ID = "virtual-bone-deformer.status";

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n;
    private UiHostCapabilityService uiHost;
    private VirtualBoneExportOrchestrator exportOrchestrator;
    private VirtualBoneRigCompilerFacade compilerFacade;
    private VirtualBoneTreeCoordinator treeCoordinator;

    private final VirtualBoneSessionState state = new VirtualBoneSessionState();
    private final List<Registration> registrations = new ArrayList<>();
    private final AtomicBoolean enabled = new AtomicBoolean();
    private volatile VirtualBoneExportOrchestrator.ExportBakeReport lastExportReport;
    private final VirtualBoneCanvasOverlayCoordinator canvasOverlay =
            new VirtualBoneCanvasOverlayCoordinator(new CanvasOverlayHostAdapter());

    /** Creates a new {@code VirtualBoneDeformerPlugin} instance. */
    public VirtualBoneDeformerPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.i18n = context.localization();
        this.compilerFacade = new VirtualBoneRigCompilerFacade(context, logger, i18n, this::notifyStatus);
    }

    @Override
    public void enable() {
        final PartsTreeCustomObjectRegistry partsTreeRegistry =
                context.services().find(PartsTreeCustomObjectRegistry.class).orElse(null);
        final DeformerTreeCustomObjectRegistry deformerTreeRegistry =
                context.services().find(DeformerTreeCustomObjectRegistry.class).orElse(null);
        this.uiHost = context.services().find(UiHostCapabilityService.class).orElse(null);
        if (this.exportOrchestrator == null) {
            this.exportOrchestrator =
                    new VirtualBoneExportOrchestrator(new SdkIsolatedExportHostOperations(context, logger));
        }
        this.treeCoordinator = new VirtualBoneTreeCoordinator(
                CUSTOM_TYPE_ID,
                i18n,
                state,
                partsTreeRegistry,
                deformerTreeRegistry,
                new VirtualBoneTreeHostAdapter(
                        this, i18n, compilerFacade::createBackingWarpDeformerIfSupported, this::notifyStatus));
        enabled.set(true);

        treeCoordinator.registerPartsTreeType().ifPresent(registrations::add);
        treeCoordinator.registerDeformerTreeType().ifPresent(registrations::add);
        registrations.addAll(VirtualBoneUiRegistrations.registerAll(
                context, logger, i18n, uiHost, canvasOverlay, OVERLAY_ID, ACTION_CREATE_RIG, ignored -> {
                    if (treeCoordinator != null) {
                        treeCoordinator.createNewRig(activeModelGuid().orElse("default-model"));
                    }
                }));
        loadActiveModelRigsIfPresent();
        logger.info("VirtualBoneDeformerPlugin enabled");
    }

    @Override
    public void disable() {
        enabled.set(false);
        for (final String modelGuid : state.loadedModelGuids()) {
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
        state.clearAll();
        exportOrchestrator = null;
        canvasOverlay.reset();
        treeCoordinator = null;
        if (compilerFacade != null) {
            compilerFacade.reset();
        }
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
        return state.rigsForModel(modelGuid);
    }

    /**
     * Returns the latest evaluated canvas overlay scene for {@code modelGuid}, lazily refreshing
     * any dirty rig slices on demand.
     *
     * @param modelGuid owning model GUID
     * @return overlay scene when rigs are loaded for {@code modelGuid}
     */
    public Optional<BoneOverlayScene> overlaySceneForModel(final String modelGuid) {
        return state.overlaySceneForModel(modelGuid);
    }

    long overlayEvaluationCount() {
        return state.overlayEvaluationCount();
    }

    Set<String> dirtyRigIdsForModel(final String modelGuid) {
        return state.dirtyRigIdsForModel(modelGuid);
    }

    /**
     * Returns whether the native host canvas overlay rendering and pointer bridge is currently
     * admitted and active for this plugin.
     *
     * @return {@code true} when a live {@link dev.turboism.sdk.ui.CanvasOverlaySurface} is attached
     */
    public boolean isCanvasOverlayReady() {
        return canvasOverlay.isReady();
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
        return state.recognizedProjectBoneDeformerIds(modelGuid);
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
        if (state.loadModelRigs(context, logger, modelGuid)) {
            if (treeCoordinator != null) {
                treeCoordinator.syncTrees(modelGuid);
            }
            publishActiveOverlayScene(modelGuid);
        }
    }

    /**
     * Persists all in-memory virtual bone rigs for {@code modelGuid} to external sidecar storage.
     *
     * @param modelGuid owning model GUID
     */
    public void persistModelRigs(final String modelGuid) {
        state.persistModelRigs(context, logger, modelGuid);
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
        final List<VirtualBoneRig> removed = state.removeModel(modelGuid);
        canvasOverlay.onModelUnloaded(modelGuid, logger);
        if (treeCoordinator != null && !removed.isEmpty()) {
            treeCoordinator.removeTreeNodes(modelGuid, removed);
        }
    }

    /**
     * Adds or replaces a {@link VirtualBoneRig} in memory, updates Parts/Deformer trees, marks
     * the rig dirty for lazy overlay evaluation, and persists the external sidecar JSON.
     *
     * @param rig rig to upsert
     */
    public void upsertRig(final VirtualBoneRig rig) {
        Objects.requireNonNull(rig, "rig");
        if (!enabled.get()) {
            return;
        }
        state.putRig(rig);
        if (treeCoordinator != null) {
            treeCoordinator.syncTrees(rig.modelGuid());
        }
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
        final Optional<VirtualBoneRig> updated = state.applyCanvasDrag(modelGuid, canvasX, canvasY, deltaX, deltaY);
        if (updated.isEmpty()) {
            return false;
        }
        upsertRig(updated.get());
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
                    state.mapDocumentToModel(docId, modelGuid);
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
                state.removeDocumentMapping(docId);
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
        if (modelGuid == null || !state.hasModel(modelGuid)) {
            return;
        }
        state.onParameterValueChanged(modelGuid, paramId, event.finalValue());
        if (canvasOverlay.hasSurface() && !state.dirtyRigIdsForModel(modelGuid).isEmpty()) {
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
            String nextSelected = state.selectedBoneNodeId();
            if (event != null && event.currentSelection() != null) {
                state.recordSelection(modelGuid, event.currentSelection());
                for (final DeformerId deformerId : event.currentSelection().selectedDeformerIds()) {
                    if (BoneDeformerIdentity.isBoneDeformerId(deformerId.value())) {
                        final Optional<String> found =
                                state.findNodeIdByBackingDeformerId(modelGuid, deformerId.value());
                        if (found.isPresent()) {
                            nextSelected = found.get();
                        }
                        break;
                    }
                }
            }
            state.updateSelectedBoneNode(modelGuid, nextSelected);
            publishActiveOverlayScene(modelGuid);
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
        if (!VirtualBoneExportOrchestrator.supportsExportKind(descriptor.kind())
                || exportOrchestrator.isInExportWindow()) {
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
        return compilerFacade != null && compilerFacade.lastCompilationSucceeded();
    }

    /**
     * Bakes a rig's bound {@code WarpDeformer}s at real keyforms using {@link WarpDeformerBaker}
     * inside a single undoable transaction.
     *
     * @param rig target virtual bone rig
     * @return list of executed bake plans
     */
    public List<WarpDeformerBaker.WarpBakePlan> bakeRigToWarpDeformers(final VirtualBoneRig rig) {
        return compilerFacade.bakeRigToWarpDeformers(rig, state.liveParamValues(rig.modelGuid()));
    }

    /**
     * Compiles a rig into a native Cubism {@link NativeRigCompilationPlan} and executes it against
     * the active {@link CubismModel} inside a single undoable transaction.
     *
     * @param rig target virtual bone rig
     * @param targetArtMeshIds optional native ArtMesh IDs for Glue Skinning
     * @return immutable native compilation plan
     */
    public NativeRigCompilationPlan compileRigToNativeObjects(
            final VirtualBoneRig rig, final List<String> targetArtMeshIds) {
        return compilerFacade.compileRigToNativeObjects(rig, targetArtMeshIds);
    }

    static String encodeNodeId(final String rigId, final String boneId) {
        return VirtualBoneSessionState.encodeNodeId(rigId, boneId);
    }

    void bindSelectedTargetsToBone(final String modelGuid, final VirtualBoneRig rig, final BoneDefinition bone) {
        final SelectionSummary selection = state.lastSelection(modelGuid);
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

    List<String> resolveTargetArtMeshIds(final VirtualBoneRig rig) {
        return VirtualBoneTargetBinder.resolveTargetArtMeshIds(
                rig, state.lastSelection(rig.modelGuid()), activeModel());
    }

    private Optional<CubismModel> activeModel() {
        try {
            return Optional.ofNullable(context.cubism().model().active());
        } catch (final RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private void loadActiveModelRigsIfPresent() {
        activeModelGuid().ifPresent(this::loadModelRigs);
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
        return state.mappedModelGuid(docId).orElseGet(() -> activeModelGuid().orElse(docId));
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

    boolean confirmDialog(final String dialogId, final String title, final String body) {
        if (uiHost == null || !uiHost.isAvailable()) {
            notifyStatus("ERROR", i18n.text("status.confirmation_unavailable"));
            return false;
        }
        try {
            return uiHost.confirmDialog(new DialogRequest(dialogId, title, body));
        } catch (final RuntimeException unavailable) {
            notifyStatus("ERROR", i18n.text("status.confirmation_unavailable"));
            return false;
        }
    }

    void syncTrees(final String modelGuid) {
        if (treeCoordinator != null && modelGuid != null && !modelGuid.isBlank()) {
            treeCoordinator.syncTrees(modelGuid);
        }
    }

    private void publishActiveOverlayScene(final String modelGuid) {
        canvasOverlay.publishScene(modelGuid, logger);
    }

    private final class CanvasOverlayHostAdapter implements VirtualBoneCanvasOverlayCoordinator.Host {
        @Override
        public boolean isEnabled() {
            return enabled.get();
        }

        @Override
        public Optional<String> resolveTargetModelGuid() {
            final Optional<String> active = activeModelGuid();
            if (active.isPresent() && state.hasModel(active.get())) {
                return active;
            }
            final List<String> loaded = state.loadedModelGuids();
            return loaded.size() == 1 ? Optional.of(loaded.get(0)) : active;
        }

        @Override
        public BoneOverlayScene ensureOverlayUpToDate(final String modelGuid) {
            return state.overlaySceneForModel(modelGuid).orElse(null);
        }

        @Override
        public Map<String, VirtualBoneRig> rigsForModel(final String modelGuid) {
            return state.mutableRigMapForModel(modelGuid);
        }

        @Override
        public Map<String, Double> liveParameterValues(final String modelGuid) {
            return state.liveParamValues(modelGuid);
        }

        @Override
        public void markRigDirty(final VirtualBoneRig rig) {
            state.markRigDirty(rig);
        }

        @Override
        public void commitRig(final VirtualBoneRig rig) {
            upsertRig(rig);
        }

        @Override
        public void syncTrees(final String modelGuid) {
            if (treeCoordinator != null) {
                treeCoordinator.syncTrees(modelGuid);
            }
        }

        @Override
        public void notifyStatus(final String level, final String message) {
            VirtualBoneDeformerPlugin.this.notifyStatus(level, message);
        }
    }
}
