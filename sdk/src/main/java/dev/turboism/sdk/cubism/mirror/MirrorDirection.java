package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;

/**
 * Direction of a one-shot full synchronization between the two objects in a Mirror Relation.
 */
@CubismEditor
public enum MirrorDirection {
    /** Propagate parameters and deformations from the left (A) object onto the right (B) object. */
    LEFT_TO_RIGHT,

    /** Propagate parameters and deformations from the right (B) object onto the left (A) object. */
    RIGHT_TO_LEFT
}
