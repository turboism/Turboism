package dev.turboism.plugin.virtualbonedeformer.overlay;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure event-driven hit-testing and interactive drag controller for canvas bone, joint, and IK
 * target manipulation handles.
 */
public final class BoneOverlayInteractionController {

    private BoneOverlayInteractionController() {}

    /**
     * Hit-tests canvas pointer coordinates against all handles in {@code scene}, prioritizing IK
     * targets, then rotate tips, then joint translation handles.
     *
     * @param scene current canvas overlay scene
     * @param canvasX pointer X in canvas space
     * @param canvasY pointer Y in canvas space
     * @return closest matching handle within its hit radius, or empty
     */
    public static Optional<BoneOverlayScene.ManipulationHandle> hitTest(
            final BoneOverlayScene scene, final double canvasX, final double canvasY) {
        Objects.requireNonNull(scene, "scene");
        BoneOverlayScene.ManipulationHandle best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (final BoneOverlayScene.ManipulationHandle handle : scene.handles()) {
            final double dist = Math.hypot(
                    canvasX - handle.position().x(), canvasY - handle.position().y());
            if (dist <= handle.hitRadius()) {
                final double priorityBias =
                        switch (handle.kind()) {
                            case IK_TARGET -> 0.0;
                            case ROTATE_TIP -> 0.25;
                            case TRANSLATE_JOINT -> 0.5;
                        };
                final double score = dist + priorityBias;
                if (score < bestScore) {
                    bestScore = score;
                    best = handle;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Applies an interactive pointer drag on {@code handle} to {@code rig}, returning an updated
     * immutable {@link VirtualBoneRig}.
     *
     * @param rig current rig
     * @param pose current evaluated pose state
     * @param handle dragged manipulation handle
     * @param newCanvasX pointer X in canvas space
     * @param newCanvasY pointer Y in canvas space
     * @return updated rig reflecting the interactive drag
     */
    public static VirtualBoneRig applyHandleDrag(
            final VirtualBoneRig rig,
            final RigPoseState pose,
            final BoneOverlayScene.ManipulationHandle handle,
            final double newCanvasX,
            final double newCanvasY) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(pose, "pose");
        Objects.requireNonNull(handle, "handle");

        return switch (handle.kind()) {
            case IK_TARGET -> dragIkTarget(rig, handle.targetId(), newCanvasX, newCanvasY);
            case TRANSLATE_JOINT -> dragBoneJoint(rig, pose, handle.targetId(), newCanvasX, newCanvasY);
            case ROTATE_TIP -> dragBoneRotation(rig, pose, handle.targetId(), newCanvasX, newCanvasY);
        };
    }

    private static VirtualBoneRig dragIkTarget(
            final VirtualBoneRig rig, final String constraintId, final double x, final double y) {
        final List<IkConstraintDefinition> updated =
                new ArrayList<>(rig.ikConstraints().size());
        for (final IkConstraintDefinition ik : rig.ikConstraints()) {
            if (ik.id().equals(constraintId)) {
                updated.add(ik.withTargetPosition(x, y));
            } else {
                updated.add(ik);
            }
        }
        return rig.withIkConstraints(updated);
    }

    private static VirtualBoneRig dragBoneJoint(
            final VirtualBoneRig rig,
            final RigPoseState pose,
            final String boneId,
            final double canvasX,
            final double canvasY) {
        final List<BoneDefinition> updated = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition bone : rig.bones()) {
            if (!bone.boneId().equals(boneId) || bone.locked()) {
                updated.add(bone);
                continue;
            }
            final WorldTransform parentWorld =
                    bone.parentBoneId().map(pose::worldPose).orElse(WorldTransform.IDENTITY);
            final WorldTransform invParent = parentWorld.inverse();
            final double localX = invParent.applyX(canvasX, canvasY);
            final double localY = invParent.applyY(canvasX, canvasY);
            final BoneTransform newPose = bone.poseTransform()
                    .withTranslation(
                            localX - bone.restTransform().x(),
                            localY - bone.restTransform().y());
            updated.add(bone.withPoseTransform(newPose));
        }
        return rig.withBones(updated);
    }

    private static VirtualBoneRig dragBoneRotation(
            final VirtualBoneRig rig,
            final RigPoseState pose,
            final String boneId,
            final double canvasX,
            final double canvasY) {
        final List<BoneDefinition> updated = new ArrayList<>(rig.bones().size());
        for (final BoneDefinition bone : rig.bones()) {
            if (!bone.boneId().equals(boneId) || bone.locked()) {
                updated.add(bone);
                continue;
            }
            final WorldTransform world = pose.worldPose(boneId);
            final double desiredWorldDeg =
                    Math.toDegrees(Math.atan2(canvasY - world.worldY(), canvasX - world.worldX()));
            final double parentWorldDeg = bone.parentBoneId()
                    .map(pose::worldPose)
                    .map(WorldTransform::worldRotationXDeg)
                    .orElse(0.0);
            final double desiredLocalDeg = desiredWorldDeg - parentWorldDeg;
            final double newPoseRot = desiredLocalDeg - bone.restTransform().rotationDeg();
            updated.add(bone.withPoseTransform(bone.poseTransform().withRotationDeg(newPoseRot)));
        }
        return rig.withBones(updated);
    }
}
