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

    /**
     * Attaches the session broker used for runtime-owned history observations.
     *
     * @param broker the broker
     */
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
     * Announces synchronously that one history operation is starting.
     *
     * @param kind the kind
     * @param targetPosition the target position
     */
    public void before(final HistoryLifecycleEvent.Kind kind, final Optional<Integer> targetPosition) {
        publishSync(new HistoryLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(targetPosition, "targetPosition")));
    }

    /**
     * Consults the synchronous {@link HistoryLifecycleEvent.BeforeVeto} state for one pending
     * history entry point.
     *
     * <p>The consult runs on the calling thread, in the caller's order, before the history
     * operation proceeds. A retained reason means every subscriber that already vetoed agreed the
     * operation must not run, so the caller returns without publishing any later phase. An
     * unbound broker, an unsupported host version or a subscriber failure all allow the host
     * operation: a veto that cannot be delivered never blocks the host.</p>
     *
     * @param kind the operation that is about to run
     * @param targetPosition the requested cursor position, empty when the operation has none
     * @return the retained cancellation reason, or empty when the operation may proceed
     */
    public Optional<String> veto(final HistoryLifecycleEvent.Kind kind, final Optional<Integer> targetPosition) {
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

    /**
     * Announces that one history operation moved the history state.
     *
     * @param kind the kind
     * @param entryCount the entry count
     * @param position the position
     */
    public void on(final HistoryLifecycleEvent.Kind kind, final int entryCount, final int position) {
        publish(new HistoryLifecycleEvent.On(Objects.requireNonNull(kind, "kind"), entryCount, position));
    }

    /**
     * Announces that one history operation settled.
     *
     * @param kind the kind
     * @param succeeded whether succeeded is enabled
     * @param entryCount the entry count
     * @param position the position
     */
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
