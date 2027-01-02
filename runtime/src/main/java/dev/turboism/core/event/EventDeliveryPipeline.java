package dev.turboism.core.event;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkSubmission;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSection;
import dev.turboism.sdk.ui.surface.HostPanelSurface;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.surface.PhysicsSimulatorParameterState;
import dev.turboism.sdk.ui.surface.SlotPosition;
import dev.turboism.sdk.ui.table.HeaderCheckState;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.HostTableRow;
import dev.turboism.sdk.ui.table.HostTableSurface;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Owns the asynchronous delivery lane of one broker session: mailbox admission, drain scheduling,
 * Swing EDT hand-off for {@link EventThreadAffinity#UI} routes, slow-route quarantine gating, and
 * the delivery-time authorization that decides whether a queued event may still run.
 *
 * <p>Authorization is evaluated twice on purpose. The enqueue pass filters what the publisher may
 * route; the drain pass re-evaluates because a grant can be narrowed or revoked while an event
 * waits in the mailbox. Skipping the second check would let a revoked plugin observe an event
 * after its permission was withdrawn.
 *
 * <p>Drains run on the scheduler's event lane with no wall-clock limiter. A slow subscriber is
 * reported and, after consecutive overruns on a non-critical route, quarantined on callback
 * completion instead of interrupted, so a delivery always completes or fails as a whole.
 */
final class EventDeliveryPipeline {

    static final long UNRETAINED_SEQUENCE = 0L;
    static final int MAX_UI_DELIVERIES_PER_EDT_TURN = 32;
    static final long MAX_UI_DELIVERY_TURN_NANOS = TimeUnit.MILLISECONDS.toNanos(8L);
    private static final String OP_TABLE_SET_COLUMN_HEADER_CHECKBOX =
            "cubism.ui.table.surface.set-column-header-checkbox";
    private static final String OP_TABLE_UPDATE_COLUMN_HEADER_CHECKBOX =
            "cubism.ui.table.surface.update-column-header-checkbox";
    private static final String OP_TABLE_APPLY_ROW_ENABLED_STATES = "cubism.ui.table.surface.apply-row-enabled-states";
    private static final String OP_PANEL_ATTACH_SECTIONED_CONTENT = "cubism.ui.panel.surface.attach-sectioned-content";
    private static final String OP_PANEL_UPDATE_SECTIONED_CONTENT = "cubism.ui.panel.surface.update-sectioned-content";
    private static final ThreadLocal<Long> CURRENT_DELIVERY_ROUTE_ID = new ThreadLocal<>();

    /** Returns the active route sequence ID during an in-flight delivery on the current thread, or {@code 0L}. */
    static long currentDeliveryRouteId() {
        final Long routeId = CURRENT_DELIVERY_ROUTE_ID.get();
        return routeId == null ? 0L : routeId;
    }

    private final RuntimeScheduler scheduler;
    private final EventOwnerGenerations generations;
    private final EventSubscriptionRegistry registry;
    private final EventDeliveryDiagnostics diagnostics;
    private final PublicEventRouteCatalog publicRoutes;
    private final RuntimeEventBroker.UiDeferredDispatcher uiDeferredDispatcher;
    private final ConcurrentMap<PluginEventOwnerKey, PermissionChecker> ownerPermissions = new ConcurrentHashMap<>();

    EventDeliveryPipeline(
            final RuntimeScheduler scheduler,
            final EventOwnerGenerations generations,
            final EventSubscriptionRegistry registry,
            final EventDeliveryDiagnostics diagnostics,
            final PublicEventRouteCatalog publicRoutes,
            final RuntimeEventBroker.UiDeferredDispatcher uiDeferredDispatcher) {
        this.scheduler = scheduler;
        this.generations = Objects.requireNonNull(generations, "generations");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.publicRoutes = Objects.requireNonNull(publicRoutes, "publicRoutes");
        this.uiDeferredDispatcher = uiDeferredDispatcher;
    }

    void reportAsyncSubscriberFailure(
            final EventSubscriberFailureRecorder failureRecorder,
            final String programmaticFailureBoundary,
            final PluginEventOwnerKey owner,
            final String eventTypeName,
            final long routeId,
            final int callbackId,
            final String exceptionType,
            final String message) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        if (eventTypeName == null || eventTypeName.isBlank()) {
            return;
        }
        if (generations.find(key) == null) {
            return;
        }
        diagnostics.reportAsyncSubscriberFailed(key, eventTypeName);
        final EventSubscription<? extends EventBus.TurboismEvent> route =
                routeId > 0L ? registry.findBySequence(key, routeId) : null;
        final String operationId;
        if (route != null && route.operationId() != null && !route.operationId().isBlank()) {
            operationId = route.operationId();
        } else if (callbackId >= 0) {
            operationId = programmaticFailureBoundary + "#cb" + callbackId;
        } else {
            operationId = programmaticFailureBoundary;
        }
        final String resolvedExceptionType = exceptionType != null && !exceptionType.isBlank()
                ? exceptionType.trim()
                : "PythonAsyncCallbackException";
        failureRecorder.record(key, operationId, eventTypeName, resolvedExceptionType, false, message);
    }

    /**
     * Binds the permission checker a plugin-facing facade was granted to an event owner.
     *
     * <p>Multiple facades may exist for one owner (the legacy compat bus plus the
     * composition-bound bus), so bindings combine monotonically: an event type is deliverable only
     * when every bound checker permits it. A second, broader facade therefore can never widen the
     * authorization of subscriptions created under a narrower grant.
     */
    void bindOwnerPermissions(final PluginEventOwnerKey owner, final PermissionChecker permissionChecker) {
        ownerPermissions.merge(
                Objects.requireNonNull(owner, "owner"),
                Objects.requireNonNull(permissionChecker, "permissionChecker"),
                (first, second) -> (permission, operation) -> {
                    first.check(permission, operation);
                    second.check(permission, operation);
                });
    }

    /** Releases the facade bindings of one closed generation. */
    void releaseOwner(final PluginEventOwnerKey owner) {
        ownerPermissions.remove(owner);
    }

    /** Routes one event to the exact-type routes that may receive it. */
    <T extends EventBus.TurboismEvent> void publishExact(final T event) {
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription : registry.exactRoute(event.getClass())) {
            if (publicRoutes.mayReceive(subscription.owner(), event.getClass())) {
                enqueue(event, subscription, null, UNRETAINED_SEQUENCE);
            }
        }
    }

    /** Routes one contracted custom envelope event to authorized topic subscribers. */
    void publishCustom(final PluginCustomEvent event) {
        final EventRouteKey routeKey = new EventRouteKey(event.providerId(), event.eventId());
        for (EventSubscription<PluginCustomEvent> subscription : registry.customRoute(routeKey)) {
            if (publicRoutes.mayReceiveCustom(subscription.owner(), event)) {
                enqueue(event, subscription, null, UNRETAINED_SEQUENCE);
            }
        }
    }

    /** Routes one event through the assignable-type plan, which covers root and supertype routes. */
    <T extends EventBus.TurboismEvent> void publishRouted(
            final T event, final RetainedEventKey retentionKey, final long sequence) {
        publishRouted(event, retentionKey, sequence, null);
    }

    /**
     * Routes one event through the assignable-type plan, carrying {@code stillRetained} into every
     * admitted delivery.
     *
     * <p>Retained publications pass their store guard so an eviction that lands between retaining
     * and admitting the snapshot rejects it under the owner mailbox monitor instead of admitting a
     * snapshot that is already gone. The guard travels with the delivery so the drain pass can
     * re-validate it right before the callback runs.
     */
    <T extends EventBus.TurboismEvent> void publishRouted(
            final T event,
            final RetainedEventKey retentionKey,
            final long sequence,
            final BooleanSupplier stillRetained) {
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription :
                registry.dispatchPlan(event.getClass())) {
            if (publicRoutes.mayReceive(subscription.owner(), event.getClass())) {
                enqueueInternal(event, subscription, retentionKey, sequence, false, stillRetained);
            }
        }
    }

    /**
     * Routes one Runtime-owned event synchronously on the caller's thread in deterministic
     * dispatch-plan order. Used for lifecycle phases (such as editor exit, file-before, and
     * synchronous document cleanup) that must complete before the host call returns.
     */
    <T extends EventBus.TurboismEvent> void publishSynchronous(final T event) {
        publishSynchronous(event, null, UNRETAINED_SEQUENCE);
    }

    /**
     * Routes one Runtime-owned event synchronously on the caller's thread in deterministic
     * dispatch-plan order, optionally claiming {@code (retentionKey, sequence)} on each admitted
     * subscription so subsequent retained replay does not duplicate the delivery.
     */
    <T extends EventBus.TurboismEvent> void publishSynchronous(
            final T event, final RetainedEventKey retentionKey, final long sequence) {
        final Class<?> concreteType = event.getClass();
        for (EventSubscription<? extends EventBus.TurboismEvent> subscription : registry.dispatchPlan(concreteType)) {
            deliverSynchronous(event, subscription, retentionKey, sequence, null);
        }
    }

    /**
     * Delivers one event synchronously to a single subscription with exception containment,
     * slow-delivery diagnostics, and optional retained-sequence claiming.
     */
    void deliverSynchronous(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long sequence,
            final BooleanSupplier stillRetained) {
        final Class<?> concreteType = event.getClass();
        if (!subscription.active()
                || !subscription.type().isInstance(event)
                || !publicRoutes.mayReceive(subscription.owner(), concreteType)) {
            return;
        }
        final EventOwnerMailbox owner = generations.find(subscription.owner());
        if (owner == null
                || !mayDeliver(subscription, concreteType)
                || !owner.beginSynchronousDeliverySnapshot(subscription, retentionKey, sequence, stillRetained)) {
            return;
        }
        final long startedNanos = System.nanoTime();
        try {
            subscription.deliverDispatched(wrapEventForDelivery(subscription, event));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnostics.report(
                    owner.key(), concreteType.getName(), RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
        } finally {
            owner.deliveryFinished();
            diagnostics.reportSlowDeliveryIfOverrun(owner.key(), concreteType, startedNanos);
        }
    }

    /**
     * Admits one delivery into its owner mailbox lane, scheduling a drain when the mailbox was idle.
     *
     * <p>A saturated mailbox drops the delivery and reports it once; the publisher is never
     * blocked by a slow subscriber. Non-critical deliveries targeting a quarantined route are
     * dropped immediately without occupying mailbox capacity.
     */
    void enqueue(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long sequence) {
        enqueueInternal(event, subscription, retentionKey, sequence, false, null);
    }

    /**
     * Admits one retained replay snapshot into its owner mailbox lane, tagged so a concurrent or
     * subsequent eviction can suppress or drop it without touching live events.
     */
    void enqueueRetainedReplay(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long sequence,
            final BooleanSupplier stillRetained) {
        enqueueInternal(event, subscription, retentionKey, sequence, true, stillRetained);
    }

    private void enqueueInternal(
            final EventBus.TurboismEvent event,
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final RetainedEventKey retentionKey,
            final long sequence,
            final boolean retainedReplay,
            final BooleanSupplier stillRetained) {
        if (!subscription.active() || !subscription.type().isInstance(event)) {
            return;
        }
        final Class<?> concreteType = event.getClass();
        final RuntimeEventContractCatalog.DeliveryLane lane = RuntimeEventContractCatalog.deliveryLane(concreteType);
        final boolean criticalEvent = lane == RuntimeEventContractCatalog.DeliveryLane.CRITICAL;
        if (!criticalEvent && subscription.quarantined()) {
            return;
        }
        final EventOwnerMailbox owner = generations.find(subscription.owner());
        if (owner == null
                || !subscription.accepts(owner.lifecycleSnapshot())
                || !mayDeliver(subscription, concreteType)) {
            return;
        }
        final EventDelivery delivery =
                new EventDelivery(event, subscription, retentionKey, sequence, retainedReplay, stillRetained);
        final EventOwnerGenerations.EnqueueResult result =
                owner.enqueue(delivery, lane, retentionKey, sequence, stillRetained);
        if (result == EventOwnerGenerations.EnqueueResult.SCHEDULE) {
            scheduleDrain(owner);
        } else if (result == EventOwnerGenerations.EnqueueResult.SATURATED) {
            diagnostics.report(
                    owner.key(), concreteType.getName(), RuntimeEventBroker.DeliveryDiagnostic.Code.MAILBOX_SATURATED);
        }
    }

    private void scheduleDrain(final EventOwnerMailbox owner) {
        if (scheduler == null) {
            drain(owner);
            return;
        }
        final RuntimeCancellationToken token = owner.drainToken();
        final PluginWorkSubmission submission =
                scheduler.submitEventDelivery(owner.drainTask(), token, () -> drain(owner));
        if (!submission.accepted()) {
            owner.rejectDrain();
            diagnostics.reportSchedulerRejected(owner.key());
        }
    }

    private void drain(final EventOwnerMailbox owner) {
        boolean handedOffToEdt = false;
        try {
            while (true) {
                final EventDelivery delivery = owner.nextDelivery();
                if (delivery == null) {
                    break;
                }
                final Class<?> concreteType = delivery.event().getClass();
                final boolean criticalEvent = RuntimeEventContractCatalog.isCritical(concreteType);
                if (!criticalEvent && delivery.subscription().quarantined()) {
                    owner.deliveryFinished();
                    continue;
                }
                // Re-authorize at drain time: a grant narrowed or revoked between
                // enqueue and delivery must still suppress the queued event.
                if (!mayDeliver(delivery.subscription(), concreteType)) {
                    owner.deliveryFinished();
                    continue;
                }
                if (delivery.subscription().threadAffinity() == EventThreadAffinity.UI) {
                    if (scheduleEdtDelivery(owner, delivery)) {
                        handedOffToEdt = true;
                        return;
                    }
                    continue;
                }
                executeDelivery(owner, delivery, concreteType, criticalEvent);
            }
        } finally {
            if (!handedOffToEdt && owner.drainFinished()) {
                scheduleDrain(owner);
            }
        }
    }

    private boolean scheduleEdtDelivery(final EventOwnerMailbox owner, final EventDelivery delivery) {
        final EventOwnerGenerations.PendingEdtDelivery pending =
                generations.registerEdtDelivery(owner, () -> deliverOnEdt(owner, delivery));
        try {
            if (uiDeferredDispatcher == null) {
                throw new IllegalStateException("UI deferred dispatcher is not configured for "
                        + owner.key().pluginId());
            }
            uiDeferredDispatcher.postDeferred("event-delivery:" + owner.key().pluginId(), pending::runIfUnclaimed);
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (!pending.cancelIfUnclaimed()) {
                return true;
            }
            owner.deliveryFinished();
            diagnostics.report(
                    owner.key(),
                    delivery.event().getClass().getName(),
                    RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
            return false;
        }
    }

    private void deliverOnEdt(final EventOwnerMailbox owner, final EventDelivery initialDelivery) {
        final long turnStartedNanos = System.nanoTime();
        int processedInTurn = 0;
        boolean requeuedToEdt = false;
        EventDelivery current = initialDelivery;
        try {
            while (current != null) {
                final EventDelivery delivery = current;
                current = null;
                final Class<?> concreteType = delivery.event().getClass();
                final boolean criticalEvent = RuntimeEventContractCatalog.isCritical(concreteType);
                boolean deliveryAccounted = false;
                try {
                    if (!owner.isDeliverableLifecycle()
                            || (!criticalEvent && delivery.subscription().quarantined())
                            || !mayDeliver(delivery.subscription(), concreteType)) {
                        owner.deliveryFinished();
                        deliveryAccounted = true;
                    } else {
                        deliveryAccounted = true;
                        executeDelivery(owner, delivery, concreteType, criticalEvent);
                    }
                } finally {
                    if (!deliveryAccounted) {
                        owner.deliveryFinished();
                    }
                }
                processedInTurn++;
                final boolean budgetExhausted = processedInTurn >= MAX_UI_DELIVERIES_PER_EDT_TURN
                        || (System.nanoTime() - turnStartedNanos) >= MAX_UI_DELIVERY_TURN_NANOS;
                final EventDelivery nextUi = owner.nextUiDelivery();
                if (nextUi == null) {
                    break;
                }
                if (budgetExhausted) {
                    if (scheduleEdtDelivery(owner, nextUi)) {
                        requeuedToEdt = true;
                    }
                    break;
                }
                current = nextUi;
            }
        } finally {
            if (current != null) {
                owner.deliveryFinished();
            }
            if (!requeuedToEdt && owner.drainFinished()) {
                scheduleDrain(owner);
            }
        }
    }

    private void executeDelivery(
            final EventOwnerMailbox owner,
            final EventDelivery delivery,
            final Class<?> concreteType,
            final boolean criticalEvent) {
        final EventSubscription<? extends EventBus.TurboismEvent> subscription = delivery.subscription();
        // Both drain paths (worker and UI hand-off) reach the callback through here, so this is the
        // last point where a queued retained snapshot can still be re-validated. An eviction that
        // landed while the delivery waited in the mailbox or in a UI turn must win over delivering
        // a snapshot that no longer describes the retained state.
        if (!delivery.retainsValidSnapshot()) {
            owner.deliveryFinished();
            return;
        }
        final long startedNanos = System.nanoTime();
        final Long previousRouteId = CURRENT_DELIVERY_ROUTE_ID.get();
        CURRENT_DELIVERY_ROUTE_ID.set(subscription.sequence());
        try {
            delivery.deliver(owner.key(), wrapEventForDelivery(subscription, delivery.event()));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnostics.report(
                    owner.key(), concreteType.getName(), RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED);
        } finally {
            if (previousRouteId == null) {
                CURRENT_DELIVERY_ROUTE_ID.remove();
            } else {
                CURRENT_DELIVERY_ROUTE_ID.set(previousRouteId);
            }
            owner.deliveryFinished();
            if (!subscription.remoteAsyncDelivery()) {
                diagnostics.recordDeliveryDuration(
                        owner.key(), subscription, concreteType, criticalEvent, startedNanos);
            }
        }
    }

    /**
     * Delivery-time domain authorization for plugin-facing subscriptions.
     *
     * <p>The concrete event type's required permissions are evaluated against the owner's
     * facade-bound checker on every delivery, so a broad root or supertype subscription receives
     * exactly the subset its owner may observe and can never intercept a gated transform. Runtime
     * adapter subscriptions and owners without a facade binding are trusted: raw broker callers are
     * not plugin-reachable. Denials are reported once per owner and type.
     */
    boolean mayDeliver(
            final EventSubscription<? extends EventBus.TurboismEvent> subscription, final Class<?> concreteType) {
        if (!subscription.permissionFiltered()) {
            return true;
        }
        final PermissionChecker checker = ownerPermissions.get(subscription.owner());
        if (checker == null) {
            return true;
        }
        // concreteType is verified to be a TurboismEvent subtype before narrowing.
        @SuppressWarnings("unchecked")
        final Class<? extends EventBus.TurboismEvent> eventType =
                (Class<? extends EventBus.TurboismEvent>) concreteType;
        if (EventSubscriptionPermissionCatalog.isPermitted(eventType, checker)) {
            return true;
        }
        if (diagnostics.recordDeniedDelivery(subscription.owner(), concreteType)) {
            diagnostics.report(
                    subscription.owner(),
                    concreteType.getName(),
                    RuntimeEventBroker.DeliveryDiagnostic.Code.DELIVERY_PERMISSION_DENIED);
        }
        return false;
    }

    private EventBus.TurboismEvent wrapEventForDelivery(
            final EventSubscription<? extends EventBus.TurboismEvent> subscription,
            final EventBus.TurboismEvent event) {
        if (!subscription.permissionFiltered()) {
            return event;
        }
        final PermissionChecker checker = ownerPermissions.get(subscription.owner());
        if (checker == null) {
            return event;
        }
        if (event instanceof HostTableEvent tableEvent) {
            return new HostTableEvent(
                    tableEvent.kind(), new PermissionGatedHostTableSurface(tableEvent.surface(), checker));
        }
        if (event instanceof HostPanelSurfaceEvent panelEvent) {
            return new HostPanelSurfaceEvent(
                    panelEvent.kind(), new PermissionGatedHostPanelSurface(panelEvent.surface(), checker));
        }
        return event;
    }

    private static final class PermissionGatedHostTableSurface implements HostTableSurface {

        private final HostTableSurface delegate;
        private final PermissionChecker permissionChecker;

        private PermissionGatedHostTableSurface(
                final HostTableSurface delegate, final PermissionChecker permissionChecker) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        }

        @Override
        public String tableId() {
            return delegate.tableId();
        }

        @Override
        public String scopeId() {
            return delegate.scopeId();
        }

        @Override
        public List<HostTableRow> rows() {
            return delegate.rows();
        }

        @Override
        public Registration setColumnHeaderCheckBox(
                final int columnIndex, final HeaderCheckState state, final Runnable onClick) {
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_TABLE_SET_COLUMN_HEADER_CHECKBOX);
            return delegate.setColumnHeaderCheckBox(columnIndex, state, onClick);
        }

        @Override
        public void updateColumnHeaderCheckBox(final int columnIndex, final HeaderCheckState state) {
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_TABLE_UPDATE_COLUMN_HEADER_CHECKBOX);
            delegate.updateColumnHeaderCheckBox(columnIndex, state);
        }

        @Override
        public Registration subscribeRowChanges(final Consumer<List<HostTableRow>> listener) {
            return delegate.subscribeRowChanges(listener);
        }

        @Override
        public void applyRowEnabledStates(final Map<String, Boolean> desiredStates) {
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_TABLE_APPLY_ROW_ENABLED_STATES);
            delegate.applyRowEnabledStates(desiredStates);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof PermissionGatedHostTableSurface other)) {
                return false;
            }
            return Objects.equals(delegate, other.delegate);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(delegate);
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }

    private static final class PermissionGatedHostPanelSurface implements HostPanelSurface {

        private final HostPanelSurface delegate;
        private final PermissionChecker permissionChecker;

        private PermissionGatedHostPanelSurface(
                final HostPanelSurface delegate, final PermissionChecker permissionChecker) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
            this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        }

        @Override
        public String surfaceId() {
            return delegate.surfaceId();
        }

        @Override
        public Registration attachSectionedContent(
                final SlotPosition position,
                final List<HostPanelSection> sections,
                final Consumer<String> onSectionHeaderClick) {
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_PANEL_ATTACH_SECTIONED_CONTENT);
            return delegate.attachSectionedContent(position, sections, onSectionHeaderClick);
        }

        @Override
        public void updateSectionedContent(final Registration handle, final List<HostPanelSection> sections) {
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE, OP_PANEL_UPDATE_SECTIONED_CONTENT);
            delegate.updateSectionedContent(handle, sections);
        }

        @Override
        public Optional<PhysicsSimulatorParameterState> physicsParameterState() {
            return delegate.physicsParameterState();
        }

        @Override
        public Registration subscribePhysicsParameterState(final Consumer<PhysicsSimulatorParameterState> listener) {
            return delegate.subscribePhysicsParameterState(listener);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof PermissionGatedHostPanelSurface other)) {
                return false;
            }
            return Objects.equals(delegate, other.delegate);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(delegate);
        }

        @Override
        public String toString() {
            return delegate.toString();
        }
    }
}
