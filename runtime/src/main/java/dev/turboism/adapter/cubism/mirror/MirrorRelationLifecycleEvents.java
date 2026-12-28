package dev.turboism.adapter.cubism.mirror;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link MirrorRelationLifecycleEvent} states emitted by
 * {@link RuntimeObjectMirrorRelationService}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class MirrorRelationLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Mirror relation lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned mirror relation observations and vetoes.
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
     * Reports whether the current thread is already inside an active mirror-relation lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested mirror-relation write
     * calls on the same thread do not double-publish {@link MirrorRelationLifecycleEvent} phases.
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
     * Executes {@code action} inside a thread-local reentrancy scope so nested mirror-relation write
     * calls on the same thread do not double-publish {@link MirrorRelationLifecycleEvent} phases.
     *
     * @param action work to execute inside the active scope
     */
    public void runWithinActiveScope(final Runnable action) {
        Objects.requireNonNull(action, "action");
        runWithinActiveScope(() -> {
            action.run();
            return null;
        });
    }

    /**
     * Consults the synchronous {@link MirrorRelationLifecycleEvent.BeforeVeto} state.
     *
     * @param operation mirror relation write operation kind
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final MirrorRelationLifecycleEvent.Operation operation,
            final String modelGuid,
            final Optional<String> relationId,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(relationId, "relationId");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(MirrorRelationLifecycleEvent.BeforeVeto.class, () -> {
            final MirrorRelationLifecycleEvent.BeforeVeto.Callback callback =
                    MirrorRelationLifecycleEvent.BeforeVeto.openCallback(operation, modelGuid, relationId, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public MirrorRelationLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted mirror relation write operation is starting.
     *
     * @param operation mirror relation write operation kind
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     */
    public void before(
            final MirrorRelationLifecycleEvent.Operation operation,
            final String modelGuid,
            final Optional<String> relationId,
            final Optional<String> detail) {
        publisher.publishSync(new MirrorRelationLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelGuid, "modelGuid"),
                Objects.requireNonNull(relationId, "relationId"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a mirror relation write operation took effect.
     *
     * @param operation mirror relation write operation kind
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     */
    public void on(
            final MirrorRelationLifecycleEvent.Operation operation,
            final String modelGuid,
            final Optional<String> relationId,
            final Optional<String> detail) {
        publisher.publish(new MirrorRelationLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelGuid, "modelGuid"),
                Objects.requireNonNull(relationId, "relationId"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a mirror relation write operation settled.
     *
     * @param operation mirror relation write operation kind
     * @param modelGuid owning Cubism model GUID
     * @param relationId optional mirror relation identifier
     * @param detail optional operation detail
     * @param succeeded whether the operation committed cleanly
     */
    public void after(
            final MirrorRelationLifecycleEvent.Operation operation,
            final String modelGuid,
            final Optional<String> relationId,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new MirrorRelationLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelGuid, "modelGuid"),
                Objects.requireNonNull(relationId, "relationId"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Returns {@code Optional.of(value)} when {@code value} is non-null and non-blank, otherwise
     * {@link Optional#empty()}.
     *
     * @param value candidate string value
     * @return non-blank optional value
     */
    static Optional<String> nonBlankOptional(final String value) {
        return RuntimeLifecycleEventPublisher.nonBlankOptional(value);
    }
}
