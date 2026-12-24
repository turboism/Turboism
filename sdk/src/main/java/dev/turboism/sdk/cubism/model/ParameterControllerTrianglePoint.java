package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Barycentric coordinates of an ArtMesh-bound Parameter Controller point within a mesh triangle
 * ({@code PointInTriangleD}).
 *
 * @param vertexIndex1 first triangle vertex index ({@code >= 0})
 * @param weight1 barycentric weight for {@code vertexIndex1} (finite)
 * @param vertexIndex2 second triangle vertex index ({@code >= 0})
 * @param weight2 barycentric weight for {@code vertexIndex2} (finite)
 * @param vertexIndex3 third triangle vertex index ({@code >= 0})
 * @param weight3 barycentric weight for {@code vertexIndex3} (finite)
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerTrianglePoint(
        int vertexIndex1, double weight1, int vertexIndex2, double weight2, int vertexIndex3, double weight3) {

    /**
     * Validates that vertex indices are non-negative and barycentric weights are finite.
     *
     * @param vertexIndex1 first triangle vertex index
     * @param weight1 first barycentric weight
     * @param vertexIndex2 second triangle vertex index
     * @param weight2 second barycentric weight
     * @param vertexIndex3 third triangle vertex index
     * @param weight3 third barycentric weight
     */
    public ParameterControllerTrianglePoint {
        if (vertexIndex1 < 0 || vertexIndex2 < 0 || vertexIndex3 < 0) {
            throw new IllegalArgumentException("triangle vertex indices must be >= 0");
        }
        if (!Double.isFinite(weight1) || !Double.isFinite(weight2) || !Double.isFinite(weight3)) {
            throw new IllegalArgumentException("triangle barycentric weights must be finite");
        }
    }
}
