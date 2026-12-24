package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Version-neutral Cubism drawable blend mode. */
@CubismEditor
public enum BlendMode {
    /** Normal option. */
    NORMAL,
    /** Additive option. */
    ADDITIVE,
    /** Multiplicative option. */
    MULTIPLICATIVE,
    /** Advanced option. */
    ADVANCED,
    /** Unknown option. */
    UNKNOWN
}
