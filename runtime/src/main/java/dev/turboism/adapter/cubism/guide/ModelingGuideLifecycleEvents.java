package dev.turboism.adapter.cubism.guide;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ModelingGuideLifecycleEvent} states emitted by
 * {@link RuntimeModelingGuideService}.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class ModelingGuideLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Modeling guide lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned modeling guide observations and vetoes.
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
     * Reports whether the current thread is already inside an active modeling-guide lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested modeling-guide write
     * calls on the same thread do not double-publish {@link ModelingGuideLifecycleEvent} phases.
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
     * Consults the synchronous {@link ModelingGuideLifecycleEvent.BeforeVeto} state.
     *
     * @param operation modeling guide write operation kind
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ModelingGuideLifecycleEvent.Operation operation,
            final Optional<GuideId> guideId,
            final Optional<Float> angleDegrees,
            final Optional<Boolean> directionConstraintEnabled,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(guideId, "guideId");
        Objects.requireNonNull(angleDegrees, "angleDegrees");
        Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ModelingGuideLifecycleEvent.BeforeVeto.class, () -> {
            final ModelingGuideLifecycleEvent.BeforeVeto.Callback callback =
                    ModelingGuideLifecycleEvent.BeforeVeto.openCallback(
                            operation, guideId, angleDegrees, directionConstraintEnabled, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelingGuideLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted modeling guide write operation is starting.
     *
     * @param operation modeling guide write operation kind
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     */
    public void before(
            final ModelingGuideLifecycleEvent.Operation operation,
            final Optional<GuideId> guideId,
            final Optional<Float> angleDegrees,
            final Optional<Boolean> directionConstraintEnabled,
            final Optional<String> detail) {
        publisher.publishSync(new ModelingGuideLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(guideId, "guideId"),
                Objects.requireNonNull(angleDegrees, "angleDegrees"),
                Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling guide write operation succeeded on the host.
     *
     * @param operation modeling guide write operation kind
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     */
    public void on(
            final ModelingGuideLifecycleEvent.Operation operation,
            final Optional<GuideId> guideId,
            final Optional<Float> angleDegrees,
            final Optional<Boolean> directionConstraintEnabled,
            final Optional<String> detail) {
        publisher.publish(new ModelingGuideLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(guideId, "guideId"),
                Objects.requireNonNull(angleDegrees, "angleDegrees"),
                Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling guide write operation settled.
     *
     * @param operation modeling guide write operation kind
     * @param guideId optional target guide identifier
     * @param angleDegrees optional normalized angle in degrees
     * @param directionConstraintEnabled optional target direction-constraint enabled state
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ModelingGuideLifecycleEvent.Operation operation,
            final Optional<GuideId> guideId,
            final Optional<Float> angleDegrees,
            final Optional<Boolean> directionConstraintEnabled,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ModelingGuideLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(guideId, "guideId"),
                Objects.requireNonNull(angleDegrees, "angleDegrees"),
                Objects.requireNonNull(directionConstraintEnabled, "directionConstraintEnabled"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static ModelingGuideLifecycleEvents disabled() {
        return new ModelingGuideLifecycleEvents();
    }
}
