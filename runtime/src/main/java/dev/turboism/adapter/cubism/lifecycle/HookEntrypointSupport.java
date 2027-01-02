package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared plugin-entrypoint queries for the legacy hook registries.
 *
 * <p>Every registry asks the same three questions about a plugin entrypoint: does the plugin hold
 * a permission, does the entrypoint subscribe to an event, and does it override a legacy callback
 * instead of inheriting the base no-op. The answers depend only on the entrypoint class, so each
 * one is resolved once per class and reused for every later plugin generation.</p>
 */
final class HookEntrypointSupport {

    /** Subscribed event parameter types per entrypoint class, in declaration order. */
    private static final ReflectCaches.PerClassCache<List<Class<?>>> SUBSCRIBED_PARAMETERS =
            ReflectCaches.perClass(type -> {
                final List<Class<?>> parameters = new ArrayList<>();
                for (final Method method : type.getMethods()) {
                    if (method.isAnnotationPresent(SubscribeEvent.class) && method.getParameterCount() == 1) {
                        parameters.add(method.getParameterTypes()[0]);
                    }
                }
                return List.copyOf(parameters);
            });

    /** Override verdicts per entrypoint class, keyed by the exact callback signature. */
    private static final ReflectCaches.PerClassCache<Map<OverrideKey, Boolean>> OVERRIDES =
            ReflectCaches.perClass(type -> {
                return new ConcurrentHashMap<>();
            });

    private HookEntrypointSupport() {}

    /**
     * Reports whether the plugin declares the permission.
     *
     * @param descriptor the plugin generation to inspect
     * @param permissionId the permission identifier the hook requires
     * @return {@code true} when the plugin holds that permission
     */
    static boolean hasPermission(final PluginDescriptor descriptor, final String permissionId) {
        return descriptor.permissions().stream()
                .anyMatch(permission -> permission.id().equals(permissionId));
    }

    /**
     * Reports whether the entrypoint declares a subscriber for the event type.
     *
     * @param entrypoint the plugin entrypoint instance
     * @param eventType the event the hook would deliver
     * @return {@code true} when one subscriber parameter accepts that event
     */
    static boolean subscribes(final Object entrypoint, final Class<? extends EventBus.TurboismEvent> eventType) {
        if (entrypoint instanceof DynamicHookEntrypoint dynamic) {
            return dynamic.subscribesEvent(eventType);
        }
        for (final Class<?> declared : SUBSCRIBED_PARAMETERS.get(entrypoint.getClass())) {
            if (declared.isAssignableFrom(eventType)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether the entrypoint instance overrides a legacy callback from a signature table,
     * converting unknown method names and missing contracts into registry exceptions.
     *
     * @param entrypoint the plugin entrypoint instance
     * @param methodName the legacy callback name
     * @param signatures immutable map from callback name to exact parameter types
     * @param baseTypes declaring classes that represent the inherited no-op
     * @param unknownMethodPrefix error message prefix when {@code methodName} is absent from {@code signatures}
     * @param unavailableContractPrefix error message prefix when reflection cannot resolve the callback
     * @return {@code true} when the entrypoint supplies its own implementation
     */
    static boolean overrides(
            final Object entrypoint,
            final String methodName,
            final Map<String, Class<?>[]> signatures,
            final Set<Class<?>> baseTypes,
            final String unknownMethodPrefix,
            final String unavailableContractPrefix) {
        final Class<?>[] parameterTypes = signatures.get(methodName);
        if (parameterTypes == null) {
            throw new IllegalArgumentException(unknownMethodPrefix + methodName);
        }
        try {
            return overrides(entrypoint, methodName, parameterTypes, baseTypes);
        } catch (NoSuchMethodException failure) {
            throw new IllegalStateException(unavailableContractPrefix + methodName, failure);
        }
    }

    /**
     * Reports whether the entrypoint instance overrides a legacy callback instead of inheriting
     * the base no-op, honoring dynamic entrypoints such as Python plugins.
     */
    static boolean overrides(
            final Object entrypoint,
            final String methodName,
            final Class<?>[] parameterTypes,
            final Set<Class<?>> baseTypes)
            throws NoSuchMethodException {
        if (entrypoint instanceof DynamicHookEntrypoint dynamic) {
            return dynamic.declaresHook(methodName);
        }
        return overrides(entrypoint.getClass(), methodName, parameterTypes, baseTypes);
    }

    /**
     * Reports whether the entrypoint overrides a legacy callback instead of inheriting the base.
     *
     * @param entrypointType the plugin entrypoint class
     * @param methodName the legacy callback name
     * @param parameterTypes the exact callback parameter types
     * @param baseTypes declaring classes that represent the inherited no-op
     * @return {@code true} when a subclass supplies its own implementation
     * @throws NoSuchMethodException when the entrypoint class declares no such callback
     */
    static boolean overrides(
            final Class<?> entrypointType,
            final String methodName,
            final Class<?>[] parameterTypes,
            final Set<Class<?>> baseTypes)
            throws NoSuchMethodException {
        final OverrideKey key = new OverrideKey(methodName, List.of(parameterTypes), baseTypes);
        final Map<OverrideKey, Boolean> cache = OVERRIDES.get(entrypointType);
        final Boolean cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        final Method implementation = MethodHandleCache.method(entrypointType, methodName, parameterTypes);
        final boolean overridden = !baseTypes.contains(implementation.getDeclaringClass());
        cache.put(key, overridden);
        return overridden;
    }

    /** One legacy callback signature and the base declarations that count as "not overridden". */
    private record OverrideKey(String methodName, List<Class<?>> parameterTypes, Set<Class<?>> baseTypes) {}
}
