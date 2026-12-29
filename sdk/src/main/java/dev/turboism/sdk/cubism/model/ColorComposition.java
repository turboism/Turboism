package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Version-neutral Cubism drawable color-composition (color blending) mode.
 *
 * <p>Every value mirrors the corresponding Editor {@code ColorComposition} enum
 * constant name. Cubism 5.2 hosts expose only {@link #NORMAL}, {@link #ADD} and
 * {@link #MULTIPLY}; all other values fail closed on those hosts.
 */
@CubismEditor
public enum ColorComposition {
    /** Normal option. */
    NORMAL,
    /** Add option. */
    ADD,
    /** Multiply option. */
    MULTIPLY,
    /** Add r2 tsl option. */
    ADD_R2_TSL,
    /** Add r2 option. */
    ADD_R2,
    /** Darken option. */
    DARKEN,
    /** Multiply r2 option. */
    MULTIPLY_R2,
    /** Colorburn tsl option. */
    COLORBURN_TSL,
    /** Linearburn tsl option. */
    LINEARBURN_TSL,
    /** Lighten option. */
    LIGHTEN,
    /** Screen option. */
    SCREEN,
    /** Colordodge tsl option. */
    COLORDODGE_TSL,
    /** Overlay option. */
    OVERLAY,
    /** Softlight option. */
    SOFTLIGHT,
    /** Hardlight option. */
    HARDLIGHT,
    /** Linearlight tsl option. */
    LINEARLIGHT_TSL,
    /** Hsl hue option. */
    HSL_HUE,
    /** Hsl color option. */
    HSL_COLOR,
    /** Backend did not expose a recognizable composition value. */
    UNKNOWN
}
