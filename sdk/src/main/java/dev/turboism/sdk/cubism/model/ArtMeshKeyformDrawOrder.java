package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * One existing non-default ordinary form's draw order in a compare-and-set batch.
 *
 * @param coordinates the coordinates
 * @param formGuid the form guid
 * @param drawOrder the draw order
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshKeyformDrawOrder(
        List<ArtMeshAuthoringSnapshot.Coordinate> coordinates, String formGuid, int drawOrder) {
    /**
     * Creates a new {@code ArtMeshKeyformDrawOrder} instance.
     *
     * @param coordinates the coordinates
     * @param formGuid the form guid
     * @param drawOrder the draw order
     */
    public ArtMeshKeyformDrawOrder {
        coordinates = List.copyOf(coordinates);
        formGuid = Objects.requireNonNull(formGuid, "formGuid");
        if (formGuid.isBlank()) throw new IllegalArgumentException("blank form GUID");
        if (drawOrder < 0 || drawOrder > 1000) throw new IllegalArgumentException("draw order outside 0..1000");
    }
}
