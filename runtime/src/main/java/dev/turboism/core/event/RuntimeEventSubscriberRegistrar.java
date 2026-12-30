package dev.turboism.core.event;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

/**
 * Package-private annotated subscriber registration and failure-containment coordinator extracted
 * from {@link RuntimeEventBroker}.
 */
final class RuntimeEventSubscriberRegistrar {

    @FunctionalInterface
    interface TypedSubscribeOp {
        <T extends EventBus.TurboismEvent> Registration subscribe(
                PluginEventOwnerKey owner,
                Class<T> type,
                EventPriority priority,
                EventThreadAffinity threadAffinity,
                int entrypointOrdinal,
                int methodOrdinal,
                boolean deliverWhileEnabling,
                boolean permissionFiltered,
                boolean replayRetained,
                boolean remoteAsyncDelivery,
                String operationId,
                Consumer<T> listener);
    }

    private final EventSubscriptionRegistry registry;
    private final EventOwnerGenerations generations;
    private final PublicEventRouteCatalog publicRoutes;
    private final Consumer<RuntimeEventBroker.SubscriberFailure> subscriberFailureSink;
    private final ConcurrentMap<PluginEventOwnerKey, EventFailureInterceptor> failureInterceptors =
            new ConcurrentHashMap<>();

    RuntimeEventSubscriberRegistrar(
            final EventSubscriptionRegistry registry,
            final EventOwnerGenerations generations,
            final PublicEventRouteCatalog publicRoutes,
            final Consumer<RuntimeEventBroker.SubscriberFailure> subscriberFailureSink) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.generations = Objects.requireNonNull(generations, "generations");
        this.publicRoutes = Objects.requireNonNull(publicRoutes, "publicRoutes");
        this.subscriberFailureSink = Objects.requireNonNull(subscriberFailureSink, "subscriberFailureSink");
    }

    void removeOwner(final PluginEventOwnerKey owner) {
        failureInterceptors.remove(owner);
    }

    Registration registerDescriptor(
            final PluginEventOwnerKey owner,
            final EventSubscriberDescriptor descriptor,
            final boolean remoteAsyncDelivery,
            final TypedSubscribeOp subscribeOp) {
        final PluginEventOwnerKey key = generations.requireSubscribable(owner);
        final EventSubscriberDescriptor target = Objects.requireNonNull(descriptor, "descriptor");
        if (target.isCustomEvent()) {
            publicRoutes.requireCustomSubscription(key, target.customProviderId(), target.customEventId());
        } else {
            publicRoutes.requireSubscription(key, target.eventType());
        }
        return subscribeDescriptor(
                key, target, new EventSubscriberInvoker(), remoteAsyncDelivery || target.isBridged(), subscribeOp);
    }

    List<Registration> registerAnnotated(
            final PluginEventOwnerKey owner,
            final List<EventSubscriberDescriptor> descriptors,
            final List<?> entrypoints,
            final TypedSubscribeOp subscribeOp) {
        final PluginEventOwnerKey key = generations.requireSubscribable(owner);
        final List<EventSubscriberDescriptor> values = List.copyOf(Objects.requireNonNull(descriptors, "descriptors"));
        for (EventSubscriberDescriptor descriptor : values) {
            if (descriptor.isCustomEvent()) {
                publicRoutes.requireCustomSubscription(key, descriptor.customProviderId(), descriptor.customEventId());
            } else {
                publicRoutes.requireSubscription(key, descriptor.eventType());
            }
        }
        final EventFailureInterceptor interceptor = new EventFailureInterceptor(entrypoints);
        failureInterceptors.put(key, interceptor);
        final EventSubscriberInvoker invoker = new EventSubscriberInvoker();
        final List<Registration> registrations = new ArrayList<>(values.size());
        try {
            for (EventSubscriberDescriptor descriptor : values) {
                registrations.add(subscribeDescriptor(key, descriptor, invoker, descriptor.isBridged(), subscribeOp));
            }
            return List.copyOf(registrations);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            for (int index = registrations.size() - 1; index >= 0; index--) {
                try {
                    registrations.get(index).close();
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
            throw failure;
        }
    }

    private Registration subscribeDescriptor(
            final PluginEventOwnerKey owner,
            final EventSubscriberDescriptor descriptor,
            final EventSubscriberInvoker invoker,
            final boolean remoteAsyncDelivery,
            final TypedSubscribeOp subscribeOp) {
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(descriptor.eventType(), descriptor.threadAffinity());
        final String operationId = descriptor.failureBoundary();
        if (descriptor.isCustomEvent()) {
            final EventRouteKey routeKey = new EventRouteKey(descriptor.customProviderId(), descriptor.customEventId());
            final EventSubscription<PluginCustomEvent> subscription;
            synchronized (generations.require(owner).monitor()) {
                generations.requireSubscribable(owner);
                subscription = registry.registerCustom(
                        owner,
                        routeKey,
                        descriptor.priority(),
                        descriptor.threadAffinity(),
                        descriptor.entrypointOrdinal(),
                        descriptor.methodOrdinal(),
                        true,
                        true,
                        remoteAsyncDelivery,
                        operationId,
                        event -> invokeSafely(owner, invoker, descriptor, event));
            }
            return () -> registry.removeCustom(routeKey, subscription);
        }
        // Descriptor pairs eventType with a handler already guarded by eventType.cast().
        @SuppressWarnings({"unchecked", "rawtypes"})
        final Registration registration = subscribeOp.subscribe(
                owner,
                (Class) descriptor.eventType(),
                descriptor.priority(),
                descriptor.threadAffinity(),
                descriptor.entrypointOrdinal(),
                descriptor.methodOrdinal(),
                true,
                true,
                true,
                remoteAsyncDelivery,
                operationId,
                event -> invokeSafely(owner, invoker, descriptor, event));
        return registration;
    }

    <T extends EventBus.TurboismEvent> Consumer<T> wrapProgrammaticListener(
            final PluginEventOwnerKey owner, final String operationId, final Consumer<T> listener) {
        final Consumer<T> callback = Objects.requireNonNull(listener, "listener");
        return event -> {
            try {
                callback.accept(event);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                final EventFailureInterceptor interceptor = failureInterceptors.get(owner);
                final boolean advised =
                        interceptor != null && interceptor.intercept(owner.pluginId(), operationId, event, failure);
                recordSubscriberFailure(owner, operationId, event, failure, advised);
                if (failure instanceof RuntimeException runtimeFailure) {
                    throw runtimeFailure;
                }
                if (failure instanceof Error error) {
                    throw error;
                }
                throw new IllegalStateException("Event subscriber failed: " + operationId, failure);
            }
        };
    }

    private void invokeSafely(
            final PluginEventOwnerKey owner,
            final EventSubscriberInvoker invoker,
            final EventSubscriberDescriptor descriptor,
            final EventBus.TurboismEvent event) {
        try {
            invoker.invoke(descriptor, event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            final EventFailureInterceptor interceptor = failureInterceptors.get(owner);
            final boolean advised =
                    interceptor != null && interceptor.intercept(owner.pluginId(), descriptor, event, failure);
            recordSubscriberFailure(owner, descriptor.failureBoundary(), event, failure, advised);
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Event subscriber failed: " + descriptor.canonicalSignature(), failure);
        }
    }

    void recordSubscriberFailure(
            final PluginEventOwnerKey owner,
            final String operationId,
            final EventBus.TurboismEvent event,
            final Throwable failure,
            final boolean advised) {
        recordSubscriberFailure(
                owner,
                operationId,
                event.getClass().getName(),
                failure.getClass().getName(),
                advised,
                failure.getMessage());
    }

    void recordSubscriberFailure(
            final PluginEventOwnerKey owner,
            final String operationId,
            final String eventTypeName,
            final String exceptionTypeName,
            final boolean advised,
            final String message) {
        try {
            subscriberFailureSink.accept(new RuntimeEventBroker.SubscriberFailure(
                    owner, operationId, eventTypeName, exceptionTypeName, advised, message));
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Structured failure collection cannot alter subscriber containment.
        }
    }
}
