package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable result of headless ArtMesh line-info picking ({@code ArtMeshHandler} line width and
 * line center sampling).
 *
 * @param lineWidth sampled line width, or empty when no line width could be determined
 * @param lineCenter sampled line center coordinates, or empty when no line center could be determined
 */
@CubismEditor(from = "5.0.00")
public record ArtPathLineInfoPickResult(Optional<Float> lineWidth, Optional<Point2> lineCenter) {

    /**
     * Validates optional line-info sampling outputs.
     *
     * @param lineWidth sampled line width
     * @param lineCenter sampled line center coordinates
     */
    public ArtPathLineInfoPickResult {
        Objects.requireNonNull(lineWidth, "lineWidth").ifPresent(value -> {
            ModelContracts.requireFinite(value, "lineWidth");
            if (value < 0.0f) {
                throw new IllegalArgumentException("lineWidth must be non-negative: " + value);
            }
        });
        Objects.requireNonNull(lineCenter, "lineCenter");
    }
}
