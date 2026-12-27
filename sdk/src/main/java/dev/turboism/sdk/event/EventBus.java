package dev.turboism.sdk.event;

import dev.turboism.sdk.plugin.Registration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Typed event bus for plugin-to-plugin and framework-to-plugin communication.
 *
 * <p>Every concrete SDK event declares its authoritative delivery mode via
 * {@link dev.turboism.sdk.event.TurboismEvent.Delivery}. Ordinary observations are asynchronous
 * ({@link dev.turboism.sdk.event.TurboismEvent.DeliveryMode#ASYNC}), while synchronous events
 * ({@link dev.turboism.sdk.event.TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION},
 * {@link dev.turboism.sdk.event.TurboismEvent.DeliveryMode#SYNCHRONOUS_LIFECYCLE_BARRIER}, and
 * {@link dev.turboism.sdk.event.TurboismEvent.DeliveryMode#SYNCHRONOUS_INTERCEPT}) execute
 * synchronously on the triggering thread and reject {@link EventThreadAffinity#UI} subscriptions.
 * Runtime-published events match by supertype: a subscriber on a sealed family root receives every
 * member state, and a subscriber on
 * {@link TurboismEvent} receives every runtime-owned event it is permitted to see.
 * Plugin-published events are routed differently — by exact type only — so a root
 * subscription never receives an arbitrary plugin-defined type. Delivery of each runtime-owned
 * concrete type checks its domain permissions, including
 * {@code turboism.cubism.model.intercept} for mutable {@code *Before} transform states.
 * Root subscriptions remain valid without every domain permission and receive only authorized
 * concrete types. See {@code sdk/event-coverage.md} for the supported event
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
     * Subscribes {@code listener} to events assignable to {@code type} with an explicit
     * {@link EventPriority}.
     *
     * @param <T> the event type
     * @param type event class or supertype to subscribe to
     * @param priority dispatch priority for {@code listener}
     * @param listener event callback invoked when matching events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default <T extends TurboismEvent> Registration subscribe(
            final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
        Objects.requireNonNull(priority, "priority");
        return subscribe(type, listener);
    }

    /**
     * Subscribes {@code listener} at {@link EventPriority#NORMAL} to events assignable to
     * {@code type} with an explicit {@link EventThreadAffinity}.
     *
     * @param <T> the event type
     * @param type event class or supertype to subscribe to
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener event callback invoked when matching events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default <T extends TurboismEvent> Registration subscribe(
            final Class<T> type, final EventThreadAffinity threadAffinity, final Consumer<T> listener) {
        return subscribe(type, EventPriority.NORMAL, threadAffinity, listener);
    }

    /**
     * Subscribes {@code listener} to events assignable to {@code type} with an explicit
     * {@link EventPriority} and {@link EventThreadAffinity}.
     *
     * @param <T> the event type
     * @param type event class or supertype to subscribe to
     * @param priority dispatch priority for {@code listener}
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener event callback invoked when matching events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default <T extends TurboismEvent> Registration subscribe(
            final Class<T> type,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<T> listener) {
        if (Objects.requireNonNull(threadAffinity, "threadAffinity") == EventThreadAffinity.ASYNC) {
            return subscribe(type, priority, listener);
        }
        throw new UnsupportedOperationException("UI thread affinity is not supported by this EventBus");
    }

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
    default void publishCustom(final String eventId, final Map<String, ?> payload) {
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
     * Subscribes {@code listener} at {@link EventPriority#NORMAL} with an explicit
     * {@link EventThreadAffinity} to contracted custom envelope events exported by
     * {@code providerId} under {@code eventId}.
     *
     * @param providerId reverse-domain plugin identifier of the declaring event provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        return subscribeCustom(providerId, eventId, EventPriority.NORMAL, threadAffinity, listener);
    }

    /**
     * Subscribes {@code listener} with an explicit {@link EventPriority} and
     * {@link EventThreadAffinity} to contracted custom envelope events exported by
     * {@code providerId} under {@code eventId}.
     *
     * @param providerId reverse-domain plugin identifier of the declaring event provider
     * @param eventId stable lowercase event identifier declared in {@code eventImports}
     * @param priority dispatch priority for {@code listener}
     * @param threadAffinity delivery thread affinity for asynchronous observations
     * @param listener callback invoked when matching custom events are published
     * @return registration handle that unsubscribes {@code listener} when closed
     */
    default Registration subscribeCustom(
            final String providerId,
            final String eventId,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<PluginCustomEvent> listener) {
        if (Objects.requireNonNull(threadAffinity, "threadAffinity") == EventThreadAffinity.ASYNC) {
            return subscribeCustom(providerId, eventId, priority, listener);
        }
        throw new UnsupportedOperationException("UI thread affinity is not supported by this EventBus");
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
