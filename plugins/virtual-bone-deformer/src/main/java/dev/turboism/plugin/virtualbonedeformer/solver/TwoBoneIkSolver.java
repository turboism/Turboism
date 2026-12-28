package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import java.util.Objects;

/**
 * Analytical Spine 2D 1-Bone and 2-Bone Inverse Kinematics solver supporting bend direction,
 * mix blending, Spine exponential softness, compression, stretching, and uniform scaling.
 */
public final class TwoBoneIkSolver {

    private static final double EPSILON = 1e-6;

    private TwoBoneIkSolver() {}

    /**
     * Applies one {@link IkConstraintDefinition} onto {@code pose} in place.
     *
     * @param constraint IK constraint definition
     * @param pose active rig pose state
     */
    public static void apply(final IkConstraintDefinition constraint, final RigPoseState pose) {
        Objects.requireNonNull(constraint, "constraint");
        Objects.requireNonNull(pose, "pose");
        if (!constraint.enabled() || constraint.mix() <= 0.0) {
            return;
        }
        final BoneDefinition parentBone = pose.bone(constraint.parentBoneId());
        if (parentBone == null) {
            return;
        }
        final double[] target = resolveTargetWorld(constraint, pose);
        if (constraint.childBoneId().isEmpty()) {
            solveOneBone(parentBone, target[0], target[1], constraint, pose);
            return;
        }
        final BoneDefinition childBone = pose.bone(constraint.childBoneId().get());
        if (childBone == null) {
            solveOneBone(parentBone, target[0], target[1], constraint, pose);
            return;
        }
        solveTwoBone(parentBone, childBone, target[0], target[1], constraint, pose);
    }

    private static double[] resolveTargetWorld(final IkConstraintDefinition constraint, final RigPoseState pose) {
        if (constraint.targetBoneId().isPresent()) {
            final WorldTransform targetWorld =
                    pose.worldPose(constraint.targetBoneId().get());
            if (targetWorld != null) {
                return new double[] {targetWorld.worldX(), targetWorld.worldY()};
            }
        }
        return new double[] {constraint.targetX(), constraint.targetY()};
    }

    private static void solveOneBone(
            final BoneDefinition bone,
            final double targetX,
            final double targetY,
            final IkConstraintDefinition constraint,
            final RigPoseState pose) {
        final WorldTransform world = pose.worldPose(bone.boneId());
        final BoneTransform local = pose.localPose(bone.boneId());
        final double dx = targetX - world.worldX();
        final double dy = targetY - world.worldY();
        final double dist = Math.hypot(dx, dy);
        if (dist < EPSILON) {
            return;
        }
        final double desiredWorldAngle = Math.toDegrees(Math.atan2(dy, dx));
        final double currentWorldAngle = world.worldRotationXDeg();
        final double deltaDeg = normalizeAngleDeg(desiredWorldAngle - currentWorldAngle) * constraint.mix();

        double scaleX = local.scaleX();
        double scaleY = local.scaleY();
        final double restLength = bone.length() * Math.max(EPSILON, Math.abs(world.worldScaleX()));
        if (restLength > EPSILON) {
            if ((constraint.stretch() && dist > restLength) || (constraint.compress() && dist < restLength)) {
                final double ratio = 1.0 + ((dist / restLength) - 1.0) * constraint.mix();
                scaleX = local.scaleX() * ratio;
                if (constraint.uniform()) {
                    scaleY = local.scaleY() * ratio;
                }
            }
        }
        pose.setLocalAndPropagate(
                bone.boneId(),
                local.withRotationDeg(local.rotationDeg() + deltaDeg).withScale(scaleX, scaleY));
    }

    private static void solveTwoBone(
            final BoneDefinition parent,
            final BoneDefinition child,
            final double targetX,
            final double targetY,
            final IkConstraintDefinition constraint,
            final RigPoseState pose) {
        final WorldTransform parentWorld = pose.worldPose(parent.boneId());
        final WorldTransform childWorld = pose.worldPose(child.boneId());
        final BoneTransform parentLocal = pose.localPose(parent.boneId());
        final BoneTransform childLocal = pose.localPose(child.boneId());

        // Transform target into parent's parent space (or world space if parent is root).
        final WorldTransform grandParentWorld =
                parent.parentBoneId().map(pose::worldPose).orElse(WorldTransform.IDENTITY);
        final WorldTransform invGrand = grandParentWorld.inverse();

        final double pX = invGrand.applyX(parentWorld.worldX(), parentWorld.worldY());
        final double pY = invGrand.applyY(parentWorld.worldX(), parentWorld.worldY());
        final double cX = invGrand.applyX(childWorld.worldX(), childWorld.worldY());
        final double cY = invGrand.applyY(childWorld.worldX(), childWorld.worldY());
        final double relTargetX = invGrand.applyX(targetX, targetY) - pX;
        final double relTargetY = invGrand.applyY(targetX, targetY) - pY;

        final double l1 = Math.hypot(cX - pX, cY - pY);
        final double childScaleX = Math.max(EPSILON, Math.abs(childLocal.scaleX()));
        final double parentScaleX = Math.max(EPSILON, Math.abs(parentLocal.scaleX()));
        final double l2 = child.length() * childScaleX * parentScaleX;
        if (l1 < EPSILON || l2 < EPSILON) {
            solveOneBone(parent, targetX, targetY, constraint, pose);
            return;
        }

        double dist = Math.hypot(relTargetX, relTargetY);
        final double maxReach = l1 + l2;
        final double minReach = Math.abs(l1 - l2);

        // Apply Spine 2D exponential softness curve near full extension.
        double effectiveDist = dist;
        final double softness = constraint.softness();
        if (softness > EPSILON) {
            final double softStart = Math.max(minReach, maxReach - softness);
            if (dist > softStart) {
                final double over = dist - softStart;
                effectiveDist = softStart + softness * (1.0 - Math.exp(-over / softness));
            }
        }

        // Compute optional stretch/compress scale factor on parent (and uniform Y if configured).
        double scaleFactor = 1.0;
        if (constraint.stretch() && dist > maxReach) {
            scaleFactor = 1.0 + ((dist / maxReach) - 1.0) * constraint.mix();
        } else if (constraint.compress() && dist < minReach && dist > EPSILON) {
            scaleFactor = 1.0 + ((dist / minReach) - 1.0) * constraint.mix();
        }

        final double clampedDist = Math.max(minReach + EPSILON, Math.min(maxReach - EPSILON, effectiveDist));
        final double targetAngle = Math.atan2(relTargetY, relTargetX);

        // Law of cosines for upper (a1) and lower (a2) bend angles.
        final double cosA1 =
                clamp((l1 * l1 + clampedDist * clampedDist - l2 * l2) / (2.0 * l1 * clampedDist), -1.0, 1.0);
        final double cosA2 = clamp((l1 * l1 + l2 * l2 - clampedDist * clampedDist) / (2.0 * l1 * l2), -1.0, 1.0);

        final int bend = constraint.bendDirection();
        final double desiredParentRad = targetAngle - bend * Math.acos(cosA1);
        final double desiredChildLocalRad = bend * (Math.PI - Math.acos(cosA2));

        final double currentParentRad = Math.atan2(cY - pY, cX - pX);
        final double parentDeltaDeg =
                normalizeAngleDeg(Math.toDegrees(desiredParentRad - currentParentRad)) * constraint.mix();
        final double childDeltaDeg =
                normalizeAngleDeg(Math.toDegrees(desiredChildLocalRad) - childLocal.rotationDeg()) * constraint.mix();

        final BoneTransform updatedParent = new BoneTransform(
                parentLocal.x(),
                parentLocal.y(),
                parentLocal.rotationDeg() + parentDeltaDeg,
                parentLocal.scaleX() * scaleFactor,
                constraint.uniform() ? parentLocal.scaleY() * scaleFactor : parentLocal.scaleY(),
                parentLocal.shearX(),
                parentLocal.shearY());
        pose.setLocalAndPropagate(parent.boneId(), updatedParent);

        final BoneTransform updatedChild = new BoneTransform(
                childLocal.x(),
                childLocal.y(),
                childLocal.rotationDeg() + childDeltaDeg,
                childLocal.scaleX(),
                childLocal.scaleY(),
                childLocal.shearX(),
                childLocal.shearY());
        pose.setLocalAndPropagate(child.boneId(), updatedChild);
    }

    /**
     * Normalizes an angle in degrees to {@code (-180, 180]}.
     *
     * @param deg input angle in degrees
     * @return shortest-arc angle in degrees
     */
    static double normalizeAngleDeg(final double deg) {
        double a = deg % 360.0;
        if (a > 180.0) {
            a -= 360.0;
        } else if (a <= -180.0) {
            a += 360.0;
        }
        return a;
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }
}
