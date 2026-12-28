package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import java.util.Objects;

/**
 * Spine 2D / {@code zipzi-2d} 4-DOF skeletal spring-damper physics solver.
 *
 * <p>Simulates 4 degrees of freedom on a bone driven by its kinematic parent motion and external
 * wind/gravity forces:</p>
 * <ul>
 *   <li>Translation X ({@code xInfluence})</li>
 *   <li>Translation Y ({@code yInfluence})</li>
 *   <li>Rotation ({@code rotateInfluence})</li>
 *   <li>Longitudinal Scale/Stretch ({@code scaleXInfluence}) and Shear ({@code shearXInfluence})</li>
 * </ul>
 *
 * <p>Uses fixed-timestep sub-stepping ({@code stepTime = 1 / stepRate}) with frame-rate independent
 * damping and strictly event-driven invocation (zero background timers).</p>
 */
public final class SkeletalPhysicsSolver {

    private static final double EPSILON = 1e-6;
    private static final double MAX_STEP_DELTA_SECONDS = 0.25;
    private static final int MAX_SUBSTEPS = 32;

    private SkeletalPhysicsSolver() {}

    /**
     * Advances and applies one {@link SkeletalPhysicsConfig} onto {@code pose} for the given
     * elapsed time {@code deltaSeconds}.
     *
     * @param config 4-DOF physics configuration
     * @param state persistent constraint state container
     * @param pose active rig pose state (mutated in place and propagated to descendants)
     * @param deltaSeconds non-negative elapsed time in seconds ({@code 0} initializes/snaps state)
     */
    public static void apply(
            final SkeletalPhysicsConfig config,
            final SkeletalPhysicsState state,
            final RigPoseState pose,
            final double deltaSeconds) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(pose, "pose");
        if (!config.enabled() || config.mix() <= 0.0) {
            return;
        }
        final BoneDefinition bone = pose.bone(config.boneId());
        if (bone == null) {
            return;
        }
        final WorldTransform kinematic = pose.worldPose(bone.boneId());
        if (kinematic == null) {
            return;
        }

        final double effectiveLength = Math.max(1.0, bone.length());
        final double originX = kinematic.worldX();
        final double originY = kinematic.worldY();
        final double targetTipX = kinematic.applyX(effectiveLength, 0.0);
        final double targetTipY = kinematic.applyY(effectiveLength, 0.0);

        final SkeletalPhysicsState.ConstraintState cs = state.stateFor(config);
        if (!cs.initialized) {
            cs.reset(originX, originY, targetTipX, targetTipY);
            return;
        }

        final double clampedDt = Math.max(0.0, Math.min(MAX_STEP_DELTA_SECONDS, deltaSeconds));
        final double parentDx = originX - cs.lastOriginX;
        final double parentDy = originY - cs.lastOriginY;
        cs.lastOriginX = originX;
        cs.lastOriginY = originY;

        // Inertial lag: when the parent moves by (parentDx, parentDy), the bone's mass lags behind.
        final double inertia = config.inertia();
        cs.offsetX -= parentDx * inertia;
        cs.offsetY -= parentDy * inertia;

        final double stepTime = 1.0 / config.stepRate();
        cs.remainingTime += clampedDt;
        final double dampingPerStep = Math.pow(config.damping(), 60.0 * stepTime);
        final double externalAx = config.wind() * config.massInverse();
        final double externalAy = config.gravity() * config.massInverse();
        final double k = config.strength();

        int substeps = 0;
        while (cs.remainingTime >= stepTime - 1e-9 && substeps < MAX_SUBSTEPS) {
            cs.remainingTime -= stepTime;
            substeps++;

            // 1. Origin spring-damper (drives X and Y translation DOFs).
            final double ax = -k * cs.offsetX + externalAx;
            final double ay = -k * cs.offsetY + externalAy;
            cs.velX = (cs.velX + ax * stepTime) * dampingPerStep;
            cs.velY = (cs.velY + ay * stepTime) * dampingPerStep;
            cs.offsetX += cs.velX * stepTime;
            cs.offsetY += cs.velY * stepTime;

            // Clamp origin displacement to configured limit for numerical stability.
            if (config.limit() > EPSILON) {
                final double mag = Math.hypot(cs.offsetX, cs.offsetY);
                if (mag > config.limit()) {
                    final double scale = config.limit() / mag;
                    cs.offsetX *= scale;
                    cs.offsetY *= scale;
                }
            }

            // 2. Tip spring-damper (drives Rotation, Longitudinal Scale/Stretch, and Shear DOFs).
            final double tipDispX = cs.tipX - targetTipX;
            final double tipDispY = cs.tipY - targetTipY;
            final double tipAx = -k * tipDispX + externalAx;
            final double tipAy = -k * tipDispY + externalAy;
            cs.tipVelX = (cs.tipVelX + tipAx * stepTime) * dampingPerStep;
            cs.tipVelY = (cs.tipVelY + tipAy * stepTime) * dampingPerStep;
            cs.tipX += cs.tipVelX * stepTime;
            cs.tipY += cs.tipVelY * stepTime;

            if (config.limit() > EPSILON) {
                final double tMag = Math.hypot(cs.tipX - targetTipX, cs.tipY - targetTipY);
                if (tMag > config.limit()) {
                    final double scale = config.limit() / tMag;
                    cs.tipX = targetTipX + (cs.tipX - targetTipX) * scale;
                    cs.tipY = targetTipY + (cs.tipY - targetTipY) * scale;
                }
            }
        }
        if (substeps == MAX_SUBSTEPS) {
            cs.remainingTime = 0.0;
        }

        // Compose 4-DOF output onto the bone's world transform, scaled by config.mix().
        final double mix = config.mix();
        final double newWorldX = originX + cs.offsetX * config.xInfluence() * mix;
        final double newWorldY = originY + cs.offsetY * config.yInfluence() * mix;

        final double kinRotDeg = kinematic.worldRotationXDeg();
        final double kinScaleX = kinematic.worldScaleX();
        final double kinScaleY = kinematic.worldScaleY();
        final double kinShearY = TwoBoneIkSolver.normalizeAngleDeg(kinematic.worldRotationYDeg() - kinRotDeg - 90.0);

        final double simVecX = cs.tipX - originX;
        final double simVecY = cs.tipY - originY;
        final double simDist = Math.hypot(simVecX, simVecY);
        final double kinDist = Math.hypot(targetTipX - originX, targetTipY - originY);

        double deltaRotDeg = 0.0;
        double scaleXMult = 1.0;
        double deltaShearXDeg = 0.0;

        if (simDist > EPSILON && kinDist > EPSILON) {
            final double simAngleDeg = Math.toDegrees(Math.atan2(simVecY, simVecX));
            final double rawDeltaRot = TwoBoneIkSolver.normalizeAngleDeg(simAngleDeg - kinRotDeg);
            deltaRotDeg = rawDeltaRot * config.rotateInfluence() * mix;
            deltaShearXDeg = rawDeltaRot * config.shearXInfluence() * mix;

            // Longitudinal stretch/compression projected along the bone's longitudinal axis.
            final double stretchRatio = (simDist / kinDist) - 1.0;
            scaleXMult = Math.max(0.05, 1.0 + stretchRatio * config.scaleXInfluence() * mix);
        }

        final double finalRotXRad = Math.toRadians(kinRotDeg + deltaRotDeg + deltaShearXDeg);
        final double finalRotYRad = Math.toRadians(kinRotDeg + deltaRotDeg + 90.0 + kinShearY);
        final double finalScaleX = kinScaleX * scaleXMult;

        final WorldTransform updated = new WorldTransform(
                Math.cos(finalRotXRad) * finalScaleX,
                Math.cos(finalRotYRad) * kinScaleY,
                newWorldX,
                Math.sin(finalRotXRad) * finalScaleX,
                Math.sin(finalRotYRad) * kinScaleY,
                newWorldY);
        pose.setWorldAndPropagate(bone.boneId(), updated);
    }
}
