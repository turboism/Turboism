package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Arrays;
import java.util.Objects;

/**
 * Owned, unscaled official export texture. Pixels are ARGB with a top-left origin.
 *
 * @param width the width
 * @param height the height
 * @param argb the argb
 */
@CubismEditor
public record CubismExportTexture(int width, int height, int[] argb) {
    /** Constant for max dimension. */
    public static final int MAX_DIMENSION = 8192;
    /** Constant for max pixels. */
    public static final int MAX_PIXELS = 16_777_216;

    /**
     * Creates a new {@code CubismExportTexture} instance.
     *
     * @param width the width
     * @param height the height
     * @param argb the argb
     */
    public CubismExportTexture {
        if (width < 1
                || height < 1
                || width > MAX_DIMENSION
                || height > MAX_DIMENSION
                || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("Export texture dimensions exceed the pixel budget.");
        }
        Objects.requireNonNull(argb, "argb");
        if (argb.length != width * height) {
            throw new IllegalArgumentException("Export pixel count differs from its dimensions.");
        }
        argb = argb.clone();
    }

    /**
     * Returns a defensive copy of the ARGB pixel array.
     *
     * @return the ARGB pixel array
     */
    @Override
    public int[] argb() {
        return argb.clone();
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof CubismExportTexture texture
                && width == texture.width
                && height == texture.height
                && Arrays.equals(argb, texture.argb);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * width + height) + Arrays.hashCode(argb);
    }

    @Override
    public String toString() {
        return "CubismExportTexture[" + width + "x" + height + "]";
    }
}
