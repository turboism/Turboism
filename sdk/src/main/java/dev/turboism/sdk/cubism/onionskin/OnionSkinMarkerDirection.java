package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;

/** Navigation direction when jumping between timeline Onion Skin markers. */
@CubismEditor(from = "5.0.00")
public enum OnionSkinMarkerDirection {
    /** Jump to the nearest Onion Skin marker before the current frame. */
    PREVIOUS,
    /** Jump to the nearest Onion Skin marker after the current frame. */
    NEXT
}
