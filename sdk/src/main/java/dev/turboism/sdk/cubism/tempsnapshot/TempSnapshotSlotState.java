package dev.turboism.sdk.cubism.tempsnapshot;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable state of one modeling-view temporary snapshot slot ({@code 0..3}).
 *
 * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
 * @param saved {@code true} when this slot currently holds a captured temporary snapshot image
 * @param visible {@code true} when this slot's temporary snapshot overlay is currently enabled
 * @param savePending {@code true} when a save request is queued for capture on the next render pass
 */
@CubismEditor(from = "5.0.00")
public record TempSnapshotSlotState(int slotIndex, boolean saved, boolean visible, boolean savePending) {

    /**
     * Validates that {@code slotIndex} is within the 4 native modeling-view slots.
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @param saved {@code true} when this slot currently holds a captured temporary snapshot image
     * @param visible {@code true} when this slot's temporary snapshot overlay is currently enabled
     * @param savePending {@code true} when a save request is queued for capture on the next render pass
     */
    public TempSnapshotSlotState {
        if (slotIndex < 0 || slotIndex >= ModelingTempSnapshotService.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "slotIndex must be in [0, " + (ModelingTempSnapshotService.SLOT_COUNT - 1) + "]: " + slotIndex);
        }
    }
}
