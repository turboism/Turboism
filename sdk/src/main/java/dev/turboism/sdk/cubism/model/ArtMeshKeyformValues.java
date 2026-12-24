package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing independent, non-default ordinary stored form.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param positions the positions
 * @param drawOrder the draw order
 * @param opacity the opacity
 * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshKeyformValues(
        List<ArtMeshAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<List<Point2>> positions,
        Optional<Integer> drawOrder,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor) {
    /**
     * Compatibility constructor without stored multiply/screen colors.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param positions the positions
     * @param drawOrder the draw order
     * @param opacity the opacity
     */
    public ArtMeshKeyformValues(
            List<ArtMeshAuthoringSnapshot.Coordinate> coordinates,
            String formGuid,
            Optional<List<Point2>> positions,
            Optional<Integer> drawOrder,
            Optional<Float> opacity) {
        this(coordinates, formGuid, positions, drawOrder, opacity, Optional.empty(), Optional.empty());
    }

    /**
     * Creates a new {@code ArtMeshKeyformValues} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param positions the positions
     * @param drawOrder the draw order
     * @param opacity the opacity
     * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
     */
    public ArtMeshKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank())
            throw new IllegalArgumentException("blank form GUID");
        positions = Objects.requireNonNull(positions, "positions").map(List::copyOf);
        Objects.requireNonNull(drawOrder, "drawOrder").ifPresent(value -> {
            if (value < 0 || value > 1000) throw new IllegalArgumentException("draw order outside 0..1000");
        });
        Objects.requireNonNull(opacity, "opacity").ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0 || value > 1)
                throw new IllegalArgumentException("ordinary opacity outside 0..1");
        });
        Objects.requireNonNull(multiplyColor, "multiplyColor")
                .ifPresent(value -> requireUnitColor(value, "multiplyColor"));
        Objects.requireNonNull(screenColor, "screenColor").ifPresent(value -> requireUnitColor(value, "screenColor"));
        if (positions.isEmpty()
                && drawOrder.isEmpty()
                && opacity.isEmpty()
                && multiplyColor.isEmpty()
                && screenColor.isEmpty()) throw new IllegalArgumentException("at least one stored value is required");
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
