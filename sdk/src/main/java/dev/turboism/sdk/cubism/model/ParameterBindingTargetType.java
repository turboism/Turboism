package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Supported Editor authoring target families for parameter bindings. */
@CubismEditor
public enum ParameterBindingTargetType {
    /** Art mesh option. */
    ART_MESH,
    /** Warp deformer option. */
    WARP_DEFORMER,
    /** Rotation deformer option. */
    ROTATION_DEFORMER,
    /** Glue seam relation target. */
    GLUE,
    /** Cubism 5.1+ ArtPath target. */
    ART_PATH,
    /** Cubism 5.3+ offscreen Part target. */
    PART,
    /** Cubism 5.3+ Model Alias target. */
    ALIAS
}
