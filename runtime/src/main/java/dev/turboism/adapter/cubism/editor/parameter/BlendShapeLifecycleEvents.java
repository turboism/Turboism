package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.modeling.BlendShapeLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link BlendShapeLifecycleEvent} states emitted by
 * {@link NativeBlendShapeBridge}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class BlendShapeLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("BlendShape lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned BlendShape observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /** Disconnects the currently attached session broker on session close or detach. */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Reports whether the current thread is already inside an active BlendShape lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested BlendShape write
     * calls on the same thread do not double-publish {@link BlendShapeLifecycleEvent} phases.
     *
     * @param <T> return type of {@code action}
     * @param action work to execute inside the active scope
     * @return value returned by {@code action}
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
     * Consults the synchronous {@link BlendShapeLifecycleEvent.BeforeVeto} state.
     *
     * @param operation BlendShape write operation
     * @param modelIdentity target model identity
     * @param target parameter-binding target
     * @param parameterId BlendShape parameter identifier
     * @param key optional keyframe value
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final BlendShapeLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Optional<Float> key) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(key, "key");
        return publisher.veto(BlendShapeLifecycleEvent.BeforeVeto.class, () -> {
            final BlendShapeLifecycleEvent.BeforeVeto.Callback callback =
                    BlendShapeLifecycleEvent.BeforeVeto.openCallback(
                            operation, modelIdentity, target, parameterId, key);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public BlendShapeLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted BlendShape write is starting.
     *
     * @param operation BlendShape write operation
     * @param modelIdentity target model identity
     * @param target parameter-binding target
     * @param parameterId BlendShape parameter identifier
     * @param key optional keyframe value
     */
    public void before(
            final BlendShapeLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Optional<Float> key) {
        publisher.publishSync(new BlendShapeLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parameterId, "parameterId"),
                Objects.requireNonNull(key, "key")));
    }

    /**
     * Announces asynchronously that a BlendShape write succeeded on the host.
     *
     * @param operation BlendShape write operation
     * @param modelIdentity target model identity
     * @param target parameter-binding target
     * @param parameterId BlendShape parameter identifier
     * @param key optional keyframe value
     */
    public void on(
            final BlendShapeLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Optional<Float> key) {
        publisher.publish(new BlendShapeLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parameterId, "parameterId"),
                Objects.requireNonNull(key, "key")));
    }

    /**
     * Announces asynchronously that a BlendShape write settled.
     *
     * @param operation BlendShape write operation
     * @param modelIdentity target model identity
     * @param target parameter-binding target
     * @param parameterId BlendShape parameter identifier
     * @param key optional keyframe value
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final BlendShapeLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Optional<Float> key,
            final boolean succeeded) {
        publisher.publish(new BlendShapeLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parameterId, "parameterId"),
                Objects.requireNonNull(key, "key"),
                succeeded));
    }

    /**
     * Executes a void BlendShape write under the full {@code BeforeVeto -> Before -> On -> After}
     * lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only after synchronous
     * veto admission.
     *
     * @param operation BlendShape write operation
     * @param modelIdentity target model identity
     * @param target parameter-binding target
     * @param parameterId BlendShape parameter identifier
     * @param key optional keyframe value
     * @param action mutation action to execute once admitted
     */
    public void runVetoedVoidLifecycle(
            final BlendShapeLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Optional<Float> key,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        if (isActiveOnCurrentThread()) {
            DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        action.run();
                        return null;
                    },
                    ignored -> true);
            return;
        }
        final Optional<String> vetoReason = veto(operation, modelIdentity, target, parameterId, key);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("blend-shape", vetoReason.get());
        }
        DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(operation, modelIdentity, target, parameterId, key);
                    boolean succeeded = false;
                    try {
                        runWithinActiveScope(() -> {
                            action.run();
                            return null;
                        });
                        on(operation, modelIdentity, target, parameterId, key);
                        succeeded = true;
                        return null;
                    } finally {
                        after(operation, modelIdentity, target, parameterId, key, succeeded);
                    }
                },
                ignored -> true);
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static BlendShapeLifecycleEvents disabled() {
        return new BlendShapeLifecycleEvents();
    }
}
