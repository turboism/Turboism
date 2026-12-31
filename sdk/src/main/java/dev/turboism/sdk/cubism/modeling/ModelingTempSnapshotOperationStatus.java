package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;

/**
 * Outcome status returned by {@link ModelingTempSnapshotService} mutation operations.
 */
@CubismEditor(from = "5.0.00")
public enum ModelingTempSnapshotOperationStatus {

    /** A temporary snapshot capture was scheduled for the requested slot. */
    SAVED,

    /** The requested temporary snapshot slot overlay became visible. */
    SHOWN,

    /** The requested temporary snapshot slot overlay became hidden. */
    HIDDEN,

    /** The requested deterministic visibility state already matched the current slot state. */
    NO_OP,

    /** The requested slot index was outside the valid {@code 0..3} range. */
    INVALID_SLOT,

    /** The requested slot has no saved snapshot and cannot be shown. */
    SLOT_EMPTY,

    /** The active Cubism view is not a modeling view. */
    NOT_MODELING_VIEW,

    /** Modeling temporary snapshot access is unavailable in the current host session. */
    UNAVAILABLE
}
