package dev.turboism.sdk.event;

/** Runtime-owned registration sink used by generated subscriber catalogs. */
public interface EventSubscriberRegistrar {

    /**
     * Registers one generated subscriber binding.
     *
     * @param eventType concrete or family event type accepted by the subscriber
     * @param priority deterministic dispatch priority
     * @param methodOrdinal canonical method order within the entrypoint
     * @param canonicalSignature stable declaring-class, method, parameter, and return signature
     * @param handler direct generated method binding
     * @param <T> the value type
     */
    <T extends EventBus.TurboismEvent> void register(
            Class<T> eventType,
            EventPriority priority,
            int methodOrdinal,
            String canonicalSignature,
            EventSubscriberHandler<T> handler);

    /**
     * Registers one generated subscriber binding with an explicit {@link EventThreadAffinity}.
     *
     * @param eventType concrete or family event type accepted by the subscriber
     * @param priority deterministic dispatch priority
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param methodOrdinal canonical method order within the entrypoint
     * @param canonicalSignature stable declaring-class, method, parameter, and return signature
     * @param handler direct generated method binding
     * @param <T> the value type
     */
    default <T extends EventBus.TurboismEvent> void register(
            final Class<T> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int methodOrdinal,
            final String canonicalSignature,
            final EventSubscriberHandler<T> handler) {
        register(eventType, priority, methodOrdinal, canonicalSignature, handler);
    }

    /**
     * Registers one generated subscriber binding for a contracted {@link PluginCustomEvent} topic.
     *
     * @param providerId exporting plugin identifier for the custom event topic
     * @param eventId exported custom event topic identifier
     * @param priority deterministic dispatch priority
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param methodOrdinal canonical method order within the entrypoint
     * @param canonicalSignature stable declaring-class, method, parameter, and return signature
     * @param handler direct generated method binding
     */
    default void registerCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final int methodOrdinal,
            final String canonicalSignature,
            final EventSubscriberHandler<PluginCustomEvent> handler) {
        throw new UnsupportedOperationException(
                "Custom event registration is not supported by " + getClass().getName());
    }
}
