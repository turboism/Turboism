package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable Rotation Deformer keyform committed as one Editor operation.
 *
 * @param angle the angle
 * @param originX the origin x
 * @param originY the origin y
 * @param scale the scale
 * @param reflectedX the reflected x
 * @param reflectedY the reflected y
 */
@CubismEditor
public record RotationDeformerForm(
        float angle, float originX, float originY, float scale, boolean reflectedX, boolean reflectedY) {

    /**
     * Creates a new {@code RotationDeformerForm} instance.
     *
     * @param angle the angle
     * @param originX the origin x
     * @param originY the origin y
     * @param scale the scale
     * @param reflectedX the reflected x
     * @param reflectedY the reflected y
     */
    public RotationDeformerForm {
        ModelContracts.requireFinite(angle, "angle");
        ModelContracts.requireFinite(originX, "originX");
        ModelContracts.requireFinite(originY, "originY");
        ModelContracts.requireFinite(scale, "scale");
        if (scale <= 0.0f) {
            throw new IllegalArgumentException("scale must be positive");
        }
    }

    /**
     * @return the pivot the deformer rotates and scales about, as a point;
     *     both coordinates are finite
     */
    public Point2 origin() {
        return new Point2(originX, originY);
    }
}
