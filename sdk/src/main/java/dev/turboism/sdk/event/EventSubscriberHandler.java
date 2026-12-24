package dev.turboism.sdk.event;

/**
 * Direct generated invocation target for one annotated event subscriber.
 *
 * @param <T> the value type
 */
@FunctionalInterface
public interface EventSubscriberHandler<T extends EventBus.TurboismEvent> {

    /**
     * Invokes the subscriber with its statically checked event type.
     *
     * @param event the event
     * @throws Throwable if the operation fails with {@code Throwable}
     */
    void handle(T event) throws Throwable;
}
