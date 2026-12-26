package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link HistoryLifecycleEvent} states for one history producer.
 *
 * <p>A producer that receives no broker publishes nothing, so unit-level history and transaction
 * hosts stay usable without a session event bus. Publication failures are contained: the history
 * operation's own result never depends on an observer.</p>
 */
public final class HistoryLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /** Attaches the session broker used for runtime-owned history observations. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value) {
                throw new IllegalStateException("History lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Dispatches a synchronous {@link HistoryLifecycleEvent.BeforeVeto} check before a history
     * operation runs. Fails open when no broker is attached or a non-fatal error occurs.
     *
     * @param kind the history operation about to execute
     * @param targetPosition optional requested cursor position
     * @return the first cancellation reason if vetoed, or empty when allowed
     */
    public Optional<String> beforeVeto(final HistoryLifecycleEvent.Kind kind, final Optional<Integer> targetPosition) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(targetPosition, "targetPosition");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(HistoryLifecycleEvent.BeforeVeto.class, () -> {
                final HistoryLifecycleEvent.BeforeVeto.Callback callback =
                        HistoryLifecycleEvent.BeforeVeto.openCallback(kind, targetPosition);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public HistoryLifecycleEvent.BeforeVeto event() {
                        return callback.event();
                    }

                    @Override
                    public void close() {
                        callback.close();
                    }
                };
            });
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /** Announces synchronously that one history operation is starting. */
    public void before(final HistoryLifecycleEvent.Kind kind, final Optional<Integer> targetPosition) {
        publishSync(new HistoryLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(targetPosition, "targetPosition")));
    }

    /** Announces that one history operation moved the history state. */
    public void on(final HistoryLifecycleEvent.Kind kind, final int entryCount, final int position) {
        publish(new HistoryLifecycleEvent.On(Objects.requireNonNull(kind, "kind"), entryCount, position));
    }

    /** Announces that one history operation settled. */
    public void after(
            final HistoryLifecycleEvent.Kind kind, final boolean succeeded, final int entryCount, final int position) {
        publish(new HistoryLifecycleEvent.After(Objects.requireNonNull(kind, "kind"), succeeded, entryCount, position));
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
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

    private void publishSync(final dev.turboism.sdk.event.TurboismEvent event) {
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
}
