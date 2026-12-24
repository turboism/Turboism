package dev.turboism.sdk.cubism.mesh;

import dev.turboism.sdk.CubismEditor;

/**
 * A finite position for a point Cubism has not assigned an identity yet.
 *
 * @param x the x
 * @param y the y
 */
@CubismEditor
public record MeshPointPosition(float x, float y) {

    /**
     * Creates a new {@code MeshPointPosition} instance.
     *
     * @param x the x
     * @param y the y
     */
    public MeshPointPosition {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("mesh point position must be finite");
        }
    }
}
