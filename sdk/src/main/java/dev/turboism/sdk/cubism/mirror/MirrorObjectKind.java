package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Cubism object categories supported by bidirectional Mirror Relations.
 */
@CubismEditor
public enum MirrorObjectKind {
    /** Native Cubism ArtMesh drawable object. */
    ART_MESH,

    /** Native Cubism Warp Deformer object. */
    WARP_DEFORMER,

    /** Native Cubism Rotation Deformer object. */
    ROTATION_DEFORMER
}
