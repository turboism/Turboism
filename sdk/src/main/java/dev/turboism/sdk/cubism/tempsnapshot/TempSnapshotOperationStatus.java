package dev.turboism.sdk.cubism.tempsnapshot;

import dev.turboism.sdk.CubismEditor;

/**
 * Outcome status of a modeling-view temporary snapshot operation.
 */
@CubismEditor(from = "5.0.00")
public enum TempSnapshotOperationStatus {
    /** The operation was dispatched to Cubism Editor or updated snapshot visibility. */
    APPLIED,
    /** The requested visibility state already matched, so no change was necessary. */
    NO_OP,
    /** The target slot has no saved snapshot yet and cannot be shown or toggled. */
    SLOT_EMPTY,
    /** The active Cubism Editor view is not a modeling view (fail-closed). */
    NOT_MODELING_VIEW,
    /** The native temporary snapshot host slice is unavailable on this host (fail-closed). */
    UNAVAILABLE,
    /** The requested slot index is outside the valid {@code 0..3} range. */
    INVALID_SLOT
}
