package dev.turboism.adapter.cubism.modeling;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

final class EditorModelingTempSnapshotAccessTest {

    private static final String SLICE_ID = "modeling-temp-snapshot";

    @BeforeEach
    void resetFakeHost() {
        FakeAppController.reset();
        FakeManager.reset();
    }

    @Test
    void supportsSaveShowHideAndDeterministicIdempotencyAcrossAllFourSlotsOnEdt() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentView = view;

        try (EditorModelingTempSnapshotAccess access = new EditorModelingTempSnapshotAccess(resolver())) {
            assertTrue(access.isAvailable());
            final ModelingTempSnapshotState initial = access.state();
            assertTrue(initial.available());
            assertTrue(initial.modelingViewActive());
            assertEquals(4, initial.slots().size());
            assertEquals(-1, initial.visibleSlotIndex());
            assertEquals(-1, initial.pendingSaveSlotIndex());
            assertTrue(FakeAppController.allCallsOnEdt.get());

            for (int slot = 0; slot < ModelingTempSnapshotService.SLOT_COUNT; slot++) {
                final int togglesBeforeEmpty = FakeManager.toggleCalls.get();
                final ModelingTempSnapshotOperationResult emptyShow = access.show(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.SLOT_EMPTY, emptyShow.status());
                assertEquals(togglesBeforeEmpty, FakeManager.toggleCalls.get());

                final ModelingTempSnapshotOperationResult emptyHide = access.hide(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.NO_OP, emptyHide.status());
                assertEquals(togglesBeforeEmpty, FakeManager.toggleCalls.get());

                final ModelingTempSnapshotOperationResult saved = access.save(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.SAVED, saved.status());
                assertEquals(slot, saved.slotIndex());
                assertTrue(saved.state().slots().get(slot).saved());
                assertTrue(saved.state().slots().get(slot).savePending());
                assertEquals(slot, saved.state().pendingSaveSlotIndex());

                final ModelingTempSnapshotOperationResult shown = access.show(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.SHOWN, shown.status());
                assertTrue(shown.state().slots().get(slot).visible());
                assertEquals(slot, shown.state().visibleSlotIndex());

                final int toggleCountAfterShow = FakeManager.toggleCalls.get();
                final ModelingTempSnapshotOperationResult shownAgain = access.show(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.NO_OP, shownAgain.status());
                assertEquals(toggleCountAfterShow, FakeManager.toggleCalls.get());

                final ModelingTempSnapshotOperationResult hidden = access.hide(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.HIDDEN, hidden.status());
                assertFalse(hidden.state().slots().get(slot).visible());
                assertEquals(-1, hidden.state().visibleSlotIndex());

                final int toggleCountAfterHide = FakeManager.toggleCalls.get();
                final ModelingTempSnapshotOperationResult hiddenAgain = access.hide(slot);
                assertEquals(ModelingTempSnapshotOperationStatus.NO_OP, hiddenAgain.status());
                assertEquals(toggleCountAfterHide, FakeManager.toggleCalls.get());
            }

            assertTrue(FakeManager.allCallsOnEdt.get());
        }
    }

    @Test
    void rejectsOutOfRangeSlotsAndHandlesNonModelingView() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentView = view;

        try (EditorModelingTempSnapshotAccess access = new EditorModelingTempSnapshotAccess(resolver())) {
            assertEquals(
                    ModelingTempSnapshotOperationStatus.INVALID_SLOT,
                    access.save(-1).status());
            assertEquals(
                    ModelingTempSnapshotOperationStatus.INVALID_SLOT,
                    access.show(4).status());
            assertEquals(
                    ModelingTempSnapshotOperationStatus.INVALID_SLOT,
                    access.hide(99).status());

            FakeAppController.currentView = new FakeAnimationView();
            assertFalse(access.isAvailable());
            final ModelingTempSnapshotState nonModelingState = access.state();
            assertFalse(nonModelingState.available());
            assertFalse(nonModelingState.modelingViewActive());
            assertEquals(
                    ModelingTempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    access.save(0).status());
            assertEquals(
                    ModelingTempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    access.show(0).status());
            assertEquals(
                    ModelingTempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    access.hide(0).status());
        }
    }

    @Test
    void coordinatorHandlesDisconnectedConnectedAndClosedLifecycle() {
        final FakeModelingView view = new FakeModelingView();
        FakeAppController.currentView = view;

        final ModelingTempSnapshotCoordinator coordinator = new ModelingTempSnapshotCoordinator();
        assertFalse(coordinator.isAvailable());
        assertFalse(coordinator.state().available());
        assertEquals(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                coordinator.save(0).status());
        assertEquals(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                coordinator.show(0).status());
        assertEquals(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                coordinator.hide(0).status());

        coordinator.connect(resolver());
        assertTrue(coordinator.isAvailable());
        assertEquals(
                ModelingTempSnapshotOperationStatus.SAVED, coordinator.save(1).status());

        coordinator.disconnect();
        assertFalse(coordinator.isAvailable());
        assertEquals(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                coordinator.show(1).status());

        coordinator.close();
        assertThrows(IllegalStateException.class, coordinator::state);
        assertThrows(IllegalStateException.class, () -> coordinator.save(0));
        assertThrows(IllegalStateException.class, () -> coordinator.show(0));
        assertThrows(IllegalStateException.class, () -> coordinator.hide(0));
    }

    private static VerifiedMemberResolver resolver() {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.staticMethod(
                        "cubism.modeling-temp-snapshot.app-controller.instance",
                        internal(FakeAppController.class),
                        "getInstance",
                        "()" + descriptor(FakeAppController.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.app-controller.current-view",
                        internal(FakeAppController.class),
                        "currentView",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.modeling-temp-snapshot.modeling-view.class", internal(FakeModelingView.class)),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.view.get-temp-snapshot-data",
                        internal(FakeModelingView.class),
                        "getTempSnapShotData",
                        "()" + descriptor(FakeTempSnapshotData.class)),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.data.get-slots",
                        internal(FakeTempSnapshotData.class),
                        "slots",
                        "()Ljava/util/List;"),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.data.is-save-pending",
                        internal(FakeTempSnapshotData.class),
                        "isSavePending",
                        "()Z"),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.data.get-pending-slot",
                        internal(FakeTempSnapshotData.class),
                        "pendingSlot",
                        "()I"),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.slot.get-entity",
                        internal(FakeSlot.class),
                        "entity",
                        "()" + descriptor(FakeImageEntity.class)),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.entity.get-enabled",
                        internal(FakeEntity.class),
                        "getEnabled",
                        "()Z"),
                StaticSelector.field(
                        "cubism.modeling-temp-snapshot.manager.instance",
                        internal(FakeManager.class),
                        "INSTANCE",
                        descriptor(FakeManager.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.manager.save",
                        internal(FakeManager.class),
                        "save",
                        "(" + descriptor(FakeModelingView.class) + "I)V"),
                StaticSelector.method(
                        "cubism.modeling-temp-snapshot.manager.toggle-show",
                        internal(FakeManager.class),
                        "toggleShow",
                        "(" + descriptor(FakeModelingView.class) + "I)V"));
        return TestVerifiedResolvers.create(
                "5.3.05",
                SLICE_ID,
                Set.of(SLICE_ID),
                selectors,
                EditorModelingTempSnapshotAccessTest.class.getClassLoader());
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String descriptor(final Class<?> type) {
        return "L" + internal(type) + ";";
    }

    public static final class FakeAppController {
        private static final FakeAppController SINGLETON = new FakeAppController();
        static volatile Object currentView;
        static final AtomicBoolean allCallsOnEdt = new AtomicBoolean(true);

        static void reset() {
            currentView = null;
            allCallsOnEdt.set(true);
        }

        public static FakeAppController getInstance() {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallsOnEdt.set(false);
            }
            return SINGLETON;
        }

        public Object currentView() {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallsOnEdt.set(false);
            }
            return currentView;
        }
    }

    public static final class FakeAnimationView {}

    public static final class FakeModelingView {
        private final FakeTempSnapshotData data = new FakeTempSnapshotData();

        public FakeTempSnapshotData getTempSnapShotData() {
            return data;
        }
    }

    public static final class FakeTempSnapshotData {
        private final List<FakeSlot> slots = new ArrayList<>();
        boolean savePending;
        int pendingSlot = -1;

        FakeTempSnapshotData() {
            for (int i = 0; i < ModelingTempSnapshotService.SLOT_COUNT; i++) {
                slots.add(new FakeSlot());
            }
        }

        public List<FakeSlot> slots() {
            return slots;
        }

        public boolean isSavePending() {
            return savePending;
        }

        public int pendingSlot() {
            return pendingSlot;
        }
    }

    public static final class FakeSlot {
        FakeImageEntity entity;

        public FakeImageEntity entity() {
            return entity;
        }
    }

    public static class FakeEntity {
        boolean enabled;

        public final boolean getEnabled() {
            return enabled;
        }
    }

    public static final class FakeImageEntity extends FakeEntity {}

    public static final class FakeManager {
        public static final FakeManager INSTANCE = new FakeManager();
        static final AtomicInteger saveCalls = new AtomicInteger();
        static final AtomicInteger toggleCalls = new AtomicInteger();
        static final AtomicBoolean allCallsOnEdt = new AtomicBoolean(true);

        static void reset() {
            saveCalls.set(0);
            toggleCalls.set(0);
            allCallsOnEdt.set(true);
        }

        public void save(final FakeModelingView view, final int slotIndex) {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallsOnEdt.set(false);
            }
            saveCalls.incrementAndGet();
            final FakeTempSnapshotData data = view.getTempSnapShotData();
            data.savePending = true;
            data.pendingSlot = slotIndex;
            final FakeSlot slot = data.slots().get(slotIndex);
            if (slot.entity == null) {
                slot.entity = new FakeImageEntity();
            }
        }

        public void toggleShow(final FakeModelingView view, final int slotIndex) {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallsOnEdt.set(false);
            }
            toggleCalls.incrementAndGet();
            final FakeTempSnapshotData data = view.getTempSnapShotData();
            final FakeSlot target = data.slots().get(slotIndex);
            if (target.entity == null) {
                return;
            }
            final boolean nextVisible = !target.entity.enabled;
            for (final FakeSlot slot : data.slots()) {
                if (slot.entity != null) {
                    slot.entity.enabled = false;
                }
            }
            target.entity.enabled = nextVisible;
        }
    }
}
