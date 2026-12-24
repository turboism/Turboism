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
 */
@CubismEditor(from = "5.0.00")
public record WarpKeyformValues(
        List<WarpAuthoringSnapshot.Coordinate> coordinates,
        String formGuid,
        Optional<List<Point2>> controlPoints,
        Optional<Float> opacity) {
    /**
     * Creates a new {@code WarpKeyformValues} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param controlPoints the control points
     * @param opacity the opacity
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
        if (controlPoints.isEmpty() && opacity.isEmpty())
            throw new IllegalArgumentException("at least one stored Warp value is required");
    }
}
