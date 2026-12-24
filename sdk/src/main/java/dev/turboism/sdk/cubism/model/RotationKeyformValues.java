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
 */
@CubismEditor(from = "5.0.00")
public record RotationKeyformValues(
        List<RotationAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<RotationDeformerForm> value,
        Optional<Float> opacity) {
    /**
     * Creates a new {@code RotationKeyformValues} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param value the value
     * @param opacity the opacity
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
        if (value.isEmpty() && opacity.isEmpty())
            throw new IllegalArgumentException("at least one stored Rotation value is required");
    }
}
