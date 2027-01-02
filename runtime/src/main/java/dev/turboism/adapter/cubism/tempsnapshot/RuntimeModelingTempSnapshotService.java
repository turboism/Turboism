package dev.turboism.adapter.cubism.tempsnapshot;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotSlotState;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Runtime implementation of {@link ModelingTempSnapshotService} backed by verified Cubism Editor
 * {@code CEViewContext.getTempSnapShotData()} and native temporary snapshot controller bindings.
 *
 * <p>All host class and member access goes strictly through prebound
 * {@link GeneratedTempSnapshotCallSites} derived from {@link VerifiedMemberResolver}. Operations
 * execute on demand on the Swing EDT and fail closed outside modeling views.</p>
 */
public final class RuntimeModelingTempSnapshotService
        implements ModelingTempSnapshotService, AutoCloseable, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    /** Execution strategy for running host snapshot reads and writes on the Swing EDT. */
    @FunctionalInterface
    interface EdtExecutor {
        <T> T run(Supplier<T> action);
    }

    private final GeneratedTempSnapshotCallSites callSites;
    private final EdtExecutor edtExecutor;
    private final ModelingTempSnapshotLifecycleEvents lifecycleEvents;

    /**
     * Creates a runtime modeling temporary snapshot service bound to the given verified resolver.
     *
     * @param resolver verified resolver for the {@code temp-snapshot} slice, or {@code null} for
     *     fail-closed unavailable behavior
     */
    public RuntimeModelingTempSnapshotService(final VerifiedMemberResolver resolver) {
        this(resolver, ModelingTempSnapshotLifecycleEvents.disabled(), RuntimeModelingTempSnapshotService::runOnEdt);
    }

    /**
     * Creates a runtime modeling temporary snapshot service bound to the given verified resolver
     * and lifecycle event publisher.
     *
     * @param resolver verified resolver for the {@code temp-snapshot} slice, or {@code null} for
     *     fail-closed unavailable behavior
     * @param lifecycleEvents session-scoped lifecycle event publisher
     */
    public RuntimeModelingTempSnapshotService(
            final VerifiedMemberResolver resolver, final ModelingTempSnapshotLifecycleEvents lifecycleEvents) {
        this(resolver, lifecycleEvents, RuntimeModelingTempSnapshotService::runOnEdt);
    }

    RuntimeModelingTempSnapshotService(final VerifiedMemberResolver resolver, final EdtExecutor edtExecutor) {
        this(resolver, ModelingTempSnapshotLifecycleEvents.disabled(), edtExecutor);
    }

    RuntimeModelingTempSnapshotService(
            final VerifiedMemberResolver resolver,
            final ModelingTempSnapshotLifecycleEvents lifecycleEvents,
            final EdtExecutor edtExecutor) {
        this.edtExecutor = Objects.requireNonNull(edtExecutor, "edtExecutor");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.callSites = resolver == null ? null : GeneratedTempSnapshotCallSites.bind(resolver);
    }

    @Override
    public boolean isAvailable() {
        return callSites != null;
    }

    @Override
    public boolean isVetoGuarded() {
        return isAvailable();
    }

    @Override
    public TempSnapshotState state() {
        if (callSites == null) {
            return TempSnapshotState.unavailable();
        }
        return edtExecutor.run(() -> {
            final Object viewContext = resolveModelingViewContext();
            if (viewContext == null) {
                return TempSnapshotState.notModelingView();
            }
            return readStateForModelingView(viewContext);
        });
    }

    @Override
    public TempSnapshotOperationResult save(final int slotIndex) {
        if (callSites == null) {
            return unavailable(slotIndex);
        }
        if (!isValidSlot(slotIndex)) {
            return invalidSlot(slotIndex);
        }
        return executeVetoGuardedWrite(
                ModelingTempSnapshotLifecycleEvent.Operation.SAVE,
                slotIndex,
                Optional.empty(),
                () -> edtExecutor.run(() -> {
                    final Object viewContext = resolveModelingViewContext();
                    if (viewContext == null) {
                        return notModelingView(slotIndex);
                    }
                    final Object controller = requireController();
                    callSites.controllerSave().invoke(controller, viewContext, slotIndex);
                    final TempSnapshotState after = readStateForModelingView(viewContext);
                    return new TempSnapshotOperationResult(
                            TempSnapshotOperationStatus.APPLIED,
                            slotIndex,
                            after,
                            "Requested temporary snapshot save for slot " + slotIndex);
                }));
    }

    @Override
    public TempSnapshotOperationResult show(final int slotIndex) {
        if (callSites == null) {
            return unavailable(slotIndex);
        }
        if (!isValidSlot(slotIndex)) {
            return invalidSlot(slotIndex);
        }
        return executeVetoGuardedWrite(
                ModelingTempSnapshotLifecycleEvent.Operation.SHOW,
                slotIndex,
                Optional.empty(),
                () -> edtExecutor.run(() -> {
                    final Object viewContext = resolveModelingViewContext();
                    if (viewContext == null) {
                        return notModelingView(slotIndex);
                    }
                    final TempSnapshotState before = readStateForModelingView(viewContext);
                    if (!before.available() || slotIndex >= before.slots().size()) {
                        return unavailable(slotIndex);
                    }
                    final TempSnapshotSlotState target = before.slots().get(slotIndex);
                    if (!target.saved()) {
                        return new TempSnapshotOperationResult(
                                TempSnapshotOperationStatus.SLOT_EMPTY,
                                slotIndex,
                                before,
                                "Temporary snapshot slot " + slotIndex + " has no saved snapshot");
                    }
                    if (target.visible()) {
                        return new TempSnapshotOperationResult(
                                TempSnapshotOperationStatus.NO_OP,
                                slotIndex,
                                before,
                                "Temporary snapshot slot " + slotIndex + " is already visible");
                    }
                    final Object controller = requireController();
                    callSites.controllerToggleShow().invoke(controller, viewContext, slotIndex);
                    final TempSnapshotState after = readStateForModelingView(viewContext);
                    return new TempSnapshotOperationResult(
                            TempSnapshotOperationStatus.APPLIED,
                            slotIndex,
                            after,
                            "Displayed temporary snapshot slot " + slotIndex);
                }));
    }

    @Override
    public TempSnapshotOperationResult toggle(final int slotIndex) {
        if (callSites == null) {
            return unavailable(slotIndex);
        }
        if (!isValidSlot(slotIndex)) {
            return invalidSlot(slotIndex);
        }
        return executeVetoGuardedWrite(
                ModelingTempSnapshotLifecycleEvent.Operation.TOGGLE,
                slotIndex,
                Optional.empty(),
                () -> edtExecutor.run(() -> {
                    final Object viewContext = resolveModelingViewContext();
                    if (viewContext == null) {
                        return notModelingView(slotIndex);
                    }
                    final TempSnapshotState before = readStateForModelingView(viewContext);
                    if (!before.available() || slotIndex >= before.slots().size()) {
                        return unavailable(slotIndex);
                    }
                    final TempSnapshotSlotState target = before.slots().get(slotIndex);
                    if (!target.saved()) {
                        return new TempSnapshotOperationResult(
                                TempSnapshotOperationStatus.SLOT_EMPTY,
                                slotIndex,
                                before,
                                "Temporary snapshot slot " + slotIndex + " has no saved snapshot");
                    }
                    final Object controller = requireController();
                    callSites.controllerToggleShow().invoke(controller, viewContext, slotIndex);
                    final TempSnapshotState after = readStateForModelingView(viewContext);
                    final String verb = after.visibleSlotIndex() == slotIndex ? "Displayed" : "Hid";
                    return new TempSnapshotOperationResult(
                            TempSnapshotOperationStatus.APPLIED,
                            slotIndex,
                            after,
                            verb + " temporary snapshot slot " + slotIndex);
                }));
    }

    @Override
    public TempSnapshotOperationResult hide() {
        if (callSites == null) {
            return unavailable(-1);
        }
        return executeVetoGuardedWrite(
                ModelingTempSnapshotLifecycleEvent.Operation.HIDE,
                -1,
                Optional.empty(),
                () -> edtExecutor.run(() -> {
                    final Object viewContext = resolveModelingViewContext();
                    if (viewContext == null) {
                        return notModelingView(-1);
                    }
                    final TempSnapshotState before = readStateForModelingView(viewContext);
                    if (!before.available()) {
                        return unavailable(-1);
                    }
                    final int visibleSlot = before.visibleSlotIndex();
                    if (visibleSlot < 0) {
                        return new TempSnapshotOperationResult(
                                TempSnapshotOperationStatus.NO_OP,
                                -1,
                                before,
                                "No temporary snapshot slot is currently visible");
                    }
                    final Object controller = requireController();
                    callSites.controllerToggleShow().invoke(controller, viewContext, visibleSlot);
                    disableAnyRemainingVisibleSlots(viewContext);
                    final TempSnapshotState after = readStateForModelingView(viewContext);
                    return new TempSnapshotOperationResult(
                            TempSnapshotOperationStatus.APPLIED,
                            visibleSlot,
                            after,
                            "Hid temporary snapshot slot " + visibleSlot);
                }));
    }

    private TempSnapshotOperationResult executeVetoGuardedWrite(
            final ModelingTempSnapshotLifecycleEvent.Operation operation,
            final int slotIndex,
            final Optional<String> detail,
            final Supplier<TempSnapshotOperationResult> hostWrite) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            return hostWrite.get();
        }
        final Optional<String> vetoReason = lifecycleEvents.veto(operation, slotIndex, detail);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("tempSnapshots." + operation.name(), vetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> lifecycleEvents.runWithinActiveScope(() -> {
                    lifecycleEvents.before(operation, slotIndex, detail);
                    boolean succeeded = false;
                    try {
                        final TempSnapshotOperationResult result = hostWrite.get();
                        succeeded = result != null && result.succeeded();
                        if (succeeded) {
                            lifecycleEvents.on(operation, slotIndex, detail);
                        }
                        return result;
                    } finally {
                        lifecycleEvents.after(operation, slotIndex, detail, succeeded);
                    }
                }),
                result -> result != null && result.succeeded());
    }

    @Override
    public void close() {
        if (callSites != null) {
            callSites.close();
        }
    }

    private Object resolveModelingViewContext() {
        final Object appCtrl = callSites.appControllerInstance().invokeStatic();
        if (appCtrl == null) {
            return null;
        }
        final Object viewContext = callSites.appControllerCurrentViewContext().invoke(appCtrl);
        if (viewContext == null || !callSites.modelingViewClass().isInstance(viewContext)) {
            return null;
        }
        return viewContext;
    }

    private Object requireController() {
        final Object controller = callSites.controllerInstance().readStatic();
        if (controller == null) {
            throw new IllegalStateException("Temporary snapshot controller singleton is null");
        }
        return controller;
    }

    private TempSnapshotState readStateForModelingView(final Object viewContext) {
        final Object data = callSites.viewContextGetData().invoke(viewContext);
        if (data == null) {
            return TempSnapshotState.unavailable();
        }
        final Object rawSlotsObj = callSites.dataGetSlots().invoke(data);
        final List<?> rawSlots = rawSlotsObj instanceof List<?> list ? list : List.of();
        final boolean saveRequested =
                Boolean.TRUE.equals(callSites.dataIsSaveRequested().invoke(data));
        final Object requestedSlotObj = callSites.dataGetRequestedSlot().invoke(data);
        final int requestedSlot = requestedSlotObj instanceof Number n ? n.intValue() : -1;
        final int pendingSaveSlotIndex = (saveRequested && isValidSlot(requestedSlot)) ? requestedSlot : -1;

        final List<TempSnapshotSlotState> slots = new ArrayList<>(SLOT_COUNT);
        int visibleSlotIndex = -1;
        for (int i = 0; i < SLOT_COUNT; i++) {
            final Object entry = i < rawSlots.size() ? rawSlots.get(i) : null;
            final Object imageEntity =
                    entry == null ? null : callSites.slotEntryGetImageEntity().invoke(entry);
            final boolean saved = imageEntity != null;
            final boolean visible =
                    saved && Boolean.TRUE.equals(callSites.entityGetEnabled().invoke(imageEntity));
            if (visible && visibleSlotIndex < 0) {
                visibleSlotIndex = i;
            }
            slots.add(new TempSnapshotSlotState(i, saved, visible, pendingSaveSlotIndex == i));
        }
        return new TempSnapshotState(true, true, List.copyOf(slots), visibleSlotIndex, pendingSaveSlotIndex);
    }

    private void disableAnyRemainingVisibleSlots(final Object viewContext) {
        final Object data = callSites.viewContextGetData().invoke(viewContext);
        if (data == null) {
            return;
        }
        final Object rawSlotsObj = callSites.dataGetSlots().invoke(data);
        if (!(rawSlotsObj instanceof List<?> rawSlots)) {
            return;
        }
        for (int i = 0; i < Math.min(SLOT_COUNT, rawSlots.size()); i++) {
            final Object entry = rawSlots.get(i);
            final Object imageEntity =
                    entry == null ? null : callSites.slotEntryGetImageEntity().invoke(entry);
            if (imageEntity != null
                    && Boolean.TRUE.equals(callSites.entityGetEnabled().invoke(imageEntity))) {
                callSites.entitySetEnabled().invoke(imageEntity, false);
            }
        }
    }

    private static boolean isValidSlot(final int slotIndex) {
        return slotIndex >= 0 && slotIndex < SLOT_COUNT;
    }

    private TempSnapshotOperationResult invalidSlot(final int slotIndex) {
        return new TempSnapshotOperationResult(
                TempSnapshotOperationStatus.INVALID_SLOT,
                slotIndex,
                state(),
                "Temporary snapshot slot index must be in [0, " + (SLOT_COUNT - 1) + "]: " + slotIndex);
    }

    private static TempSnapshotOperationResult unavailable(final int slotIndex) {
        return new TempSnapshotOperationResult(
                TempSnapshotOperationStatus.UNAVAILABLE,
                slotIndex,
                TempSnapshotState.unavailable(),
                "Modeling temporary snapshot service is unavailable on this host");
    }

    private static TempSnapshotOperationResult notModelingView(final int slotIndex) {
        return new TempSnapshotOperationResult(
                TempSnapshotOperationStatus.NOT_MODELING_VIEW,
                slotIndex,
                TempSnapshotState.notModelingView(),
                "Active Cubism Editor view is not a modeling view");
    }

    private static <T> T runOnEdt(final Supplier<T> action) {
        return EdtDispatch.call("modeling-temp-snapshot", action::get);
    }
}
