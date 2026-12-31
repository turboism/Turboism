package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Result of a {@link ModelingTempSnapshotService} save, show, or hide operation.
 *
 * @param status deterministic operation status
 * @param slotIndex requested zero-based slot index (may be out of range when {@code status} is
 *     {@link ModelingTempSnapshotOperationStatus#INVALID_SLOT})
 * @param state observed temporary snapshot state after the operation attempt
 * @param detail human-readable diagnostic or confirmation message
 */
@CubismEditor(from = "5.0.00")
public record ModelingTempSnapshotOperationResult(
        ModelingTempSnapshotOperationStatus status, int slotIndex, ModelingTempSnapshotState state, String detail) {

    /**
     * Validates non-null components.
     *
     * @param status deterministic operation status
     * @param slotIndex requested zero-based slot index
     * @param state observed temporary snapshot state after the operation attempt
     * @param detail human-readable diagnostic or confirmation message
     */
    public ModelingTempSnapshotOperationResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(detail, "detail");
    }

    /**
     * Returns whether the operation succeeded (including idempotent no-op outcomes).
     *
     * @return {@code true} when {@link #status()} is {@code SAVED}, {@code SHOWN}, {@code HIDDEN},
     *     or {@code NO_OP}
     */
    @CubismEditor(from = "5.0.00")
    public boolean succeeded() {
        return status == ModelingTempSnapshotOperationStatus.SAVED
                || status == ModelingTempSnapshotOperationStatus.SHOWN
                || status == ModelingTempSnapshotOperationStatus.HIDDEN
                || status == ModelingTempSnapshotOperationStatus.NO_OP;
    }
}
