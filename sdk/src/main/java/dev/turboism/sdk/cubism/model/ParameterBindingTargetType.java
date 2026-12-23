package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Supported Editor authoring target families for parameter bindings. */
@CubismEditor
public enum ParameterBindingTargetType {
    ART_MESH,
    WARP_DEFORMER,
    ROTATION_DEFORMER,
    /** Glue seam relation target. */
    GLUE,
    /** Cubism 5.1+ ArtPath target. */
    ART_PATH
}
