package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing ordinary Warp grid cell.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param controlPoints the control points
 * @param opacity the opacity
 * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record WarpKeyformValues(
        List<WarpAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<List<Point2>> controlPoints,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor) {
    /**
     * Compatibility constructor without stored multiply/screen colors.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param controlPoints the control points
     * @param opacity the opacity
     */
    public WarpKeyformValues(
            List<WarpAuthoringSnapshot.Coordinate> coordinates,
            String formGuid,
            Optional<List<Point2>> controlPoints,
            Optional<Float> opacity) {
        this(coordinates, formGuid, controlPoints, opacity, Optional.empty(), Optional.empty());
    }

    /**
     * Creates a new {@code WarpKeyformValues} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param controlPoints the control points
     * @param opacity the opacity
     * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
     */
    public WarpKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank())
            throw new IllegalArgumentException("blank Warp form GUID");
        controlPoints = Objects.requireNonNull(controlPoints, "controlPoints").map(List::copyOf);
        Objects.requireNonNull(opacity, "opacity").ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0 || value > 1)
                throw new IllegalArgumentException("ordinary Warp opacity outside 0..1");
        });
        Objects.requireNonNull(multiplyColor, "multiplyColor")
                .ifPresent(value -> requireUnitColor(value, "multiplyColor"));
        Objects.requireNonNull(screenColor, "screenColor").ifPresent(value -> requireUnitColor(value, "screenColor"));
        if (controlPoints.isEmpty() && opacity.isEmpty() && multiplyColor.isEmpty() && screenColor.isEmpty())
            throw new IllegalArgumentException("at least one stored Warp value is required");
    }

    private static void requireUnitColor(final Color color, final String name) {
        if (color.red() < 0.0f
                || color.red() > 1.0f
                || color.green() < 0.0f
                || color.green() > 1.0f
                || color.blue() < 0.0f
                || color.blue() > 1.0f
                || color.alpha() < 0.0f
                || color.alpha() > 1.0f) {
            throw new IllegalArgumentException(name + " channels outside 0..1");
        }
    }
}
