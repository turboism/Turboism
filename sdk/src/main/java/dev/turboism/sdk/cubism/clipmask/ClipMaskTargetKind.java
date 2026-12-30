package dev.turboism.sdk.cubism.clipmask;

import dev.turboism.sdk.CubismEditor;

/**
 * Kind of Cubism model object that can be clipped by a clipping mask.
 */
@CubismEditor(from = "5.0.00")
public enum ClipMaskTargetKind {
    /** ArtMesh drawable target (Cubism 5.0.00+). */
    ART_MESH,
    /** ArtPath drawable target (Cubism 5.0.00+). */
    ART_PATH,
    /** Offscreen-rendered Part target (Cubism 5.3.00+). */
    PART,
    /** Offscreen-rendered Alias target (Cubism 5.3.00+). */
    ALIAS
}
