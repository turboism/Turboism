package dev.turboism.plugin.rotationchainikfk.overlay;

import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState.ChainNodeSnapshot;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene.BoneSegment;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene.IkHandle;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene.JointMarker;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene.ReachEnvelope;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.SolvedNodePose;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure stateless builder that constructs immutable {@link IkOverlayScene} instances from the
 * discovered chain state, active {@link CubismModel}, and optional dry-run {@link PoseSolveResult}.
 */
public final class IkOverlaySceneBuilder {

    private static final Point2 LOCAL_ORIGIN = new Point2(0.0f, 0.0f);

    private IkOverlaySceneBuilder() {}

    /**
     * Builds the resting overlay scene for {@code chainState} against {@code model}.
     *
     * @param model active Cubism model (may be {@code null})
     * @param chainState current discovered chain state
     * @return immutable overlay scene
     */
    public static IkOverlayScene build(final CubismModel model, final DiscoveredChainState chainState) {
        return build(model, chainState, false, Optional.empty(), Optional.empty());
    }

    /**
     * Builds an overlay scene incorporating optional live dry-run drag preview telemetry.
     *
     * @param model active Cubism model (may be {@code null})
     * @param chainState current discovered chain state
     * @param dragging whether a pointer drag is currently active
     * @param dragTargetCanvas current pointer drag target in canvas space
     * @param previewResult optional latest dry-run {@link PoseSolveResult}
     * @return immutable overlay scene
     */
    public static IkOverlayScene build(
            final CubismModel model,
            final DiscoveredChainState chainState,
            final boolean dragging,
            final Optional<Point2> dragTargetCanvas,
            final Optional<PoseSolveResult> previewResult) {
        Objects.requireNonNull(chainState, "chainState");
        Objects.requireNonNull(dragTargetCanvas, "dragTargetCanvas");
        Objects.requireNonNull(previewResult, "previewResult");

        if (chainState.mode() == DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE) {
            return IkOverlayScene.suppressed(chainState.yieldedBoneDeformerId().orElseThrow());
        }
        if (chainState.mode() != DiscoveredChainState.Mode.ACTIVE_CHAIN
                || chainState.ikChainIds().isEmpty()) {
            return IkOverlayScene.empty();
        }

        final Map<DeformerId, ChainNodeSnapshot> snapshotsById = new HashMap<>();
        for (final ChainNodeSnapshot snapshot : chainState.fkNodes()) {
            snapshotsById.put(snapshot.deformerId(), snapshot);
        }

        final Map<DeformerId, Point2> solvedPivotsById = new HashMap<>();
        if (previewResult.isPresent()) {
            for (final SolvedNodePose solved : previewResult.get().nodes()) {
                solvedPivotsById.put(solved.deformerId(), solved.worldPivot());
            }
        }

        final List<JointMarker> joints = new ArrayList<>();
        final List<DeformerId> ikIds = chainState.ikChainIds();
        for (int i = 0; i < ikIds.size(); i++) {
            final DeformerId id = ikIds.get(i);
            final ChainNodeSnapshot snapshot = snapshotsById.get(id);
            final Point2 pivot = resolveJointCanvasPosition(model, id, snapshot, solvedPivotsById);
            final String name = snapshot != null ? snapshot.name() : id.value();
            final boolean locked = snapshot != null && snapshot.locked();
            joints.add(new JointMarker(id, name, pivot, locked, i == 0));
        }

        final Optional<Point2> effectorCanvas =
                resolveEffectorCanvasPosition(model, chainState, previewResult, snapshotsById, joints);
        final List<BoneSegment> segments = new ArrayList<>();
        for (int i = 0; i < joints.size() - 1; i++) {
            final Point2 start = joints.get(i).canvasPosition();
            final Point2 end = joints.get(i + 1).canvasPosition();
            segments.add(new BoneSegment(start, end, distance(start, end)));
        }
        if (effectorCanvas.isPresent() && !joints.isEmpty()) {
            final Point2 lastJoint = joints.get(joints.size() - 1).canvasPosition();
            final Point2 tip = effectorCanvas.get();
            segments.add(new BoneSegment(lastJoint, tip, distance(lastJoint, tip)));
        }

        final Optional<ReachEnvelope> envelope = computeReachEnvelope(joints, segments);
        final Optional<IkHandle> handle = effectorCanvas.map(pos ->
                new IkHandle(pos, IkOverlayScene.DEFAULT_HANDLE_HIT_RADIUS_PX, chainState.canDragIk(), dragging));

        return new IkOverlayScene(
                false,
                Optional.empty(),
                chainState.virtualBoneAncestorId(),
                joints,
                segments,
                envelope,
                handle,
                dragging,
                dragTargetCanvas,
                previewResult);
    }

    private static Point2 resolveJointCanvasPosition(
            final CubismModel model,
            final DeformerId id,
            final ChainNodeSnapshot snapshot,
            final Map<DeformerId, Point2> solvedPivotsById) {
        final Point2 solved = solvedPivotsById.get(id);
        if (solved != null) {
            return solved;
        }
        if (snapshot != null) {
            return snapshot.worldPivot();
        }
        if (model != null) {
            final Optional<Deformer> deformer = findDeformer(model, id);
            if (deformer.isPresent()) {
                return deformer.get().transformLocalToCanvas(LOCAL_ORIGIN);
            }
        }
        return LOCAL_ORIGIN;
    }

    private static Optional<Point2> resolveEffectorCanvasPosition(
            final CubismModel model,
            final DiscoveredChainState chainState,
            final Optional<PoseSolveResult> previewResult,
            final Map<DeformerId, ChainNodeSnapshot> snapshotsById,
            final List<JointMarker> joints) {
        if (previewResult.isPresent()
                && previewResult.get().solvedEffectorCanvas().isPresent()) {
            return previewResult.get().solvedEffectorCanvas();
        }
        if (chainState.effectorDeformerId().isPresent()) {
            final DeformerId effectorId = chainState.effectorDeformerId().get();
            final ChainNodeSnapshot effectorSnapshot = snapshotsById.get(effectorId);
            if (effectorSnapshot != null) {
                return Optional.of(effectorSnapshot.worldPivot());
            }
            if (model != null) {
                final Optional<Deformer> effector = findDeformer(model, effectorId);
                if (effector.isPresent()) {
                    return Optional.of(effector.get().transformLocalToCanvas(LOCAL_ORIGIN));
                }
            }
        }
        if (model != null
                && !chainState.ikChainIds().isEmpty()
                && chainState.fallbackEffectorLocalOffset().isPresent()) {
            final DeformerId lastId =
                    chainState.ikChainIds().get(chainState.ikChainIds().size() - 1);
            final Optional<Deformer> lastDeformer = findDeformer(model, lastId);
            if (lastDeformer.isPresent()) {
                return Optional.of(lastDeformer
                        .get()
                        .transformLocalToCanvas(
                                chainState.fallbackEffectorLocalOffset().get()));
            }
        }
        if (!joints.isEmpty()) {
            return Optional.of(joints.get(joints.size() - 1).canvasPosition());
        }
        return Optional.empty();
    }

    private static Optional<Deformer> findDeformer(final CubismModel model, final DeformerId id) {
        try {
            return Optional.of(model.deformers().find(id));
        } catch (final RuntimeException missing) {
            return Optional.empty();
        }
    }

    private static Optional<ReachEnvelope> computeReachEnvelope(
            final List<JointMarker> joints, final List<BoneSegment> segments) {
        if (joints.isEmpty() || segments.isEmpty()) {
            return Optional.empty();
        }
        final Point2 root = joints.get(0).canvasPosition();
        if (segments.size() == 1) {
            final double l1 = segments.get(0).lengthCanvas();
            return Optional.of(new ReachEnvelope(root, l1, l1));
        }
        final double l1 = segments.get(0).lengthCanvas();
        final double l2 = segments.get(1).lengthCanvas();
        final double minRadius = Math.abs(l1 - l2);
        final double maxRadius = l1 + l2;
        return Optional.of(new ReachEnvelope(root, minRadius, maxRadius));
    }

    private static double distance(final Point2 a, final Point2 b) {
        final double dx = b.x() - a.x();
        final double dy = b.y() - a.y();
        return Math.hypot(dx, dy);
    }
}
