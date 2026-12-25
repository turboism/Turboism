package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/** Explicit reference handling for structural deletion. */
@CubismEditor
public enum ModelObjectDeletePolicy {
    /** Reject deletion while children, masks, glue relations, or other references still exist. */
    REJECT_REFERENCED,
    /** Delegate dependent-object handling to the native Cubism deletion command. */
    CASCADE,
    /**
     * Reflect a deformer's deformation and parameter keys onto its child objects before deleting
     * the deformer.
     */
    REFLECT_TO_CHILDREN
}
