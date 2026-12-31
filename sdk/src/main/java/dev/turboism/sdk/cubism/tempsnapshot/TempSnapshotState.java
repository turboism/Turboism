package dev.turboism.sdk.cubism.tempsnapshot;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of the 4 native modeling-view temporary snapshot slots.
 *
 * @param available {@code true} when the host snapshot slice is bound and a modeling view is active
 * @param modelingViewActive {@code true} when the active Cubism Editor view is a modeling view
 * @param slots immutable per-slot states (4 entries when {@code available}, empty otherwise)
 * @param visibleSlotIndex zero-based index of the currently visible snapshot slot, or {@code -1} if none
 * @param pendingSaveSlotIndex zero-based index of a slot with a pending save capture, or {@code -1} if none
 */
@CubismEditor(from = "5.0.00")
public record TempSnapshotState(
        boolean available,
        boolean modelingViewActive,
        List<TempSnapshotSlotState> slots,
        int visibleSlotIndex,
        int pendingSaveSlotIndex) {

    private static final TempSnapshotState UNAVAILABLE = new TempSnapshotState(false, false, List.of(), -1, -1);

    /**
     * Defensive copy for {@code slots}.
     *
     * @param available {@code true} when the host snapshot slice is bound and a modeling view is active
     * @param modelingViewActive {@code true} when the active Cubism Editor view is a modeling view
     * @param slots immutable per-slot states (4 entries when {@code available}, empty otherwise)
     * @param visibleSlotIndex zero-based index of the currently visible snapshot slot, or {@code -1} if none
     * @param pendingSaveSlotIndex zero-based index of a slot with a pending save capture, or {@code -1} if none
     */
    public TempSnapshotState {
        slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
    }

    /**
     * Returns an unavailable fail-closed state.
     *
     * @return unavailable temporary snapshot state
     */
    public static TempSnapshotState unavailable() {
        return UNAVAILABLE;
    }

    /**
     * Returns a fail-closed state indicating the host slice is bound but the active view is not a
     * modeling view.
     *
     * @return non-modeling-view temporary snapshot state
     */
    public static TempSnapshotState notModelingView() {
        return UNAVAILABLE;
    }
}
