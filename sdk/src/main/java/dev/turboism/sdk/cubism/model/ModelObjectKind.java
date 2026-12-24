package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Stable model-object families exposed to automation and plugins. */
@CubismEditor
public enum ModelObjectKind {
    /** Part option. */
    PART,
    /** Art mesh option. */
    ART_MESH,
    /** Warp deformer option. */
    WARP_DEFORMER,
    /** Rotation deformer option. */
    ROTATION_DEFORMER,
    /** Glue option. */
    GLUE,
    /** Cubism 5 ArtPath drawable object. */
    ART_PATH,
    /** Cubism 5.3+ Model Alias reference object. */
    ALIAS
}
