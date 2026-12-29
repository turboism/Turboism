package dev.turboism.plugin.rotationchainikfk.overlay;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable canvas overlay scene representing an active 1-bone or 2-bone Rotation Deformer IK
 * chain, its joint pivots, bone segments, reach envelope, and draggable end-effector handle.
 *
 * @param suppressed {@code true} when canvas overlay is suppressed (for example when yielded to Virtual Bone Deformer)
 * @param yieldedBoneDeformerId selected virtual bone deformer ID when suppressed due to yield
 * @param virtualBoneAncestorId nearest virtual bone ancestor ID when a native chain is nested beneath one
 * @param joints ordered joint pivot markers in canvas coordinates
 * @param segments bone segments connecting consecutive joints and the end-effector
 * @param reachEnvelope optional circular reach envelope around the root joint
 * @param ikHandle optional draggable end-effector IK handle
 * @param dragging {@code true} while an active pointer drag is in progress
 * @param activeDragTargetCanvas current canvas drag target coordinate during an active drag
 * @param lastPreviewResult latest dry-run solve result while dragging
 */
public record IkOverlayScene(
        boolean suppressed,
        Optional<DeformerId> yieldedBoneDeformerId,
        Optional<DeformerId> virtualBoneAncestorId,
        List<JointMarker> joints,
        List<BoneSegment> segments,
        Optional<ReachEnvelope> reachEnvelope,
        Optional<IkHandle> ikHandle,
        boolean dragging,
        Optional<Point2> activeDragTargetCanvas,
        Optional<PoseSolveResult> lastPreviewResult) {

    /** Default canvas hit-test radius for the draggable IK handle in pixels. */
    public static final double DEFAULT_HANDLE_HIT_RADIUS_PX = 12.0;

    /**
     * One joint pivot marker rendered on the modeling canvas.
     *
     * @param deformerId rotation deformer ID
     * @param name display name
     * @param canvasPosition evaluated pivot coordinate in canvas space
     * @param locked {@code true} when the node or an ancestor is locked
     * @param root {@code true} for the root joint of the active IK chain
     */
    public record JointMarker(DeformerId deformerId, String name, Point2 canvasPosition, boolean locked, boolean root) {

        /**
         * Creates a validated {@code JointMarker}.
         *
         * @param deformerId rotation deformer ID
         * @param name display name
         * @param canvasPosition evaluated pivot coordinate in canvas space
         * @param locked whether locked
         * @param root whether root joint
         */
        public JointMarker {
            Objects.requireNonNull(deformerId, "deformerId");
            name = Objects.requireNonNull(name, "name");
            Objects.requireNonNull(canvasPosition, "canvasPosition");
        }
    }

    /**
     * One bone segment rendered between consecutive joints or between the last joint and the effector.
     *
     * @param startCanvas segment start point in canvas space
     * @param endCanvas segment end point in canvas space
     * @param lengthCanvas Euclidean length in canvas pixels
     */
    public record BoneSegment(Point2 startCanvas, Point2 endCanvas, double lengthCanvas) {

        /**
         * Creates a validated {@code BoneSegment}.
         *
         * @param startCanvas start point
         * @param endCanvas end point
         * @param lengthCanvas non-negative Euclidean length
         */
        public BoneSegment {
            Objects.requireNonNull(startCanvas, "startCanvas");
            Objects.requireNonNull(endCanvas, "endCanvas");
            if (!Double.isFinite(lengthCanvas) || lengthCanvas < 0.0) {
                throw new IllegalArgumentException("lengthCanvas must be finite and non-negative");
            }
        }
    }

    /**
     * Reachable inner/outer envelope circles centered at the IK root joint.
     *
     * @param rootCanvas root joint coordinate in canvas space
     * @param minRadiusCanvas minimum reachable radius ({@code |L1 - L2|} for 2-bone, {@code L1} for 1-bone)
     * @param maxRadiusCanvas maximum reachable radius ({@code L1 + L2} for 2-bone, {@code L1} for 1-bone)
     */
    public record ReachEnvelope(Point2 rootCanvas, double minRadiusCanvas, double maxRadiusCanvas) {

        /**
         * Creates a validated {@code ReachEnvelope}.
         *
         * @param rootCanvas root joint coordinate
         * @param minRadiusCanvas minimum reachable radius
         * @param maxRadiusCanvas maximum reachable radius
         */
        public ReachEnvelope {
            Objects.requireNonNull(rootCanvas, "rootCanvas");
            if (!Double.isFinite(minRadiusCanvas) || minRadiusCanvas < 0.0) {
                throw new IllegalArgumentException("minRadiusCanvas must be finite and non-negative");
            }
            if (!Double.isFinite(maxRadiusCanvas) || maxRadiusCanvas < minRadiusCanvas) {
                throw new IllegalArgumentException("maxRadiusCanvas must be finite and >= minRadiusCanvas");
            }
        }
    }

    /**
     * Draggable end-effector IK handle on the modeling canvas.
     *
     * @param canvasPosition handle position in canvas space
     * @param hitRadiusPx pointer hit-test radius in canvas pixels
     * @param interactive {@code true} when dragging is permitted
     * @param dragging {@code true} while actively dragged
     */
    public record IkHandle(Point2 canvasPosition, double hitRadiusPx, boolean interactive, boolean dragging) {

        /**
         * Creates a validated {@code IkHandle}.
         *
         * @param canvasPosition handle position
         * @param hitRadiusPx positive hit-test radius
         * @param interactive whether interactive
         * @param dragging whether actively dragged
         */
        public IkHandle {
            Objects.requireNonNull(canvasPosition, "canvasPosition");
            if (!Double.isFinite(hitRadiusPx) || hitRadiusPx <= 0.0) {
                throw new IllegalArgumentException("hitRadiusPx must be finite and positive");
            }
        }

        /**
         * Performs Euclidean hit-testing against {@code pointerCanvas}.
         *
         * @param pointerCanvas pointer coordinate in canvas space
         * @return {@code true} when {@code interactive} and within {@code hitRadiusPx}
         */
        public boolean hitTest(final Point2 pointerCanvas) {
            if (!interactive || pointerCanvas == null) {
                return false;
            }
            final double dx = pointerCanvas.x() - canvasPosition.x();
            final double dy = pointerCanvas.y() - canvasPosition.y();
            return (dx * dx + dy * dy) <= (hitRadiusPx * hitRadiusPx);
        }
    }

    /**
     * Creates a validated {@code IkOverlayScene}.
     *
     * @param suppressed whether suppressed
     * @param yieldedBoneDeformerId yielded virtual bone ID
     * @param virtualBoneAncestorId virtual bone ancestor ID
     * @param joints joint markers
     * @param segments bone segments
     * @param reachEnvelope reach envelope
     * @param ikHandle draggable handle
     * @param dragging active drag flag
     * @param activeDragTargetCanvas active drag target
     * @param lastPreviewResult latest dry-run preview result
     */
    public IkOverlayScene {
        yieldedBoneDeformerId = Objects.requireNonNull(yieldedBoneDeformerId, "yieldedBoneDeformerId");
        virtualBoneAncestorId = Objects.requireNonNull(virtualBoneAncestorId, "virtualBoneAncestorId");
        joints = List.copyOf(Objects.requireNonNull(joints, "joints"));
        segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
        reachEnvelope = Objects.requireNonNull(reachEnvelope, "reachEnvelope");
        ikHandle = Objects.requireNonNull(ikHandle, "ikHandle");
        activeDragTargetCanvas = Objects.requireNonNull(activeDragTargetCanvas, "activeDragTargetCanvas");
        lastPreviewResult = Objects.requireNonNull(lastPreviewResult, "lastPreviewResult");
    }

    /**
     * Returns an empty, non-interactive overlay scene (when no native rotation chain is selected).
     *
     * @return empty scene
     */
    public static IkOverlayScene empty() {
        return new IkOverlayScene(
                false,
                Optional.empty(),
                Optional.empty(),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                false,
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns a suppressed overlay scene yielded to a {@code turboism_bone_deformer_*} deformer.
     *
     * @param boneDeformerId selected virtual bone deformer ID
     * @return suppressed scene
     */
    public static IkOverlayScene suppressed(final DeformerId boneDeformerId) {
        Objects.requireNonNull(boneDeformerId, "boneDeformerId");
        return new IkOverlayScene(
                true,
                Optional.of(boneDeformerId),
                Optional.empty(),
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                false,
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Returns whether this scene has a visible, non-suppressed IK chain.
     *
     * @return {@code true} when not suppressed and at least one joint is present
     */
    public boolean isVisible() {
        return !suppressed && !joints.isEmpty();
    }

    /**
     * Converts this IK overlay scene into a toolkit-neutral SDK {@link CanvasOverlayScene} for
     * event-driven rendering through {@link dev.turboism.sdk.ui.CanvasOverlaySurface}.
     *
     * <p>When suppressed (for example when yielded to Virtual Bone Deformer) or when no chain is
     * visible, returns {@link CanvasOverlayScene#EMPTY}.</p>
     *
     * @return immutable canvas overlay scene
     */
    public CanvasOverlayScene toCanvasOverlayScene() {
        if (!isVisible()) {
            return CanvasOverlayScene.EMPTY;
        }
        final List<CanvasOverlayScene.LineLayer> lineLayers = new ArrayList<>();
        if (!segments.isEmpty()) {
            final List<List<Point2>> bonePolylines = new ArrayList<>(segments.size());
            for (final BoneSegment segment : segments) {
                bonePolylines.add(List.of(segment.startCanvas(), segment.endCanvas()));
            }
            lineLayers.add(
                    new CanvasOverlayScene.LineLayer(bonePolylines, new UiColor(0.24f, 0.78f, 0.96f, 0.95f), 2.2f));
        }
        if (dragging && activeDragTargetCanvas.isPresent() && ikHandle.isPresent()) {
            lineLayers.add(new CanvasOverlayScene.LineLayer(
                    List.of(List.of(ikHandle.get().canvasPosition(), activeDragTargetCanvas.get())),
                    new UiColor(1.0f, 0.76f, 0.03f, 0.90f),
                    1.5f));
        }

        final List<CanvasOverlayScene.CircleLayer> circleLayers = new ArrayList<>();
        if (reachEnvelope.isPresent()) {
            final ReachEnvelope env = reachEnvelope.get();
            if (env.maxRadiusCanvas() > 1e-3) {
                circleLayers.add(new CanvasOverlayScene.CircleLayer(
                        env.rootCanvas(),
                        (float) env.maxRadiusCanvas(),
                        new UiColor(0.45f, 0.85f, 1.0f, 0.45f),
                        1.25f));
            }
            if (env.minRadiusCanvas() > 1e-3 && Math.abs(env.maxRadiusCanvas() - env.minRadiusCanvas()) > 1e-3) {
                circleLayers.add(new CanvasOverlayScene.CircleLayer(
                        env.rootCanvas(), (float) env.minRadiusCanvas(), new UiColor(0.45f, 0.85f, 1.0f, 0.30f), 1.0f));
            }
        }

        final List<CanvasOverlayScene.PointLayer> pointLayers = new ArrayList<>();
        final List<Point2> activeJoints = new ArrayList<>();
        final List<Point2> lockedJoints = new ArrayList<>();
        for (final JointMarker joint : joints) {
            if (joint.locked()) {
                lockedJoints.add(joint.canvasPosition());
            } else {
                activeJoints.add(joint.canvasPosition());
            }
        }
        if (!activeJoints.isEmpty()) {
            pointLayers.add(new CanvasOverlayScene.PointLayer(
                    activeJoints, 7, new UiColor(1.0f, 1.0f, 1.0f, 1.0f), new UiColor(0.05f, 0.54f, 0.85f, 1.0f)));
        }
        if (!lockedJoints.isEmpty()) {
            pointLayers.add(new CanvasOverlayScene.PointLayer(
                    lockedJoints, 7, new UiColor(0.65f, 0.65f, 0.65f, 0.9f), new UiColor(0.35f, 0.35f, 0.35f, 1.0f)));
        }
        if (ikHandle.isPresent()) {
            final IkHandle handle = ikHandle.get();
            final Point2 handlePos = activeDragTargetCanvas.orElse(handle.canvasPosition());
            final UiColor fill =
                    handle.dragging() ? new UiColor(1.0f, 0.84f, 0.0f, 1.0f) : new UiColor(1.0f, 0.44f, 0.13f, 1.0f);
            pointLayers.add(new CanvasOverlayScene.PointLayer(
                    List.of(handlePos), 10, fill, new UiColor(1.0f, 1.0f, 1.0f, 1.0f)));
        }

        return new CanvasOverlayScene(lineLayers, pointLayers, circleLayers);
    }
}
