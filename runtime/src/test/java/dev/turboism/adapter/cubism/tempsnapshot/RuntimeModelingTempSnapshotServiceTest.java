package dev.turboism.adapter.cubism.tempsnapshot;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.TempSnapshotVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class RuntimeModelingTempSnapshotServiceTest {

    private static final int PUBLIC = Modifier.PUBLIC;
    private static final int PUBLIC_STATIC = Modifier.PUBLIC | Modifier.STATIC;

    private static final RuntimeModelingTempSnapshotService.EdtExecutor DIRECT_EDT =
            new RuntimeModelingTempSnapshotService.EdtExecutor() {
                @Override
                public <T> T run(final java.util.function.Supplier<T> action) {
                    return action.get();
                }
            };

    public static final class FakeImageEntity {
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }
    }

    public static final class FakeSlotEntry {
        FakeImageEntity entity;
        Object texture;

        public FakeImageEntity getImageEntity() {
            return entity;
        }

        public Object getTexture() {
            return texture;
        }
    }

    public static final class FakeTempSnapshotData {
        final List<FakeSlotEntry> slots = new ArrayList<>();
        boolean saveRequested;
        int requestedSlot = -1;

        FakeTempSnapshotData() {
            for (int i = 0; i < ModelingTempSnapshotService.SLOT_COUNT; i++) {
                slots.add(new FakeSlotEntry());
            }
        }

        public List<FakeSlotEntry> getSlots() {
            return slots;
        }

        public boolean isSaveRequested() {
            return saveRequested;
        }

        public int getRequestedSlot() {
            return requestedSlot;
        }
    }

    public static class FakeViewContext {
        final FakeTempSnapshotData data = new FakeTempSnapshotData();

        public FakeTempSnapshotData getTempSnapShotData() {
            return data;
        }
    }

    public static final class FakeModelingViewContext extends FakeViewContext {}

    public static final class FakeAnimationViewContext extends FakeViewContext {}

    public static final class FakeAppController {
        static FakeAppController instance;
        Object currentViewContext;

        public static FakeAppController getInstance() {
            return instance;
        }

        public Object getCurrentViewContext() {
            return currentViewContext;
        }
    }

    public static final class FakeController {
        public static FakeController INSTANCE = new FakeController();
        boolean completeSaveImmediately = true;
        final List<Integer> savedSlots = new ArrayList<>();
        final List<Integer> toggledSlots = new ArrayList<>();

        public void save(final Object viewContext, final int slot) {
            savedSlots.add(slot);
            final FakeTempSnapshotData data = ((FakeViewContext) viewContext).data;
            if (completeSaveImmediately) {
                data.saveRequested = false;
                data.requestedSlot = -1;
                final FakeSlotEntry entry = data.slots.get(slot);
                entry.entity = new FakeImageEntity();
                entry.texture = new Object();
            } else {
                data.saveRequested = true;
                data.requestedSlot = slot;
            }
        }

        public void toggleShow(final Object viewContext, final int slot) {
            toggledSlots.add(slot);
            final FakeTempSnapshotData data = ((FakeViewContext) viewContext).data;
            final FakeSlotEntry target = data.slots.get(slot);
            if (target.entity == null) {
                return;
            }
            final boolean wasVisible = target.entity.isEnabled();
            for (final FakeSlotEntry entry : data.slots) {
                if (entry.entity != null) {
                    entry.entity.setEnabled(false);
                }
            }
            if (!wasVisible) {
                target.entity.setEnabled(true);
            }
        }
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String desc(final Class<?> type) {
        return "L" + internalName(type) + ";";
    }

    static List<StaticSelector> buildSelectors() {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.staticMethod(
                "cubism.temp-snapshot.app-controller.instance",
                internalName(FakeAppController.class),
                "getInstance",
                "()" + desc(FakeAppController.class),
                PUBLIC_STATIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.app-controller.current-view-context",
                internalName(FakeAppController.class),
                "getCurrentViewContext",
                "()Ljava/lang/Object;",
                PUBLIC));
        selectors.add(StaticSelector.classSelector(
                "cubism.temp-snapshot.modeling-view.class", internalName(FakeModelingViewContext.class)));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.view-context.get-data",
                internalName(FakeViewContext.class),
                "getTempSnapShotData",
                "()" + desc(FakeTempSnapshotData.class),
                PUBLIC));
        selectors.add(StaticSelector.field(
                "cubism.temp-snapshot.controller.instance",
                internalName(FakeController.class),
                "INSTANCE",
                desc(FakeController.class),
                PUBLIC_STATIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.controller.save",
                internalName(FakeController.class),
                "save",
                "(Ljava/lang/Object;I)V",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.controller.toggle-show",
                internalName(FakeController.class),
                "toggleShow",
                "(Ljava/lang/Object;I)V",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.data.get-slots",
                internalName(FakeTempSnapshotData.class),
                "getSlots",
                "()Ljava/util/List;",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.data.is-save-requested",
                internalName(FakeTempSnapshotData.class),
                "isSaveRequested",
                "()Z",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.data.get-requested-slot",
                internalName(FakeTempSnapshotData.class),
                "getRequestedSlot",
                "()I",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.slot-entry.get-image-entity",
                internalName(FakeSlotEntry.class),
                "getImageEntity",
                "()" + desc(FakeImageEntity.class),
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.slot-entry.get-texture",
                internalName(FakeSlotEntry.class),
                "getTexture",
                "()Ljava/lang/Object;",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.entity.get-enabled",
                internalName(FakeImageEntity.class),
                "isEnabled",
                "()Z",
                PUBLIC));
        selectors.add(StaticSelector.method(
                "cubism.temp-snapshot.entity.set-enabled",
                internalName(FakeImageEntity.class),
                "setEnabled",
                "(Z)V",
                PUBLIC));
        return selectors;
    }

    private static RuntimeModelingTempSnapshotService newService() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                TempSnapshotVerificationManifest.ADAPTER_SLICE_ID,
                TempSnapshotVerificationManifest.CAPABILITY_IDS,
                buildSelectors(),
                RuntimeModelingTempSnapshotServiceTest.class.getClassLoader());
        return new RuntimeModelingTempSnapshotService(resolver, DIRECT_EDT);
    }

    @Test
    void nullResolverFailsClosed() {
        try (RuntimeModelingTempSnapshotService service = new RuntimeModelingTempSnapshotService(null, DIRECT_EDT)) {
            assertFalse(service.isAvailable());
            assertFalse(service.state().available());
            assertEquals(
                    TempSnapshotOperationStatus.UNAVAILABLE, service.save(0).status());
            assertEquals(
                    TempSnapshotOperationStatus.UNAVAILABLE, service.show(0).status());
            assertEquals(
                    TempSnapshotOperationStatus.UNAVAILABLE, service.toggle(0).status());
            assertEquals(TempSnapshotOperationStatus.UNAVAILABLE, service.hide().status());
        }
    }

    @Test
    void failsClosedOutsideModelingView() {
        FakeController.INSTANCE = new FakeController();
        FakeAppController.instance = new FakeAppController();
        FakeAppController.instance.currentViewContext = new FakeAnimationViewContext();

        try (RuntimeModelingTempSnapshotService service = newService()) {
            assertTrue(service.isAvailable());
            final TempSnapshotState state = service.state();
            assertFalse(state.available());
            assertFalse(state.modelingViewActive());
            assertEquals(
                    TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    service.save(0).status());
            assertEquals(
                    TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    service.show(0).status());
            assertEquals(
                    TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    service.toggle(0).status());
            assertEquals(
                    TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    service.hide().status());
            assertTrue(FakeController.INSTANCE.savedSlots.isEmpty());
            assertTrue(FakeController.INSTANCE.toggledSlots.isEmpty());

            // Also fail closed when no active view or no app controller exists
            FakeAppController.instance.currentViewContext = null;
            assertEquals(
                    TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                    service.save(1).status());
            FakeAppController.instance = null;
            assertFalse(service.state().modelingViewActive());
        }
    }

    @Test
    void supportsAllFourSlotsSaveShowToggleHideAndPendingCaptureState() {
        FakeController.INSTANCE = new FakeController();
        FakeAppController.instance = new FakeAppController();
        FakeAppController.instance.currentViewContext = new FakeModelingViewContext();

        try (RuntimeModelingTempSnapshotService service = newService()) {
            // Invalid slot bounds fail closed
            assertEquals(
                    TempSnapshotOperationStatus.INVALID_SLOT, service.save(-1).status());
            assertEquals(
                    TempSnapshotOperationStatus.INVALID_SLOT, service.show(4).status());
            assertEquals(
                    TempSnapshotOperationStatus.INVALID_SLOT, service.toggle(99).status());

            // Initial empty state
            final TempSnapshotState initial = service.state();
            assertTrue(initial.available());
            assertTrue(initial.modelingViewActive());
            assertEquals(-1, initial.visibleSlotIndex());
            assertEquals(-1, initial.pendingSaveSlotIndex());
            assertEquals(4, initial.slots().size());
            assertEquals(TempSnapshotOperationStatus.NO_OP, service.hide().status());

            // Exercise all 4 slots (0..3)
            for (int slot = 0; slot < ModelingTempSnapshotService.SLOT_COUNT; slot++) {
                assertEquals(
                        TempSnapshotOperationStatus.SLOT_EMPTY,
                        service.show(slot).status());
                assertEquals(
                        TempSnapshotOperationStatus.SLOT_EMPTY,
                        service.toggle(slot).status());

                final TempSnapshotOperationResult saved = service.save(slot);
                assertEquals(TempSnapshotOperationStatus.APPLIED, saved.status());
                assertTrue(saved.succeeded());
                assertTrue(saved.state().slots().get(slot).saved());

                final TempSnapshotOperationResult shown = service.show(slot);
                assertEquals(TempSnapshotOperationStatus.APPLIED, shown.status());
                assertEquals(slot, shown.state().visibleSlotIndex());
                assertTrue(shown.state().slots().get(slot).visible());

                // Idempotent show returns NO_OP
                final TempSnapshotOperationResult shownAgain = service.show(slot);
                assertEquals(TempSnapshotOperationStatus.NO_OP, shownAgain.status());
                assertTrue(shownAgain.succeeded());

                // Toggle hides the currently visible slot
                final TempSnapshotOperationResult toggledOff = service.toggle(slot);
                assertEquals(TempSnapshotOperationStatus.APPLIED, toggledOff.status());
                assertEquals(-1, toggledOff.state().visibleSlotIndex());

                // Toggle again shows it back
                final TempSnapshotOperationResult toggledOn = service.toggle(slot);
                assertEquals(TempSnapshotOperationStatus.APPLIED, toggledOn.status());
                assertEquals(slot, toggledOn.state().visibleSlotIndex());
            }

            // Hide clears whichever slot is currently visible
            final TempSnapshotOperationResult hidden = service.hide();
            assertEquals(TempSnapshotOperationStatus.APPLIED, hidden.status());
            assertEquals(3, hidden.slotIndex());
            assertEquals(-1, hidden.state().visibleSlotIndex());
            assertEquals(TempSnapshotOperationStatus.NO_OP, service.hide().status());

            // Pending save capture state is reported accurately
            FakeController.INSTANCE.completeSaveImmediately = false;
            final TempSnapshotOperationResult pendingSave = service.save(2);
            assertEquals(TempSnapshotOperationStatus.APPLIED, pendingSave.status());
            assertEquals(2, pendingSave.state().pendingSaveSlotIndex());
            final TempSnapshotSlotState slot2 = pendingSave.state().slots().get(2);
            assertTrue(slot2.savePending());
        }
    }
}
