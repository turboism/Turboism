package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closed sparse values for one existing independent, non-default ordinary stored Glue form.
 *
 * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
 * @param formGuid native stored form GUID
 * @param intensity optional replacement stored intensity in {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record GlueKeyformValues(
        List<GlueAuthoringSnapshot.Coordinate> coordinates, String formGuid, Optional<Float> intensity) {

    /**
     * Validates and defensively copies the sparse Glue keyform edit payload.
     *
     * @param coordinates complete parameter-GUID coordinates identifying the target grid cell
     * @param formGuid native stored form GUID
     * @param intensity optional replacement stored intensity in {@code [0, 1]}
     */
    public GlueKeyformValues {
        coordinates = List.copyOf(coordinates);
        if (Objects.requireNonNull(formGuid, "formGuid").isBlank()) {
            throw new IllegalArgumentException("blank Glue form GUID");
        }
        Objects.requireNonNull(intensity, "intensity").ifPresent(value -> {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException("ordinary Glue intensity outside 0..1");
            }
        });
        if (intensity.isEmpty()) {
            throw new IllegalArgumentException("at least one stored Glue value is required");
        }
    }
}
