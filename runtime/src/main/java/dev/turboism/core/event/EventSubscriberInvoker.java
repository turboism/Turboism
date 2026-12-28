package dev.turboism.core.event;

import dev.turboism.sdk.event.EventBus;

/** Invokes one validated generated or reflective subscriber while preserving its failure. */
public final class EventSubscriberInvoker {

    /**
     * Invokes a validated subscriber descriptor with the delivered event.
     *
     * @param descriptor the descriptor
     * @param event the event
     * @throws java.lang.Throwable if an error occurs
     */
    public void invoke(final EventSubscriberDescriptor descriptor, final EventBus.TurboismEvent event)
            throws Throwable {
        descriptor.invoke(event);
    }
}
