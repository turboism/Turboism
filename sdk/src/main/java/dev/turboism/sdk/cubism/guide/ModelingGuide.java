package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable snapshot of one native modeling guide and its runtime angle.
 *
 * <p>{@link #angleDegrees()} is the absolute line direction measured from the document +X axis.
 * A horizontal native guide starts at 0 degrees. A vertical native guide starts at 90 degrees.
 * The angle is normalized to the half-open interval [0, 180) because an infinite line has no
 * direction sign.</p>
 *
 * @param id stable native guide identity
 * @param orientation native guide orientation
 * @param position native guide position on the axis perpendicular to its orientation
 * @param angleDegrees absolute direction angle in degrees, normalized to [0, 180)
 */
@CubismEditor(from = "5.0.00")
public record ModelingGuide(GuideId id, GuideOrientation orientation, float position, float angleDegrees) {

    /** Half-open upper bound of a line direction in degrees. */
    private static final float HALF_TURN_DEGREES = 180.0f;

    private static final float ZERO_DEGREES = 0.0f;

    /**
     * Validates the snapshot and normalizes its line direction.
     *
     * @param id the ID
     * @param orientation the orientation
     * @param position the position
     * @param angleDegrees the angle degrees
     */
    public ModelingGuide {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(orientation, "orientation");
        if (!Float.isFinite(position)) {
            throw new IllegalArgumentException("position must be finite");
        }
        angleDegrees = normalizeAngleDegrees(angleDegrees);
    }

    /**
     * Normalizes a line direction to the half-open interval [0, 180).
     *
     * @param angleDegrees the input direction in degrees
     * @return the equivalent direction in [0, 180)
     * @throws IllegalArgumentException when {@code angleDegrees} is not finite
     */
    public static float normalizeAngleDegrees(final float angleDegrees) {
        if (!Float.isFinite(angleDegrees)) {
            throw new IllegalArgumentException("angleDegrees must be finite");
        }
        float normalized = angleDegrees % HALF_TURN_DEGREES;
        if (normalized < ZERO_DEGREES) {
            normalized += HALF_TURN_DEGREES;
        }
        return normalized == -ZERO_DEGREES ? ZERO_DEGREES : normalized;
    }
}
