package dev.turboism.plugin.rotationchainikfk.overlay;

import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene.IkHandle;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IkPoseRequest;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ParameterCoordinate;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Strictly event-driven canvas pointer interaction controller for 1-bone and 2-bone IK handle
 * dragging.
 *
 * <p>Pointer movement executes {@link ExecutionMode#DRY_RUN} previews (zero Undo stack pollution),
 * pointer release executes a single atomic {@link ExecutionMode#COMMIT} transaction, and Escape or
 * right-click cancellation exits drag mode losslessly with zero Undo changes. When the active scene
 * is suppressed (yielded to {@code virtual-bone-deformer}), all pointer events are yielded
 * immediately.</p>
 */
public final class IkCanvasDragController {

    private static final String TRANSACTION_LABEL_IK_DRAG = "Rotation Chain IK Drag";

    private IkOverlayScene currentScene = IkOverlayScene.empty();
    private boolean dragging;
    private List<DeformerId> activeChainIds = List.of();
    private Optional<DeformerId> activeEffectorId = Optional.empty();
    private Optional<Point2> activeFallbackOffset = Optional.empty();
    private Point2 currentTargetCanvas;
    private PoseSolveResult lastSolveResult;

    /** Result kind of a pointer or cancellation interaction step. */
    public enum OutcomeKind {
        /** Pointer event did not hit an interactive IK handle or no drag is active. */
        IGNORED,
        /** Overlay is suppressed / yielded to {@code virtual-bone-deformer}; pointer event yielded. */
        YIELDED,
        /** Pointer press hit the IK handle and started a drag session. */
        DRAG_STARTED,
        /** Pointer move evaluated a {@link ExecutionMode#DRY_RUN} preview with zero Undo pollution. */
        PREVIEWED,
        /** Pointer release committed the solved IK pose in a single Undo group. */
        COMMITTED,
        /** Active drag was cancelled (Escape / right-click) and restored losslessly. */
        CANCELLED
    }

    /**
     * Immutable outcome returned by each event-driven controller transition.
     *
     * @param kind outcome disposition
     * @param consumed {@code true} when the IK overlay consumed the pointer/key event
     * @param scene updated overlay scene
     * @param solveResult optional SDK {@link PoseSolveResult} from preview or commit
     */
    public record DragOutcome(
            OutcomeKind kind, boolean consumed, IkOverlayScene scene, Optional<PoseSolveResult> solveResult) {

        /**
         * Creates a validated {@code DragOutcome}.
         *
         * @param kind outcome disposition
         * @param consumed whether the event was consumed
         * @param scene updated overlay scene
         * @param solveResult optional solve result
         */
        public DragOutcome {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(scene, "scene");
            solveResult = Objects.requireNonNull(solveResult, "solveResult");
        }
    }

    /**
     * Returns the current immutable overlay scene.
     *
     * @return current overlay scene
     */
    public IkOverlayScene currentScene() {
        return currentScene;
    }

    /**
     * Returns whether an IK handle drag is currently active.
     *
     * @return {@code true} when dragging
     */
    public boolean isDragging() {
        return dragging;
    }

    /**
     * Returns the current canvas drag target coordinate during an active drag, if any.
     *
     * @return optional current drag target in canvas space
     */
    public Optional<Point2> currentTargetCanvas() {
        return Optional.ofNullable(currentTargetCanvas);
    }

    /**
     * Returns the latest {@link PoseSolveResult} from a preview or commit, if any.
     *
     * @return optional latest solve result
     */
    public Optional<PoseSolveResult> lastSolveResult() {
        return Optional.ofNullable(lastSolveResult);
    }

    /**
     * Refreshes the resting overlay scene in response to selection, document, or parameter events.
     * If the new scene is suppressed, any active drag is immediately aborted.
     *
     * @param scene newly built overlay scene
     */
    public void updateScene(final IkOverlayScene scene) {
        Objects.requireNonNull(scene, "scene");
        if (scene.suppressed()) {
            clearDragState();
            this.currentScene = scene;
            return;
        }
        if (!dragging) {
            this.currentScene = scene;
        }
    }

    /**
     * Handles a primary pointer press at {@code pointerCanvas}.
     *
     * @param pointerCanvas pointer coordinate in Cubism canvas space
     * @param chainState current discovered chain state
     * @return drag outcome indicating whether the event was yielded, ignored, or started a drag
     */
    public DragOutcome onPointerPress(final Point2 pointerCanvas, final DiscoveredChainState chainState) {
        Objects.requireNonNull(pointerCanvas, "pointerCanvas");
        Objects.requireNonNull(chainState, "chainState");

        if (currentScene.suppressed() || chainState.mode() == DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE) {
            clearDragState();
            return new DragOutcome(OutcomeKind.YIELDED, false, currentScene, Optional.empty());
        }
        if (!chainState.canDragIk() || currentScene.ikHandle().isEmpty()) {
            return new DragOutcome(OutcomeKind.IGNORED, false, currentScene, Optional.empty());
        }

        final IkHandle handle = currentScene.ikHandle().get();
        if (!handle.hitTest(pointerCanvas)) {
            return new DragOutcome(OutcomeKind.IGNORED, false, currentScene, Optional.empty());
        }

        this.dragging = true;
        this.activeChainIds = chainState.ikChainIds();
        this.activeEffectorId = chainState.effectorDeformerId();
        this.activeFallbackOffset = chainState.fallbackEffectorLocalOffset();
        this.currentTargetCanvas = pointerCanvas;
        this.currentScene = new IkOverlayScene(
                currentScene.suppressed(),
                currentScene.yieldedBoneDeformerId(),
                currentScene.virtualBoneAncestorId(),
                currentScene.joints(),
                currentScene.segments(),
                currentScene.reachEnvelope(),
                Optional.of(new IkHandle(handle.canvasPosition(), handle.hitRadiusPx(), true, true)),
                true,
                Optional.of(pointerCanvas),
                currentScene.lastPreviewResult());
        return new DragOutcome(OutcomeKind.DRAG_STARTED, true, currentScene, Optional.empty());
    }

    /**
     * Handles a pointer move during an active drag by executing {@link ExecutionMode#DRY_RUN}.
     *
     * @param pointerCanvas pointer coordinate in Cubism canvas space
     * @param model active Cubism model
     * @param poseService SDK rotation chain pose service
     * @param chainState current discovered chain state
     * @param preferences active IK solver preferences
     * @param keyformCoordinates parameter coordinates used when writing ordinary keyforms
     * @return drag outcome with dry-run preview result and updated overlay scene
     */
    public DragOutcome onPointerMove(
            final Point2 pointerCanvas,
            final CubismModel model,
            final RotationChainPoseService poseService,
            final DiscoveredChainState chainState,
            final RotationChainPreferences preferences,
            final List<ParameterCoordinate> keyformCoordinates) {
        Objects.requireNonNull(pointerCanvas, "pointerCanvas");
        Objects.requireNonNull(poseService, "poseService");
        Objects.requireNonNull(chainState, "chainState");
        Objects.requireNonNull(preferences, "preferences");
        Objects.requireNonNull(keyformCoordinates, "keyformCoordinates");

        if (currentScene.suppressed() || chainState.mode() == DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE) {
            clearDragState();
            return new DragOutcome(OutcomeKind.YIELDED, false, currentScene, Optional.empty());
        }
        if (!dragging) {
            return new DragOutcome(OutcomeKind.IGNORED, false, currentScene, Optional.empty());
        }

        this.currentTargetCanvas = pointerCanvas;
        final IkPoseRequest request =
                buildRequest(pointerCanvas, preferences, ExecutionMode.DRY_RUN, keyformCoordinates);
        final PoseSolveResult result = poseService.solveIk(request);
        this.lastSolveResult = result;
        this.currentScene =
                IkOverlaySceneBuilder.build(model, chainState, true, Optional.of(pointerCanvas), Optional.of(result));
        return new DragOutcome(OutcomeKind.PREVIEWED, true, currentScene, Optional.of(result));
    }

    /**
     * Handles a pointer release during an active drag by executing a single-Undo
     * {@link ExecutionMode#COMMIT} write.
     *
     * @param pointerCanvas final pointer coordinate in Cubism canvas space
     * @param model active Cubism model
     * @param poseService SDK rotation chain pose service
     * @param chainState current discovered chain state
     * @param preferences active IK solver preferences
     * @param keyformCoordinates parameter coordinates used when writing ordinary keyforms
     * @return drag outcome with committed result and resting overlay scene
     */
    public DragOutcome onPointerRelease(
            final Point2 pointerCanvas,
            final CubismModel model,
            final RotationChainPoseService poseService,
            final DiscoveredChainState chainState,
            final RotationChainPreferences preferences,
            final List<ParameterCoordinate> keyformCoordinates) {
        Objects.requireNonNull(pointerCanvas, "pointerCanvas");
        Objects.requireNonNull(poseService, "poseService");
        Objects.requireNonNull(chainState, "chainState");
        Objects.requireNonNull(preferences, "preferences");
        Objects.requireNonNull(keyformCoordinates, "keyformCoordinates");

        if (currentScene.suppressed() || chainState.mode() == DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE) {
            clearDragState();
            return new DragOutcome(OutcomeKind.YIELDED, false, currentScene, Optional.empty());
        }
        if (!dragging) {
            return new DragOutcome(OutcomeKind.IGNORED, false, currentScene, Optional.empty());
        }

        final IkPoseRequest request =
                buildRequest(pointerCanvas, preferences, ExecutionMode.COMMIT, keyformCoordinates);
        clearDragState();
        final PoseSolveResult result = poseService.solveIk(request);
        this.lastSolveResult = result;
        this.currentScene =
                IkOverlaySceneBuilder.build(model, chainState, false, Optional.empty(), Optional.of(result));
        return new DragOutcome(OutcomeKind.COMMITTED, true, currentScene, Optional.of(result));
    }

    /**
     * Cancels an active drag (for example on Escape key or secondary mouse button) without
     * committing any mutation or polluting Undo history.
     *
     * @param model active Cubism model
     * @param chainState current discovered chain state
     * @return drag outcome with restored resting overlay scene
     */
    public DragOutcome onCancelDrag(final CubismModel model, final DiscoveredChainState chainState) {
        Objects.requireNonNull(chainState, "chainState");
        if (!dragging) {
            return new DragOutcome(OutcomeKind.IGNORED, false, currentScene, Optional.empty());
        }
        clearDragState();
        this.currentScene = IkOverlaySceneBuilder.build(model, chainState);
        return new DragOutcome(OutcomeKind.CANCELLED, true, currentScene, Optional.empty());
    }

    /**
     * Resets the controller to an empty idle state (e.g. on document close or plugin disable).
     */
    public void reset() {
        clearDragState();
        this.lastSolveResult = null;
        this.currentScene = IkOverlayScene.empty();
    }

    private IkPoseRequest buildRequest(
            final Point2 targetCanvas,
            final RotationChainPreferences preferences,
            final ExecutionMode executionMode,
            final List<ParameterCoordinate> keyformCoordinates) {
        final Optional<Point2> fallbackOffset = activeEffectorId.isPresent() ? Optional.empty() : activeFallbackOffset;
        return new IkPoseRequest(
                activeChainIds,
                targetCanvas,
                activeEffectorId,
                fallbackOffset,
                preferences.effectiveBendPositive(),
                preferences.softness(),
                preferences.stretch(),
                preferences.compress(),
                preferences.mix(),
                executionMode,
                preferences.writeTargetKind(),
                keyformCoordinates,
                TRANSACTION_LABEL_IK_DRAG);
    }

    private void clearDragState() {
        this.dragging = false;
        this.activeChainIds = List.of();
        this.activeEffectorId = Optional.empty();
        this.activeFallbackOffset = Optional.empty();
        this.currentTargetCanvas = null;
    }
}
