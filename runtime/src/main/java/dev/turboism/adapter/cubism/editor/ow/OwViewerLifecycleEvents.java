package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link OwViewerLifecycleEvent} states for Cubism Viewer (OW) and MotionSync preset
 * write operations.
 *
 * <p>Publication failures are strictly contained so observer errors never corrupt host state or
 * alter the write result.</p>
 */
public final class OwViewerLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned OW viewer lifecycle events.
     *
     * @param broker session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("OW viewer lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link OwViewerLifecycleEvent.BeforeVeto} state before an OW write.
     *
     * @param operation pending OW operation
     * @param subjectId optional stable subject identifier
     * @return retained cancellation reason, or empty when the operation may proceed
     */
    public Optional<String> veto(final OwViewerLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(subjectId, "subjectId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(OwViewerLifecycleEvent.BeforeVeto.class, () -> {
                final OwViewerLifecycleEvent.BeforeVeto.Callback callback =
                        OwViewerLifecycleEvent.BeforeVeto.openCallback(operation, subjectId);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public OwViewerLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted OW viewer write operation is starting.
     *
     * @param operation admitted OW operation
     * @param subjectId optional stable subject identifier
     */
    public void before(final OwViewerLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        publishSync(new OwViewerLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(subjectId, "subjectId")));
    }

    /**
     * Announces asynchronously that an OW viewer write operation took effect.
     *
     * @param operation completed OW operation
     * @param subjectId optional stable subject identifier
     */
    public void on(final OwViewerLifecycleEvent.Operation operation, final Optional<String> subjectId) {
        publish(new OwViewerLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(subjectId, "subjectId")));
    }

    /**
     * Announces asynchronously that an OW viewer write operation settled.
     *
     * @param operation settled OW operation
     * @param succeeded whether the operation succeeded
     * @param subjectId optional stable subject identifier
     */
    public void after(
            final OwViewerLifecycleEvent.Operation operation,
            final boolean succeeded,
            final Optional<String> subjectId) {
        publish(new OwViewerLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                succeeded,
                Objects.requireNonNull(subjectId, "subjectId")));
    }

    private void publish(final TurboismEvent event) {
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

    private void publishSync(final TurboismEvent event) {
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
