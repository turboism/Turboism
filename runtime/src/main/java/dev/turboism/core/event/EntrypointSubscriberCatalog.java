package dev.turboism.core.event;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Validates and deterministically catalogs annotated plugin entrypoint methods. */
public final class EntrypointSubscriberCatalog {

    /**
     * Validated subscriber metadata per entrypoint class. A loaded {@link Class} never gains or
     * loses members, so one validation serves every later plugin generation of that class.
     */
    private static final ReflectCaches.PerClassCache<List<Method>> SUBSCRIBERS = ReflectCaches.perClass(type -> {
        validateDeclaredMethods(type);
        return Arrays.stream(type.getMethods())
                .filter(method -> method.isAnnotationPresent(SubscribeEvent.class))
                .filter(method -> !method.isBridge() && !method.isSynthetic())
                .sorted(Comparator.comparing(EntrypointSubscriberCatalog::signature))
                .toList();
    });

    /**
     * Inspects entrypoints and returns their validated, deterministically ordered subscribers.
     *
     * @param entrypoints the entrypoints
     * @return the inspect
     */
    public List<EventSubscriberDescriptor> inspect(final List<?> entrypoints) {
        final List<?> values = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
        final List<EventSubscriberDescriptor> descriptors = new ArrayList<>();
        for (int entrypointOrdinal = 0; entrypointOrdinal < values.size(); entrypointOrdinal++) {
            descriptors.addAll(
                    inspectOne(Objects.requireNonNull(values.get(entrypointOrdinal), "entrypoint"), entrypointOrdinal));
        }
        return List.copyOf(descriptors);
    }

    List<EventSubscriberDescriptor> inspectOne(final Object entrypoint, final int entrypointOrdinal) {
        final Object value = Objects.requireNonNull(entrypoint, "entrypoint");
        final List<Method> methods = SUBSCRIBERS.get(value.getClass());
        final List<EventSubscriberDescriptor> descriptors = new ArrayList<>();
        for (int methodOrdinal = 0; methodOrdinal < methods.size(); methodOrdinal++) {
            descriptors.add(descriptor(value, methods.get(methodOrdinal), entrypointOrdinal, methodOrdinal));
        }
        return List.copyOf(descriptors);
    }

    private static void validateDeclaredMethods(final Class<?> type) {
        for (Method method : HostHandleBinder.declaredMethodsUp(type)) {
            if (!method.isAnnotationPresent(SubscribeEvent.class) || method.isBridge() || method.isSynthetic()) {
                continue;
            }
            if (!Modifier.isPublic(method.getModifiers())) {
                throw invalid(method, "subscriber must be a public instance method");
            }
        }
    }

    private static EventSubscriberDescriptor descriptor(
            final Object entrypoint, final Method method, final int entrypointOrdinal, final int methodOrdinal) {
        final int modifiers = method.getModifiers();
        if (!Modifier.isPublic(modifiers) || Modifier.isStatic(modifiers)) {
            throw invalid(method, "subscriber must be a public instance method");
        }
        if (method.getReturnType() != void.class) {
            throw invalid(method, "subscriber must return void");
        }
        if (method.getParameterCount() != 1) {
            throw invalid(method, "subscriber must declare exactly one event parameter");
        }
        final Class<?> parameterType = method.getParameterTypes()[0];
        if (!EventBus.TurboismEvent.class.isAssignableFrom(parameterType)) {
            throw invalid(method, "subscriber parameter must implement TurboismEvent");
        }
        // isAssignableFrom(parameterType) verifies TurboismEvent subtype before narrowing.
        @SuppressWarnings("unchecked")
        final Class<? extends EventBus.TurboismEvent> eventType =
                (Class<? extends EventBus.TurboismEvent>) parameterType;
        final SubscribeEvent annotation = method.getAnnotation(SubscribeEvent.class);
        RuntimeEventContractCatalog.requireThreadAffinityAllowed(eventType, annotation.thread());
        final String providerId = annotation.providerId();
        final String eventId = annotation.eventId();
        final boolean hasProviderId = !providerId.isEmpty();
        final boolean hasEventId = !eventId.isEmpty();
        if (hasProviderId || hasEventId) {
            if (providerId.isBlank() || eventId.isBlank()) {
                throw invalid(method, "custom event subscribers must specify both non-blank providerId and eventId");
            }
            if (eventType != PluginCustomEvent.class) {
                throw invalid(
                        method,
                        "providerId and eventId are only permitted for "
                                + PluginCustomEvent.class.getName()
                                + " subscribers");
            }
            return EventSubscriberDescriptor.reflectiveCustom(
                    entrypoint,
                    method,
                    providerId,
                    eventId,
                    annotation.priority(),
                    annotation.thread(),
                    entrypointOrdinal,
                    methodOrdinal,
                    signature(method));
        }
        if (eventType == PluginCustomEvent.class) {
            throw invalid(
                    method,
                    "PluginCustomEvent must be subscribed with non-blank @SubscribeEvent(providerId = ..., eventId ="
                            + " ...) or via EventBus.subscribeCustom(providerId, eventId, ...)");
        }
        return new EventSubscriberDescriptor(
                entrypoint,
                method,
                eventType,
                annotation.priority(),
                annotation.thread(),
                entrypointOrdinal,
                methodOrdinal,
                signature(method));
    }

    private static String signature(final Method method) {
        return method.getDeclaringClass().getName()
                + "#" + method.getName()
                + Arrays.stream(method.getParameterTypes())
                        .map(Class::getName)
                        .collect(java.util.stream.Collectors.joining(",", "(", ")"))
                + ":" + method.getReturnType().getName();
    }

    private static IllegalArgumentException invalid(final Method method, final String message) {
        return new IllegalArgumentException("Invalid @SubscribeEvent method " + signature(method) + ": " + message);
    }
}
