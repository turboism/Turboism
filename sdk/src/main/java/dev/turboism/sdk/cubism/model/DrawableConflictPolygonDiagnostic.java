package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.Objects;

/**
 * Per-drawable host {@code ConflictPolygon} diagnostic entry including count and optional bounded
 * XY conflict triangle vertices.
 *
 * <p>Host {@code getConflictPolygonVertices()} returns a flat {@code float[]} array encoded as
 * 2 floats {@code (x, y)} per vertex and 3 vertices per conflict triangle (matching Cubism Editor's
 * {@code ConflictPolygonHighlightEntity.update(CModel)}). Each entry in {@code vertices} represents
 * one decoded {@link Point2} XY vertex in that exact triangle-list order.</p>
 *
 * @param drawableId stable identifier of the drawable
 * @param conflictPolygonCount non-negative count of conflict polygons reported by the host
 * @param vertices immutable bounded list of decoded XY conflict vertices (empty when vertices were not requested or none exist)
 * @param totalVertexCount total number of XY vertices reported by the host for this drawable (0 when vertices were not requested)
 * @param verticesTruncated {@code true} when {@code vertices} was truncated to stay within per-drawable or total vertex budgets
 */
@CubismEditor(from = "5.3.00")
public record DrawableConflictPolygonDiagnostic(
        ArtMeshId drawableId,
        int conflictPolygonCount,
        List<Point2> vertices,
        int totalVertexCount,
        boolean verticesTruncated) {

    /**
     * Creates an immutable per-drawable host conflict-polygon diagnostic entry.
     *
     * @param drawableId stable identifier of the drawable
     * @param conflictPolygonCount non-negative count of conflict polygons reported by the host
     * @param vertices immutable bounded list of decoded XY conflict vertices
     * @param totalVertexCount total number of XY vertices reported by the host for this drawable
     * @param verticesTruncated {@code true} when {@code vertices} was truncated due to budget limits
     */
    public DrawableConflictPolygonDiagnostic {
        Objects.requireNonNull(drawableId, "drawableId");
        Objects.requireNonNull(vertices, "vertices");
        vertices = List.copyOf(vertices);
        if (conflictPolygonCount < 0) {
            throw new IllegalArgumentException("conflictPolygonCount must not be negative: " + conflictPolygonCount);
        }
        if (totalVertexCount < 0) {
            throw new IllegalArgumentException("totalVertexCount must not be negative: " + totalVertexCount);
        }
        if (vertices.size() > totalVertexCount) {
            throw new IllegalArgumentException(
                    "vertices size (" + vertices.size() + ") exceeds totalVertexCount (" + totalVertexCount + ")");
        }
        if (verticesTruncated != (vertices.size() < totalVertexCount)) {
            throw new IllegalArgumentException("verticesTruncated (" + verticesTruncated
                    + ") does not match vertices size (" + vertices.size() + ") vs totalVertexCount ("
                    + totalVertexCount + ")");
        }
    }
}
