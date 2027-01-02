package dev.turboism.adapter.cubism.modeling;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ModelingCommandLifecycleEvent} states emitted by verified
 * modeling, batch keyform, and parameter/viewer configuration write commands.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and coordinates with {@link DeferredSemanticLifecycleScope} so vetoed commands
 * suppress outer {@code CubismOperationLifecycleEvent} emission.</p>
 */
public final class ModelingCommandLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Modeling command lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned modeling command observations and vetoes.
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
     * Reports whether the current thread is already inside an active modeling-command lifecycle
     * scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested modeling command
     * writes on the same thread do not double-publish {@link ModelingCommandLifecycleEvent} phases.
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
     * Consults the synchronous {@link ModelingCommandLifecycleEvent.BeforeVeto} state.
     *
     * @param operation modeling command operation kind
     * @param detail optional summary of command scope or parameters
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ModelingCommandLifecycleEvent.Operation operation, final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ModelingCommandLifecycleEvent.BeforeVeto.class, () -> {
            final ModelingCommandLifecycleEvent.BeforeVeto.Callback callback =
                    ModelingCommandLifecycleEvent.BeforeVeto.openCallback(operation, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelingCommandLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted modeling command write is starting.
     *
     * @param operation modeling command operation kind
     * @param detail optional summary of command scope or parameters
     */
    public void before(final ModelingCommandLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publishSync(new ModelingCommandLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling command write succeeded on the host.
     *
     * @param operation modeling command operation kind
     * @param detail optional summary of command scope or parameters
     */
    public void on(final ModelingCommandLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publish(new ModelingCommandLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling command write settled.
     *
     * @param operation modeling command operation kind
     * @param detail optional summary of command scope or parameters
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ModelingCommandLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail"), succeeded));
    }

    /**
     * Executes a command write inside the full {@link ModelingCommandLifecycleEvent} lifecycle
     * ({@code BeforeVeto} -> {@code Before} -> action -> {@code On} -> {@code After}), coordinating
     * with any ambient {@link DeferredSemanticLifecycleScope}.
     *
     * @param <T> command result type
     * @param operation modeling command operation kind
     * @param detail optional detail summary
     * @param onVetoed supplier producing the rejected result when vetoed
     * @param action the host write action to execute when admitted
     * @param succeededPredicate predicate classifying whether the action result succeeded
     * @return the vetoed or executed result
     */
    public <T> T runLifecycle(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final Supplier<T> onVetoed,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(detail, "detail");
        Objects.requireNonNull(onVetoed, "onVetoed");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = veto(operation, detail);
        if (vetoReason.isPresent()) {
            return onVetoed.get();
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(operation, detail);
                    boolean succeeded = false;
                    try {
                        final T result = runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            on(operation, detail);
                        }
                        return result;
                    } finally {
                        after(operation, detail, succeeded);
                    }
                },
                succeededPredicate);
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session
     * broker.
     *
     * @return a detached publisher
     */
    public static ModelingCommandLifecycleEvents disabled() {
        return new ModelingCommandLifecycleEvents();
    }
}
