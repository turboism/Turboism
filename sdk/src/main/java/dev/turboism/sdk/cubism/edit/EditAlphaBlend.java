package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;

/** Alpha-composition modes understood by the editor, matching the official enumeration. */
@CubismEditor(from = "5.1.00", to = "5.3.99")
public enum EditAlphaBlend {
    /** Over option. */
    OVER,
    /** Atop option. */
    ATOP,
    /** Out option. */
    OUT,
    /** Conjoint option. */
    CONJOINT,
    /** Disjoint option. */
    DISJOINT
}
