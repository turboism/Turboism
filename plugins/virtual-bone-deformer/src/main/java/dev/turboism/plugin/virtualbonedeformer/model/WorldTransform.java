package dev.turboism.plugin.virtualbonedeformer.model;

import dev.turboism.sdk.cubism.model.Point2;

/**
 * Immutable 2D affine world-space transform matrix:
 *
 * <pre>
 * | a  b  worldX |
 * | c  d  worldY |
 * | 0  0    1    |
 * </pre>
 *
 * @param a matrix entry (0, 0) — world X axis X component
 * @param b matrix entry (0, 1) — world Y axis X component
 * @param worldX world translation X
 * @param c matrix entry (1, 0) — world X axis Y component
 * @param d matrix entry (1, 1) — world Y axis Y component
 * @param worldY world translation Y
 */
public record WorldTransform(double a, double b, double worldX, double c, double d, double worldY) {

    /** Identity world transform. */
    public static final WorldTransform IDENTITY = new WorldTransform(1.0, 0.0, 0.0, 0.0, 1.0, 0.0);

    private static final double DETERMINANT_EPSILON = 1e-12;

    /**
     * Validates that all matrix entries are finite.
     *
     * @param a matrix entry (0, 0)
     * @param b matrix entry (0, 1)
     * @param worldX world translation X
     * @param c matrix entry (1, 0)
     * @param d matrix entry (1, 1)
     * @param worldY world translation Y
     */
    public WorldTransform {
        requireFinite(a, "a");
        requireFinite(b, "b");
        requireFinite(worldX, "worldX");
        requireFinite(c, "c");
        requireFinite(d, "d");
        requireFinite(worldY, "worldY");
    }

    /**
     * Builds a world transform directly from a root {@link BoneTransform}.
     *
     * @param local local transform
     * @return corresponding world transform
     */
    public static WorldTransform fromLocal(final BoneTransform local) {
        final double rotXRad = Math.toRadians(local.rotationDeg() + local.shearX());
        final double rotYRad = Math.toRadians(local.rotationDeg() + 90.0 + local.shearY());
        final double a = Math.cos(rotXRad) * local.scaleX();
        final double c = Math.sin(rotXRad) * local.scaleX();
        final double b = Math.cos(rotYRad) * local.scaleY();
        final double d = Math.sin(rotYRad) * local.scaleY();
        return new WorldTransform(a, b, local.x(), c, d, local.y());
    }

    /**
     * Transforms a 2D point by this affine matrix.
     *
     * @param x point X coordinate
     * @param y point Y coordinate
     * @return transformed point
     */
    public Point2 apply(final double x, final double y) {
        return new Point2((float) (a * x + b * y + worldX), (float) (c * x + d * y + worldY));
    }

    /**
     * Transforms a {@link Point2} by this affine matrix.
     *
     * @param point input point
     * @return transformed point
     */
    public Point2 apply(final Point2 point) {
        return apply(point.x(), point.y());
    }

    /**
     * Transforms a 2D point X coordinate without allocating a {@link Point2}.
     *
     * @param x point X coordinate
     * @param y point Y coordinate
     * @return transformed X coordinate
     */
    public double applyX(final double x, final double y) {
        return a * x + b * y + worldX;
    }

    /**
     * Transforms a 2D point Y coordinate without allocating a {@link Point2}.
     *
     * @param x point X coordinate
     * @param y point Y coordinate
     * @return transformed Y coordinate
     */
    public double applyY(final double x, final double y) {
        return c * x + d * y + worldY;
    }

    /**
     * Computes the world-space tip position of a bone with the given local length along +X.
     *
     * @param length bone length
     * @return world tip position
     */
    public Point2 tipPosition(final double length) {
        return apply(length, 0.0);
    }

    /**
     * Computes the affine matrix product {@code this * other}.
     *
     * @param other right-hand operand
     * @return composed world transform
     */
    public WorldTransform multiply(final WorldTransform other) {
        return new WorldTransform(
                a * other.a + b * other.c,
                a * other.b + b * other.d,
                a * other.worldX + b * other.worldY + worldX,
                c * other.a + d * other.c,
                c * other.b + d * other.d,
                c * other.worldX + d * other.worldY + worldY);
    }

    /**
     * Computes the determinant {@code a * d - b * c} of the linear 2x2 submatrix.
     *
     * @return matrix determinant
     */
    public double determinant() {
        return a * d - b * c;
    }

    /**
     * Computes the inverse of this affine matrix. Falls back to pure translation inverse if the
     * 2x2 linear part is near-singular.
     *
     * @return inverse world transform
     */
    public WorldTransform inverse() {
        final double det = determinant();
        if (Math.abs(det) < DETERMINANT_EPSILON) {
            return new WorldTransform(1.0, 0.0, -worldX, 0.0, 1.0, -worldY);
        }
        final double invDet = 1.0 / det;
        final double ia = d * invDet;
        final double ib = -b * invDet;
        final double ic = -c * invDet;
        final double id = a * invDet;
        final double itx = -(ia * worldX + ib * worldY);
        final double ity = -(ic * worldX + id * worldY);
        return new WorldTransform(ia, ib, itx, ic, id, ity);
    }

    /**
     * Returns the world rotation angle of the bone's +X axis in degrees.
     *
     * @return world X-axis rotation in degrees
     */
    public double worldRotationXDeg() {
        return Math.toDegrees(Math.atan2(c, a));
    }

    /**
     * Returns the world rotation angle of the bone's +Y axis in degrees.
     *
     * @return world Y-axis rotation in degrees
     */
    public double worldRotationYDeg() {
        return Math.toDegrees(Math.atan2(d, b));
    }

    /**
     * Returns the world scale magnitude along the bone's +X axis.
     *
     * @return world X scale magnitude
     */
    public double worldScaleX() {
        return Math.hypot(a, c);
    }

    /**
     * Returns the world scale magnitude along the bone's +Y axis.
     *
     * @return world Y scale magnitude
     */
    public double worldScaleY() {
        return Math.hypot(b, d);
    }

    /**
     * Returns a copy with updated world translation while keeping the 2x2 linear part intact.
     *
     * @param newWorldX new world X
     * @param newWorldY new world Y
     * @return updated world transform
     */
    public WorldTransform withTranslation(final double newWorldX, final double newWorldY) {
        return new WorldTransform(a, b, newWorldX, c, d, newWorldY);
    }

    /**
     * Computes the skinning delta matrix {@code this * restWorld.inverse()} mapping rest-pose
     * world coordinates to posed world coordinates.
     *
     * @param restWorld rest-pose world transform of the same bone
     * @return skinning matrix
     */
    public WorldTransform skinningMatrixFrom(final WorldTransform restWorld) {
        return multiply(restWorld.inverse());
    }

    private static void requireFinite(final double value, final String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
    }
}
