package dev.turboism.sdk.cubism.onionskin;

import dev.turboism.sdk.CubismEditor;

/** Controls which frames contribute ghost poses in Animation Onion Skin mode. */
@CubismEditor(from = "5.0.00")
public enum OnionSkinDisplayTarget {
    /** Sample frames across the configured past and future frame range using the frame interval. */
    ALL_FRAMES,
    /** Display ghosts only at keyframes on the active track. */
    KEYFRAMES_ONLY,
    /** Display fixed ghosts at timeline Onion Skin markers. */
    ONION_SKIN_MARKERS
}
