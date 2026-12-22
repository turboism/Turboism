package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.sdk.event.EventBus;

/**
 * Capability implemented by dynamic plugin entrypoints (such as out-of-process Python plugins)
 * that expose {@link dev.turboism.sdk.cubism.CubismPlugin} hook interfaces via a proxy and declare
 * at runtime which hook methods and {@code @subscribe_event} handlers are actually implemented.
 */
public interface DynamicHookEntrypoint {

    /**
     * Reports whether this entrypoint explicitly declares an implementation for the named Java
     * {@code CubismPlugin} hook method.
     *
     * @param javaMethodName Java method name on one of the {@code CubismPlugin} hook interfaces
     * @return {@code true} only when the dynamic plugin overrides that hook method
     */
    boolean declaresHook(String javaMethodName);

    /**
     * Reports whether this entrypoint declares an annotated event subscriber assignable from
     * {@code eventType}.
     *
     * @param eventType runtime event type
     * @return {@code true} when the dynamic plugin declares a matching subscriber
     */
    boolean subscribesEvent(Class<? extends EventBus.TurboismEvent> eventType);
}
