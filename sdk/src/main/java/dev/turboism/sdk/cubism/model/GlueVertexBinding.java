package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * One bound vertex pair and its per-vertex A/B weight ratio on a Cubism Glue seam.
 *
 * @param vertexIndexA non-negative vertex index on the Glue's source ArtMesh ({@code drawableA})
 * @param vertexIndexB non-negative vertex index on the Glue's destination ArtMesh ({@code drawableB})
 * @param weightA weight for {@code vertexIndexA}, finite within {@code [0, 1]}
 * @param weightB weight for {@code vertexIndexB}, finite within {@code [0, 1]}
 */
@CubismEditor(from = "5.0.00")
public record GlueVertexBinding(int vertexIndexA, int vertexIndexB, float weightA, float weightB) {

    /**
     * Validates non-negative vertex indices and finite {@code [0, 1]} weights.
     *
     * @param vertexIndexA non-negative vertex index on {@code drawableA}
     * @param vertexIndexB non-negative vertex index on {@code drawableB}
     * @param weightA weight for {@code vertexIndexA}, finite within {@code [0, 1]}
     * @param weightB weight for {@code vertexIndexB}, finite within {@code [0, 1]}
     */
    public GlueVertexBinding {
        if (vertexIndexA < 0) {
            throw new IllegalArgumentException("vertexIndexA must be non-negative: " + vertexIndexA);
        }
        if (vertexIndexB < 0) {
            throw new IllegalArgumentException("vertexIndexB must be non-negative: " + vertexIndexB);
        }
        if (!Float.isFinite(weightA) || weightA < 0.0F || weightA > 1.0F) {
            throw new IllegalArgumentException("weightA must be finite within [0, 1]: " + weightA);
        }
        if (!Float.isFinite(weightB) || weightB < 0.0F || weightB > 1.0F) {
            throw new IllegalArgumentException("weightB must be finite within [0, 1]: " + weightB);
        }
    }
}
