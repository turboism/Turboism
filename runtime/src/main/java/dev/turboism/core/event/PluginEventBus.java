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
    private final boolean remoteAsyncDelivery;

    /**
     * Creates a new {@code PluginEventBus} instance.
     *
     * @param broker the broker
     * @param owner the owner
     * @param permissionChecker the permission checker
     */
    public PluginEventBus(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final PermissionChecker permissionChecker) {
        this(broker, owner, permissionChecker, null, false);
    }

    /**
     * Creates a new {@code PluginEventBus} instance.
     *
     * @param broker the broker
     * @param owner the owner
     * @param permissionChecker the permission checker
     * @param pluginClassLoader the plugin class loader
     */
    public PluginEventBus(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final PermissionChecker permissionChecker,
            final ClassLoader pluginClassLoader) {
        this(broker, owner, permissionChecker, pluginClassLoader, false);
    }

    private PluginEventBus(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final PermissionChecker permissionChecker,
            final ClassLoader pluginClassLoader,
            final boolean remoteAsyncDelivery) {
        this.broker = Objects.requireNonNull(broker, "broker");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.pluginClassLoader = pluginClassLoader;
        this.remoteAsyncDelivery = remoteAsyncDelivery;
        // The facade's checker — not descriptor declarations — authorizes each
        // concrete delivery to this owner's root/supertype subscriptions.
        broker.bindOwnerPermissions(owner, permissionChecker);
    }

    /**
     * Returns the admitted plugin generation owner key bound to this event bus facade.
     *
     * @return non-null plugin event owner key
     */
    public PluginEventOwnerKey owner() {
        return owner;
    }

    /**
     * Returns a view of this event bus that marks registered subscriptions as remote asynchronous
     * deliveries (such as out-of-process Python callbacks), so local frame-send durations do not
     * prematurely reset remote slow-delivery streaks.
     *
     * @return remote-async-aware {@link PluginEventBus} sharing the same broker, owner, and permissions
     */
    public PluginEventBus asRemoteAsync() {
        return remoteAsyncDelivery
                ? this
                : new PluginEventBus(broker, owner, permissionChecker, pluginClassLoader, true);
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
            return broker.subscribe(owner, type, effectivePriority, effectiveAffinity, remoteAsyncDelivery, callback);
        }
        return broker.subscribe(owner, type, effectivePriority, effectiveAffinity, remoteAsyncDelivery, event -> {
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
            return broker.subscribeCustom(
                    owner, providerId, eventId, effectivePriority, effectiveAffinity, remoteAsyncDelivery, callback);
        }
        return broker.subscribeCustom(
                owner, providerId, eventId, effectivePriority, effectiveAffinity, remoteAsyncDelivery, event -> {
                    try (ContextClassLoaderScope ignored = ContextClassLoaderScope.bind(pluginClassLoader)) {
                        callback.accept(event);
                    }
                });
    }

    /**
     * Registers a validated {@link EventSubscriberDescriptor} on the backing broker while enforcing
     * this bus's subscription permissions, thread-affinity contract, and optional plugin classloader
     * context.
     *
     * @param descriptor validated subscriber descriptor carrying failure-isolation metadata
     * @return registration handle that unsubscribes the descriptor when closed
     */
    public Registration registerDescriptor(final EventSubscriberDescriptor descriptor) {
        final EventSubscriberDescriptor target = Objects.requireNonNull(descriptor, "descriptor");
        permissionChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        if (!target.isCustomEvent()) {
            EventSubscriptionPermissionCatalog.check(target.eventType(), permissionChecker);
        }
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(target.eventType(), target.threadAffinity());
        final EventSubscriberDescriptor effective = wrapDescriptorForClassLoader(target);
        return broker.registerDescriptor(owner, effective, this.remoteAsyncDelivery || effective.isBridged());
    }

    private EventSubscriberDescriptor wrapDescriptorForClassLoader(final EventSubscriberDescriptor descriptor) {
        if (pluginClassLoader == null) {
            return descriptor;
        }
        return new EventSubscriberDescriptor(
                descriptor.entrypoint(),
                descriptor.method(),
                descriptor.eventType(),
                descriptor.priority(),
                descriptor.threadAffinity(),
                descriptor.entrypointOrdinal(),
                descriptor.methodOrdinal(),
                descriptor.canonicalSignature(),
                event -> {
                    try (ContextClassLoaderScope ignored = ContextClassLoaderScope.bind(pluginClassLoader)) {
                        descriptor.handler().handle(event);
                    }
                },
                descriptor.explicitFailureBoundary(),
                descriptor.explicitNoFailureInterception(),
                descriptor.customProviderId(),
                descriptor.customEventId());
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
     * Reports an uncaught failure from a remote one-way asynchronous subscriber owned by this bus
     * with structured route and exception metadata.
     *
     * @param eventTypeName concrete binary class name of the delivered event
     * @param routeId optional route sequence ID from {@code CB_DIAG}, or {@code <= 0} if absent
     * @param callbackId optional remote callback ID, or {@code < 0} if absent
     * @param exceptionType remote exception type name, or {@code null}
     * @param message optional error message detail, or {@code null}
     */
    public void reportAsyncSubscriberFailure(
            final String eventTypeName,
            final long routeId,
            final int callbackId,
            final String exceptionType,
            final String message) {
        broker.reportAsyncSubscriberFailure(owner, eventTypeName, routeId, callbackId, exceptionType, message);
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

    /**
     * Reports the completion duration of a remote one-way asynchronous subscriber owned by this
     * bus, updating per-route slow streaks and quarantine state when {@code routeId} is positive.
     *
     * @param eventTypeName concrete binary class name of the delivered event
     * @param elapsedNanos measured callback execution duration in nanoseconds
     * @param routeId optional route sequence ID from {@code CB_DIAG}, or {@code <= 0} if absent
     */
    public void reportAsyncSubscriberDuration(final String eventTypeName, final long elapsedNanos, final long routeId) {
        broker.reportAsyncSubscriberDuration(owner, eventTypeName, elapsedNanos, routeId);
    }
}
