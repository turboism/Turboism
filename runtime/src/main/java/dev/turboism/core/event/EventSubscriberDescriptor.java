package dev.turboism.core.event;

import dev.turboism.core.event.failure.FailureBoundary;
import dev.turboism.core.event.failure.NoFailureInterception;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.ContextClassLoaderScope;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberHandler;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * One validated subscriber and its deterministic ordering metadata.
 *
 * @param entrypoint the entrypoint
 * @param method the method
 * @param eventType the event type
 * @param priority the priority
 * @param threadAffinity the thread affinity
 * @param entrypointOrdinal the entrypoint ordinal
 * @param methodOrdinal the method ordinal
 * @param canonicalSignature the canonical signature
 * @param handler the handler
 * @param explicitFailureBoundary the explicit failure boundary
 * @param explicitNoFailureInterception whether explicit no failure interception is enabled
 * @param customProviderId the custom provider id
 * @param customEventId the custom event id
 */
public record EventSubscriberDescriptor(
        Object entrypoint,
        Method method,
        Class<? extends EventBus.TurboismEvent> eventType,
        EventPriority priority,
        EventThreadAffinity threadAffinity,
        int entrypointOrdinal,
        int methodOrdinal,
        String canonicalSignature,
        EventSubscriberHandler<EventBus.TurboismEvent> handler,
        String explicitFailureBoundary,
        boolean explicitNoFailureInterception,
        String customProviderId,
        String customEventId) {
    /**
     * Creates a new {@code EventSubscriberDescriptor} instance.
     *
     * @param entrypoint the entrypoint
     * @param method the method
     * @param eventType the event type
     * @param priority the priority
     * @param entrypointOrdinal the entrypoint ordinal
     * @param methodOrdinal the method ordinal
     * @param canonicalSignature the canonical signature
     */
    public EventSubscriberDescriptor(
            final Object entrypoint,
            final Method method,
            final Class<? extends EventBus.TurboismEvent> eventType,
            final EventPriority priority,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature) {
        this(
                entrypoint,
                method,
                eventType,
                priority,
                EventThreadAffinity.ASYNC,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                reflective(entrypoint, method, canonicalSignature),
                null,
                false,
                null,
                null);
    }

    /**
     * Creates a typed event subscriber descriptor with a custom handler and default bridge metadata.
     *
     * @param entrypoint plugin entrypoint instance owning the subscriber
     * @param method reflective Java method, or {@code null} for bridged subscribers
     * @param eventType subscribed event class
     * @param priority dispatch priority
     * @param entrypointOrdinal deterministic entrypoint ordering index
     * @param methodOrdinal deterministic subscriber ordering index within the entrypoint
     * @param canonicalSignature stable human-readable subscriber signature
     * @param handler typed event callback handler
     */
    public EventSubscriberDescriptor(
            final Object entrypoint,
            final Method method,
            final Class<? extends EventBus.TurboismEvent> eventType,
            final EventPriority priority,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final EventSubscriberHandler<EventBus.TurboismEvent> handler) {
        this(
                entrypoint,
                method,
                eventType,
                priority,
                EventThreadAffinity.ASYNC,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                handler,
                null,
                false,
                null,
                null);
    }

    /**
     * Creates a reflective subscriber descriptor with an explicit thread affinity.
     *
     * @param entrypoint plugin entrypoint instance that owns the subscriber method
     * @param method reflective subscriber method
     * @param eventType event type handled by this subscriber
     * @param priority dispatch priority for this subscriber
     * @param threadAffinity delivery thread affinity for asynchronous dispatch
     * @param entrypointOrdinal deterministic ordinal of the declaring entrypoint
     * @param methodOrdinal deterministic ordinal of the subscriber method
     * @param canonicalSignature canonical signature identifying the subscriber method
     */
    public EventSubscriberDescriptor(
            final Object entrypoint,
            final Method method,
            final Class<? extends EventBus.TurboismEvent> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature) {
        this(
                entrypoint,
                method,
                eventType,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                reflective(entrypoint, method, canonicalSignature),
                null,
                false,
                null,
                null);
    }

    /**
     * Creates a new {@code EventSubscriberDescriptor} instance.
     *
     * @param entrypoint the entrypoint
     * @param method the method
     * @param eventType the event type
     * @param priority the priority
     * @param threadAffinity the thread affinity
     * @param entrypointOrdinal the entrypoint ordinal
     * @param methodOrdinal the method ordinal
     * @param canonicalSignature the canonical signature
     * @param handler the handler
     * @param explicitFailureBoundary the explicit failure boundary
     * @param explicitNoFailureInterception whether explicit no failure interception is enabled
     * @param customProviderId the custom provider id
     * @param customEventId the custom event id
     */
    public EventSubscriberDescriptor {
        entrypoint = Objects.requireNonNull(entrypoint, "entrypoint");
        eventType = Objects.requireNonNull(eventType, "eventType");
        priority = Objects.requireNonNull(priority, "priority");
        threadAffinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        canonicalSignature = Requirements.text(canonicalSignature, "canonicalSignature");
        handler = Objects.requireNonNull(handler, "handler");
        if (entrypointOrdinal < 0 || methodOrdinal < 0) {
            throw new IllegalArgumentException("subscriber ordinals must not be negative");
        }
        if (explicitFailureBoundary != null) {
            explicitFailureBoundary = Requirements.text(explicitFailureBoundary, "explicitFailureBoundary");
        }
        if ((customProviderId == null) != (customEventId == null)) {
            throw new IllegalArgumentException("customProviderId and customEventId must both be set or both be null");
        }
        if (customProviderId != null) {
            customProviderId = Requirements.text(customProviderId, "customProviderId");
            customEventId = Requirements.text(customEventId, "customEventId");
            if (eventType != PluginCustomEvent.class) {
                throw new IllegalArgumentException(
                        "Custom event subscriber must target PluginCustomEvent: " + eventType.getName());
            }
        }
    }

    /**
     * Creates a bridged typed event subscriber descriptor without a reflective Java {@link Method}.
     *
     * @param <T> concrete event type handled by this subscriber
     * @param entrypoint plugin entrypoint instance owning the subscriber
     * @param eventType subscribed event class
     * @param priority dispatch priority
     * @param entrypointOrdinal deterministic entrypoint ordering index
     * @param methodOrdinal deterministic subscriber ordering index within the entrypoint
     * @param canonicalSignature stable human-readable subscriber signature
     * @param failureBoundary optional explicit failure boundary override, or {@code null}
     * @param noFailureInterception whether centralized failure interception is disabled
     * @param handler typed event callback handler
     * @return the bridged event subscriber descriptor
     */
    public static <T extends EventBus.TurboismEvent> EventSubscriberDescriptor bridged(
            final Object entrypoint,
            final Class<T> eventType,
            final EventPriority priority,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final String failureBoundary,
            final boolean noFailureInterception,
            final EventSubscriberHandler<T> handler) {
        return bridged(
                entrypoint,
                eventType,
                priority,
                EventThreadAffinity.ASYNC,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                failureBoundary,
                noFailureInterception,
                handler);
    }

    /**
     * Creates a bridged typed event subscriber descriptor with explicit {@link EventThreadAffinity}
     * and without a reflective Java {@link Method}.
     *
     * @param <T> concrete event type handled by this subscriber
     * @param entrypoint plugin entrypoint instance owning the subscriber
     * @param eventType subscribed event class
     * @param priority dispatch priority
     * @param threadAffinity delivery thread affinity
     * @param entrypointOrdinal deterministic entrypoint ordering index
     * @param methodOrdinal deterministic subscriber ordering index within the entrypoint
     * @param canonicalSignature stable human-readable subscriber signature
     * @param failureBoundary optional explicit failure boundary override, or {@code null}
     * @param noFailureInterception whether centralized failure interception is disabled
     * @param handler typed event callback handler
     * @return the bridged event subscriber descriptor
     */
    public static <T extends EventBus.TurboismEvent> EventSubscriberDescriptor bridged(
            final Object entrypoint,
            final Class<T> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final String failureBoundary,
            final boolean noFailureInterception,
            final EventSubscriberHandler<T> handler) {
        final Class<T> resolvedType = Objects.requireNonNull(eventType, "eventType");
        final EventSubscriberHandler<T> delegate = Objects.requireNonNull(handler, "handler");
        final EventSubscriberHandler<EventBus.TurboismEvent> untyped =
                event -> delegate.handle(resolvedType.cast(event));
        return new EventSubscriberDescriptor(
                entrypoint,
                null,
                resolvedType,
                priority,
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                untyped,
                failureBoundary,
                noFailureInterception,
                null,
                null);
    }

    /**
     * Creates a bridged custom-topic event subscriber descriptor without a reflective Java {@link Method}.
     *
     * @param entrypoint plugin entrypoint instance owning the subscriber
     * @param providerId custom event provider plugin ID
     * @param eventId custom event topic ID
     * @param priority dispatch priority
     * @param entrypointOrdinal deterministic entrypoint ordering index
     * @param methodOrdinal deterministic subscriber ordering index within the entrypoint
     * @param canonicalSignature stable human-readable subscriber signature
     * @param failureBoundary optional explicit failure boundary override, or {@code null}
     * @param noFailureInterception whether centralized failure interception is disabled
     * @param handler custom event callback handler
     * @return the bridged custom-topic event subscriber descriptor
     */
    public static EventSubscriberDescriptor bridgedCustom(
            final Object entrypoint,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final String failureBoundary,
            final boolean noFailureInterception,
            final EventSubscriberHandler<PluginCustomEvent> handler) {
        return bridgedCustom(
                entrypoint,
                providerId,
                eventId,
                priority,
                EventThreadAffinity.ASYNC,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                failureBoundary,
                noFailureInterception,
                handler);
    }

    /**
     * Creates a bridged custom-topic event subscriber descriptor with explicit
     * {@link EventThreadAffinity} and without a reflective Java {@link Method}.
     *
     * @param entrypoint plugin entrypoint instance owning the subscriber
     * @param providerId custom event provider plugin ID
     * @param eventId custom event topic ID
     * @param priority dispatch priority
     * @param threadAffinity delivery thread affinity
     * @param entrypointOrdinal deterministic entrypoint ordering index
     * @param methodOrdinal deterministic subscriber ordering index within the entrypoint
     * @param canonicalSignature stable human-readable subscriber signature
     * @param failureBoundary optional explicit failure boundary override, or {@code null}
     * @param noFailureInterception whether centralized failure interception is disabled
     * @param handler custom event callback handler
     * @return the bridged custom-topic event subscriber descriptor
     */
    public static EventSubscriberDescriptor bridgedCustom(
            final Object entrypoint,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final String failureBoundary,
            final boolean noFailureInterception,
            final EventSubscriberHandler<PluginCustomEvent> handler) {
        final EventSubscriberHandler<PluginCustomEvent> delegate = Objects.requireNonNull(handler, "handler");
        final EventSubscriberHandler<EventBus.TurboismEvent> untyped =
                event -> delegate.handle(PluginCustomEvent.class.cast(event));
        return new EventSubscriberDescriptor(
                entrypoint,
                null,
                PluginCustomEvent.class,
                priority,
                Objects.requireNonNull(threadAffinity, "threadAffinity"),
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                untyped,
                failureBoundary,
                noFailureInterception,
                Requirements.text(providerId, "providerId"),
                Requirements.text(eventId, "eventId"));
    }

    /**
     * Returns whether this descriptor bridges an out-of-process subscriber without a reflective Java method.
     *
     * @return {@code true} when backed by a bridged remote handler
     */
    public boolean isBridged() {
        return method == null;
    }

    static <T extends EventBus.TurboismEvent> EventSubscriberDescriptor generated(
            final Object entrypoint,
            final Class<T> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final EventSubscriberHandler<T> handler) {
        // eventType.cast(event) enforces runtime type safety for the erased handler bridge.
        @SuppressWarnings("unchecked")
        final EventSubscriberHandler<EventBus.TurboismEvent> untyped = event -> handler.handle(eventType.cast(event));
        return new EventSubscriberDescriptor(
                entrypoint,
                generatedMethod(entrypoint, eventType, canonicalSignature),
                eventType,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                untyped,
                null,
                false,
                null,
                null);
    }

    static EventSubscriberDescriptor generatedCustom(
            final Object entrypoint,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature,
            final EventSubscriberHandler<PluginCustomEvent> handler) {
        final EventSubscriberHandler<PluginCustomEvent> delegate = Objects.requireNonNull(handler, "handler");
        final EventSubscriberHandler<EventBus.TurboismEvent> untyped =
                event -> delegate.handle(PluginCustomEvent.class.cast(event));
        return new EventSubscriberDescriptor(
                entrypoint,
                generatedMethod(entrypoint, PluginCustomEvent.class, canonicalSignature),
                PluginCustomEvent.class,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                untyped,
                null,
                false,
                Requirements.text(providerId, "providerId"),
                Requirements.text(eventId, "eventId"));
    }

    static EventSubscriberDescriptor reflectiveCustom(
            final Object entrypoint,
            final Method method,
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final String canonicalSignature) {
        return new EventSubscriberDescriptor(
                entrypoint,
                method,
                PluginCustomEvent.class,
                priority,
                threadAffinity,
                entrypointOrdinal,
                methodOrdinal,
                canonicalSignature,
                reflective(entrypoint, method, canonicalSignature),
                null,
                false,
                Requirements.text(providerId, "providerId"),
                Requirements.text(eventId, "eventId"));
    }

    /**
     * Returns whether this descriptor subscribes to a contracted custom event topic.
     *
     * @return {@code true} when both custom provider ID and custom event ID are set
     */
    public boolean isCustomEvent() {
        return customProviderId != null && customEventId != null;
    }

    /**
     * Returns the subscriber failure boundary declared on its bridge metadata, method, or entrypoint type.
     *
     * @return the failure boundary
     */
    public String failureBoundary() {
        if (explicitFailureBoundary != null) {
            return explicitFailureBoundary;
        }
        if (method != null) {
            final FailureBoundary methodBoundary = method.getAnnotation(FailureBoundary.class);
            if (methodBoundary != null) {
                return Requirements.text(methodBoundary.value(), "@FailureBoundary value");
            }
        }
        final FailureBoundary typeBoundary = entrypoint.getClass().getAnnotation(FailureBoundary.class);
        return typeBoundary == null
                ? "event.subscribe"
                : Requirements.text(typeBoundary.value(), "@FailureBoundary value");
    }

    /**
     * Returns whether centralized failure interception is disabled for this subscriber.
     *
     * @return {@code true} if no failure interception succeeds
     */
    public boolean noFailureInterception() {
        return explicitNoFailureInterception
                || entrypoint.getClass().isAnnotationPresent(NoFailureInterception.class)
                || (method != null && method.isAnnotationPresent(NoFailureInterception.class));
    }

    private static <T extends EventBus.TurboismEvent> Method generatedMethod(
            final Object entrypoint, final Class<T> eventType, final String canonicalSignature) {
        final Object target = Objects.requireNonNull(entrypoint, "entrypoint");
        try {
            return HostHandleBinder.publicMethod(
                    target.getClass(), methodName(canonicalSignature), Objects.requireNonNull(eventType, "eventType"));
        } catch (NoSuchMethodException failure) {
            throw new IllegalArgumentException(
                    "Generated subscriber method is unavailable: " + canonicalSignature, failure);
        }
    }

    private static String methodName(final String canonicalSignature) {
        final String signature = Requirements.text(canonicalSignature, "canonicalSignature");
        final int separator = signature.indexOf('#');
        final int parameters = signature.indexOf('(', separator + 1);
        if (separator < 0 || parameters <= separator + 1) {
            throw new IllegalArgumentException("Generated subscriber canonicalSignature is invalid: " + signature);
        }
        return signature.substring(separator + 1, parameters);
    }

    /**
     * Invokes the subscriber under its entrypoint ClassLoader context.
     *
     * @param event the event
     * @throws java.lang.Throwable if an error occurs
     */
    public void invoke(final EventBus.TurboismEvent event) throws Throwable {
        final ClassLoader classLoader = entrypoint.getClass().getClassLoader();
        if (classLoader == null) {
            handler.handle(event);
            return;
        }
        try (ContextClassLoaderScope ignored = ContextClassLoaderScope.bind(classLoader)) {
            handler.handle(event);
        }
    }

    private static EventSubscriberHandler<EventBus.TurboismEvent> reflective(
            final Object entrypoint, final Method method, final String canonicalSignature) {
        final Object target = Objects.requireNonNull(entrypoint, "entrypoint");
        final Method reflected = Objects.requireNonNull(method, "method");
        return event -> {
            try {
                HostHandleBinder.invokeMethod(reflected, target, event);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException(
                        "Validated event subscriber became inaccessible: " + canonicalSignature, failure);
            }
        };
    }
}
