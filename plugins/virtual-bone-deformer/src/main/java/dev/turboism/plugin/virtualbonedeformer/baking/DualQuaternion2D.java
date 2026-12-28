package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.sdk.cubism.model.Point2;

/**
 * 2D planar Dual Quaternion representation of a rigid transformation (rotation around Z plus 2D
 * translation) used for volume-preserving Dual Quaternion Skinning (DQS).
 *
 * <p>In 2D, a rotation by angle {@code theta} followed by translation {@code (tx, ty)} is encoded
 * by the unit dual quaternion {@code q = q_r + epsilon * q_d} with:</p>
 * <ul>
 *   <li>Real part: {@code (rw, rz) = (cos(theta / 2), sin(theta / 2))}</li>
 *   <li>Dual part: {@code (dx, dy) = 0.5 * (tx * rw + ty * rz, -tx * rz + ty * rw)}</li>
 * </ul>
 *
 * @param rw real scalar component {@code cos(theta / 2)}
 * @param rz real Z imaginary component {@code sin(theta / 2)}
 * @param dx dual X component
 * @param dy dual Y component
 */
public record DualQuaternion2D(double rw, double rz, double dx, double dy) {

    /** Identity 2D dual quaternion. */
    public static final DualQuaternion2D IDENTITY = new DualQuaternion2D(1.0, 0.0, 0.0, 0.0);

    private static final double EPSILON = 1e-12;

    /**
     * Constructs a unit 2D dual quaternion from a rotation angle in radians and 2D translation.
     *
     * @param angleRad rotation angle in radians
     * @param tx world translation X
     * @param ty world translation Y
     * @return unit 2D dual quaternion
     */
    public static DualQuaternion2D fromRigid(final double angleRad, final double tx, final double ty) {
        final double half = 0.5 * angleRad;
        final double rw = Math.cos(half);
        final double rz = Math.sin(half);
        // Dual part for 3D quaternion q_d = 0.5 * (0, tx, ty, 0) * (rw, 0, 0, rz)
        // yields i-component: 0.5 * (tx * rw + ty * rz), j-component: 0.5 * (ty * rw - tx * rz)
        final double dx = 0.5 * (tx * rw + ty * rz);
        final double dy = 0.5 * (ty * rw - tx * rz);
        return new DualQuaternion2D(rw, rz, dx, dy);
    }

    /**
     * Extracts the rigid rotational + translational part of a {@link WorldTransform} skinning
     * matrix into a unit {@link DualQuaternion2D}.
     *
     * @param matrix 2D affine skinning matrix
     * @return unit 2D dual quaternion representing the rigid component
     */
    public static DualQuaternion2D fromSkinningMatrix(final WorldTransform matrix) {
        final double angleRad = Math.atan2(matrix.c(), matrix.a());
        return fromRigid(angleRad, matrix.worldX(), matrix.worldY());
    }

    /**
     * Computes the dot product of the real rotation parts of two dual quaternions for shortest-arc
     * hemisphere alignment.
     *
     * @param other other dual quaternion
     * @return real dot product
     */
    public double realDot(final DualQuaternion2D other) {
        return rw * other.rw + rz * other.rz;
    }

    /**
     * Normalizes this blended dual quaternion to unit length.
     *
     * @return normalized unit dual quaternion
     */
    public DualQuaternion2D normalized() {
        final double norm = Math.hypot(rw, rz);
        if (norm < EPSILON) {
            return IDENTITY;
        }
        final double inv = 1.0 / norm;
        return new DualQuaternion2D(rw * inv, rz * inv, dx * inv, dy * inv);
    }

    /**
     * Recovers the rotation angle in radians from a unit dual quaternion.
     *
     * @return rotation angle in radians
     */
    public double rotationRad() {
        return 2.0 * Math.atan2(rz, rw);
    }

    /**
     * Recovers the 2D translation X from a unit dual quaternion.
     *
     * @return translation X
     */
    public double translationX() {
        return 2.0 * (dx * rw - dy * rz);
    }

    /**
     * Recovers the 2D translation Y from a unit dual quaternion.
     *
     * @return translation Y
     */
    public double translationY() {
        return 2.0 * (dx * rz + dy * rw);
    }

    /**
     * Transforms a 2D point by this unit dual quaternion.
     *
     * @param x input point X
     * @param y input point Y
     * @return transformed point
     */
    public Point2 transformPoint(final double x, final double y) {
        final DualQuaternion2D u = normalized();
        final double cos = u.rw * u.rw - u.rz * u.rz;
        final double sin = 2.0 * u.rw * u.rz;
        final double tx = u.translationX();
        final double ty = u.translationY();
        return new Point2((float) (cos * x - sin * y + tx), (float) (sin * x + cos * y + ty));
    }
}
