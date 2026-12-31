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
import java.util.function.Consumer;

/**
 * Package-private registry managing broker-bound table and panel surface lifecycle subscriptions
 * for {@link PhysicsEditorCoordinator}, preserving per-plugin {@link PluginEventOwnerKey} and
 * operation-id attribution across broker migrations.
 */
final class PhysicsSurfaceSubscriptions {

    private final List<TableSubscription> tableSubscriptions = new ArrayList<>();
    private final List<PanelSubscription> panelSubscriptions = new ArrayList<>();

    private record TableSurfaceEvent(String tableId, HostTableEvent event) implements EventBus.TurboismEvent {}

    private record PanelSurfaceEvent(String surfaceId, HostPanelSurfaceEvent event) implements EventBus.TurboismEvent {}

    record TableSubscription(
            PluginEventOwnerKey owner,
            String operationId,
            String tableId,
            Consumer<HostTableEvent> listener,
            Registration registration) {}

    record PanelSubscription(
            PluginEventOwnerKey owner,
            String operationId,
            String surfaceId,
            Consumer<HostPanelSurfaceEvent> listener,
            Registration registration) {}

    TableSubscription addTableSubscriptionLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String tableId,
            final Consumer<HostTableEvent> listener) {
        final TableSubscription subscription =
                bindTableSubscriptionLocked(broker, internalOwner, owner, operationId, tableId, listener);
        tableSubscriptions.add(subscription);
        return subscription;
    }

    Registration removeTableSubscriptionLocked(final TableSubscription subscription) {
        return tableSubscriptions.remove(subscription) ? subscription.registration() : null;
    }

    boolean hasTableSubscriptionLocked(final String tableId) {
        for (final TableSubscription subscription : tableSubscriptions) {
            if (tableId.equals(subscription.tableId())) {
                return true;
            }
        }
        return false;
    }

    PanelSubscription addPanelSubscriptionLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String surfaceId,
            final Consumer<HostPanelSurfaceEvent> listener) {
        final PanelSubscription subscription =
                bindPanelSubscriptionLocked(broker, internalOwner, owner, operationId, surfaceId, listener);
        panelSubscriptions.add(subscription);
        return subscription;
    }

    Registration removePanelSubscriptionLocked(final PanelSubscription subscription) {
        return panelSubscriptions.remove(subscription) ? subscription.registration() : null;
    }

    void migrateLocked(
            final RuntimeEventBroker target,
            final PluginEventOwnerKey internalOwner,
            final List<Registration> previousRegistrations) {
        final List<TableSubscription> existingTableSubs = List.copyOf(tableSubscriptions);
        tableSubscriptions.clear();
        for (final TableSubscription existing : existingTableSubs) {
            previousRegistrations.add(existing.registration());
            tableSubscriptions.add(bindTableSubscriptionLocked(
                    target,
                    internalOwner,
                    existing.owner(),
                    existing.operationId(),
                    existing.tableId(),
                    existing.listener()));
        }
        final List<PanelSubscription> existingPanelSubs = List.copyOf(panelSubscriptions);
        panelSubscriptions.clear();
        for (final PanelSubscription existing : existingPanelSubs) {
            previousRegistrations.add(existing.registration());
            panelSubscriptions.add(bindPanelSubscriptionLocked(
                    target,
                    internalOwner,
                    existing.owner(),
                    existing.operationId(),
                    existing.surfaceId(),
                    existing.listener()));
        }
    }

    void drainRegistrationsLocked(final List<Registration> staleRegistrations) {
        for (final TableSubscription subscription : tableSubscriptions) {
            staleRegistrations.add(subscription.registration());
        }
        tableSubscriptions.clear();
        for (final PanelSubscription subscription : panelSubscriptions) {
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

    private static TableSubscription bindTableSubscriptionLocked(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey internalOwner,
            final PluginEventOwnerKey owner,
            final String operationId,
            final String tableId,
            final Consumer<HostTableEvent> listener) {
        final Registration registration;
        if (owner == null) {
            registration =
                    broker.subscribeInternal(internalOwner, TableSurfaceEvent.class, EventPriority.NORMAL, event -> {
                        if (!tableId.equals(event.tableId())) return;
                        if (event.event().kind() == HostTableEvent.Kind.CLOSED) {
                            try {
                                listener.accept(event.event());
                            } catch (Throwable failure) {
                                FatalErrors.rethrowIfFatal(failure);
                                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                                        "physics-editor",
                                        "Physics table surface close listener failed safely",
                                        failure);
                            }
                        } else {
                            listener.accept(event.event());
                        }
                    });
        } else {
            final Consumer<TableSurfaceEvent> callback = event -> {
                if (!tableId.equals(event.tableId())) return;
                listener.accept(event.event());
            };
            registration = subscribeWithOwner(broker, owner, operationId, TableSurfaceEvent.class, callback);
        }
        return new TableSubscription(owner, operationId, tableId, listener, registration);
    }

    private static PanelSubscription bindPanelSubscriptionLocked(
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
        final Registration registration = owner == null
                ? broker.subscribeInternal(internalOwner, PanelSurfaceEvent.class, EventPriority.NORMAL, callback)
                : subscribeWithOwner(broker, owner, operationId, PanelSurfaceEvent.class, callback);
        return new PanelSubscription(owner, operationId, surfaceId, listener, registration);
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
