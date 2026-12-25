package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable barycentric surface location on an {@code ArtMesh} triangle, mirroring Cubism's
 * {@code PointInTriangle} binding target.
 *
 * @param vertexIndex1 zero-based index of the first triangle vertex in the target ArtMesh
 * @param weight1 finite barycentric weight for {@code vertexIndex1}
 * @param vertexIndex2 zero-based index of the second triangle vertex in the target ArtMesh
 * @param weight2 finite barycentric weight for {@code vertexIndex2}
 * @param vertexIndex3 zero-based index of the third triangle vertex in the target ArtMesh
 * @param weight3 finite barycentric weight for {@code vertexIndex3}
 */
@CubismEditor(from = "5.0.00")
public record TriangleSurfacePoint(
        int vertexIndex1, float weight1, int vertexIndex2, float weight2, int vertexIndex3, float weight3) {

    /**
     * Validates vertex indices and barycentric weights.
     *
     * @param vertexIndex1 zero-based index of the first triangle vertex
     * @param weight1 finite barycentric weight for {@code vertexIndex1}
     * @param vertexIndex2 zero-based index of the second triangle vertex
     * @param weight2 finite barycentric weight for {@code vertexIndex2}
     * @param vertexIndex3 zero-based index of the third triangle vertex
     * @param weight3 finite barycentric weight for {@code vertexIndex3}
     */
    public TriangleSurfacePoint {
        if (vertexIndex1 < 0) {
            throw new IllegalArgumentException("vertexIndex1 must be non-negative: " + vertexIndex1);
        }
        if (vertexIndex2 < 0) {
            throw new IllegalArgumentException("vertexIndex2 must be non-negative: " + vertexIndex2);
        }
        if (vertexIndex3 < 0) {
            throw new IllegalArgumentException("vertexIndex3 must be non-negative: " + vertexIndex3);
        }
        ModelContracts.requireFinite(weight1, "weight1");
        ModelContracts.requireFinite(weight2, "weight2");
        ModelContracts.requireFinite(weight3, "weight3");
    }
}
