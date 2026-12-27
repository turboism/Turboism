package dev.turboism.adapter.cubism.mesh;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link MeshEditLifecycleEvent} states for {@link RuntimeMeshEditService}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level mesh edit services stay
 * usable without a session event bus. Publication failures are contained.</p>
 */
public final class MeshEditLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned mesh-edit observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Mesh-edit lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link MeshEditLifecycleEvent.BeforeVeto} state.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(final MeshEditLifecycleEvent.Operation operation, final int requestedCount) {
        Objects.requireNonNull(operation, "operation");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(MeshEditLifecycleEvent.BeforeVeto.class, () -> {
                final MeshEditLifecycleEvent.BeforeVeto.Callback callback =
                        MeshEditLifecycleEvent.BeforeVeto.openCallback(operation, requestedCount);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public MeshEditLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted mesh-edit operation is starting.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges
     */
    public void before(final MeshEditLifecycleEvent.Operation operation, final int requestedCount) {
        publishSync(new MeshEditLifecycleEvent.Before(Objects.requireNonNull(operation, "operation"), requestedCount));
    }

    /**
     * Announces asynchronously that a mesh-edit operation took effect.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges
     * @param partiallyApplied whether the operation was only partially applied
     */
    public void on(
            final MeshEditLifecycleEvent.Operation operation,
            final int requestedCount,
            final boolean partiallyApplied) {
        publish(new MeshEditLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), requestedCount, partiallyApplied));
    }

    /**
     * Announces asynchronously that a mesh-edit operation settled.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges
     * @param succeeded whether the operation succeeded
     * @param partiallyApplied whether the operation was only partially applied
     */
    public void after(
            final MeshEditLifecycleEvent.Operation operation,
            final int requestedCount,
            final boolean succeeded,
            final boolean partiallyApplied) {
        publish(new MeshEditLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"), requestedCount, succeeded, partiallyApplied));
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
