package dev.turboism.sdk.event;

/**
 * Declares which thread context delivers asynchronous observation events to a subscriber.
 *
 * <p>Thread affinity applies only to asynchronous observation deliveries. Synchronous transform
 * and cancellable event contracts always run on the invoking host thread and must not declare
 * {@link #UI}.</p>
 */
public enum EventThreadAffinity {
    /** Delivers events on the runtime's asynchronous event worker lane (default). */
    ASYNC,
    /** Delivers events on the Swing Event Dispatch Thread (EDT). */
    UI
}
