package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable ArtPath control point projected from or written to a Cubism 5.0+ ArtPath form.
 *
 * @param pointId optional native control-point identifier
 * @param position control-point position in model coordinates
 * @param width non-negative stroke width at this control point
 * @param opacity control-point opacity in {@code [0, 1]}
 * @param color stroke color at this control point
 * @param corner whether this control point forms a sharp corner
 */
@CubismEditor(from = "5.0.00")
public record ArtPathPoint(
        Optional<String> pointId, Point2 position, float width, float opacity, Color color, boolean corner) {

    /** Default opaque white stroke color. */
    public static final Color DEFAULT_COLOR = new Color(1.0f, 1.0f, 1.0f, 1.0f);

    /**
     * Validates and normalizes the ArtPath control point attributes.
     *
     * @param pointId optional native control-point identifier
     * @param position control-point position in model coordinates
     * @param width non-negative stroke width at this control point
     * @param opacity control-point opacity in {@code [0, 1]}
     * @param color stroke color at this control point
     * @param corner whether this control point forms a sharp corner
     */
    public ArtPathPoint {
        pointId = normalizeOptionalId(pointId);
        position = Objects.requireNonNull(position, "position");
        ModelContracts.requireFinite(width, "width");
        if (width < 0.0f) {
            throw new IllegalArgumentException("width must be non-negative: " + width);
        }
        ModelContracts.requireFinite(opacity, "opacity");
        if (opacity < 0.0f || opacity > 1.0f) {
            throw new IllegalArgumentException("opacity must be within [0, 1]: " + opacity);
        }
        color = Objects.requireNonNull(color, "color");
    }

    /**
     * Creates an ArtPath control point at {@code (x, y)} with default width, opacity, and color.
     *
     * @param x horizontal coordinate in model space
     * @param y vertical coordinate in model space
     * @return new ArtPath control point
     */
    public static ArtPathPoint of(final float x, final float y) {
        return new ArtPathPoint(Optional.empty(), new Point2(x, y), 1.0f, 1.0f, DEFAULT_COLOR, false);
    }

    /**
     * Creates an ArtPath control point with explicit attributes and no pre-assigned point ID.
     *
     * @param x horizontal coordinate in model space
     * @param y vertical coordinate in model space
     * @param width non-negative stroke width at this control point
     * @param opacity control-point opacity in {@code [0, 1]}
     * @param color stroke color at this control point
     * @param corner whether this control point forms a sharp corner
     * @return new ArtPath control point
     */
    public static ArtPathPoint of(
            final float x,
            final float y,
            final float width,
            final float opacity,
            final Color color,
            final boolean corner) {
        return new ArtPathPoint(Optional.empty(), new Point2(x, y), width, opacity, color, corner);
    }

    private static Optional<String> normalizeOptionalId(final Optional<String> value) {
        final Optional<String> nonNull = Objects.requireNonNull(value, "pointId");
        if (nonNull.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = nonNull.orElseThrow().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
