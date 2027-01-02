package dev.turboism.core.event;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Shared runtime-owned lifecycle event publisher encapsulating broker attachment, detachment on
 * session close, synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code
 * On}/{@code After} publication.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Non-fatal publication failures are contained while fatal JVM errors propagate.
 */
public final class RuntimeLifecycleEventPublisher {

    private final String familyLabel;
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Creates a new publisher for the named lifecycle event family.
     *
     * @param familyLabel human-readable lifecycle family label for diagnostics
     */
    public RuntimeLifecycleEventPublisher(final String familyLabel) {
        this.familyLabel = Objects.requireNonNull(familyLabel, "familyLabel");
    }

    /**
     * Attaches the session broker used for runtime-owned observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(familyLabel + " already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Disconnects the currently attached broker, releasing any reference to a closed session's
     * event bus.
     */
    public void detachEventBroker() {
        synchronized (this) {
            eventBroker = null;
        }
    }

    /**
     * Returns whether the currently attached broker has any observers for the given event type.
     *
     * @param eventType concrete or supertype event class to check
     * @return {@code true} when a broker is attached and has at least one matching subscriber
     */
    public boolean hasObserversFor(final Class<? extends TurboismEvent> eventType) {
        Objects.requireNonNull(eventType, "eventType");
        final RuntimeEventBroker broker = eventBroker;
        return broker != null && broker.hasObserversFor(eventType);
    }

    /**
     * Consults synchronous {@code BeforeVeto} subscribers using a scoped cancellable callback.
     *
     * @param eventType concrete cancellable event type
     * @param callbackFactory factory producing the scoped cancellable callback
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final Class<? extends CancellableEvent> eventType,
            final Supplier<RuntimeEventBroker.CancellableCallback> callbackFactory) {
        Objects.requireNonNull(eventType, "eventType");
        Objects.requireNonNull(callbackFactory, "callbackFactory");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(eventType, callbackFactory);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Publishes an event synchronously on the attached broker, containing non-fatal failures.
     *
     * @param event the event to publish synchronously
     */
    public void publishSync(final TurboismEvent event) {
        Objects.requireNonNull(event, "event");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Publishes an event asynchronously on the attached broker, containing non-fatal failures.
     *
     * @param event the event to publish asynchronously
     */
    public void publish(final TurboismEvent event) {
        Objects.requireNonNull(event, "event");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Returns {@code Optional.of(value)} when {@code value} is non-null and non-blank, otherwise
     * {@link Optional#empty()}.
     *
     * @param value candidate string value
     * @return non-blank optional value
     */
    public static Optional<String> nonBlankOptional(final String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }
}
