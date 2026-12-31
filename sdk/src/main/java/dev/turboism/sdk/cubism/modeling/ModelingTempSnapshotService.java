package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;

/**
 * Service for inspecting and controlling Cubism's native 4-slot modeling-view temporary snapshots.
 *
 * <p>All reads and writes execute synchronously on the Swing EDT with timeout protection against
 * the active {@code CEViewContext_ModelingView}. Show and hide operations are deterministic and
 * idempotent: showing an already-visible slot or hiding an already-hidden slot returns
 * {@link ModelingTempSnapshotOperationStatus#NO_OP} without toggling the overlay.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ModelingTempSnapshotService {

    /** Number of native temporary snapshot slots supported by Cubism modeling views ({@code 0..3}). */
    int SLOT_COUNT = 4;

    /**
     * Returns whether modeling-view temporary snapshots are currently available for the active view.
     *
     * @return {@code true} if the verified temporary-snapshot adapter is bound and a modeling view
     *     is active
     */
    @CubismEditor(from = "5.0.00")
    boolean isAvailable();

    /**
     * Reads the current on-demand state of all 4 modeling-view temporary snapshot slots.
     *
     * @return immutable snapshot of temporary snapshot availability and slot states
     */
    @CubismEditor(from = "5.0.00")
    ModelingTempSnapshotState state();

    /**
     * Schedules capturing the current modeling canvas deformation into the specified slot.
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @return structured operation result with the updated state
     */
    @CubismEditor(from = "5.0.00")
    ModelingTempSnapshotOperationResult save(int slotIndex);

    /**
     * Deterministically displays the temporary snapshot overlay stored in {@code slotIndex}.
     *
     * <p>If the slot is already visible, returns {@link ModelingTempSnapshotOperationStatus#NO_OP}.
     * If the slot has no saved snapshot, returns {@link ModelingTempSnapshotOperationStatus#SLOT_EMPTY}.</p>
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @return structured operation result with the updated state
     */
    @CubismEditor(from = "5.0.00")
    ModelingTempSnapshotOperationResult show(int slotIndex);

    /**
     * Deterministically hides the temporary snapshot overlay for {@code slotIndex}.
     *
     * <p>If the slot is already hidden (or empty), returns
     * {@link ModelingTempSnapshotOperationStatus#NO_OP} without toggling visibility.</p>
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @return structured operation result with the updated state
     */
    @CubismEditor(from = "5.0.00")
    ModelingTempSnapshotOperationResult hide(int slotIndex);

    /**
     * Deterministically sets visibility of the specified temporary snapshot slot.
     *
     * @param slotIndex zero-based temporary snapshot slot index ({@code 0..3})
     * @param visible {@code true} to show the slot overlay, {@code false} to hide it
     * @return structured operation result with the updated state
     */
    @CubismEditor(from = "5.0.00")
    default ModelingTempSnapshotOperationResult setVisible(final int slotIndex, final boolean visible) {
        return visible ? show(slotIndex) : hide(slotIndex);
    }
}
