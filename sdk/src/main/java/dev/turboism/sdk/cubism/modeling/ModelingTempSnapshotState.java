package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of the active modeling view's 4-slot temporary snapshot state.
 *
 * @param available {@code true} if modeling-view temporary snapshots are available on the active view
 * @param modelingViewActive {@code true} if the currently active view is a modeling view
 * @param slots immutable ordered list of all 4 temporary snapshot slot states ({@code 0..3})
 * @param visibleSlotIndex zero-based index of the currently visible slot, or {@code -1} if none
 * @param pendingSaveSlotIndex zero-based index of the slot with a pending capture, or {@code -1} if none
 */
@CubismEditor(from = "5.0.00")
public record ModelingTempSnapshotState(
        boolean available,
        boolean modelingViewActive,
        List<ModelingTempSnapshotSlotState> slots,
        int visibleSlotIndex,
        int pendingSaveSlotIndex) {

    private static final List<ModelingTempSnapshotSlotState> EMPTY_SLOTS = List.of(
            new ModelingTempSnapshotSlotState(0, false, false, false),
            new ModelingTempSnapshotSlotState(1, false, false, false),
            new ModelingTempSnapshotSlotState(2, false, false, false),
            new ModelingTempSnapshotSlotState(3, false, false, false));

    /**
     * Validates slot cardinality, ordering, and index bounds.
     *
     * @param available {@code true} if modeling-view temporary snapshots are available on the active view
     * @param modelingViewActive {@code true} if the currently active view is a modeling view
     * @param slots immutable ordered list of all 4 temporary snapshot slot states ({@code 0..3})
     * @param visibleSlotIndex zero-based index of the currently visible slot, or {@code -1} if none
     * @param pendingSaveSlotIndex zero-based index of the slot with a pending capture, or {@code -1} if none
     */
    public ModelingTempSnapshotState {
        Objects.requireNonNull(slots, "slots");
        if (slots.size() != ModelingTempSnapshotService.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "slots must contain exactly " + ModelingTempSnapshotService.SLOT_COUNT + " entries.");
        }
        slots = List.copyOf(slots);
        for (int i = 0; i < slots.size(); i++) {
            final ModelingTempSnapshotSlotState slot = slots.get(i);
            if (slot.slotIndex() != i) {
                throw new IllegalArgumentException("slots[" + i + "] must have slotIndex " + i + ".");
            }
        }
        if (visibleSlotIndex < -1 || visibleSlotIndex >= ModelingTempSnapshotService.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "visibleSlotIndex must be -1 or in 0..3 (got " + visibleSlotIndex + ").");
        }
        if (pendingSaveSlotIndex < -1 || pendingSaveSlotIndex >= ModelingTempSnapshotService.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "pendingSaveSlotIndex must be -1 or in 0..3 (got " + pendingSaveSlotIndex + ").");
        }
    }

    /**
     * Returns an unavailable temporary snapshot state with 4 empty slots.
     *
     * @param modelingViewActive {@code true} if a modeling view is active despite unavailability
     * @return immutable unavailable state snapshot
     */
    @CubismEditor(from = "5.0.00")
    public static ModelingTempSnapshotState empty(final boolean modelingViewActive) {
        return new ModelingTempSnapshotState(false, modelingViewActive, EMPTY_SLOTS, -1, -1);
    }
}
