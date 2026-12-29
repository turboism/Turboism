package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;

/**
 * Safety classification produced by a read-only deletion impact preview.
 *
 * <p>Modeled after structured pre-deletion review gates: callers can proceed automatically on
 * {@link #READY}, should review the impact breakdown and confirm explicitly on
 * {@link #NEEDS_CONFIRMATION}, and must not proceed without changing policy or clearing
 * dependencies on {@link #BLOCKED}.
 */
@CubismEditor(from = "5.0.00")
public enum ModelObjectDeleteStatus {
    /** Deletion affects only the standalone target object with no downstream references. */
    READY,
    /**
     * Deletion is permitted under the requested policy, but cascades to child objects or impacts
     * clipping masks, glue seams, physics bindings, parameter bindings, or aliases.
     */
    NEEDS_CONFIRMATION,
    /**
     * Deletion is disallowed under the requested policy (for example active references under
     * {@link ModelObjectDeletePolicy#REJECT_REFERENCED}, or
     * {@link ModelObjectDeletePolicy#REFLECT_TO_CHILDREN} on a non-deformer).
     */
    BLOCKED
}
