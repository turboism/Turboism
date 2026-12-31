package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable state snapshot of a single modeling-view temporary snapshot slot ({@code 0..3}).
 *
 * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
 * @param saved {@code true} if the slot currently holds a captured snapshot overlay
 * @param visible {@code true} if the slot's snapshot overlay is currently enabled on the canvas
 * @param savePending {@code true} if a capture into this slot is queued for the next render pass
 */
@CubismEditor(from = "5.0.00")
public record ModelingTempSnapshotSlotState(int slotIndex, boolean saved, boolean visible, boolean savePending) {

    /**
     * Validates slot index bounds and visibility consistency.
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @param saved {@code true} if the slot currently holds a captured snapshot overlay
     * @param visible {@code true} if the slot's snapshot overlay is currently enabled on the canvas
     * @param savePending {@code true} if a capture into this slot is queued for the next render pass
     */
    public ModelingTempSnapshotSlotState {
        if (slotIndex < 0 || slotIndex >= ModelingTempSnapshotService.SLOT_COUNT) {
            throw new IllegalArgumentException("slotIndex must be between 0 and "
                    + (ModelingTempSnapshotService.SLOT_COUNT - 1) + " (got " + slotIndex + ").");
        }
        if (visible && !saved) {
            throw new IllegalArgumentException("An unsaved temporary snapshot slot cannot be visible.");
        }
    }
}
