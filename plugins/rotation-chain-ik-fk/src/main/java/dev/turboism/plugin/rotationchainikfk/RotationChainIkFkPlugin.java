package dev.turboism.plugin.rotationchainikfk;

import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState.ChainNodeSnapshot;
import dev.turboism.plugin.rotationchainikfk.chain.RotationChainDiscovery;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.DragOutcome;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.OutcomeKind;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlaySceneBuilder;
import dev.turboism.plugin.rotationchainikfk.overlay.RotationChainCanvasOverlayCoordinator;
import dev.turboism.plugin.rotationchainikfk.storage.ArchiveExtensionPreferenceAdapter;
import dev.turboism.plugin.rotationchainikfk.storage.ExternalDataPreferenceAdapter;
import dev.turboism.plugin.rotationchainikfk.storage.PreferenceStorageAdapter;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferenceStore;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.ChainBookmark;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences.StorageBackend;
import dev.turboism.plugin.rotationchainikfk.ui.CoalescedUiTask;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainActionValues;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPanelHost;
import dev.turboism.plugin.rotationchainikfk.ui.RotationChainPosePanelView;
import dev.turboism.sdk.action.ActionRegistry.Action;
import dev.turboism.sdk.action.ActionRegistry.ActionContext;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkPoseRequest;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ParameterCoordinate;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;

/**
 * Official first-party Turboism plugin providing event-driven 2D canvas IK dragging and
 * arbitrary-length parent-first FK posing for native Live2D Cubism Rotation Deformer hierarchies.
 *
 * <p>Strictly event-driven (zero polling timers or background loops), 100% built on top of the SDK
 * {@link RotationChainPoseService} and {@code Deformer.transformLocalToCanvas/transformCanvasToLocal}
 * contracts, with explicit {@code virtual-bone-deformer} compatibility and pluggable preference
 * persistence.</p>
 */
public final class RotationChainIkFkPlugin implements CubismPlugin {

    /** Canonical plugin descriptor ID. */
    public static final String PLUGIN_ID = "dev.turboism.plugin.rotation-chain-ik-fk";

    /** Canvas overlay contribution ID. */
    public static final String OVERLAY_ID = "rotation-chain-ik-fk.canvas-overlay";

    /** Canvas overlay anchor name. */
    public static final String OVERLAY_ANCHOR = "canvas";

    /** Embedded panel contribution ID. */
    public static final String PANEL_ID = "rotation-chain-ik-fk.panel";

    private static final int OVERLAY_PRIORITY = 140;
    private static final float FK_NUDGE_STEP_DEG = 5.0f;
    private static final String TRANSACTION_LABEL_FK_POSE = "Rotation Chain FK Pose";

    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization i18n = PluginLocalization.unavailable();
    private UiHostCapabilityService uiHost = UiHostCapabilityService.unavailable();
    private RotationChainPreferenceStore preferenceStore;

    private final IkCanvasDragController dragController = new IkCanvasDragController();
    private final Map<String, Float> stagedFkAngles = new LinkedHashMap<>();
    private final AtomicBoolean disabled = new AtomicBoolean();
    private final CoalescedUiTask parameterRefreshTask;
    private final CoalescedUiTask dragPanelRebuildTask;

    private volatile DiscoveredChainState chainState = DiscoveredChainState.none();
    private volatile RotationChainPreferences preferences = RotationChainPreferences.defaults();
    private volatile String activeModelGuid = "";
    private volatile PoseSolveResult lastSolveResult;
    private volatile List<ParameterCoordinate> dragKeyformCoordinates = List.of();

    private final RotationChainCanvasOverlayCoordinator overlayCoordinator =
            new RotationChainCanvasOverlayCoordinator();
    private final RotationChainPanelHost panelHost = new RotationChainPanelHost(PANEL_ID);

    /** Creates a new Rotation Chain IK/FK plugin dispatching coalesced UI refreshes on the Swing EDT. */
    public RotationChainIkFkPlugin() {
        this(SwingUtilities::invokeLater);
    }

    RotationChainIkFkPlugin(final Consumer<Runnable> uiDispatcher) {
        final Consumer<Runnable> dispatcher = Objects.requireNonNull(uiDispatcher, "uiDispatcher");
        this.parameterRefreshTask = new CoalescedUiTask(dispatcher);
        this.dragPanelRebuildTask = new CoalescedUiTask(dispatcher);
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.i18n = context.localization();
    }

    @Override
    public void enable() {
        this.disabled.set(false);
        this.parameterRefreshTask.cancel();
        this.dragPanelRebuildTask.cancel();
        this.dragKeyformCoordinates = List.of();
        this.uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(UiHostCapabilityService.unavailable());
        this.panelHost.attach(this.uiHost);
        this.preferenceStore = new RotationChainPreferenceStore(
                new ExternalDataPreferenceAdapter(context.storage(), logger),
                ArchiveExtensionPreferenceAdapter.unavailable());

        registerActions();
        contributeOverlayIfAvailable();
        refreshFromActiveModel();
        logger.info("RotationChainIkFkPlugin enabled");
    }

    @Override
    public void disable() {
        if (!disabled.compareAndSet(false, true)) {
            return;
        }
        parameterRefreshTask.cancel();
        dragPanelRebuildTask.cancel();
        dragKeyformCoordinates = List.of();
        dragController.reset();
        stagedFkAngles.clear();
        chainState = DiscoveredChainState.none();
        panelHost.close();
        overlayCoordinator.close();
        if (logger != null) {
            logger.info("RotationChainIkFkPlugin disabled");
        }
    }

    /**
     * Handles editor startup by synchronizing the active model and panel view once host UI is ready.
     *
     * @param event editor startup event
     */
    @SubscribeEvent
    public void onEditorStartup(final EditorStartupEvent.On event) {
        if (disabled.get()) {
            return;
        }
        refreshFromActiveModel();
    }

    /**
     * Handles document open, switch, and close events by resetting active drags, loading per-model
     * preferences, and refreshing chain discovery.
     *
     * @param event project document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent.After event) {
        if (disabled.get() || !event.succeeded()) {
            return;
        }
        parameterRefreshTask.cancel();
        dragPanelRebuildTask.cancel();
        dragKeyformCoordinates = List.of();
        dragController.reset();
        stagedFkAngles.clear();
        lastSolveResult = null;
        refreshFromActiveModel();
    }

    /**
     * Handles editor selection changes by re-discovering the active native rotation chain, applying
     * {@code virtual-bone-deformer} yield policy, and updating both overlay and panel.
     *
     * @param event selection changed event
     */
    @SubscribeEvent
    public void onSelectionChanged(final SelectionChangedEvent event) {
        if (disabled.get()) {
            return;
        }
        final DiscoveredChainState previous = this.chainState;
        refreshChainAndViews(false);
        if (chainState.mode() == DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE
                && previous.mode() != DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE) {
            final String boneId =
                    chainState.yieldedBoneDeformerId().map(DeformerId::value).orElse("");
            notifyStatus(
                    "INFO",
                    fmt(
                            "status.yielded_virtual_bone",
                            "Canvas IK handles yielded to Virtual Bone Deformer (" + boneId + ").",
                            boneId));
        }
    }

    /**
     * Handles parameter value updates by refreshing the resting overlay geometry and FK node angle
     * readouts without polling.
     *
     * @param event parameter value event
     */
    @SubscribeEvent
    public void onParameterValue(final ParameterValueEvent.After event) {
        if (disabled.get()
                || dragController.isDragging()
                || chainState.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN) {
            return;
        }
        parameterRefreshTask.schedule(this::runCoalescedParameterRefresh);
    }

    private void runCoalescedParameterRefresh() {
        if (disabled.get()
                || dragController.isDragging()
                || chainState.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN) {
            return;
        }
        refreshActiveChainPoseAndViews();
    }

    /**
     * Installs a custom optional archive extension storage adapter (such as PR #1668's
     * {@code DocumentArchiveExtensionService} bridge when available at runtime or in tests).
     *
     * @param adapter archive extension storage adapter
     */
    public void setArchivePreferenceAdapter(final PreferenceStorageAdapter adapter) {
        Objects.requireNonNull(adapter, "adapter");
        if (preferenceStore != null) {
            preferenceStore.setArchiveAdapter(adapter);
            if (!activeModelGuid.isBlank()) {
                this.preferences = preferenceStore.load(activeModelGuid);
            }
            rebuildPanel();
        }
    }

    /**
     * Handles a primary canvas pointer press in Cubism canvas coordinates.
     *
     * @param pointerCanvas pointer coordinate in canvas space
     * @return drag outcome indicating whether the IK handle consumed, ignored, or yielded the event
     */
    public DragOutcome handleCanvasPointerPress(final Point2 pointerCanvas) {
        final DragOutcome outcome = dragController.onPointerPress(pointerCanvas, chainState);
        if (outcome.kind() == OutcomeKind.DRAG_STARTED) {
            this.dragKeyformCoordinates = captureDragKeyformCoordinates();
        } else {
            this.dragKeyformCoordinates = List.of();
        }
        publishOverlayScene(outcome.scene());
        if (outcome.kind() == OutcomeKind.YIELDED) {
            rebuildPanel();
        }
        return outcome;
    }

    /**
     * Handles a canvas pointer move during an active drag by running {@link ExecutionMode#DRY_RUN}.
     *
     * @param pointerCanvas pointer coordinate in canvas space
     * @return drag outcome containing dry-run solve telemetry and updated overlay scene
     */
    public DragOutcome handleCanvasPointerMove(final Point2 pointerCanvas) {
        if (!dragController.isDragging()) {
            return new DragOutcome(OutcomeKind.IGNORED, false, dragController.currentScene(), Optional.empty());
        }
        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            return new DragOutcome(OutcomeKind.IGNORED, false, dragController.currentScene(), Optional.empty());
        }
        final DragOutcome outcome = dragController.onPointerMove(
                pointerCanvas,
                model.get(),
                context.cubism().rotationChainPose(),
                chainState,
                preferences,
                dragKeyformCoordinates);
        publishOverlayScene(outcome.scene());
        if (outcome.solveResult().isPresent()) {
            this.lastSolveResult = outcome.solveResult().get();
            dragPanelRebuildTask.schedule(() -> {
                if (!disabled.get()) {
                    rebuildPanel();
                }
            });
        }
        return outcome;
    }

    /**
     * Handles a canvas pointer release during an active drag by committing a single-Undo
     * {@link ExecutionMode#COMMIT} IK solve.
     *
     * @param pointerCanvas final pointer coordinate in canvas space
     * @return drag outcome containing the committed solve result
     */
    public DragOutcome handleCanvasPointerRelease(final Point2 pointerCanvas) {
        final List<ParameterCoordinate> keyformCoords = this.dragKeyformCoordinates;
        this.dragKeyformCoordinates = List.of();
        this.dragPanelRebuildTask.cancel();
        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            return new DragOutcome(OutcomeKind.IGNORED, false, dragController.currentScene(), Optional.empty());
        }
        final DragOutcome outcome = dragController.onPointerRelease(
                pointerCanvas,
                model.get(),
                context.cubism().rotationChainPose(),
                chainState,
                preferences,
                keyformCoords);
        publishOverlayScene(outcome.scene());
        if (outcome.solveResult().isPresent()) {
            final PoseSolveResult res = outcome.solveResult().get();
            this.lastSolveResult = res;
            if (res.status() == RotationChainPoseService.Status.APPLIED) {
                final String residualText = String.format(Locale.ROOT, "%.2f", res.effectorResidualPx());
                notifyStatus(
                        "INFO",
                        fmt("status.ik_applied", "Applied IK pose (residual " + residualText + " px).", residualText));
            } else if (res.status() == RotationChainPoseService.Status.VALIDATION_FAILED) {
                notifyStatus(
                        "WARNING",
                        fmt("status.chain_invalid", "Rotation chain validation failed: " + res.detail(), res.detail()));
            }
            refreshChainAndViews(true);
        }
        return outcome;
    }

    /**
     * Cancels an active canvas IK drag (Escape or right-click) with zero Undo changes.
     *
     * @return cancellation outcome with restored resting overlay scene
     */
    public DragOutcome handleCanvasDragCancel() {
        this.dragKeyformCoordinates = List.of();
        this.dragPanelRebuildTask.cancel();
        final DragOutcome outcome = dragController.onCancelDrag(activeModel().orElse(null), chainState);
        publishOverlayScene(outcome.scene());
        if (outcome.kind() == OutcomeKind.CANCELLED) {
            notifyStatus(
                    "INFO", txt("status.drag_cancelled", "IK drag cancelled; pose restored with zero Undo changes."));
            rebuildPanel();
        }
        return outcome;
    }

    private List<ParameterCoordinate> captureDragKeyformCoordinates() {
        if (preferences.writeTargetKind() != WriteTargetKind.ORDINARY_KEYFORM) {
            return List.of();
        }
        final Optional<CubismModel> model = activeModel();
        return model.map(RotationChainDiscovery::currentParameterCoordinates).orElse(List.of());
    }

    /**
     * Solves or commits a parent-first FK chain pose for the active chain using the SDK
     * {@link RotationChainPoseService#solveFk(FkPoseRequest)} contract.
     *
     * @param targets explicit per-node FK targets
     * @param executionMode {@link ExecutionMode#DRY_RUN} or {@link ExecutionMode#COMMIT}
     * @return SDK pose solve result
     */
    public PoseSolveResult poseFkChain(final List<FkNodeTarget> targets, final ExecutionMode executionMode) {
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(executionMode, "executionMode");

        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            notifyStatus("WARNING", txt("status.no_active_model", "No active Cubism model available."));
            return RotationChainPoseService.unavailable()
                    .solveFk(new FkPoseRequest(
                            List.of(),
                            targets,
                            executionMode,
                            preferences.writeTargetKind(),
                            List.of(),
                            TRANSACTION_LABEL_FK_POSE));
        }

        final List<DeformerId> chainIds =
                chainState.fkNodes().stream().map(ChainNodeSnapshot::deformerId).toList();
        final FkPoseRequest request = new FkPoseRequest(
                chainIds,
                targets,
                executionMode,
                preferences.writeTargetKind(),
                RotationChainDiscovery.currentParameterCoordinates(model.get()),
                TRANSACTION_LABEL_FK_POSE);
        final PoseSolveResult result = context.cubism().rotationChainPose().solveFk(request);
        this.lastSolveResult = result;

        if (result.status() == RotationChainPoseService.Status.APPLIED) {
            notifyStatus(
                    "INFO",
                    fmt(
                            "status.fk_applied",
                            "Applied FK chain pose (" + result.nodes().size() + " nodes).",
                            result.nodes().size()));
            refreshChainAndViews(true);
        } else if (result.status() == RotationChainPoseService.Status.SOLVED_DRY_RUN) {
            notifyStatus(
                    "INFO",
                    fmt(
                            "status.fk_previewed",
                            "Previewed FK chain pose (" + result.nodes().size() + " nodes, dry run).",
                            result.nodes().size()));
            rebuildPanel();
        } else {
            notifyStatus(
                    "WARNING",
                    fmt(
                            "status.chain_invalid",
                            "Rotation chain validation failed: " + result.detail(),
                            result.detail()));
            rebuildPanel();
        }
        return result;
    }

    /**
     * Returns the current discovered chain state.
     *
     * @return discovered chain state
     */
    public DiscoveredChainState currentChainState() {
        return chainState;
    }

    /**
     * Returns the current immutable canvas IK overlay scene.
     *
     * @return current overlay scene
     */
    public IkOverlayScene currentOverlayScene() {
        return dragController.currentScene();
    }

    /**
     * Returns whether the native host canvas overlay rendering and pointer bridge is currently
     * admitted and active for this plugin.
     *
     * @return {@code true} when a live {@link CanvasOverlaySurface} is attached
     */
    public boolean isCanvasOverlayReady() {
        return overlayCoordinator.isReady();
    }

    /**
     * Returns the active per-model IK/FK preferences.
     *
     * @return active preferences
     */
    public RotationChainPreferences currentPreferences() {
        return preferences;
    }

    /**
     * Returns the latest rendered declarative panel view.
     *
     * @return current panel view
     */
    public PanelView currentPanelView() {
        return panelHost.currentPanelView();
    }

    /**
     * Returns the preference store coordinating external and archive persistence adapters.
     *
     * @return preference store
     */
    public RotationChainPreferenceStore preferenceStore() {
        return preferenceStore;
    }

    private void registerActions() {
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_IK_BEND_AUTO, "Toggle Auto Bend", this::handleBendAuto);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_IK_BEND_DIRECTION, "Set Bend Direction", this::handleBendDirection);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_IK_SOFTNESS, "Set IK Softness", this::handleSoftness);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_IK_STRETCH, "Toggle IK Stretch", this::handleStretch);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_IK_COMPRESS, "Toggle IK Compress", this::handleCompress);
        registerInternalWidgetAction(RotationChainPosePanelView.ACTION_IK_MIX, "Set IK Mix", this::handleMix);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_WRITE_TARGET, "Set Write Target", this::handleWriteTarget);
        registerInternalWidgetAction(RotationChainPosePanelView.ACTION_FK_SPACE, "Set FK Space", this::handleFkSpace);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_FK_NODE_ANGLE, "Set FK Node Angle", this::handleFkNodeAngle);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_MINUS,
                "Nudge FK Node -5 deg",
                ctx -> handleFkNodeNudge(ctx, -FK_NUDGE_STEP_DEG));
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_FK_NODE_NUDGE_PLUS,
                "Nudge FK Node +5 deg",
                ctx -> handleFkNodeNudge(ctx, FK_NUDGE_STEP_DEG));
        registerAction(
                RotationChainPosePanelView.ACTION_FK_PREVIEW,
                "Preview FK Chain",
                ctx -> poseStagedFk(ExecutionMode.DRY_RUN));
        registerAction(
                RotationChainPosePanelView.ACTION_FK_APPLY,
                "Apply FK Chain",
                ctx -> poseStagedFk(ExecutionMode.COMMIT));
        registerAction(RotationChainPosePanelView.ACTION_FK_RESET, "Reset FK Chain", ctx -> resetStagedFkAngles());
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_STORAGE_BACKEND,
                "Switch Storage Backend",
                this::handleStorageBackend);
        registerAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_SAVE, "Save Chain Bookmark", this::handleSaveBookmark);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_LOAD, "Load Chain Bookmark", this::handleLoadBookmark);
        registerInternalWidgetAction(
                RotationChainPosePanelView.ACTION_BOOKMARK_DELETE, "Delete Chain Bookmark", this::handleDeleteBookmark);
    }

    private void registerAction(
            final String id, final String label, final java.util.function.Consumer<ActionContext> handler) {
        final Registration reg = context.actions().register(id, Action.of(id, label, handler));
        context.disposableScope().register(reg);
    }

    private void registerInternalWidgetAction(
            final String id, final String label, final java.util.function.Consumer<ActionContext> handler) {
        final Registration reg = context.actions().register(id, Action.internalWidget(id, label, handler));
        context.disposableScope().register(reg);
    }

    private void contributeOverlayIfAvailable() {
        overlayCoordinator.register(
                context,
                uiHost,
                logger,
                OVERLAY_ID,
                OVERLAY_ANCHOR,
                OVERLAY_PRIORITY,
                disabled::get,
                this::handleCanvasPointerPress,
                this::handleCanvasPointerMove,
                this::handleCanvasPointerRelease,
                this::handleCanvasDragCancel);
    }

    private void publishOverlayScene(final IkOverlayScene scene) {
        overlayCoordinator.publish(scene, logger);
    }

    private void refreshFromActiveModel() {
        final Optional<CubismModel> model = activeModel();
        final String modelGuid = model.map(m -> m.id().value()).orElse("");
        if (!modelGuid.equals(this.activeModelGuid)) {
            this.activeModelGuid = modelGuid;
            this.preferences =
                    preferenceStore != null ? preferenceStore.load(modelGuid) : RotationChainPreferences.defaults();
        }
        refreshChainAndViews(true);
    }

    private void refreshChainAndViews(final boolean resetStagedAngles) {
        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            this.chainState = DiscoveredChainState.none();
            stagedFkAngles.clear();
            dragKeyformCoordinates = List.of();
            dragController.updateScene(IkOverlayScene.empty());
            publishOverlayScene(IkOverlayScene.empty());
            rebuildPanel();
            return;
        }
        final List<DeformerId> selectedIds = querySelectedDeformerIds();
        final RotationChainPoseService poseService = context.cubism().rotationChainPose();
        final DiscoveredChainState discovered;
        final IkOverlayScene scene;
        try (CubismModel.ReadScope ignored = model.get().openReadScope()) {
            discovered = RotationChainDiscovery.discover(
                    model.get(), poseService, selectedIds, preferences.writeTargetKind());
            this.chainState = discovered;

            if (resetStagedAngles) {
                syncStagedAnglesFromChain();
            } else {
                pruneAndFillStagedAngles();
            }

            scene = IkOverlaySceneBuilder.build(model.get(), discovered);
        }
        dragController.updateScene(scene);
        if (!dragController.isDragging()) {
            dragKeyformCoordinates = List.of();
        }
        publishOverlayScene(scene);
        rebuildPanel();
    }

    private void refreshActiveChainPoseAndViews() {
        final DiscoveredChainState current = this.chainState;
        if (current.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN) {
            return;
        }
        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            return;
        }
        final Optional<DiscoveredChainState> refreshed;
        final IkOverlayScene scene;
        try (CubismModel.ReadScope ignored = model.get().openReadScope()) {
            refreshed =
                    RotationChainDiscovery.refreshPoseSnapshots(model.get(), current, preferences.writeTargetKind());
            if (refreshed.isEmpty()) {
                scene = null;
            } else {
                this.chainState = refreshed.get();
                syncStagedAnglesFromChain();
                scene = IkOverlaySceneBuilder.build(model.get(), this.chainState);
            }
        }
        if (refreshed.isEmpty()) {
            refreshChainAndViews(true);
            return;
        }
        dragController.updateScene(scene);
        rebuildPanel();
    }

    private void syncStagedAnglesFromChain() {
        stagedFkAngles.clear();
        for (final ChainNodeSnapshot node : chainState.fkNodes()) {
            stagedFkAngles.put(node.deformerId().value(), node.angleIn(preferences.fkSpace()));
        }
    }

    private void pruneAndFillStagedAngles() {
        final Map<String, Float> updated = new LinkedHashMap<>();
        for (final ChainNodeSnapshot node : chainState.fkNodes()) {
            final String id = node.deformerId().value();
            updated.put(id, stagedFkAngles.getOrDefault(id, node.angleIn(preferences.fkSpace())));
        }
        stagedFkAngles.clear();
        stagedFkAngles.putAll(updated);
    }

    private void rebuildPanel() {
        final boolean archiveAvailable = preferenceStore != null && preferenceStore.isArchiveExtensionAvailable();
        final PanelView view = RotationChainPosePanelView.build(
                i18n,
                chainState,
                preferences,
                stagedFkAngles,
                Optional.ofNullable(lastSolveResult),
                archiveAvailable,
                overlayCoordinator.isReady());
        panelHost.publishPanel(txt("panel.title", "Rotation Chain IK/FK"), view, logger);
    }

    private void handleBendAuto(final ActionContext ctx) {
        RotationChainActionValues.extractToggle(ctx.uiEvent())
                .ifPresent(value -> updatePreferences(preferences.withBendAuto(value)));
    }

    private void handleBendDirection(final ActionContext ctx) {
        RotationChainActionValues.extractSelection(ctx.uiEvent()).ifPresent(value -> {
            final boolean positive = RotationChainPosePanelView.BEND_OPTION_POSITIVE.equalsIgnoreCase(value);
            updatePreferences(preferences.withBendPositive(positive));
        });
    }

    private void handleSoftness(final ActionContext ctx) {
        RotationChainActionValues.extractText(ctx.uiEvent())
                .flatMap(RotationChainActionValues::parseFloat)
                .ifPresent(value -> {
                    if (value >= 0.0f) {
                        updatePreferences(preferences.withSoftness(value));
                    }
                });
    }

    private void handleStretch(final ActionContext ctx) {
        RotationChainActionValues.extractToggle(ctx.uiEvent())
                .ifPresent(value -> updatePreferences(preferences.withStretch(value)));
    }

    private void handleCompress(final ActionContext ctx) {
        RotationChainActionValues.extractToggle(ctx.uiEvent())
                .ifPresent(value -> updatePreferences(preferences.withCompress(value)));
    }

    private void handleMix(final ActionContext ctx) {
        RotationChainActionValues.extractText(ctx.uiEvent())
                .flatMap(RotationChainActionValues::parseFloat)
                .ifPresent(value -> {
                    final float clamped = Math.max(0.0f, Math.min(1.0f, value));
                    updatePreferences(preferences.withMix(clamped));
                });
    }

    private void handleWriteTarget(final ActionContext ctx) {
        RotationChainActionValues.extractSelection(ctx.uiEvent()).ifPresent(value -> {
            try {
                updatePreferences(preferences.withWriteTargetKind(WriteTargetKind.valueOf(value)));
            } catch (final IllegalArgumentException ignored) {
                // Ignore unknown selection values.
            }
        });
    }

    private void handleFkSpace(final ActionContext ctx) {
        RotationChainActionValues.extractSelection(ctx.uiEvent()).ifPresent(value -> {
            try {
                final CoordinateSpace nextSpace = CoordinateSpace.valueOf(value);
                updatePreferences(preferences.withFkSpace(nextSpace));
                syncStagedAnglesFromChain();
                rebuildPanel();
            } catch (final IllegalArgumentException ignored) {
                // Ignore unknown selection values.
            }
        });
    }

    private void handleFkNodeAngle(final ActionContext ctx) {
        final Optional<UiActionEvent> event = ctx.uiEvent();
        if (event.isEmpty()) {
            return;
        }
        final String sourceId = event.get().sourceId();
        if (!sourceId.startsWith(RotationChainPosePanelView.SOURCE_PREFIX_FK_ANGLE)) {
            return;
        }
        final String deformerId = sourceId.substring(RotationChainPosePanelView.SOURCE_PREFIX_FK_ANGLE.length());
        if (isLockedChainNode(deformerId)) {
            return;
        }
        if (event.get().value() instanceof UiActionEvent.TextValue textValue) {
            RotationChainActionValues.parseFloat(textValue.value()).ifPresent(angle -> {
                stagedFkAngles.put(deformerId, angle);
                rebuildPanel();
            });
        }
    }

    private void handleFkNodeNudge(final ActionContext ctx, final float deltaDeg) {
        final Optional<UiActionEvent> event = ctx.uiEvent();
        if (event.isEmpty()) {
            return;
        }
        final String sourceId = event.get().sourceId();
        final String deformerId;
        if (sourceId.startsWith(RotationChainPosePanelView.SOURCE_PREFIX_FK_MINUS)) {
            deformerId = sourceId.substring(RotationChainPosePanelView.SOURCE_PREFIX_FK_MINUS.length());
        } else if (sourceId.startsWith(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS)) {
            deformerId = sourceId.substring(RotationChainPosePanelView.SOURCE_PREFIX_FK_PLUS.length());
        } else {
            return;
        }
        if (isLockedChainNode(deformerId)) {
            return;
        }
        final float current = stagedFkAngles.getOrDefault(deformerId, 0.0f);
        stagedFkAngles.put(deformerId, current + deltaDeg);
        rebuildPanel();
    }

    private boolean isLockedChainNode(final String deformerId) {
        for (final ChainNodeSnapshot node : chainState.fkNodes()) {
            if (node.deformerId().value().equals(deformerId)) {
                return node.locked();
            }
        }
        return false;
    }

    private void poseStagedFk(final ExecutionMode mode) {
        final List<FkNodeTarget> targets = new ArrayList<>();
        final CoordinateSpace space = preferences.fkSpace();
        for (final ChainNodeSnapshot node : chainState.fkNodes()) {
            final float angle = stagedFkAngles.getOrDefault(node.deformerId().value(), node.angleIn(space));
            targets.add(new FkNodeTarget(node.deformerId(), space, angle));
        }
        poseFkChain(targets, mode);
    }

    private void resetStagedFkAngles() {
        syncStagedAnglesFromChain();
        rebuildPanel();
    }

    private void handleStorageBackend(final ActionContext ctx) {
        RotationChainActionValues.extractSelection(ctx.uiEvent()).ifPresent(value -> {
            try {
                final StorageBackend target = StorageBackend.valueOf(value);
                if (preferenceStore != null) {
                    this.preferences = preferenceStore.switchBackend(activeModelGuid, preferences, target);
                } else {
                    this.preferences = preferences.withStorageBackend(target);
                }
                rebuildPanel();
            } catch (final IllegalArgumentException ignored) {
                // Ignore unknown backend values.
            }
        });
    }

    private void handleSaveBookmark(final ActionContext ctx) {
        if (chainState.fkNodes().isEmpty()) {
            return;
        }
        final List<String> ids =
                chainState.fkNodes().stream().map(n -> n.deformerId().value()).collect(Collectors.toList());
        final String name = chainState.fkNodes().get(0).name()
                + " -> "
                + chainState.fkNodes().get(chainState.fkNodes().size() - 1).name();
        updatePreferences(preferences.withBookmark(new ChainBookmark(name, ids)));
        notifyStatus("INFO", fmt("status.bookmark_saved", "Saved chain bookmark: " + name + ".", name));
    }

    private void handleLoadBookmark(final ActionContext ctx) {
        final Optional<String> bookmarkName =
                extractBookmarkName(ctx, RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_LOAD);
        if (bookmarkName.isEmpty()) {
            return;
        }
        final Optional<ChainBookmark> bookmarkOpt = preferences.findBookmark(bookmarkName.get());
        if (bookmarkOpt.isEmpty()) {
            return;
        }
        final ChainBookmark bookmark = bookmarkOpt.get();
        final Optional<CubismModel> model = activeModel();
        if (model.isEmpty()) {
            notifyStatus("WARNING", txt("status.no_active_model", "No active Cubism model available."));
            return;
        }
        final List<DeformerId> bookmarkIds =
                bookmark.chainDeformerIds().stream().map(DeformerId::new).toList();
        final RotationChainPoseService poseService = context.cubism().rotationChainPose();
        final DiscoveredChainState discovered =
                RotationChainDiscovery.discover(model.get(), poseService, bookmarkIds, preferences.writeTargetKind());
        if (discovered.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN) {
            notifyStatus(
                    "WARNING",
                    fmt(
                            "status.bookmark_missing_deformers",
                            "Cannot load bookmark \"" + bookmark.name()
                                    + "\": one or more saved deformers are missing from the active model.",
                            bookmark.name()));
            return;
        }
        final java.util.Set<DeformerId> discoveredIds =
                discovered.fkNodes().stream().map(ChainNodeSnapshot::deformerId).collect(Collectors.toSet());
        this.chainState = discovered;
        syncStagedAnglesFromChain();
        dragController.updateScene(IkOverlaySceneBuilder.build(model.get(), discovered));
        rebuildPanel();
        if (!discoveredIds.containsAll(bookmarkIds)) {
            notifyStatus(
                    "WARNING",
                    fmt(
                            "status.bookmark_missing_deformers",
                            "Bookmark \"" + bookmark.name()
                                    + "\" partially restored: one or more saved deformers are missing from the active model.",
                            bookmark.name()));
        } else {
            notifyStatus(
                    "INFO",
                    fmt(
                            "status.bookmark_loaded",
                            "Loaded chain bookmark \"" + bookmark.name() + "\" ("
                                    + discovered.fkNodes().size() + " nodes).",
                            bookmark.name(),
                            discovered.fkNodes().size()));
        }
    }

    private void handleDeleteBookmark(final ActionContext ctx) {
        final Optional<String> bookmarkName =
                extractBookmarkName(ctx, RotationChainPosePanelView.SOURCE_PREFIX_BOOKMARK_DELETE);
        if (bookmarkName.isEmpty()) {
            return;
        }
        final String name = bookmarkName.get();
        if (preferences.findBookmark(name).isEmpty()) {
            return;
        }
        updatePreferences(preferences.withoutBookmark(name));
        notifyStatus("INFO", fmt("status.bookmark_deleted", "Deleted chain bookmark: " + name + ".", name));
    }

    private static Optional<String> extractBookmarkName(final ActionContext ctx, final String sourcePrefix) {
        final Optional<UiActionEvent> event = ctx.uiEvent();
        if (event.isEmpty()) {
            return Optional.empty();
        }
        final String sourceId = event.get().sourceId();
        if (sourceId != null && sourceId.startsWith(sourcePrefix)) {
            final String extracted = sourceId.substring(sourcePrefix.length());
            if (!extracted.isBlank()) {
                return Optional.of(extracted);
            }
        }
        if (event.get().value() instanceof UiActionEvent.TextValue textValue
                && textValue.value() != null
                && !textValue.value().isBlank()) {
            return Optional.of(textValue.value());
        }
        return Optional.empty();
    }

    private void updatePreferences(final RotationChainPreferences updated) {
        this.preferences = updated;
        if (preferenceStore != null && !activeModelGuid.isBlank()) {
            preferenceStore.save(activeModelGuid, updated);
        }
        rebuildPanel();
    }

    private List<DeformerId> querySelectedDeformerIds() {
        final SelectionQueryService selectionQuery = context.selectionQuery();
        if (!selectionQuery.isAvailable()) {
            return List.of();
        }
        try {
            final List<ModelObjectId> ids = selectionQuery.selectedIds(HierarchyNode.Kind.DEFORMER);
            final List<DeformerId> deformerIds = new ArrayList<>(ids.size());
            for (final ModelObjectId id : ids) {
                deformerIds.add(new DeformerId(id.value()));
            }
            return List.copyOf(deformerIds);
        } catch (final Exception unavailable) {
            return List.of();
        }
    }

    private Optional<CubismModel> activeModel() {
        if (context == null || context.cubism() == null) {
            return Optional.empty();
        }
        final CubismModelAccess access = context.cubism().model();
        if (access == null || !access.isAvailable()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(access.active());
        } catch (final RuntimeException noActiveModel) {
            return Optional.empty();
        }
    }

    private void notifyStatus(final String severity, final String message) {
        panelHost.notifyStatus(severity, message);
    }

    private String txt(final String key, final String fallback) {
        return i18n.text(key, fallback);
    }

    private String fmt(final String key, final String fallback, final Object... args) {
        if (!i18n.isAvailable() || !i18n.contains(key)) {
            return fallback;
        }
        return i18n.format(key, args);
    }
}
