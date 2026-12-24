package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;

/**
 * Settings passed to automatic layout inside the Texture Atlas editor window.
 *
 * @param margin spacing in pixels around packed items
 * @param allowRotation whether the packing algorithm may rotate items
 * @param useModelImageBounds whether to pack using full model-image rectangles instead of mesh bounds
 * @param scale output scale factor; {@code 0.0} requests automatic scaling
 */
@CubismEditor(from = "5.0.00")
public record TextureAtlasAutoLayoutOptions(
        int margin, boolean allowRotation, boolean useModelImageBounds, double scale) {

    /** Constant for default margin. */
    public static final int DEFAULT_MARGIN = 4;
    /** Constant for auto scale. */
    public static final double AUTO_SCALE = 0.0;

    /**
     * Creates a new {@code TextureAtlasAutoLayoutOptions} instance.
     *
     * @param margin the margin
     * @param allowRotation the allow rotation
     * @param useModelImageBounds the use model image bounds
     * @param scale the scale
     */
    public TextureAtlasAutoLayoutOptions {
        if (margin < 0) {
            throw new IllegalArgumentException("margin must not be negative");
        }
        if (!Double.isFinite(scale) || scale < 0.0) {
            throw new IllegalArgumentException("scale must be finite and non-negative");
        }
    }

    /**
     * Returns default automatic-layout options matching Cubism's auto-scale behavior.
     *
     * @return the defaults
     */
    public static TextureAtlasAutoLayoutOptions defaults() {
        return new TextureAtlasAutoLayoutOptions(DEFAULT_MARGIN, true, false, AUTO_SCALE);
    }
}
