package dev.turboism.adapter.cubism.deformbrush;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.event.modeling.DeformBrushLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link DeformBrushLifecycleEvent} states emitted by
 * {@link RuntimeDeformBrushService}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class DeformBrushLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Deform brush lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned deform brush observations and vetoes.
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
     * Reports whether the current thread is already inside an active deform-brush lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested deform-brush write
     * calls on the same thread do not double-publish {@link DeformBrushLifecycleEvent} phases.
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
     * Consults the synchronous {@link DeformBrushLifecycleEvent.BeforeVeto} state.
     *
     * @param operation deform brush write operation kind
     * @param kind target deform brush kind
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final DeformBrushLifecycleEvent.Operation operation,
            final DeformBrushKind kind,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(DeformBrushLifecycleEvent.BeforeVeto.class, () -> {
            final DeformBrushLifecycleEvent.BeforeVeto.Callback callback =
                    DeformBrushLifecycleEvent.BeforeVeto.openCallback(operation, kind, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public DeformBrushLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted deform brush write operation is starting.
     *
     * @param operation deform brush write operation kind
     * @param kind target deform brush kind
     * @param detail optional operation detail
     */
    public void before(
            final DeformBrushLifecycleEvent.Operation operation,
            final DeformBrushKind kind,
            final Optional<String> detail) {
        publisher.publishSync(new DeformBrushLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a deform brush write operation succeeded on the host.
     *
     * @param operation deform brush write operation kind
     * @param kind target deform brush kind
     * @param detail optional operation detail
     */
    public void on(
            final DeformBrushLifecycleEvent.Operation operation,
            final DeformBrushKind kind,
            final Optional<String> detail) {
        publisher.publish(new DeformBrushLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a deform brush write operation settled.
     *
     * @param operation deform brush write operation kind
     * @param kind target deform brush kind
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final DeformBrushLifecycleEvent.Operation operation,
            final DeformBrushKind kind,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new DeformBrushLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static DeformBrushLifecycleEvents disabled() {
        return new DeformBrushLifecycleEvents();
    }
}
