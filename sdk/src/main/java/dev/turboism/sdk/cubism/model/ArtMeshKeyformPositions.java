package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * One existing ordinary form's absolute positions in a compare-and-set batch.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param positions the positions
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshKeyformPositions(
        List<ArtMeshAuthoringSnapshot.Coordinate> coordinates, String formGuid, List<Point2> positions) {
    /**
     * Creates a new {@code ArtMeshKeyformPositions} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param positions the positions
     */
    public ArtMeshKeyformPositions {
        coordinates = List.copyOf(coordinates);
        formGuid = Objects.requireNonNull(formGuid, "formGuid");
        if (formGuid.isBlank()) throw new IllegalArgumentException("blank form GUID");
        positions = List.copyOf(positions);
    }
}
