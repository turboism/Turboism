package dev.turboism.adapter.cubism.physics;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Package-private registry managing broker-bound table and panel surface lifecycle subscriptions
 * for {@link PhysicsEditorCoordinator}, preserving per-plugin {@link PluginEventOwnerKey} and
 * operation-id attribution across broker migrations. Each subscription is tracked through the same
 * {@link SubscriptionHandle} for its whole lifetime, so a caller's registration still detaches the
 * current binding after any number of migrations.
 */
final class PhysicsSurfaceSubscriptions {

    private final List<SubscriptionHandle<HostTableEvent>> tableSubscriptions = new ArrayList<>();
    private final List<SubscriptionHandle<HostPanelSurfaceEvent>> panelSubscriptions = new ArrayList<>();

    private record TableSurfaceEvent(String tableId, HostTableEvent event) implements EventBus.TurboismEvent {}

    private record PanelSurfaceEvent(String surfaceId, HostPanelSurfaceEvent event) implements EventBus.TurboismEvent {}

    /**
     * Stable-identity broker binding shared by table, panel, and row subscriptions.
     *
     * <p>The caller keeps the handle created here for the whole subscription lifetime, and a broker
     * migration swaps only {@link #registration} in place. The {@link Registration} already returned
     * to the caller therefore keeps detaching whichever registration is current when it closes, and
     * equality stays object identity so registry removal always matches the exact handle that was
     * added. Every mutable field is guarded by the owning coordinator lock.</p>
     *
     * @param <E> event type delivered to {@link #listener()}
     */
    static final class SubscriptionHandle<E> {

        private final PluginEventOwnerKey owner;
        private final String operationId;
        private final String targetId;
        private final Consumer<E> listener;
        private Registration registration;

        SubscriptionHandle(
                final PluginEventOwnerKey owner,
                final String operationId,
                final String targetId,
                final Consumer<E> listener,
                final Registration registration) {
            this.owner = owner;
            this.operationId = operationId;
            this.targetId = targetId;
            this.listener = listener;
            this.registration = registration;
        }

        PluginEventOwnerKey owner() {
            return owner;
        }

        String operationId() {
            return operationId;
        }

        /**
         * Returns the logical table or panel surface this binding observes.
         *
         * @return the observed table id, or the owning table id for a row subscription
         */
        String targetId() {
            return targetId;
        }

        Consumer<E> listener() {
            return listener;
        }

        /**
         * Returns the registration currently bound to this handle.
         *
         * @return the live registration, never {@code null} while the handle is registered
         */
        Registration registration() {
            return registration;
        }

        /**
         * Binds this handle to the registration created on the migration target broker.
         *
         * @param next registration on the target broker, never {@code null}
         * @return the registration bound before this call, which the caller closes after migration
         */
        Registration rebind(final Registration next) {
            final Registration previous = registration;
            registration = Objects.requireNonNull(next, "next");
            return previous;
        }

        /**
         * Detaches the current registration so the caller can close it outside the lock.
         *
         * @return the registration bound before this call, or {@code null} when already detached
         */
        Registration detach() {
            final Registration current = registration;
            registration = null;
            return current;
        }
    }

    SubscriptionHandle<HostTableEvent> addTableSubscriptionLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String tableId,
            final Consumer<HostTableEvent> listener) {
        final SubscriptionHandle<HostTableEvent> subscription = new SubscriptionHandle<>(
                owner,
                operationId,
                tableId,
                listener,
                bindTableRegistrationLocked(broker, internalOwner, owner, operationId, tableId, listener));
        tableSubscriptions.add(subscription);
        return subscription;
    }

    Registration removeTableSubscriptionLocked(final SubscriptionHandle<HostTableEvent> subscription) {
        return tableSubscriptions.remove(subscription) ? subscription.detach() : null;
    }

    boolean hasTableSubscriptionLocked(final String tableId) {
        for (final SubscriptionHandle<HostTableEvent> subscription : tableSubscriptions) {
            if (tableId.equals(subscription.targetId())) {
                return true;
            }
        }
        return false;
    }

    SubscriptionHandle<HostPanelSurfaceEvent> addPanelSubscriptionLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String surfaceId,
            final Consumer<HostPanelSurfaceEvent> listener) {
        final SubscriptionHandle<HostPanelSurfaceEvent> subscription = new SubscriptionHandle<>(
                owner,
                operationId,
                surfaceId,
                listener,
                bindPanelRegistrationLocked(broker, internalOwner, owner, operationId, surfaceId, listener));
        panelSubscriptions.add(subscription);
        return subscription;
    }

    Registration removePanelSubscriptionLocked(final SubscriptionHandle<HostPanelSurfaceEvent> subscription) {
        return panelSubscriptions.remove(subscription) ? subscription.detach() : null;
    }

    void migrateLocked(
            final RuntimeEventBroker target,
            final PluginEventOwnerKey internalOwner,
            final List<Registration> previousRegistrations) {
        for (final SubscriptionHandle<HostTableEvent> subscription : tableSubscriptions) {
            previousRegistrations.add(subscription.rebind(bindTableRegistrationLocked(
                    target,
                    internalOwner,
                    subscription.owner(),
                    subscription.operationId(),
                    subscription.targetId(),
                    subscription.listener())));
        }
        for (final SubscriptionHandle<HostPanelSurfaceEvent> subscription : panelSubscriptions) {
            previousRegistrations.add(subscription.rebind(bindPanelRegistrationLocked(
                    target,
                    internalOwner,
                    subscription.owner(),
                    subscription.operationId(),
                    subscription.targetId(),
                    subscription.listener())));
        }
    }

    void drainRegistrationsLocked(final List<Registration> staleRegistrations) {
        for (final SubscriptionHandle<HostTableEvent> subscription : tableSubscriptions) {
            staleRegistrations.add(subscription.registration());
        }
        tableSubscriptions.clear();
        for (final SubscriptionHandle<HostPanelSurfaceEvent> subscription : panelSubscriptions) {
            staleRegistrations.add(subscription.registration());
        }
        panelSubscriptions.clear();
    }

    static void publishTableSurfaceEvent(
            final RuntimeEventBroker broker, final String tableId, final HostTableEvent event) {
        if (broker != null) {
            broker.publishRuntimeSync(new TableSurfaceEvent(tableId, event));
        }
    }

    static void publishPanelSurfaceEvent(
            final RuntimeEventBroker broker, final String surfaceId, final HostPanelSurfaceEvent event) {
        if (broker != null) {
            broker.publishRuntimeSync(new PanelSurfaceEvent(surfaceId, event));
        }
    }

    static void publishRetained(
            final RuntimeEventBroker broker, final EventBus.TurboismEvent event, final Object retentionKey) {
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeRetained(event, retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    static void publishClosedSurfaceEvent(
            final RuntimeEventBroker broker,
            final dev.turboism.sdk.event.TurboismEvent event,
            final Object retentionKey) {
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeEvictingRetained(event, retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    static void evictRetainedEvent(
            final RuntimeEventBroker broker,
            final Class<? extends EventBus.TurboismEvent> eventType,
            final Object retentionKey) {
        if (broker == null) {
            return;
        }
        try {
            broker.evictRuntimeRetained(eventType, retentionKey);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static Registration bindTableRegistrationLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String tableId,
            final Consumer<HostTableEvent> listener) {
        if (owner == null) {
            return broker.subscribeInternal(internalOwner, TableSurfaceEvent.class, EventPriority.NORMAL, event -> {
                if (!tableId.equals(event.tableId())) return;
                if (event.event().kind() == HostTableEvent.Kind.CLOSED) {
                    try {
                        listener.accept(event.event());
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                "physics-editor", "Physics table surface close listener failed safely", failure);
                    }
                } else {
                    listener.accept(event.event());
                }
            });
        }
        final Consumer<TableSurfaceEvent> callback = event -> {
            if (!tableId.equals(event.tableId())) return;
            listener.accept(event.event());
        };
        return subscribeWithOwner(broker, owner, operationId, TableSurfaceEvent.class, callback);
    }

    private static Registration bindPanelRegistrationLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String surfaceId,
            final Consumer<HostPanelSurfaceEvent> listener) {
        final Consumer<PanelSurfaceEvent> callback = event -> {
            if (surfaceId.equals(event.surfaceId())) {
                listener.accept(event.event());
            }
        };
        return owner == null
                ? broker.subscribeInternal(internalOwner, PanelSurfaceEvent.class, EventPriority.NORMAL, callback)
                : subscribeWithOwner(broker, owner, operationId, PanelSurfaceEvent.class, callback);
    }

    private static <T extends EventBus.TurboismEvent> Registration subscribeWithOwner(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final String operationId,
            final Class<T> eventType,
            final Consumer<T> callback) {
        if (broker.isSynchronousOnly()) {
            try {
                return broker.subscribeInternal(owner, eventType, EventPriority.NORMAL, operationId, callback);
            } catch (IllegalStateException unknownOnFallback) {
                return broker.subscribeInternal(
                        broker.pluginOwner(owner.pluginId()), eventType, EventPriority.NORMAL, operationId, callback);
            }
        }
        return broker.subscribeInternal(owner, eventType, EventPriority.NORMAL, operationId, callback);
    }
}
