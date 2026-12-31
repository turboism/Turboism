package dev.turboism.adapter.cubism.modeling;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ModelingSoloLifecycleEvent} states emitted by
 * {@link EditorModelingSoloAccess}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class ModelingSoloLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Modeling solo lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned modeling solo observations and vetoes.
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
     * Reports whether the current thread is already inside an active modeling-solo lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested modeling-solo write
     * calls on the same thread do not double-publish {@link ModelingSoloLifecycleEvent} phases.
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
     * Consults the synchronous {@link ModelingSoloLifecycleEvent.BeforeVeto} state.
     *
     * @param operation modeling solo write operation kind
     * @param detail optional summary of requested update fields
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(final ModelingSoloLifecycleEvent.Operation operation, final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ModelingSoloLifecycleEvent.BeforeVeto.class, () -> {
            final ModelingSoloLifecycleEvent.BeforeVeto.Callback callback =
                    ModelingSoloLifecycleEvent.BeforeVeto.openCallback(operation, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelingSoloLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted modeling solo write operation is starting.
     *
     * @param operation modeling solo write operation kind
     * @param detail optional summary of requested update fields
     */
    public void before(final ModelingSoloLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publishSync(new ModelingSoloLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling solo write operation succeeded on the host.
     *
     * @param operation modeling solo write operation kind
     * @param detail optional summary of requested update fields
     */
    public void on(final ModelingSoloLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publish(new ModelingSoloLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling solo write operation settled.
     *
     * @param operation modeling solo write operation kind
     * @param detail optional summary of requested update fields
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ModelingSoloLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ModelingSoloLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail"), succeeded));
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session
     * broker.
     *
     * @return a detached publisher
     */
    public static ModelingSoloLifecycleEvents disabled() {
        return new ModelingSoloLifecycleEvents();
    }
}
