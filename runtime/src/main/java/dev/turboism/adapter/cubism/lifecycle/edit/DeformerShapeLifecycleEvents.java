package dev.turboism.adapter.cubism.lifecycle.edit;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.modeling.DeformerShapeLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Publishes {@link DeformerShapeLifecycleEvent} states for deformer original-shape, Bezier grid,
 * smart-expand, and reshape write boundaries.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class DeformerShapeLifecycleEvents implements DeferredSemanticLifecycleScope.VetoGuarded {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Deformer-shape lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned deformer-shape observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Returns whether the current thread is already inside an outer deformer-shape lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle publication scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link DeformerShapeLifecycleEvent} phases.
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
     * Consults the synchronous {@link DeformerShapeLifecycleEvent.BeforeVeto} state.
     *
     * @param deformerId target deformer ID
     * @param operation deformer shape operation kind
     * @param editLevel optional Bezier edit level when applicable
     * @param autoRefreshAvailable optional auto-refresh flag when applicable
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final DeformerId deformerId,
            final DeformerShapeLifecycleEvent.Operation operation,
            final Optional<Integer> editLevel,
            final Optional<Boolean> autoRefreshAvailable) {
        Objects.requireNonNull(deformerId, "deformerId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(editLevel, "editLevel");
        Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
        return publisher.veto(DeformerShapeLifecycleEvent.BeforeVeto.class, () -> {
            final DeformerShapeLifecycleEvent.BeforeVeto.Callback callback =
                    DeformerShapeLifecycleEvent.BeforeVeto.openCallback(
                            deformerId, operation, editLevel, autoRefreshAvailable);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public DeformerShapeLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted deformer-shape mutation is starting.
     *
     * @param deformerId target deformer ID
     * @param operation deformer shape operation kind
     * @param editLevel optional Bezier edit level when applicable
     * @param autoRefreshAvailable optional auto-refresh flag when applicable
     */
    public void before(
            final DeformerId deformerId,
            final DeformerShapeLifecycleEvent.Operation operation,
            final Optional<Integer> editLevel,
            final Optional<Boolean> autoRefreshAvailable) {
        publisher.publishSync(new DeformerShapeLifecycleEvent.Before(
                Objects.requireNonNull(deformerId, "deformerId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(editLevel, "editLevel"),
                Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable")));
    }

    /**
     * Announces asynchronously that a deformer-shape mutation took effect.
     *
     * @param deformerId target deformer ID
     * @param operation deformer shape operation kind
     * @param editLevel optional Bezier edit level when applicable
     * @param autoRefreshAvailable optional auto-refresh flag when applicable
     */
    public void on(
            final DeformerId deformerId,
            final DeformerShapeLifecycleEvent.Operation operation,
            final Optional<Integer> editLevel,
            final Optional<Boolean> autoRefreshAvailable) {
        publisher.publish(new DeformerShapeLifecycleEvent.On(
                Objects.requireNonNull(deformerId, "deformerId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(editLevel, "editLevel"),
                Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable")));
    }

    /**
     * Announces asynchronously that a deformer-shape operation settled.
     *
     * @param deformerId target deformer ID
     * @param operation deformer shape operation kind
     * @param editLevel optional Bezier edit level when applicable
     * @param autoRefreshAvailable optional auto-refresh flag when applicable
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final DeformerId deformerId,
            final DeformerShapeLifecycleEvent.Operation operation,
            final Optional<Integer> editLevel,
            final Optional<Boolean> autoRefreshAvailable,
            final boolean succeeded) {
        publisher.publish(new DeformerShapeLifecycleEvent.After(
                Objects.requireNonNull(deformerId, "deformerId"),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(editLevel, "editLevel"),
                Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable"),
                succeeded));
    }

    /**
     * Executes a void deformer-shape mutation under the full {@code BeforeVeto -> Before -> On ->
     * After} lifecycle. If a subscriber vetoes in {@code BeforeVeto}, this method returns cleanly
     * without entering {@link DeferredSemanticLifecycleScope} or running {@code action}.
     *
     * @param deformerId target deformer ID
     * @param operation deformer shape operation kind
     * @param editLevel optional Bezier edit level when applicable
     * @param autoRefreshAvailable optional auto-refresh flag when applicable
     * @param action the mutation action to execute once admitted
     */
    public void runVoidLifecycle(
            final DeformerId deformerId,
            final DeformerShapeLifecycleEvent.Operation operation,
            final Optional<Integer> editLevel,
            final Optional<Boolean> autoRefreshAvailable,
            final Runnable action) {
        Objects.requireNonNull(deformerId, "deformerId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(editLevel, "editLevel");
        Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
        Objects.requireNonNull(action, "action");
        if (isActiveOnCurrentThread()) {
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        action.run();
                        return Boolean.TRUE;
                    },
                    Boolean::booleanValue);
            return;
        }
        if (veto(deformerId, operation, editLevel, autoRefreshAvailable).isPresent()) {
            return;
        }
        DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(deformerId, operation, editLevel, autoRefreshAvailable);
                    boolean succeeded = false;
                    try {
                        runWithinActiveScope(() -> {
                            action.run();
                            return null;
                        });
                        on(deformerId, operation, editLevel, autoRefreshAvailable);
                        succeeded = true;
                        return Boolean.TRUE;
                    } finally {
                        after(deformerId, operation, editLevel, autoRefreshAvailable, succeeded);
                    }
                },
                Boolean::booleanValue);
    }
}
