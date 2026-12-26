package dev.turboism.core.event;

import dev.turboism.core.runtime.ContextClassLoaderScope;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Permission-gated plugin facade over a session-scoped event broker. */
public final class PluginEventBus implements EventBus {

    private final RuntimeEventBroker broker;
    private final PluginEventOwnerKey owner;
    private final PermissionChecker permissionChecker;
    private final ClassLoader pluginClassLoader;

    public PluginEventBus(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final PermissionChecker permissionChecker) {
        this(broker, owner, permissionChecker, null);
    }

    public PluginEventBus(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final PermissionChecker permissionChecker,
            final ClassLoader pluginClassLoader) {
        this.broker = Objects.requireNonNull(broker, "broker");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.pluginClassLoader = pluginClassLoader;
        // The facade's checker — not descriptor declarations — authorizes each
        // concrete delivery to this owner's root/supertype subscriptions.
        broker.bindOwnerPermissions(owner, permissionChecker);
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
        return subscribe(type, EventPriority.NORMAL, EventThreadAffinity.ASYNC, listener);
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(
            final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
        return subscribe(type, priority, EventThreadAffinity.ASYNC, listener);
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<T> listener) {
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        EventSubscriptionPermissionCatalog.check(type, permissionChecker);
        final EventPriority effectivePriority = Objects.requireNonNull(priority, "priority");
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
        final Consumer<T> callback = Objects.requireNonNull(listener, "listener");
        if (pluginClassLoader == null) {
            return broker.subscribe(owner, type, effectivePriority, effectiveAffinity, callback);
        }
        return broker.subscribe(owner, type, effectivePriority, effectiveAffinity, event -> {
            try (ContextClassLoaderScope ignored = ContextClassLoaderScope.bind(pluginClassLoader)) {
                callback.accept(event);
            }
        });
    }

    @Override
    public <T extends TurboismEvent> void publish(final T event) {
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
        broker.publish(owner, event);
    }

    @Override
    public void publishCustom(final String eventId, final Map<String, ?> payload) {
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
        broker.publishCustom(owner, eventId, payload);
    }

    @Override
    public Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final Consumer<PluginCustomEvent> listener) {
        return subscribeCustom(providerId, eventId, priority, EventThreadAffinity.ASYNC, listener);
    }

    @Override
    public Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        final EventPriority effectivePriority = Objects.requireNonNull(priority, "priority");
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        final Consumer<PluginCustomEvent> callback = Objects.requireNonNull(listener, "listener");
        if (pluginClassLoader == null) {
            return broker.subscribeCustom(owner, providerId, eventId, effectivePriority, effectiveAffinity, callback);
        }
        return broker.subscribeCustom(owner, providerId, eventId, effectivePriority, effectiveAffinity, event -> {
            try (ContextClassLoaderScope ignored = ContextClassLoaderScope.bind(pluginClassLoader)) {
                callback.accept(event);
            }
        });
    }

    /**
     * Returns the slow-delivery threshold configured on the backing {@link RuntimeEventBroker}.
     *
     * @return non-null slow-delivery threshold duration
     */
    public Duration slowDeliveryThreshold() {
        return broker.slowDeliveryThreshold();
    }

    /**
     * Reports an uncaught failure from a remote one-way asynchronous subscriber owned by this bus.
     *
     * @param eventTypeName concrete binary class name of the delivered event
     */
    public void reportAsyncSubscriberFailure(final String eventTypeName) {
        broker.reportAsyncSubscriberFailure(owner, eventTypeName);
    }

    /**
     * Reports a slow remote one-way asynchronous subscriber owned by this bus when
     * {@code elapsedNanos} meets or exceeds {@link #slowDeliveryThreshold()}.
     *
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds
     */
    public void reportAsyncSubscriberSlow(final String eventTypeName, final long elapsedNanos) {
        broker.reportAsyncSubscriberSlow(owner, eventTypeName, elapsedNanos);
    }
}
