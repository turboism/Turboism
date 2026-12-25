package dev.turboism.core.event;

import dev.turboism.core.event.failure.FailureBoundary;
import dev.turboism.core.event.failure.NoFailureInterception;
import dev.turboism.core.runtime.ContextClassLoaderScope;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberHandler;
import dev.turboism.sdk.event.EventThreadAffinity;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/** One validated subscriber and its deterministic ordering metadata. */
public record EventSubscriberDescriptor(
        Object entrypoint,
        Method method,
        Class<? extends EventBus.TurboismEvent> eventType,
        EventPriority priority,
        EventThreadAffinity threadAffinity,
        int entrypointOrdinal,
        int methodOrdinal,
        String canonicalSignature,
        EventSubscriberHandler<EventBus.TurboismEvent> handler) {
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
                reflective(entrypoint, method, canonicalSignature));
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
                reflective(entrypoint, method, canonicalSignature));
    }

    /**
     * Creates a subscriber descriptor with an explicit handler and default asynchronous affinity.
     *
     * @param entrypoint plugin entrypoint instance that owns the subscriber
     * @param method reflective subscriber method
     * @param eventType event type handled by this subscriber
     * @param priority dispatch priority for this subscriber
     * @param entrypointOrdinal deterministic ordinal of the declaring entrypoint
     * @param methodOrdinal deterministic ordinal of the subscriber method
     * @param canonicalSignature canonical signature identifying the subscriber method
     * @param handler compiled or reflective handler invoked on delivery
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
                handler);
    }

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
                untyped);
    }

    /** Returns the subscriber failure boundary declared on its method or entrypoint type. */
    public String failureBoundary() {
        final FailureBoundary methodBoundary = method.getAnnotation(FailureBoundary.class);
        if (methodBoundary != null) {
            return Requirements.text(methodBoundary.value(), "@FailureBoundary value");
        }
        final FailureBoundary typeBoundary = entrypoint.getClass().getAnnotation(FailureBoundary.class);
        return typeBoundary == null
                ? "event.subscribe"
                : Requirements.text(typeBoundary.value(), "@FailureBoundary value");
    }

    /** Returns whether centralized failure interception is disabled for this subscriber. */
    public boolean noFailureInterception() {
        return entrypoint.getClass().isAnnotationPresent(NoFailureInterception.class)
                || (method != null && method.isAnnotationPresent(NoFailureInterception.class));
    }

    private static <T extends EventBus.TurboismEvent> Method generatedMethod(
            final Object entrypoint, final Class<T> eventType, final String canonicalSignature) {
        final Object target = Objects.requireNonNull(entrypoint, "entrypoint");
        try {
            return target.getClass()
                    .getMethod(methodName(canonicalSignature), Objects.requireNonNull(eventType, "eventType"));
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

    /** Invokes the subscriber under its entrypoint ClassLoader context. */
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
                reflected.invoke(target, event);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            } catch (IllegalAccessException failure) {
                throw new IllegalStateException(
                        "Validated event subscriber became inaccessible: " + canonicalSignature, failure);
            }
        };
    }
}
