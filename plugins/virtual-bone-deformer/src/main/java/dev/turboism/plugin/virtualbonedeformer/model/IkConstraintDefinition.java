package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.Objects;
import java.util.Optional;

/**
 * Spine 2D-style 1-Bone or 2-Bone IK constraint definition.
 *
 * @param id unique constraint identifier within the rig
 * @param name human-readable constraint name
 * @param order deterministic evaluation order (lower values evaluate first)
 * @param parentBoneId first (upper) constrained bone ID
 * @param childBoneId optional second (lower) constrained bone ID; empty for 1-Bone IK
 * @param targetBoneId optional target bone ID whose world origin drives the IK target
 * @param targetX world X target coordinate used when {@code targetBoneId} is empty
 * @param targetY world Y target coordinate used when {@code targetBoneId} is empty
 * @param bendDirection bend sign for 2-Bone IK ({@code +1} counter-clockwise, {@code -1} clockwise)
 * @param mix blend factor in {@code [0, 1]} between FK and IK solution
 * @param softness non-negative Spine softness distance preventing knee/elbow pop near full extension
 * @param compress whether bones compress when the target is closer than {@code |l1 - l2|}
 * @param stretch whether bones stretch when the target is farther than {@code l1 + l2}
 * @param uniform whether scale changes apply uniformly to both X and Y axes
 * @param enabled whether this constraint is active during evaluation
 */
public record IkConstraintDefinition(
        String id,
        String name,
        int order,
        String parentBoneId,
        Optional<String> childBoneId,
        Optional<String> targetBoneId,
        double targetX,
        double targetY,
        int bendDirection,
        double mix,
        double softness,
        boolean compress,
        boolean stretch,
        boolean uniform,
        boolean enabled) {

    /**
     * Validates constraint parameters.
     *
     * @param id constraint ID
     * @param name constraint name
     * @param order evaluation order
     * @param parentBoneId parent bone ID
     * @param childBoneId optional child bone ID
     * @param targetBoneId optional target bone ID
     * @param targetX fallback world target X
     * @param targetY fallback world target Y
     * @param bendDirection +1 or -1
     * @param mix blend factor in [0, 1]
     * @param softness non-negative softness distance
     * @param compress enable compression
     * @param stretch enable stretching
     * @param uniform uniform scaling
     * @param enabled enabled flag
     */
    public IkConstraintDefinition {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be null or blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
        if (parentBoneId == null || parentBoneId.isBlank()) {
            throw new IllegalArgumentException("parentBoneId must not be null or blank");
        }
        childBoneId = Objects.requireNonNull(childBoneId, "childBoneId");
        targetBoneId = Objects.requireNonNull(targetBoneId, "targetBoneId");
        if (!Double.isFinite(targetX) || !Double.isFinite(targetY)) {
            throw new IllegalArgumentException("target coordinates must be finite");
        }
        if (bendDirection != 1 && bendDirection != -1) {
            throw new IllegalArgumentException("bendDirection must be +1 or -1, got " + bendDirection);
        }
        if (!Double.isFinite(mix) || mix < 0.0 || mix > 1.0) {
            throw new IllegalArgumentException("mix must be within [0, 1], got " + mix);
        }
        if (!Double.isFinite(softness) || softness < 0.0) {
            throw new IllegalArgumentException("softness must be finite and non-negative, got " + softness);
        }
    }

    /**
     * Returns a copy with updated world target coordinates.
     *
     * @param newTargetX new target X
     * @param newTargetY new target Y
     * @return updated IK constraint
     */
    public IkConstraintDefinition withTargetPosition(final double newTargetX, final double newTargetY) {
        return new IkConstraintDefinition(
                id,
                name,
                order,
                parentBoneId,
                childBoneId,
                targetBoneId,
                newTargetX,
                newTargetY,
                bendDirection,
                mix,
                softness,
                compress,
                stretch,
                uniform,
                enabled);
    }

    /**
     * Returns a copy with updated enabled state.
     *
     * @param newEnabled new enabled flag
     * @return updated IK constraint
     */
    public IkConstraintDefinition withEnabled(final boolean newEnabled) {
        return new IkConstraintDefinition(
                id,
                name,
                order,
                parentBoneId,
                childBoneId,
                targetBoneId,
                targetX,
                targetY,
                bendDirection,
                mix,
                softness,
                compress,
                stretch,
                uniform,
                newEnabled);
    }
}
