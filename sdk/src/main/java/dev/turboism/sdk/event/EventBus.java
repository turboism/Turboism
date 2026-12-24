package dev.turboism.sdk.event;

import dev.turboism.sdk.plugin.Registration;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Typed event bus for plugin-to-plugin and framework-to-plugin communication.
 *
 * <p>Ordinary observations are asynchronous. Runtime-published events match by supertype: a
 * subscriber on a sealed family root receives every member state, and a subscriber on
 * {@link TurboismEvent} receives every runtime-owned event it is permitted to see.
 * Plugin-published events are routed differently — by exact type only — so a root
 * subscription never receives an arbitrary plugin-defined type. Delivery of each runtime-owned
 * concrete type checks its domain permissions, including
 * {@code turboism.cubism.model.intercept} for mutable {@code *Before} transform states.
 * Root subscriptions remain valid without every domain permission and receive only authorized
 * concrete types. Most events are immutable observations
 * delivered after the fact — only event contracts that document a callback scope (for
 * example {@code ParameterValueEvent.Before}) participate in synchronous
 * transformation. See {@code sdk/event-coverage.md} for the supported event
 * origins.</p>
 */
public interface EventBus {

    /**
     * Subscribes {@code listener} to events assignable to {@code type}. Closing the returned
     * {@link Registration} unsubscribes the listener.
     *
     * @param <T> the value type
     * @param type the type
     * @param listener the listener
     * @return the subscribe
     */
    <T extends TurboismEvent> Registration subscribe(Class<T> type, Consumer<T> listener);

    /**
     * Publishes {@code event} to every matching subscriber.
     *
     * @param <T> the value type
     * @param event the event
     */
    <T extends TurboismEvent> void publish(T event);

    /**
     * Publishes a contracted custom envelope event declared in this plugin's {@code eventExports}
     * under {@code eventId}.
     *
     * <p>The runtime fills in the declaring provider identifier and active {@code contractVersion}
     * from the provider's approved descriptor, validates generation authority and pure-data payload
     * bounds, and routes the resulting {@link PluginCustomEvent} only to authorized topic
     * subscribers.</p>
     *
     * @param eventId stable lowercase event identifier declared in this plugin's {@code eventExports}
     * @param payload immutable pure-data payload map (or {@code null} for an empty payload)
     */
    default void publishCustom(final String eventId, final Map<String, Object> payload) {
        throw new UnsupportedOperationException("Custom envelope events are not supported by this EventBus");
    }

    /**
     * Subscribes {@code listener} at {@link EventPriority#NORMAL} to contracted custom envelope
     * events exported by {@code providerId} under {@code eventId}.
     *
     * @param providerId reverse-domain plugin identifier of the declaring event provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param listener callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default Registration subscribeCustom(
            final String providerId, final String eventId, final Consumer<PluginCustomEvent> listener) {
        return subscribeCustom(providerId, eventId, EventPriority.NORMAL, listener);
    }

    /**
     * Subscribes {@code listener} with an explicit {@link EventPriority} to contracted custom
     * envelope events exported by {@code providerId} under {@code eventId}.
     *
     * @param providerId reverse-domain plugin identifier of the declaring event provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param priority dispatch priority for {@code listener}
     * @param listener callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final Consumer<PluginCustomEvent> listener) {
        throw new UnsupportedOperationException("Custom envelope events are not supported by this EventBus");
    }

    /**
     * Legacy nested event marker retained for backward compatibility. All shipped event
     * families implement the top-level {@link dev.turboism.sdk.event.TurboismEvent}
     * contract, which extends this marker so existing subscribers keep working.
     */
    interface TurboismEvent {
        // compatibility marker
    }
}
