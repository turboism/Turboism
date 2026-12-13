package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Immutable Rotation Deformer keyform committed as one Editor operation. */
@CubismEditor
public record RotationDeformerForm(
        float angle, float originX, float originY, float scale, boolean reflectedX, boolean reflectedY) {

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
