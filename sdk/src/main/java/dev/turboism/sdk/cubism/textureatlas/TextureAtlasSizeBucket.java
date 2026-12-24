package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;

/**
 * One size bucket in a texture-atlas image size distribution.
 *
 * @param width the width
 * @param height the height
 * @param count the count
 */
@CubismEditor
public record TextureAtlasSizeBucket(int width, int height, int count) {
    /**
     * Creates a new {@code TextureAtlasSizeBucket} instance.
     *
     * @param width the width
     * @param height the height
     * @param count the count
     */
    public TextureAtlasSizeBucket {
        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Bucket dimensions must be positive.");
        }
        if (count < 1) {
            throw new IllegalArgumentException("Bucket count must be positive.");
        }
    }
}
