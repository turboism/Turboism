package dev.turboism.sdk.cubism.tempsnapshot;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Structured result of a modeling-view temporary snapshot operation.
 *
 * @param status outcome status of the operation
 * @param slotIndex zero-based target slot index ({@code 0..3}), or {@code -1} when not slot-specific
 * @param state refreshed temporary snapshot state captured after the operation
 * @param detail bounded human-readable description of the outcome
 */
@CubismEditor(from = "5.0.00")
public record TempSnapshotOperationResult(
        TempSnapshotOperationStatus status, int slotIndex, TempSnapshotState state, String detail) {

    /**
     * Validates non-null result components.
     *
     * @param status outcome status of the operation
     * @param slotIndex zero-based target slot index ({@code 0..3}), or {@code -1} when not slot-specific
     * @param state refreshed temporary snapshot state captured after the operation
     * @param detail bounded human-readable description of the outcome
     */
    public TempSnapshotOperationResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(detail, "detail");
    }

    /**
     * Returns whether the operation succeeded (either applied or already satisfied as a no-op).
     *
     * @return {@code true} for {@link TempSnapshotOperationStatus#APPLIED} or
     *     {@link TempSnapshotOperationStatus#NO_OP}
     */
    public boolean succeeded() {
        return status == TempSnapshotOperationStatus.APPLIED || status == TempSnapshotOperationStatus.NO_OP;
    }
}
