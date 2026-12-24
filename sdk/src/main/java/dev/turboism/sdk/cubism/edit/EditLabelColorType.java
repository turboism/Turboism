package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;

/** Palette-entry label colors understood by the editor, matching the official enumeration. */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public enum EditLabelColorType {
    /** Undefined option. */
    UNDEFINED,
    /** Red option. */
    RED,
    /** Orange option. */
    ORANGE,
    /** Yellow option. */
    YELLOW,
    /** Green option. */
    GREEN,
    /** Blue option. */
    BLUE,
    /** Purple option. */
    PURPLE,
    /** Gray option. */
    GRAY,
    /** Custom option. */
    CUSTOM
}
