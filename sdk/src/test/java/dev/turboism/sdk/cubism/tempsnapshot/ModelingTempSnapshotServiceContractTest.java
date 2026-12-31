package dev.turboism.sdk.cubism.tempsnapshot;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class ModelingTempSnapshotServiceContractTest {

    @Test
    void unavailableServiceFailsClosedForAllOperations() {
        final ModelingTempSnapshotService service = ModelingTempSnapshotService.unavailable();
        assertFalse(service.isAvailable());

        final TempSnapshotState state = service.state();
        assertFalse(state.available());
        assertFalse(state.modelingViewActive());
        assertEquals(-1, state.visibleSlotIndex());
        assertEquals(-1, state.pendingSaveSlotIndex());
        assertTrue(state.slots().isEmpty());

        for (int slot = 0; slot < ModelingTempSnapshotService.SLOT_COUNT; slot++) {
            final TempSnapshotOperationResult save = service.save(slot);
            assertEquals(TempSnapshotOperationStatus.UNAVAILABLE, save.status());
            assertFalse(save.succeeded());
            assertEquals(slot, save.slotIndex());

            final TempSnapshotOperationResult show = service.show(slot);
            assertEquals(TempSnapshotOperationStatus.UNAVAILABLE, show.status());
            assertFalse(show.succeeded());

            final TempSnapshotOperationResult toggle = service.toggle(slot);
            assertEquals(TempSnapshotOperationStatus.UNAVAILABLE, toggle.status());
            assertFalse(toggle.succeeded());
        }

        final TempSnapshotOperationResult hide = service.hide();
        assertEquals(TempSnapshotOperationStatus.UNAVAILABLE, hide.status());
        assertFalse(hide.succeeded());
        assertEquals(-1, hide.slotIndex());
    }

    @Test
    void slotStateAndOperationResultEnforceInvariants() {
        assertThrows(IllegalArgumentException.class, () -> new TempSnapshotSlotState(-1, false, false, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TempSnapshotSlotState(ModelingTempSnapshotService.SLOT_COUNT, false, false, false));

        final TempSnapshotState state = TempSnapshotState.notModelingView();
        assertFalse(state.available());
        assertFalse(state.modelingViewActive());
        assertTrue(state.slots().isEmpty());

        final TempSnapshotOperationResult applied =
                new TempSnapshotOperationResult(TempSnapshotOperationStatus.APPLIED, 2, state, "applied");
        assertTrue(applied.succeeded());
        final TempSnapshotOperationResult noOp =
                new TempSnapshotOperationResult(TempSnapshotOperationStatus.NO_OP, -1, state, "no-op");
        assertTrue(noOp.succeeded());
        final TempSnapshotOperationResult empty =
                new TempSnapshotOperationResult(TempSnapshotOperationStatus.SLOT_EMPTY, 0, state, "empty");
        assertFalse(empty.succeeded());
        final TempSnapshotOperationResult invalid =
                new TempSnapshotOperationResult(TempSnapshotOperationStatus.INVALID_SLOT, 9, state, "invalid");
        assertFalse(invalid.succeeded());
        final TempSnapshotOperationResult notModeling = new TempSnapshotOperationResult(
                TempSnapshotOperationStatus.NOT_MODELING_VIEW, 1, state, "not modeling");
        assertFalse(notModeling.succeeded());

        assertThrows(NullPointerException.class, () -> new TempSnapshotState(true, true, null, -1, -1));
    }
}
