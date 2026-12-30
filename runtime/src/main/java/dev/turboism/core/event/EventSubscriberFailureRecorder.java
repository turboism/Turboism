package dev.turboism.core.event;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.EventBus;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

/**
 * Contains and records event subscriber callback failures for {@link RuntimeEventBroker}.
 */
final class EventSubscriberFailureRecorder {

    private final Consumer<RuntimeEventBroker.SubscriberFailure> subscriberFailureSink;
    private final ConcurrentMap<PluginEventOwnerKey, EventFailureInterceptor> failureInterceptors =
            new ConcurrentHashMap<>();

    EventSubscriberFailureRecorder(final Consumer<RuntimeEventBroker.SubscriberFailure> subscriberFailureSink) {
        this.subscriberFailureSink = Objects.requireNonNull(subscriberFailureSink, "subscriberFailureSink");
    }

    void registerInterceptor(final PluginEventOwnerKey owner, final EventFailureInterceptor interceptor) {
        failureInterceptors.put(owner, interceptor);
    }

    void removeInterceptor(final PluginEventOwnerKey owner) {
        failureInterceptors.remove(owner);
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
                record(owner, operationId, event, failure, advised);
                rethrow(operationId, failure);
            }
        };
    }

    void invokeSafely(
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
            record(owner, descriptor.failureBoundary(), event, failure, advised);
            rethrow(descriptor.canonicalSignature(), failure);
        }
    }

    void record(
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

    private void record(
            final PluginEventOwnerKey owner,
            final String operationId,
            final EventBus.TurboismEvent event,
            final Throwable failure,
            final boolean advised) {
        record(
                owner,
                operationId,
                event.getClass().getName(),
                failure.getClass().getName(),
                advised,
                failure.getMessage());
    }

    private static void rethrow(final String label, final Throwable failure) {
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("Event subscriber failed: " + label, failure);
    }
}
