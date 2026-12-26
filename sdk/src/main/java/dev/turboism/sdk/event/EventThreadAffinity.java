package dev.turboism.sdk.event;

/**
 * Declares which thread context delivers asynchronous observation events to a subscriber.
 *
 * <p>Thread affinity applies only to asynchronous observation deliveries. Synchronous event
 * contracts ({@link TurboismEvent.DeliveryMode#isSynchronous()}) always run on the invoking
 * thread, so neither synchronous event types nor supertypes containing synchronous subtypes may
 * declare {@link #UI}.</p>
 */
public enum EventThreadAffinity {
    /** Delivers events on the runtime's asynchronous event worker lane (default). */
    ASYNC,
    /** Delivers events on the Swing Event Dispatch Thread (EDT). */
    UI
}
