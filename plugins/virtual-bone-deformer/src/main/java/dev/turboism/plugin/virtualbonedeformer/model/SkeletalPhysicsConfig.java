package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Spine 2D / {@code zipzi-2d} 4-DOF skeletal spring-damper physics configuration for a single bone.
 *
 * <p>Controls translation X/Y, rotation, longitudinal scale/stretch ({@code scaleX}), and shear
 * ({@code shearX}) driven by parent inertia, spring strength, damping, wind, and gravity with
 * fixed-timestep evaluation and deterministic timeline reset semantics.</p>
 *
 * @param id unique physics constraint identifier
 * @param name human-readable label
 * @param order deterministic evaluation order
 * @param boneId target bone ID simulated by this physics constraint
 * @param xInfluence translation X influence weight
 * @param yInfluence translation Y influence weight
 * @param rotateInfluence rotation influence weight
 * @param scaleXInfluence longitudinal scale/stretch influence weight
 * @param shearXInfluence shear influence weight
 * @param inertia inertial coupling strength to parent motion (typically {@code [0, 1+]})
 * @param strength spring stiffness restoring toward the kinematic pose ({@code >= 0})
 * @param damping velocity damping factor in {@code [0, 1]} (lower damps faster, higher oscillates longer)
 * @param massInverse inverse mass ({@code > 0}) scaling external forces
 * @param wind horizontal wind force in canvas units/sec^2
 * @param gravity vertical gravity force in canvas units/sec^2 (negative = downward, positive = upward)
 * @param mix overall physics blend factor in {@code [0, 1]}
 * @param limit maximum displacement clamp in canvas units ({@code > 0}, or {@code 0} for unclamped)
 * @param stepRate fixed simulation step rate in Hz (default {@code 60.0})
 * @param enabled whether this physics constraint is active
 */
public record SkeletalPhysicsConfig(
        String id,
        String name,
        int order,
        String boneId,
        double xInfluence,
        double yInfluence,
        double rotateInfluence,
        double scaleXInfluence,
        double shearXInfluence,
        double inertia,
        double strength,
        double damping,
        double massInverse,
        double wind,
        double gravity,
        double mix,
        double limit,
        double stepRate,
        boolean enabled) {

    /** Default Spine 2D fixed simulation step rate (60 Hz). */
    public static final double DEFAULT_STEP_RATE = 60.0;

    /**
     * Validates physics parameters.
     *
     * @param id constraint ID
     * @param name display name
     * @param order evaluation order
     * @param boneId target bone ID
     * @param xInfluence X translation influence
     * @param yInfluence Y translation influence
     * @param rotateInfluence rotation influence
     * @param scaleXInfluence longitudinal scale influence
     * @param shearXInfluence shear influence
     * @param inertia inertia factor
     * @param strength spring stiffness
     * @param damping damping in [0, 1]
     * @param massInverse positive inverse mass
     * @param wind wind force
     * @param gravity gravity force
     * @param mix blend factor in [0, 1]
     * @param limit non-negative displacement clamp
     * @param stepRate positive fixed step rate in Hz
     * @param enabled enabled flag
     */
    public SkeletalPhysicsConfig {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be null or blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
        if (boneId == null || boneId.isBlank()) {
            throw new IllegalArgumentException("boneId must not be null or blank");
        }
        requireFinite(xInfluence, "xInfluence");
        requireFinite(yInfluence, "yInfluence");
        requireFinite(rotateInfluence, "rotateInfluence");
        requireFinite(scaleXInfluence, "scaleXInfluence");
        requireFinite(shearXInfluence, "shearXInfluence");
        requireNonNegative(inertia, "inertia");
        requireNonNegative(strength, "strength");
        if (!Double.isFinite(damping) || damping < 0.0 || damping > 1.0) {
            throw new IllegalArgumentException("damping must be within [0, 1], got " + damping);
        }
        if (!Double.isFinite(massInverse) || massInverse <= 0.0) {
            throw new IllegalArgumentException("massInverse must be positive, got " + massInverse);
        }
        requireFinite(wind, "wind");
        requireFinite(gravity, "gravity");
        if (!Double.isFinite(mix) || mix < 0.0 || mix > 1.0) {
            throw new IllegalArgumentException("mix must be within [0, 1], got " + mix);
        }
        requireNonNegative(limit, "limit");
        if (!Double.isFinite(stepRate) || stepRate <= 0.0) {
            throw new IllegalArgumentException("stepRate must be positive, got " + stepRate);
        }
    }

    /**
     * Creates a default 4-DOF spring physics configuration for a bone (suitable for hair, ribbons,
     * and secondary cloth motion).
     *
     * @param id constraint ID
     * @param name display name
     * @param boneId target bone ID
     * @return default physics configuration
     */
    public static SkeletalPhysicsConfig defaults(final String id, final String name, final String boneId) {
        return new SkeletalPhysicsConfig(
                id,
                name,
                0,
                boneId,
                0.25,
                0.25,
                1.0,
                0.15,
                0.1,
                0.5,
                120.0,
                0.85,
                1.0,
                0.0,
                -9.8,
                1.0,
                200.0,
                DEFAULT_STEP_RATE,
                true);
    }

    /**
     * Returns a copy of this configuration with updated tuning parameters, clamping
     * {@code inertia} and {@code strength} to {@code >= 0} and {@code damping} to {@code [0, 1]}.
     *
     * @param nextInertia inertia factor
     * @param nextStrength spring stiffness
     * @param nextDamping velocity damping in {@code [0, 1]}
     * @param nextGravity vertical gravity force
     * @param nextWind horizontal wind force
     * @return updated physics configuration
     */
    public SkeletalPhysicsConfig withTuning(
            final double nextInertia,
            final double nextStrength,
            final double nextDamping,
            final double nextGravity,
            final double nextWind) {
        return new SkeletalPhysicsConfig(
                id,
                name,
                order,
                boneId,
                xInfluence,
                yInfluence,
                rotateInfluence,
                scaleXInfluence,
                shearXInfluence,
                Math.max(0.0, nextInertia),
                Math.max(0.0, nextStrength),
                Math.max(0.0, Math.min(1.0, nextDamping)),
                massInverse,
                nextWind,
                nextGravity,
                mix,
                limit,
                stepRate,
                enabled);
    }

    /**
     * Returns a copy of this configuration with updated enabled state.
     *
     * @param newEnabled new enabled flag
     * @return updated physics configuration
     */
    public SkeletalPhysicsConfig withEnabled(final boolean newEnabled) {
        return new SkeletalPhysicsConfig(
                id,
                name,
                order,
                boneId,
                xInfluence,
                yInfluence,
                rotateInfluence,
                scaleXInfluence,
                shearXInfluence,
                inertia,
                strength,
                damping,
                massInverse,
                wind,
                gravity,
                mix,
                limit,
                stepRate,
                newEnabled);
    }

    private static void requireFinite(final double value, final String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
    }

    private static void requireNonNegative(final double value, final String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative, got " + value);
        }
    }
}
