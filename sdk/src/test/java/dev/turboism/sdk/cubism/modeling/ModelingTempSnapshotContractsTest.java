package dev.turboism.sdk.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

final class ModelingTempSnapshotContractsTest {

    @Test
    void slotStateValidatesBoundsAndVisibilityInvariant() {
        final ModelingTempSnapshotSlotState empty = new ModelingTempSnapshotSlotState(0, false, false, false);
        assertEquals(0, empty.slotIndex());
        assertFalse(empty.saved());
        assertFalse(empty.visible());
        assertFalse(empty.savePending());

        final ModelingTempSnapshotSlotState visible = new ModelingTempSnapshotSlotState(3, true, true, false);
        assertEquals(3, visible.slotIndex());
        assertTrue(visible.saved());
        assertTrue(visible.visible());

        assertThrows(IllegalArgumentException.class, () -> new ModelingTempSnapshotSlotState(-1, false, false, false));
        assertThrows(IllegalArgumentException.class, () -> new ModelingTempSnapshotSlotState(4, false, false, false));
        assertThrows(IllegalArgumentException.class, () -> new ModelingTempSnapshotSlotState(1, false, true, false));
    }

    @Test
    void stateEmptyHasFourOrderedEmptySlots() {
        final ModelingTempSnapshotState state = ModelingTempSnapshotState.empty(false);
        assertFalse(state.available());
        assertFalse(state.modelingViewActive());
        assertEquals(4, state.slots().size());
        assertEquals(-1, state.visibleSlotIndex());
        assertEquals(-1, state.pendingSaveSlotIndex());
        for (int i = 0; i < ModelingTempSnapshotService.SLOT_COUNT; i++) {
            assertEquals(i, state.slots().get(i).slotIndex());
            assertFalse(state.slots().get(i).saved());
            assertFalse(state.slots().get(i).visible());
            assertFalse(state.slots().get(i).savePending());
        }
    }

    @Test
    void stateValidatesSlotCountAndOrdering() {
        final List<ModelingTempSnapshotSlotState> threeSlots = List.of(
                new ModelingTempSnapshotSlotState(0, false, false, false),
                new ModelingTempSnapshotSlotState(1, false, false, false),
                new ModelingTempSnapshotSlotState(2, false, false, false));
        assertThrows(
                IllegalArgumentException.class, () -> new ModelingTempSnapshotState(true, true, threeSlots, -1, -1));

        final List<ModelingTempSnapshotSlotState> outOfOrder = List.of(
                new ModelingTempSnapshotSlotState(0, false, false, false),
                new ModelingTempSnapshotSlotState(2, false, false, false),
                new ModelingTempSnapshotSlotState(1, false, false, false),
                new ModelingTempSnapshotSlotState(3, false, false, false));
        assertThrows(
                IllegalArgumentException.class, () -> new ModelingTempSnapshotState(true, true, outOfOrder, -1, -1));
    }

    @Test
    void operationResultSucceededClassification() {
        final ModelingTempSnapshotState state = ModelingTempSnapshotState.empty(true);
        assertTrue(new ModelingTempSnapshotOperationResult(ModelingTempSnapshotOperationStatus.SAVED, 0, state, "saved")
                .succeeded());
        assertTrue(new ModelingTempSnapshotOperationResult(ModelingTempSnapshotOperationStatus.SHOWN, 0, state, "shown")
                .succeeded());
        assertTrue(
                new ModelingTempSnapshotOperationResult(ModelingTempSnapshotOperationStatus.HIDDEN, 0, state, "hidden")
                        .succeeded());
        assertTrue(new ModelingTempSnapshotOperationResult(ModelingTempSnapshotOperationStatus.NO_OP, 0, state, "no-op")
                .succeeded());
        assertFalse(new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.INVALID_SLOT, 4, state, "invalid")
                .succeeded());
        assertFalse(new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.SLOT_EMPTY, 0, state, "empty")
                .succeeded());
        assertFalse(new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.NOT_MODELING_VIEW, 0, state, "not modeling")
                .succeeded());
        assertFalse(new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.UNAVAILABLE, 0, state, "unavailable")
                .succeeded());
    }
}
