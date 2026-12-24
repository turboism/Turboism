package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.Objects;

/**
 * Per-drawable host conflict-polygon count reported by Cubism Editor's native
 * {@code ConflictPolygon} calculation.
 *
 * @param drawableId stable identifier of the drawable
 * @param conflictPolygonCount non-negative count of conflict polygons reported by the host
 */
@CubismEditor(from = "5.3.00")
public record DrawableConflictPolygonCount(ArtMeshId drawableId, int conflictPolygonCount) {

    /**
     * Creates an immutable per-drawable conflict-polygon count entry.
     *
     * @param drawableId stable identifier of the drawable
     * @param conflictPolygonCount non-negative count of conflict polygons reported by the host
     */
    public DrawableConflictPolygonCount {
        Objects.requireNonNull(drawableId, "drawableId");
        if (conflictPolygonCount < 0) {
            throw new IllegalArgumentException("conflictPolygonCount must not be negative: " + conflictPolygonCount);
        }
    }
}
