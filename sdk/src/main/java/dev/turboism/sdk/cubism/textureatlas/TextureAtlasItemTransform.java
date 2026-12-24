package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Requested placement, rotation, scale, and optional page move for one model image in the Texture
 * Atlas editor window. Null fields preserve the item's current value.
 *
 * @param textureId model image GUID
 * @param targetPageIndex optional zero-based target texture page index
 * @param x optional translation along the page X axis in pixels
 * @param y optional translation along the page Y axis in pixels
 * @param rotationDegrees optional clockwise rotation angle in degrees
 * @param scale optional positive uniform scale factor
 */
@CubismEditor(from = "5.0.00")
public record TextureAtlasItemTransform(
        String textureId, Integer targetPageIndex, Double x, Double y, Double rotationDegrees, Double scale) {

    /**
     * Creates a new {@code TextureAtlasItemTransform} instance.
     *
     * @param textureId the texture ID
     * @param targetPageIndex the target page index
     * @param x the x
     * @param y the y
     * @param rotationDegrees the rotation degrees
     * @param scale the scale
     */
    public TextureAtlasItemTransform {
        textureId = Objects.requireNonNull(textureId, "textureId").strip();
        if (textureId.isEmpty()) {
            throw new IllegalArgumentException("textureId must not be blank");
        }
        if (targetPageIndex != null && targetPageIndex < 0) {
            throw new IllegalArgumentException("targetPageIndex must not be negative");
        }
        if (x != null && !Double.isFinite(x)) {
            throw new IllegalArgumentException("x must be finite");
        }
        if (y != null && !Double.isFinite(y)) {
            throw new IllegalArgumentException("y must be finite");
        }
        if (rotationDegrees != null && !Double.isFinite(rotationDegrees)) {
            throw new IllegalArgumentException("rotationDegrees must be finite");
        }
        if (scale != null && (!Double.isFinite(scale) || scale <= 0.0)) {
            throw new IllegalArgumentException("scale must be finite and positive");
        }
    }
}
