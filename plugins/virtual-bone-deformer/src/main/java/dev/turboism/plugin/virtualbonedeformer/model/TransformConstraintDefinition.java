package dev.turboism.plugin.virtualbonedeformer.model;

import java.util.List;
import java.util.Objects;

/**
 * Spine 2D-style Transform constraint definition driving one or more constrained bones from a
 * target bone's transform.
 *
 * @param id unique constraint identifier within the rig
 * @param name human-readable constraint name
 * @param order deterministic evaluation order
 * @param targetBoneId source target bone ID
 * @param constrainedBoneIds list of constrained bone IDs
 * @param offsetX translation X offset
 * @param offsetY translation Y offset
 * @param offsetRotationDeg rotation offset in degrees
 * @param offsetScaleX scale X offset
 * @param offsetScaleY scale Y offset
 * @param offsetShearY shear Y offset in degrees
 * @param mixRotate rotation mix in {@code [0, 1]}
 * @param mixX translation X mix in {@code [0, 1]}
 * @param mixY translation Y mix in {@code [0, 1]}
 * @param mixScaleX scale X mix in {@code [0, 1]}
 * @param mixScaleY scale Y mix in {@code [0, 1]}
 * @param mixShearY shear Y mix in {@code [0, 1]}
 * @param local when {@code true}, operates in local bone space rather than world space
 * @param relative when {@code true}, adds target transform deltas onto current bone transform
 * @param enabled whether this constraint is active during evaluation
 */
public record TransformConstraintDefinition(
        String id,
        String name,
        int order,
        String targetBoneId,
        List<String> constrainedBoneIds,
        double offsetX,
        double offsetY,
        double offsetRotationDeg,
        double offsetScaleX,
        double offsetScaleY,
        double offsetShearY,
        double mixRotate,
        double mixX,
        double mixY,
        double mixScaleX,
        double mixScaleY,
        double mixShearY,
        boolean local,
        boolean relative,
        boolean enabled) {

    /**
     * Validates identifiers, offsets, and mix weights.
     *
     * @param id constraint ID
     * @param name constraint name
     * @param order evaluation order
     * @param targetBoneId target bone ID
     * @param constrainedBoneIds constrained bone IDs
     * @param offsetX X offset
     * @param offsetY Y offset
     * @param offsetRotationDeg rotation offset in degrees
     * @param offsetScaleX scale X offset
     * @param offsetScaleY scale Y offset
     * @param offsetShearY shear Y offset in degrees
     * @param mixRotate rotation mix
     * @param mixX translation X mix
     * @param mixY translation Y mix
     * @param mixScaleX scale X mix
     * @param mixScaleY scale Y mix
     * @param mixShearY shear Y mix
     * @param local local-space mode
     * @param relative relative-additive mode
     * @param enabled enabled flag
     */
    public TransformConstraintDefinition {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be null or blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
        if (targetBoneId == null || targetBoneId.isBlank()) {
            throw new IllegalArgumentException("targetBoneId must not be null or blank");
        }
        constrainedBoneIds = List.copyOf(Objects.requireNonNull(constrainedBoneIds, "constrainedBoneIds"));
        if (constrainedBoneIds.isEmpty()) {
            throw new IllegalArgumentException("constrainedBoneIds must not be empty");
        }
        requireFinite(offsetX, "offsetX");
        requireFinite(offsetY, "offsetY");
        requireFinite(offsetRotationDeg, "offsetRotationDeg");
        requireFinite(offsetScaleX, "offsetScaleX");
        requireFinite(offsetScaleY, "offsetScaleY");
        requireFinite(offsetShearY, "offsetShearY");
        requireMix(mixRotate, "mixRotate");
        requireMix(mixX, "mixX");
        requireMix(mixY, "mixY");
        requireMix(mixScaleX, "mixScaleX");
        requireMix(mixScaleY, "mixScaleY");
        requireMix(mixShearY, "mixShearY");
    }

    /**
     * Returns a copy with updated enabled state.
     *
     * @param newEnabled new enabled flag
     * @return updated transform constraint
     */
    public TransformConstraintDefinition withEnabled(final boolean newEnabled) {
        return new TransformConstraintDefinition(
                id,
                name,
                order,
                targetBoneId,
                constrainedBoneIds,
                offsetX,
                offsetY,
                offsetRotationDeg,
                offsetScaleX,
                offsetScaleY,
                offsetShearY,
                mixRotate,
                mixX,
                mixY,
                mixScaleX,
                mixScaleY,
                mixShearY,
                local,
                relative,
                newEnabled);
    }

    private static void requireFinite(final double value, final String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
    }

    private static void requireMix(final double value, final String name) {
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(name + " must be within [0, 1], got " + value);
        }
    }
}
