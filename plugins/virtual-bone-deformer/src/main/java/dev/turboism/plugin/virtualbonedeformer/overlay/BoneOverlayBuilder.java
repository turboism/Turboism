package dev.turboism.plugin.virtualbonedeformer.overlay;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds canvas-space {@link BoneOverlayScene} geometry (Spine-style tapered bone shapes, joint
 * pivots, IK target markers, constraint links, and hit-testable manipulation handles) from
 * evaluated {@link RigPoseState} snapshots.
 */
public final class BoneOverlayBuilder {

    private static final double DEFAULT_HANDLE_HIT_RADIUS = 12.0;
    private static final double BONE_WIDTH_RATIO = 0.14;
    private static final double MIN_BONE_HALF_WIDTH = 4.0;
    private static final double MAX_BONE_HALF_WIDTH = 16.0;
    private static final double BONE_SHOULDER_FRACTION = 0.2;

    private BoneOverlayBuilder() {}

    /**
     * Builds an immutable {@link BoneOverlayScene} for one evaluated rig.
     *
     * @param rig virtual bone rig
     * @param pose evaluated pose state
     * @param selectedBoneIds currently selected bone IDs
     * @return immutable canvas overlay scene
     */
    public static BoneOverlayScene build(
            final VirtualBoneRig rig, final RigPoseState pose, final Set<String> selectedBoneIds) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(pose, "pose");
        final Set<String> selected = selectedBoneIds == null ? Set.of() : selectedBoneIds;

        final List<BoneOverlayScene.BoneShape> shapes = new ArrayList<>();
        final List<BoneOverlayScene.IkTargetMarker> ikMarkers = new ArrayList<>();
        final List<BoneOverlayScene.ConstraintLink> links = new ArrayList<>();
        final List<BoneOverlayScene.ManipulationHandle> handles = new ArrayList<>();

        for (final BoneDefinition bone : pose.orderedBones()) {
            if (!bone.visible()) {
                continue;
            }
            final WorldTransform world = pose.worldPose(bone.boneId());
            final Point2 origin = new Point2((float) world.worldX(), (float) world.worldY());
            final double visualLen = Math.max(12.0, bone.length());
            final Point2 tip = world.tipPosition(visualLen);
            final List<Point2> outline = buildTaperedBonePolygon(origin, tip);
            final boolean isSelected = selected.contains(bone.boneId());

            shapes.add(new BoneOverlayScene.BoneShape(
                    rig.rigId(),
                    bone.boneId(),
                    origin,
                    tip,
                    outline,
                    isSelected,
                    bone.locked(),
                    bone.backingDeformerId()));

            if (!bone.locked()) {
                handles.add(new BoneOverlayScene.ManipulationHandle(
                        rig.rigId(),
                        bone.boneId(),
                        BoneOverlayScene.HandleKind.TRANSLATE_JOINT,
                        origin,
                        DEFAULT_HANDLE_HIT_RADIUS));
                handles.add(new BoneOverlayScene.ManipulationHandle(
                        rig.rigId(),
                        bone.boneId(),
                        BoneOverlayScene.HandleKind.ROTATE_TIP,
                        tip,
                        DEFAULT_HANDLE_HIT_RADIUS));
            }
        }

        for (final IkConstraintDefinition ik : rig.ikConstraints()) {
            final Point2 targetPos;
            if (ik.targetBoneId().isPresent()
                    && pose.worldPose(ik.targetBoneId().get()) != null) {
                final WorldTransform tw = pose.worldPose(ik.targetBoneId().get());
                targetPos = new Point2((float) tw.worldX(), (float) tw.worldY());
            } else {
                targetPos = new Point2((float) ik.targetX(), (float) ik.targetY());
            }
            ikMarkers.add(new BoneOverlayScene.IkTargetMarker(rig.rigId(), ik.id(), targetPos, ik.enabled()));
            handles.add(new BoneOverlayScene.ManipulationHandle(
                    rig.rigId(),
                    ik.id(),
                    BoneOverlayScene.HandleKind.IK_TARGET,
                    targetPos,
                    DEFAULT_HANDLE_HIT_RADIUS * 1.25));

            final String tipBoneId = ik.childBoneId().orElse(ik.parentBoneId());
            final BoneDefinition tipBone = pose.bone(tipBoneId);
            final WorldTransform tipWorld = pose.worldPose(tipBoneId);
            if (tipBone != null && tipWorld != null) {
                links.add(new BoneOverlayScene.ConstraintLink(tipWorld.tipPosition(tipBone.length()), targetPos, "IK"));
            }
        }

        for (final TransformConstraintDefinition tc : rig.transformConstraints()) {
            final WorldTransform targetWorld = pose.worldPose(tc.targetBoneId());
            if (targetWorld == null) {
                continue;
            }
            final Point2 targetPt = new Point2((float) targetWorld.worldX(), (float) targetWorld.worldY());
            for (final String constrainedId : tc.constrainedBoneIds()) {
                final WorldTransform cw = pose.worldPose(constrainedId);
                if (cw != null) {
                    links.add(new BoneOverlayScene.ConstraintLink(
                            new Point2((float) cw.worldX(), (float) cw.worldY()), targetPt, "TRANSFORM"));
                }
            }
        }

        return new BoneOverlayScene(shapes, ikMarkers, links, handles);
    }

    private static List<Point2> buildTaperedBonePolygon(final Point2 origin, final Point2 tip) {
        final double dx = tip.x() - origin.x();
        final double dy = tip.y() - origin.y();
        final double len = Math.hypot(dx, dy);
        if (len < 1e-4) {
            return List.of(origin, tip);
        }
        final double ux = dx / len;
        final double uy = dy / len;
        final double px = -uy;
        final double py = ux;
        final double halfW = Math.max(MIN_BONE_HALF_WIDTH, Math.min(MAX_BONE_HALF_WIDTH, len * BONE_WIDTH_RATIO));
        final double sx = origin.x() + dx * BONE_SHOULDER_FRACTION;
        final double sy = origin.y() + dy * BONE_SHOULDER_FRACTION;

        final Point2 left = new Point2((float) (sx + px * halfW), (float) (sy + py * halfW));
        final Point2 right = new Point2((float) (sx - px * halfW), (float) (sy - py * halfW));
        return List.of(origin, left, tip, right, origin);
    }
}
