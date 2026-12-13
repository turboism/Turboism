package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Immutable RGBA color projected from a Cubism backend. */
@CubismEditor
public record Color(float red, float green, float blue, float alpha) {

    public Color {
        ModelContracts.requireFinite(red, "red");
        ModelContracts.requireFinite(green, "green");
        ModelContracts.requireFinite(blue, "blue");
        ModelContracts.requireFinite(alpha, "alpha");
    }
}
