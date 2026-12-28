package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import java.util.Objects;

/**
 * Spine 2D-style Transform constraint solver supporting both world-space and local-space modes,
 * absolute and relative offsets, and independent per-channel mix weights.
 */
public final class TransformConstraintSolver {

    private TransformConstraintSolver() {}

    /**
     * Applies one {@link TransformConstraintDefinition} onto {@code pose} in place.
     *
     * @param constraint transform constraint definition
     * @param pose active rig pose state
     */
    public static void apply(final TransformConstraintDefinition constraint, final RigPoseState pose) {
        Objects.requireNonNull(constraint, "constraint");
        Objects.requireNonNull(pose, "pose");
        if (!constraint.enabled()) {
            return;
        }
        final BoneDefinition targetBone = pose.bone(constraint.targetBoneId());
        if (targetBone == null) {
            return;
        }
        if (constraint.local()) {
            applyLocal(constraint, targetBone, pose);
        } else {
            applyWorld(constraint, targetBone, pose);
        }
    }

    private static void applyLocal(
            final TransformConstraintDefinition constraint, final BoneDefinition targetBone, final RigPoseState pose) {
        final BoneTransform targetLocal = pose.localPose(targetBone.boneId());
        final BoneTransform targetRest = targetBone.restTransform();

        for (final String boneId : constraint.constrainedBoneIds()) {
            final BoneDefinition bone = pose.bone(boneId);
            if (bone == null) {
                continue;
            }
            final BoneTransform cur = pose.localPose(boneId);
            final double newX;
            final double newY;
            final double newRot;
            final double newScaleX;
            final double newScaleY;
            final double newShearY;

            if (constraint.relative()) {
                newX = cur.x() + (targetLocal.x() - targetRest.x() + constraint.offsetX()) * constraint.mixX();
                newY = cur.y() + (targetLocal.y() - targetRest.y() + constraint.offsetY()) * constraint.mixY();
                newRot = cur.rotationDeg()
                        + (targetLocal.rotationDeg() - targetRest.rotationDeg() + constraint.offsetRotationDeg())
                                * constraint.mixRotate();
                newScaleX = cur.scaleX()
                        + (targetLocal.scaleX() - targetRest.scaleX() + constraint.offsetScaleX())
                                * constraint.mixScaleX();
                newScaleY = cur.scaleY()
                        + (targetLocal.scaleY() - targetRest.scaleY() + constraint.offsetScaleY())
                                * constraint.mixScaleY();
                newShearY = cur.shearY()
                        + (targetLocal.shearY() - targetRest.shearY() + constraint.offsetShearY())
                                * constraint.mixShearY();
            } else {
                newX = lerp(cur.x(), targetLocal.x() + constraint.offsetX(), constraint.mixX());
                newY = lerp(cur.y(), targetLocal.y() + constraint.offsetY(), constraint.mixY());
                final double targetRot = targetLocal.rotationDeg() + constraint.offsetRotationDeg();
                newRot = cur.rotationDeg()
                        + TwoBoneIkSolver.normalizeAngleDeg(targetRot - cur.rotationDeg()) * constraint.mixRotate();
                newScaleX =
                        lerp(cur.scaleX(), targetLocal.scaleX() + constraint.offsetScaleX(), constraint.mixScaleX());
                newScaleY =
                        lerp(cur.scaleY(), targetLocal.scaleY() + constraint.offsetScaleY(), constraint.mixScaleY());
                newShearY =
                        lerp(cur.shearY(), targetLocal.shearY() + constraint.offsetShearY(), constraint.mixShearY());
            }

            pose.setLocalAndPropagate(
                    boneId, new BoneTransform(newX, newY, newRot, newScaleX, newScaleY, cur.shearX(), newShearY));
        }
    }

    private static void applyWorld(
            final TransformConstraintDefinition constraint, final BoneDefinition targetBone, final RigPoseState pose) {
        final WorldTransform targetWorld = pose.worldPose(targetBone.boneId());
        final WorldTransform targetRestWorld = pose.restWorld(targetBone.boneId());

        final double targetRot = targetWorld.worldRotationXDeg();
        final double targetScaleX = targetWorld.worldScaleX();
        final double targetScaleY = targetWorld.worldScaleY();
        final double targetShearY =
                TwoBoneIkSolver.normalizeAngleDeg(targetWorld.worldRotationYDeg() - targetRot - 90.0);

        final double targetRestRot = targetRestWorld.worldRotationXDeg();
        final double targetRestScaleX = targetRestWorld.worldScaleX();
        final double targetRestScaleY = targetRestWorld.worldScaleY();
        final double targetRestShearY =
                TwoBoneIkSolver.normalizeAngleDeg(targetRestWorld.worldRotationYDeg() - targetRestRot - 90.0);

        for (final String boneId : constraint.constrainedBoneIds()) {
            final WorldTransform cur = pose.worldPose(boneId);
            if (cur == null) {
                continue;
            }
            final double curRot = cur.worldRotationXDeg();
            final double curScaleX = cur.worldScaleX();
            final double curScaleY = cur.worldScaleY();
            final double curShearY = TwoBoneIkSolver.normalizeAngleDeg(cur.worldRotationYDeg() - curRot - 90.0);

            final double newWorldX;
            final double newWorldY;
            final double newRot;
            final double newScaleX;
            final double newScaleY;
            final double newShearY;

            if (constraint.relative()) {
                final double dx = (targetWorld.worldX() - targetRestWorld.worldX()) + constraint.offsetX();
                final double dy = (targetWorld.worldY() - targetRestWorld.worldY()) + constraint.offsetY();
                newWorldX = cur.worldX() + dx * constraint.mixX();
                newWorldY = cur.worldY() + dy * constraint.mixY();
                final double dRot =
                        TwoBoneIkSolver.normalizeAngleDeg(targetRot - targetRestRot) + constraint.offsetRotationDeg();
                newRot = curRot + dRot * constraint.mixRotate();
                newScaleX = curScaleX
                        + ((targetScaleX - targetRestScaleX) + constraint.offsetScaleX()) * constraint.mixScaleX();
                newScaleY = curScaleY
                        + ((targetScaleY - targetRestScaleY) + constraint.offsetScaleY()) * constraint.mixScaleY();
                newShearY = curShearY
                        + ((targetShearY - targetRestShearY) + constraint.offsetShearY()) * constraint.mixShearY();
            } else {
                final double targetPosX = targetWorld.applyX(constraint.offsetX(), constraint.offsetY());
                final double targetPosY = targetWorld.applyY(constraint.offsetX(), constraint.offsetY());
                newWorldX = lerp(cur.worldX(), targetPosX, constraint.mixX());
                newWorldY = lerp(cur.worldY(), targetPosY, constraint.mixY());
                newRot = curRot
                        + TwoBoneIkSolver.normalizeAngleDeg(targetRot + constraint.offsetRotationDeg() - curRot)
                                * constraint.mixRotate();
                newScaleX = lerp(curScaleX, targetScaleX + constraint.offsetScaleX(), constraint.mixScaleX());
                newScaleY = lerp(curScaleY, targetScaleY + constraint.offsetScaleY(), constraint.mixScaleY());
                newShearY = lerp(curShearY, targetShearY + constraint.offsetShearY(), constraint.mixShearY());
            }

            final double rotXRad = Math.toRadians(newRot);
            final double rotYRad = Math.toRadians(newRot + 90.0 + newShearY);
            final WorldTransform updated = new WorldTransform(
                    Math.cos(rotXRad) * newScaleX,
                    Math.cos(rotYRad) * newScaleY,
                    newWorldX,
                    Math.sin(rotXRad) * newScaleX,
                    Math.sin(rotYRad) * newScaleY,
                    newWorldY);
            pose.setWorldAndPropagate(boneId, updated);
        }
    }

    private static double lerp(final double a, final double b, final double t) {
        return a + (b - a) * t;
    }
}
