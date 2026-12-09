package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Reflection axis preset modes supported by a Mirror Relation.
 */
@CubismEditor
public enum MirrorAxisMode {
    /** Vertical reflection across canvas X = 0. */
    CANVAS_X_ZERO,

    /** Horizontal reflection across canvas Y = 0. */
    CANVAS_Y_ZERO,

    /** Vertical reflection across the horizontal midpoint of the paired objects. */
    OBJECT_MIDPOINT_X,

    /** Horizontal reflection across the vertical midpoint of the paired objects. */
    OBJECT_MIDPOINT_Y,

    /** Arbitrary reflection line defined by explicit pivot coordinates and direction angle. */
    CUSTOM
}
