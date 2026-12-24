package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;

/**
 * Color-blend modes understood by the editor, matching the official enumeration.
 *
 * <p>{@link #ADD_5_2} and {@link #MULTIPLY_5_2} are the pre-5.3 blend semantics retained for
 * compatibility; the editor converts them on load depending on model version.
 */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public enum EditColorBlend {
    /** Normal option. */
    NORMAL,
    /** Add option. */
    ADD,
    /** Add glow option. */
    ADD_GLOW,
    /** Darken option. */
    DARKEN,
    /** Multiply option. */
    MULTIPLY,
    /** Color burn option. */
    COLOR_BURN,
    /** Linear burn option. */
    LINEAR_BURN,
    /** Lighten option. */
    LIGHTEN,
    /** Screen option. */
    SCREEN,
    /** Color dodge option. */
    COLOR_DODGE,
    /** Overlay option. */
    OVERLAY,
    /** Soft light option. */
    SOFT_LIGHT,
    /** Hard light option. */
    HARD_LIGHT,
    /** Linear light option. */
    LINEAR_LIGHT,
    /** Hue option. */
    HUE,
    /** Color option. */
    COLOR,
    /** Add 5 2 option. */
    ADD_5_2,
    /** Multiply 5 2 option. */
    MULTIPLY_5_2
}
