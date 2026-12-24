package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable RGBA color projected from a Cubism backend.
 *
 * @param red the red
 * @param green the green
 * @param blue the blue
 * @param alpha the alpha
 */
@CubismEditor
public record Color(float red, float green, float blue, float alpha) {

    /**
     * Creates a new {@code Color} instance.
     *
     * @param red the red
     * @param green the green
     * @param blue the blue
     * @param alpha the alpha
     */
    public Color {
        ModelContracts.requireFinite(red, "red");
        ModelContracts.requireFinite(green, "green");
        ModelContracts.requireFinite(blue, "blue");
        ModelContracts.requireFinite(alpha, "alpha");
    }
}
