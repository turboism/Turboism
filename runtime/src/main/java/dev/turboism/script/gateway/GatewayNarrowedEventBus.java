package dev.turboism.script.gateway;

import dev.turboism.core.event.RuntimeEventContractCatalog;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Permission-narrowed {@link EventBus} decorator enforcing event subscription and publication
 * permissions for narrowed Python script and plugin gateway sessions.
 */
final class GatewayNarrowedEventBus implements EventBus {

    final EventBus delegate;
    final PermissionChecker narrowedChecker;

    GatewayNarrowedEventBus(final EventBus delegate, final PermissionChecker narrowedChecker) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.narrowedChecker = Objects.requireNonNull(narrowedChecker, "narrowedChecker");
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(type, narrowedChecker);
        return delegate.subscribe(type, filterListener(listener));
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(
            final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(type, narrowedChecker);
        return delegate.subscribe(type, Objects.requireNonNull(priority, "priority"), filterListener(listener));
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(
            final Class<T> type, final EventThreadAffinity threadAffinity, final Consumer<T> listener) {
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(type, narrowedChecker);
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
        return delegate.subscribe(type, effectiveAffinity, filterListener(listener));
    }

    @Override
    public <T extends TurboismEvent> Registration subscribe(
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<T> listener) {
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(type, narrowedChecker);
        final EventThreadAffinity effectiveAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, effectiveAffinity);
        return delegate.subscribe(
                type, Objects.requireNonNull(priority, "priority"), effectiveAffinity, filterListener(listener));
    }

    @Override
    public <T extends TurboismEvent> void publish(final T event) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
        delegate.publish(event);
    }

    @Override
    public void publishCustom(final String eventId, final Map<String, ?> payload) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_PUBLISH, "event.publish");
        delegate.publishCustom(eventId, payload);
    }

    @Override
    public Registration subscribeCustom(
            final String providerId, final String eventId, final Consumer<PluginCustomEvent> listener) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        return delegate.subscribeCustom(providerId, eventId, Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final Consumer<PluginCustomEvent> listener) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        return delegate.subscribeCustom(
                providerId,
                eventId,
                Objects.requireNonNull(priority, "priority"),
                Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        return delegate.subscribeCustom(
                providerId,
                eventId,
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        narrowedChecker.check(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
        return delegate.subscribeCustom(
                providerId,
                eventId,
                Objects.requireNonNull(priority, "priority"),
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                Objects.requireNonNull(listener, "listener"));
    }

    private <T extends TurboismEvent> Consumer<T> filterListener(final Consumer<T> listener) {
        return GatewayPermissionPolicy.filterListener(listener, narrowedChecker);
    }
}
