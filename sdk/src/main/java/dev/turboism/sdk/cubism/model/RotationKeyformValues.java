package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing ordinary Rotation grid cell.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param value the value
 * @param opacity the opacity
 * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
 * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record RotationKeyformValues(
        List<RotationAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<RotationDeformerForm> value,
        Optional<Float> opacity,
        Optional<Color> multiplyColor,
        Optional<Color> screenColor) {
    /**
     * Compatibility constructor without stored multiply/screen colors.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param value the value
     * @param opacity the opacity
     */
    public RotationKeyformValues(
            List<RotationAuthoringSnapshot.Coordinate> coordinates,
            String formGuid,
            Optional<RotationDeformerForm> value,
            Optional<Float> opacity) {
        this(coordinates, formGuid, value, opacity, Optional.empty(), Optional.empty());
    }

    /**
     * Creates a new {@code RotationKeyformValues} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param value the value
     * @param opacity the opacity
     * @param multiplyColor optional replacement multiply color with channels in {@code [0, 1]}
     * @param screenColor optional replacement screen color with channels in {@code [0, 1]}
     */
    public RotationKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank())
            throw new IllegalArgumentException("blank Rotation form GUID");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(opacity, "opacity").ifPresent(entry -> {
            if (!Float.isFinite(entry) || entry < 0 || entry > 1)
                throw new IllegalArgumentException("ordinary Rotation opacity outside 0..1");
        });
        Objects.requireNonNull(multiplyColor, "multiplyColor")
                .ifPresent(entry -> requireUnitColor(entry, "multiplyColor"));
        Objects.requireNonNull(screenColor, "screenColor").ifPresent(entry -> requireUnitColor(entry, "screenColor"));
        if (value.isEmpty() && opacity.isEmpty() && multiplyColor.isEmpty() && screenColor.isEmpty())
            throw new IllegalArgumentException("at least one stored Rotation value is required");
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
