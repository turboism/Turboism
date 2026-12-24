package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * One 2D control-point position in a Form Animation keyframe.
 *
 * @param x finite horizontal coordinate
 * @param y finite vertical coordinate
 */
@CubismEditor
public record AnimationFormPoint(double x, double y) {

    /**
     * Validates that both point coordinates are finite.
     *
     * @param x finite horizontal coordinate
     * @param y finite vertical coordinate
     */
    public AnimationFormPoint {
        if (!Double.isFinite(x)) {
            throw new IllegalArgumentException("x must be finite");
        }
        if (!Double.isFinite(y)) {
            throw new IllegalArgumentException("y must be finite");
        }
    }
}
