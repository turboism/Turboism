package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Object kind that can carry a {@code CRotate3DExtension} binding.
 */
@CubismEditor(from = "5.1.00")
public enum Rotate3DTargetKind {
    /** Warp Deformer target. */
    WARP_DEFORMER,
    /** Rotation Deformer target. */
    ROTATION_DEFORMER,
    /** ArtMesh drawable target. */
    ART_MESH,
    /** ArtPath target. */
    ART_PATH
}
