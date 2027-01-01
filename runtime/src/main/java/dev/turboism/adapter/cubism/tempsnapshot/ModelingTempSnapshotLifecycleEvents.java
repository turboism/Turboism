package dev.turboism.adapter.cubism.tempsnapshot;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ModelingTempSnapshotLifecycleEvent} states emitted by
 * {@link RuntimeModelingTempSnapshotService}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class ModelingTempSnapshotLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Modeling temp snapshot lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned temporary snapshot observations and vetoes.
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
     * Reports whether the current thread is already inside an active temp-snapshot lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested temp-snapshot write
     * calls on the same thread do not double-publish {@link ModelingTempSnapshotLifecycleEvent}
     * phases.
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
     * Consults the synchronous {@link ModelingTempSnapshotLifecycleEvent.BeforeVeto} state.
     *
     * @param operation temporary snapshot write operation kind
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ModelingTempSnapshotLifecycleEvent.Operation operation,
            final int slotIndex,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ModelingTempSnapshotLifecycleEvent.BeforeVeto.class, () -> {
            final ModelingTempSnapshotLifecycleEvent.BeforeVeto.Callback callback =
                    ModelingTempSnapshotLifecycleEvent.BeforeVeto.openCallback(operation, slotIndex, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelingTempSnapshotLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted temporary snapshot write operation is starting.
     *
     * @param operation temporary snapshot write operation kind
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     */
    public void before(
            final ModelingTempSnapshotLifecycleEvent.Operation operation,
            final int slotIndex,
            final Optional<String> detail) {
        publisher.publishSync(new ModelingTempSnapshotLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), slotIndex, Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a temporary snapshot write operation succeeded on the host.
     *
     * @param operation temporary snapshot write operation kind
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     */
    public void on(
            final ModelingTempSnapshotLifecycleEvent.Operation operation,
            final int slotIndex,
            final Optional<String> detail) {
        publisher.publish(new ModelingTempSnapshotLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), slotIndex, Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a temporary snapshot write operation settled.
     *
     * @param operation temporary snapshot write operation kind
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ModelingTempSnapshotLifecycleEvent.Operation operation,
            final int slotIndex,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ModelingTempSnapshotLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                slotIndex,
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session
     * broker.
     *
     * @return a detached publisher
     */
    public static ModelingTempSnapshotLifecycleEvents disabled() {
        return new ModelingTempSnapshotLifecycleEvents();
    }
}
