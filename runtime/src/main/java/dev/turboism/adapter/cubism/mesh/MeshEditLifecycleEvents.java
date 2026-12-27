package dev.turboism.adapter.cubism.mesh;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Publishes {@link MeshEditLifecycleEvent} states for {@link RuntimeMeshEditService} and direct
 * mesh-edit write boundaries.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level mesh edit services stay
 * usable without a session event bus. Publication failures are contained.</p>
 */
public final class MeshEditLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Returns whether the current thread is already inside an outer mesh-edit lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle publication scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link MeshEditLifecycleEvent} phases.
     *
     * @param action the work to execute
     * @param <T> the return type
     * @return the value returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link MeshEditLifecycleEvent} phases.
     *
     * @param action the work to execute
     */
    public void runWithinActiveScope(final Runnable action) {
        Objects.requireNonNull(action, "action");
        runWithinActiveScope(() -> {
            action.run();
            return null;
        });
    }

    /**
     * Executes {@code action} within the full four-phase {@link MeshEditLifecycleEvent} lifecycle
     * when no outer scope is already active on the current thread.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges, or {@code 1} for whole-mesh operations
     * @param onVetoed supplier producing the result when {@code BeforeVeto} cancels the operation
     * @param action the underlying mesh-edit operation
     * @param succeededPredicate predicate deciding whether the returned result counts as succeeded
     * @param <T> the result type
     * @return the result of {@code action}, or the value supplied by {@code onVetoed} when vetoed
     */
    public <T> T runLifecycle(
            final MeshEditLifecycleEvent.Operation operation,
            final int requestedCount,
            final Supplier<T> onVetoed,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(onVetoed, "onVetoed");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (isActiveOnCurrentThread()) {
            return action.get();
        }
        if (veto(operation, requestedCount).isPresent()) {
            return onVetoed.get();
        }
        before(operation, requestedCount);
        boolean succeeded = false;
        try {
            final T result = runWithinActiveScope(action);
            succeeded = succeededPredicate.test(result);
            if (succeeded) {
                on(operation, requestedCount, false);
            }
            return result;
        } finally {
            after(operation, requestedCount, succeeded, false);
        }
    }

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
     * @param requestedCount number of requested points or edges, or {@code 1} for whole-mesh operations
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
     * @param requestedCount number of requested points or edges, or {@code 1} for whole-mesh operations
     */
    public void before(final MeshEditLifecycleEvent.Operation operation, final int requestedCount) {
        publishSync(new MeshEditLifecycleEvent.Before(Objects.requireNonNull(operation, "operation"), requestedCount));
    }

    /**
     * Announces asynchronously that a mesh-edit operation took effect.
     *
     * @param operation mesh-edit operation kind
     * @param requestedCount number of requested points or edges, or {@code 1} for whole-mesh operations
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
     * @param requestedCount number of requested points or edges, or {@code 1} for whole-mesh operations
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
