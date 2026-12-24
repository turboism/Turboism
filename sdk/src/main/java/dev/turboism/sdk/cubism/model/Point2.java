package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable two-dimensional point owned by Turboism.
 *
 * @param x the x
 * @param y the y
 */
@CubismEditor
public record Point2(float x, float y) {

    /**
     * Creates a new {@code Point2} instance.
     *
     * @param x the x
     * @param y the y
     */
    public Point2 {
        ModelContracts.requireFinite(x, "x");
        ModelContracts.requireFinite(y, "y");
    }
}
