package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Reflection axis and control-point position mapping specification for a Mirror Relation.
 *
 * @param mode preset or custom axis mode
 * @param pivotX axis anchor X coordinate in canvas units
 * @param pivotY axis anchor Y coordinate in canvas units
 * @param angleRadians direction angle of the axis line in radians ({@code PI/2} is vertical)
 * @param mirrorPosition {@code true} to mirror control points and displacements across the axis;
 *     {@code false} to synchronize the same relative control-point position in the same direction
 */
@CubismEditor
public record MirrorAxisSpec(
        MirrorAxisMode mode, float pivotX, float pivotY, double angleRadians, boolean mirrorPosition) {
    private static final double VERTICAL_RADIANS = Math.PI * 0.5;
    private static final double HORIZONTAL_RADIANS = 0.0;

    /**
     * Validates finite axis coordinates and angle.
     *
     * @param mode the mode
     * @param pivotX the pivot x
     * @param pivotY the pivot y
     * @param angleRadians the angle radians
     * @param mirrorPosition the mirror position
     */
    public MirrorAxisSpec {
        mode = Objects.requireNonNull(mode, "mode");
        if (!Float.isFinite(pivotX) || !Float.isFinite(pivotY) || !Double.isFinite(angleRadians)) {
            throw new IllegalArgumentException("Mirror axis coordinates and angle must be finite.");
        }
    }

    /**
     * Creates an axis specification with control-point position mirroring enabled.
     *
     * @param mode the mode
     * @param pivotX the pivot x
     * @param pivotY the pivot y
     * @param angleRadians the angle radians
     */
    public MirrorAxisSpec(
            final MirrorAxisMode mode, final float pivotX, final float pivotY, final double angleRadians) {
        this(mode, pivotX, pivotY, angleRadians, true);
    }

    /**
     * Returns the default vertical reflection axis at canvas center X.
     *
     * @return the canvas vertical
     */
    public static MirrorAxisSpec canvasVertical() {
        return new MirrorAxisSpec(MirrorAxisMode.CANVAS_X_ZERO, 0.0f, 0.0f, VERTICAL_RADIANS, true);
    }

    /**
     * Returns a horizontal reflection axis at canvas center Y.
     *
     * @return the canvas horizontal
     */
    public static MirrorAxisSpec canvasHorizontal() {
        return new MirrorAxisSpec(MirrorAxisMode.CANVAS_Y_ZERO, 0.0f, 0.0f, HORIZONTAL_RADIANS, true);
    }

    /**
     * Returns a vertical reflection axis centered between both objects.
     *
     * @return the midpoint vertical
     */
    public static MirrorAxisSpec midpointVertical() {
        return new MirrorAxisSpec(MirrorAxisMode.OBJECT_MIDPOINT_X, 0.0f, 0.0f, VERTICAL_RADIANS, true);
    }

    /**
     * Returns a horizontal reflection axis centered between both objects.
     *
     * @return the midpoint horizontal
     */
    public static MirrorAxisSpec midpointHorizontal() {
        return new MirrorAxisSpec(MirrorAxisMode.OBJECT_MIDPOINT_Y, 0.0f, 0.0f, HORIZONTAL_RADIANS, true);
    }

    /**
     * Returns an explicit custom axis line.
     *
     * @param pivotX anchor X coordinate
     * @param pivotY anchor Y coordinate
     * @param angleRadians line direction angle in radians
     * @return immutable custom axis specification
     */
    public static MirrorAxisSpec custom(final float pivotX, final float pivotY, final double angleRadians) {
        return new MirrorAxisSpec(MirrorAxisMode.CUSTOM, pivotX, pivotY, angleRadians, true);
    }

    /**
     * Returns a copy of this axis specification with the given position-mirroring flag.
     *
     * @param nextMirrorPosition the next mirror position
     * @return the resulting {@code MirrorAxisSpec}
     */
    public MirrorAxisSpec withMirrorPosition(final boolean nextMirrorPosition) {
        return new MirrorAxisSpec(mode, pivotX, pivotY, angleRadians, nextMirrorPosition);
    }

    /**
     * Reports whether this axis is closer to vertical than horizontal.
     *
     * @return {@code true} if is primarily vertical, otherwise {@code false}
     */
    public boolean isPrimarilyVertical() {
        return switch (mode) {
            case CANVAS_X_ZERO, OBJECT_MIDPOINT_X -> true;
            case CANVAS_Y_ZERO, OBJECT_MIDPOINT_Y -> false;
            case CUSTOM -> Math.abs(Math.sin(angleRadians)) >= Math.abs(Math.cos(angleRadians));
        };
    }
}
