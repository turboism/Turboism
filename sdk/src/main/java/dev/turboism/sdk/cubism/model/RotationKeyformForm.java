package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Absolute rotation values for one existing, independent ordinary grid cell.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param value the value
 */
@CubismEditor(from = "5.0.00")
public record RotationKeyformForm(
        List<RotationAuthoringSnapshot.Coordinate> coordinates, String formGuid, RotationDeformerForm value) {
    /**
     * Creates a new {@code RotationKeyformForm} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param value the value
     */
    public RotationKeyformForm {
        coordinates = List.copyOf(coordinates);
        Objects.requireNonNull(value, "value");
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank())
            throw new IllegalArgumentException("blank Rotation form GUID");
    }
}
