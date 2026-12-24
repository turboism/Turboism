package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable RGBA tint color for Onion Skin ghost poses.
 *
 * @param red red channel in {@code [0, 255]}
 * @param green green channel in {@code [0, 255]}
 * @param blue blue channel in {@code [0, 255]}
 * @param alpha alpha channel in {@code [0, 255]}
 */
@CubismEditor(from = "5.0.00")
public record OnionSkinColor(int red, int green, int blue, int alpha) {

    /**
     * Validates that every RGBA channel is within {@code [0, 255]}.
     *
     * @param red red channel in {@code [0, 255]}
     * @param green green channel in {@code [0, 255]}
     * @param blue blue channel in {@code [0, 255]}
     * @param alpha alpha channel in {@code [0, 255]}
     */
    public OnionSkinColor {
        validateChannel("red", red);
        validateChannel("green", green);
        validateChannel("blue", blue);
        validateChannel("alpha", alpha);
    }

    /**
     * Creates an opaque RGB color with alpha {@code 255}.
     *
     * @param red red channel in {@code [0, 255]}
     * @param green green channel in {@code [0, 255]}
     * @param blue blue channel in {@code [0, 255]}
     * @return opaque color
     */
    public static OnionSkinColor rgb(final int red, final int green, final int blue) {
        return new OnionSkinColor(red, green, blue, 255);
    }

    /**
     * Returns the packed 32-bit ARGB integer representation.
     *
     * @return packed ARGB value
     */
    public int toArgb() {
        return ((alpha & 0xFF) << 24) | ((red & 0xFF) << 16) | ((green & 0xFF) << 8) | (blue & 0xFF);
    }

    /**
     * Creates a color from a packed 32-bit ARGB integer.
     *
     * @param argb packed 32-bit ARGB integer
     * @return unpacked RGBA color
     */
    public static OnionSkinColor fromArgb(final int argb) {
        return new OnionSkinColor((argb >>> 16) & 0xFF, (argb >>> 8) & 0xFF, argb & 0xFF, (argb >>> 24) & 0xFF);
    }

    private static void validateChannel(final String name, final int value) {
        if (value < 0 || value > 255) {
            throw new IllegalArgumentException(name + " must be in [0, 255]: " + value);
        }
    }
}
