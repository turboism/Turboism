package dev.turboism.plugin.virtualbonedeformer.model;

/**
 * Immutable Spine 2D-style local bone transform consisting of translation, rotation (degrees),
 * scale, and shear components.
 *
 * @param x local translation along the parent X axis
 * @param y local translation along the parent Y axis
 * @param rotationDeg local rotation in degrees (counter-clockwise positive)
 * @param scaleX local scale along the bone's longitudinal X axis
 * @param scaleY local scale along the bone's perpendicular Y axis
 * @param shearX local X shear angle in degrees
 * @param shearY local Y shear angle in degrees
 */
public record BoneTransform(
        double x, double y, double rotationDeg, double scaleX, double scaleY, double shearX, double shearY) {

    /** Identity local transform with zero translation/rotation/shear and unit scale. */
    public static final BoneTransform IDENTITY = new BoneTransform(0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0);

    /** Zero delta transform used for additive pose overlays. */
    public static final BoneTransform ZERO_DELTA = new BoneTransform(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);

    /**
     * Validates that all transform components are finite numbers.
     *
     * @param x local translation along X
     * @param y local translation along Y
     * @param rotationDeg local rotation in degrees
     * @param scaleX local scale along X
     * @param scaleY local scale along Y
     * @param shearX local X shear in degrees
     * @param shearY local Y shear in degrees
     */
    public BoneTransform {
        requireFinite(x, "x");
        requireFinite(y, "y");
        requireFinite(rotationDeg, "rotationDeg");
        requireFinite(scaleX, "scaleX");
        requireFinite(scaleY, "scaleY");
        requireFinite(shearX, "shearX");
        requireFinite(shearY, "shearY");
    }

    /**
     * Composes a rest transform with a pose transform (additive translation/rotation/shear and
     * multiplicative scale, so {@link #IDENTITY} leaves the rest transform unchanged).
     *
     * @param pose pose transform to apply on top of rest
     * @return combined local transform
     */
    public BoneTransform composePose(final BoneTransform pose) {
        return new BoneTransform(
                x + pose.x,
                y + pose.y,
                rotationDeg + pose.rotationDeg,
                scaleX * pose.scaleX,
                scaleY * pose.scaleY,
                shearX + pose.shearX,
                shearY + pose.shearY);
    }

    /**
     * Composes a rest transform with an additive pose delta (additive translation/rotation/shear and
     * additive scale delta where delta scale {@code 0} keeps rest scale).
     *
     * @param delta additive pose offset
     * @return combined local transform
     */
    public BoneTransform plusDelta(final BoneTransform delta) {
        return new BoneTransform(
                x + delta.x,
                y + delta.y,
                rotationDeg + delta.rotationDeg,
                scaleX + delta.scaleX,
                scaleY + delta.scaleY,
                shearX + delta.shearX,
                shearY + delta.shearY);
    }

    /**
     * Returns a copy with an updated translation.
     *
     * @param newX new X coordinate
     * @param newY new Y coordinate
     * @return updated transform
     */
    public BoneTransform withTranslation(final double newX, final double newY) {
        return new BoneTransform(newX, newY, rotationDeg, scaleX, scaleY, shearX, shearY);
    }

    /**
     * Returns a copy with an updated rotation angle in degrees.
     *
     * @param newRotationDeg new rotation in degrees
     * @return updated transform
     */
    public BoneTransform withRotationDeg(final double newRotationDeg) {
        return new BoneTransform(x, y, newRotationDeg, scaleX, scaleY, shearX, shearY);
    }

    /**
     * Returns a copy with updated scale components.
     *
     * @param newScaleX new X scale
     * @param newScaleY new Y scale
     * @return updated transform
     */
    public BoneTransform withScale(final double newScaleX, final double newScaleY) {
        return new BoneTransform(x, y, rotationDeg, newScaleX, newScaleY, shearX, shearY);
    }

    private static void requireFinite(final double value, final String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
    }
}
