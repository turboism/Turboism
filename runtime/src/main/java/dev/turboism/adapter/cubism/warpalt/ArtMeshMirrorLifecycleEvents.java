package dev.turboism.adapter.cubism.warpalt;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.modeling.ArtMeshMirrorLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ArtMeshMirrorLifecycleEvent} states emitted by
 * {@link RuntimeArtMeshMirrorService}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class ArtMeshMirrorLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("ArtMesh mirror lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned ArtMesh mirror observations and vetoes.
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
     * Reports whether the current thread is already inside an active ArtMesh-mirror lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested ArtMesh-mirror write
     * calls on the same thread do not double-publish {@link ArtMeshMirrorLifecycleEvent} phases.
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
     * Consults the synchronous {@link ArtMeshMirrorLifecycleEvent.BeforeVeto} state.
     *
     * @param operation ArtMesh mirror write operation kind
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ArtMeshMirrorLifecycleEvent.Operation operation,
            final Optional<Boolean> targetEnabled,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targetEnabled, "targetEnabled");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ArtMeshMirrorLifecycleEvent.BeforeVeto.class, () -> {
            final ArtMeshMirrorLifecycleEvent.BeforeVeto.Callback callback =
                    ArtMeshMirrorLifecycleEvent.BeforeVeto.openCallback(operation, targetEnabled, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ArtMeshMirrorLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted ArtMesh mirror write operation is starting.
     *
     * @param operation ArtMesh mirror write operation kind
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     */
    public void before(
            final ArtMeshMirrorLifecycleEvent.Operation operation,
            final Optional<Boolean> targetEnabled,
            final Optional<String> detail) {
        publisher.publishSync(new ArtMeshMirrorLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetEnabled, "targetEnabled"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that an ArtMesh mirror write operation succeeded on the host.
     *
     * @param operation ArtMesh mirror write operation kind
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     */
    public void on(
            final ArtMeshMirrorLifecycleEvent.Operation operation,
            final Optional<Boolean> targetEnabled,
            final Optional<String> detail) {
        publisher.publish(new ArtMeshMirrorLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetEnabled, "targetEnabled"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that an ArtMesh mirror write operation settled.
     *
     * @param operation ArtMesh mirror write operation kind
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ArtMeshMirrorLifecycleEvent.Operation operation,
            final Optional<Boolean> targetEnabled,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ArtMeshMirrorLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetEnabled, "targetEnabled"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static ArtMeshMirrorLifecycleEvents disabled() {
        return new ArtMeshMirrorLifecycleEvents();
    }
}
