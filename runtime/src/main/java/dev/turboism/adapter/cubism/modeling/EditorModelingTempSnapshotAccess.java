package dev.turboism.adapter.cubism.modeling;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotSlotState;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Verified runtime accessor for Cubism's native 4-slot modeling-view temporary snapshot feature.
 *
 * <p>All host invocations bind through the declarative {@link GeneratedModelingTempSnapshotCallSites}
 * call-site bundle (zero hardcoded obfuscated symbols) and execute synchronously on the Swing EDT
 * with timeout protection via {@link EdtDispatch}. Visibility transitions ({@link #show(int)} and
 * {@link #hide(int)}) inspect live slot state before invoking Cubism's native toggle method so
 * repeated calls remain deterministic and idempotent.</p>
 */
public final class EditorModelingTempSnapshotAccess implements ModelingTempSnapshotService, AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private volatile GeneratedModelingTempSnapshotCallSites callSites;
    private volatile boolean closed;

    /**
     * Creates a new {@code EditorModelingTempSnapshotAccess}.
     *
     * @param resolver verified resolver for the {@code modeling-temp-snapshot} slice
     */
    public EditorModelingTempSnapshotAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public boolean isAvailable() {
        if (closed) {
            return false;
        }
        return dispatchOnEdt("modeling-temp-snapshot.isAvailable", () -> {
            final GeneratedModelingTempSnapshotCallSites sites = callSites();
            final Object view = activeModelingViewOrNull(sites);
            return view != null && sites.viewGetTempSnapshotData().invoke(view) != null;
        });
    }

    @Override
    public ModelingTempSnapshotState state() {
        requireOpen();
        return dispatchOnEdt("modeling-temp-snapshot.read", () -> {
            final GeneratedModelingTempSnapshotCallSites sites = callSites();
            final Object view = activeModelingViewOrNull(sites);
            if (view == null) {
                return ModelingTempSnapshotState.empty(false);
            }
            final Object data = sites.viewGetTempSnapshotData().invoke(view);
            if (data == null) {
                return ModelingTempSnapshotState.empty(true);
            }
            return readStateOnEdt(sites, data);
        });
    }

    @Override
    public ModelingTempSnapshotOperationResult save(final int slotIndex) {
        requireOpen();
        if (!isValidSlot(slotIndex)) {
            return invalidSlotResult(slotIndex);
        }
        return dispatchOnEdt("modeling-temp-snapshot.save", () -> {
            final GeneratedModelingTempSnapshotCallSites sites = callSites();
            final Object view = activeModelingViewOrNull(sites);
            if (view == null) {
                return notModelingViewResult(slotIndex);
            }
            final Object data = sites.viewGetTempSnapshotData().invoke(view);
            if (data == null) {
                return unavailableDataResult(slotIndex);
            }
            final Object manager = sites.managerInstance().readStatic();
            if (manager == null) {
                return unavailableManagerResult(slotIndex, readStateOnEdt(sites, data));
            }
            sites.managerSave().invoke(manager, view, slotIndex);
            final ModelingTempSnapshotState updated = readStateOnEdt(sites, data);
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.SAVED,
                    slotIndex,
                    updated,
                    "Scheduled temporary snapshot save for slot " + slotIndex + ".");
        });
    }

    @Override
    public ModelingTempSnapshotOperationResult show(final int slotIndex) {
        requireOpen();
        if (!isValidSlot(slotIndex)) {
            return invalidSlotResult(slotIndex);
        }
        return dispatchOnEdt("modeling-temp-snapshot.show", () -> {
            final GeneratedModelingTempSnapshotCallSites sites = callSites();
            final Object view = activeModelingViewOrNull(sites);
            if (view == null) {
                return notModelingViewResult(slotIndex);
            }
            final Object data = sites.viewGetTempSnapshotData().invoke(view);
            if (data == null) {
                return unavailableDataResult(slotIndex);
            }
            final ModelingTempSnapshotState current = readStateOnEdt(sites, data);
            final ModelingTempSnapshotSlotState slot = current.slots().get(slotIndex);
            if (!slot.saved()) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.SLOT_EMPTY,
                        slotIndex,
                        current,
                        "Temporary snapshot slot " + slotIndex + " has no saved snapshot.");
            }
            if (slot.visible()) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.NO_OP,
                        slotIndex,
                        current,
                        "Temporary snapshot slot " + slotIndex + " is already visible.");
            }
            final Object manager = sites.managerInstance().readStatic();
            if (manager == null) {
                return unavailableManagerResult(slotIndex, current);
            }
            sites.managerToggleShow().invoke(manager, view, slotIndex);
            final ModelingTempSnapshotState updated = readStateOnEdt(sites, data);
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.SHOWN,
                    slotIndex,
                    updated,
                    "Displayed temporary snapshot slot " + slotIndex + ".");
        });
    }

    @Override
    public ModelingTempSnapshotOperationResult hide(final int slotIndex) {
        requireOpen();
        if (!isValidSlot(slotIndex)) {
            return invalidSlotResult(slotIndex);
        }
        return dispatchOnEdt("modeling-temp-snapshot.hide", () -> {
            final GeneratedModelingTempSnapshotCallSites sites = callSites();
            final Object view = activeModelingViewOrNull(sites);
            if (view == null) {
                return notModelingViewResult(slotIndex);
            }
            final Object data = sites.viewGetTempSnapshotData().invoke(view);
            if (data == null) {
                return unavailableDataResult(slotIndex);
            }
            final ModelingTempSnapshotState current = readStateOnEdt(sites, data);
            final ModelingTempSnapshotSlotState slot = current.slots().get(slotIndex);
            if (!slot.visible()) {
                return new ModelingTempSnapshotOperationResult(
                        ModelingTempSnapshotOperationStatus.NO_OP,
                        slotIndex,
                        current,
                        "Temporary snapshot slot " + slotIndex + " is already hidden.");
            }
            final Object manager = sites.managerInstance().readStatic();
            if (manager == null) {
                return unavailableManagerResult(slotIndex, current);
            }
            sites.managerToggleShow().invoke(manager, view, slotIndex);
            final ModelingTempSnapshotState updated = readStateOnEdt(sites, data);
            return new ModelingTempSnapshotOperationResult(
                    ModelingTempSnapshotOperationStatus.HIDDEN,
                    slotIndex,
                    updated,
                    "Hidden temporary snapshot slot " + slotIndex + ".");
        });
    }

    private ModelingTempSnapshotOperationResult invalidSlotResult(final int slotIndex) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.INVALID_SLOT,
                slotIndex,
                ModelingTempSnapshotState.empty(false),
                "Temporary snapshot slot index must be between 0 and " + (SLOT_COUNT - 1) + " (got " + slotIndex
                        + ").");
    }

    private static ModelingTempSnapshotOperationResult notModelingViewResult(final int slotIndex) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.NOT_MODELING_VIEW,
                slotIndex,
                ModelingTempSnapshotState.empty(false),
                "Modeling temporary snapshots are only available when a modeling view is active.");
    }

    private static ModelingTempSnapshotOperationResult unavailableDataResult(final int slotIndex) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                slotIndex,
                ModelingTempSnapshotState.empty(true),
                "Active modeling view has no temporary snapshot data.");
    }

    private static ModelingTempSnapshotOperationResult unavailableManagerResult(
            final int slotIndex, final ModelingTempSnapshotState state) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                slotIndex,
                state,
                "Cubism temporary snapshot manager singleton is unavailable.");
    }

    private static boolean isValidSlot(final int slotIndex) {
        return slotIndex >= 0 && slotIndex < SLOT_COUNT;
    }

    private static <T> T dispatchOnEdt(final String label, final Supplier<T> task) {
        return EdtDispatch.call(label, task::get);
    }

    private static Object activeModelingViewOrNull(final GeneratedModelingTempSnapshotCallSites sites) {
        final Object appCtrl = sites.appControllerInstance().invokeStatic();
        if (appCtrl == null) {
            return null;
        }
        final Object currentView = sites.appControllerCurrentView().invoke(appCtrl);
        if (currentView == null || !sites.modelingViewClass().isInstance(currentView)) {
            return null;
        }
        return currentView;
    }

    private static ModelingTempSnapshotState readStateOnEdt(
            final GeneratedModelingTempSnapshotCallSites sites, final Object data) {
        final Object rawSlots = sites.dataGetSlots().invoke(data);
        final List<?> hostSlots = rawSlots instanceof List<?> list ? list : List.of();
        final boolean anySavePending =
                Boolean.TRUE.equals(sites.dataIsSavePending().invoke(data));
        final Object rawPendingIndex = sites.dataGetPendingSlot().invoke(data);
        final int rawPendingSlot = rawPendingIndex instanceof Number num ? num.intValue() : -1;
        final int pendingSaveSlotIndex = anySavePending && isValidSlot(rawPendingSlot) ? rawPendingSlot : -1;

        final List<ModelingTempSnapshotSlotState> slots = new ArrayList<>(SLOT_COUNT);
        int visibleSlotIndex = -1;
        for (int i = 0; i < SLOT_COUNT; i++) {
            final Object hostSlot = i < hostSlots.size() ? hostSlots.get(i) : null;
            final Object entity = hostSlot != null ? sites.slotGetEntity().invoke(hostSlot) : null;
            final boolean saved = entity != null;
            final boolean visible =
                    saved && Boolean.TRUE.equals(sites.entityGetEnabled().invoke(entity));
            if (visible && visibleSlotIndex < 0) {
                visibleSlotIndex = i;
            }
            final boolean savePending = pendingSaveSlotIndex == i;
            slots.add(new ModelingTempSnapshotSlotState(i, saved, visible, savePending));
        }
        return new ModelingTempSnapshotState(true, true, slots, visibleSlotIndex, pendingSaveSlotIndex);
    }

    private GeneratedModelingTempSnapshotCallSites callSites() {
        GeneratedModelingTempSnapshotCallSites bound = callSites;
        if (bound == null) {
            synchronized (this) {
                bound = callSites;
                if (bound == null) {
                    requireOpen();
                    bound = GeneratedModelingTempSnapshotCallSites.bind(resolver);
                    callSites = bound;
                }
            }
        }
        return bound;
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("EditorModelingTempSnapshotAccess is closed.");
        }
    }

    @Override
    public void close() {
        closed = true;
        final GeneratedModelingTempSnapshotCallSites bound = callSites;
        callSites = null;
        if (bound != null) {
            bound.close();
        }
    }
}
