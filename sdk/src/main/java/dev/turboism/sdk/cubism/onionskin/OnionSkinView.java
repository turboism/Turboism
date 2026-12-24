package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;

/** Identifies one Cubism Editor view with independent Onion Skin settings. */
@CubismEditor(from = "5.0.00")
public enum OnionSkinView {
    /** Modeling workspace view. */
    MODELING,
    /** Animation scene timeline view. */
    ANIMATION,
    /** Form Animation view. */
    FORM_ANIMATION
}
