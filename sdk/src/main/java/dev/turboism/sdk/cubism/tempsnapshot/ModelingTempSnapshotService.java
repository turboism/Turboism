package dev.turboism.sdk.cubism.tempsnapshot;

import dev.turboism.sdk.CubismEditor;

/**
 * First-class Cubism Editor modeling-view temporary snapshot service ({@code 5.0.00+}).
 *
 * <p>Exposes the 4 native modeling-view temporary snapshot slots ({@code 0..3}) backed by
 * {@code CEViewContext.getTempSnapShotData()} and the native snapshot controller. Operations run
 * on demand on the Cubism Editor EDT and fail closed whenever the host slice is unavailable or
 * the active editor view is not a modeling view.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ModelingTempSnapshotService {

    /** Number of native modeling-view temporary snapshot slots ({@code 0..3}). */
    int SLOT_COUNT = 4;

    /**
     * Returns whether the native modeling-view temporary snapshot slice is verified and bound on
     * the active host.
     *
     * @return {@code true} when available, {@code false} otherwise
     */
    boolean isAvailable();

    /**
     * Reads the current state of all 4 temporary snapshot slots for the active modeling view.
     *
     * @return immutable snapshot state (fail-closed unavailable state outside modeling views)
     */
    TempSnapshotState state();

    /**
     * Requests Cubism Editor to capture the current modeling canvas into the given slot
     * ({@code 0..3}) on the next render pass.
     *
     * @param slotIndex zero-based slot index ({@code 0..3})
     * @return structured operation result with refreshed state
     */
    TempSnapshotOperationResult save(int slotIndex);

    /**
     * Displays the saved temporary snapshot in the given slot ({@code 0..3}), hiding any other
     * currently visible snapshot slot. Returns {@link TempSnapshotOperationStatus#NO_OP} if the
     * slot is already visible, or {@link TempSnapshotOperationStatus#SLOT_EMPTY} if unsaved.
     *
     * @param slotIndex zero-based slot index ({@code 0..3})
     * @return structured operation result with refreshed state
     */
    TempSnapshotOperationResult show(int slotIndex);

    /**
     * Toggles display of the saved temporary snapshot in the given slot ({@code 0..3}) using
     * Cubism Editor's native toggle behavior. Returns {@link TempSnapshotOperationStatus#SLOT_EMPTY}
     * if the slot has no saved snapshot.
     *
     * @param slotIndex zero-based slot index ({@code 0..3})
     * @return structured operation result with refreshed state
     */
    TempSnapshotOperationResult toggle(int slotIndex);

    /**
     * Hides whichever temporary snapshot slot is currently visible. Returns
     * {@link TempSnapshotOperationStatus#NO_OP} if no slot is currently visible.
     *
     * @return structured operation result with refreshed state
     */
    TempSnapshotOperationResult hide();

    /**
     * Returns a fail-closed unavailable service instance.
     *
     * @return unavailable modeling temporary snapshot service
     */
    static ModelingTempSnapshotService unavailable() {
        return UnavailableModelingTempSnapshotService.INSTANCE;
    }
}

final class UnavailableModelingTempSnapshotService implements ModelingTempSnapshotService {

    static final UnavailableModelingTempSnapshotService INSTANCE = new UnavailableModelingTempSnapshotService();

    private UnavailableModelingTempSnapshotService() {}

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public TempSnapshotState state() {
        return TempSnapshotState.unavailable();
    }

    @Override
    public TempSnapshotOperationResult save(final int slotIndex) {
        return unavailableResult(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult show(final int slotIndex) {
        return unavailableResult(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult toggle(final int slotIndex) {
        return unavailableResult(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult hide() {
        return unavailableResult(-1);
    }

    private static TempSnapshotOperationResult unavailableResult(final int slotIndex) {
        return new TempSnapshotOperationResult(
                TempSnapshotOperationStatus.UNAVAILABLE,
                slotIndex,
                TempSnapshotState.unavailable(),
                "Modeling temporary snapshot service is unavailable on this host");
    }
}
