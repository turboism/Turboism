package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.AnimationTimelineLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;

/**
 * Runtime publisher for the four-phase {@link AnimationTimelineLifecycleEvent} family.
 *
 * <p>Uses {@link RuntimeLifecycleEventPublisher} so {@link AnimationTimelineLifecycleEvent.BeforeVeto}
 * callback allocation is skipped when no {@code BeforeVeto} subscribers exist. When a subscriber
 * cancels a write, records the veto on {@link DeferredSemanticLifecycleScope} so the enclosing
 * semantic wrapper suppresses {@code CubismOperationLifecycleEvent} and throws
 * {@link AnimationTimelineVetoedException} before any host transaction opens.</p>
 */
public final class AnimationTimelineLifecycleEvents {

    /** Shared no-op publisher used when no runtime event broker is attached. */
    public static final AnimationTimelineLifecycleEvents NO_OP = new AnimationTimelineLifecycleEvents();

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Animation-timeline lifecycle events");

    /** Creates an unbound publisher until attached to a runtime {@link RuntimeEventBroker}. */
    public AnimationTimelineLifecycleEvents() {}

    /**
     * Attaches the session broker used for runtime-owned timeline observations and vetoes.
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
     * Executes a void animation timeline mutation guarded by the four-phase lifecycle.
     *
     * @param operation logical timeline operation
     * @param scope mutation granularity
     * @param subjectGuid primary subject GUID
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param attributeId optional attribute ID
     * @param startFrame optional start frame
     * @param endFrame optional end frame
     * @param action mutation action executed only when allowed
     */
    public void execute(
            final AnimationTimelineLifecycleEvent.Operation operation,
            final AnimationTimelineLifecycleEvent.Scope scope,
            final String subjectGuid,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> attributeId,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        execute(operation, scope, subjectGuid, sceneGuid, trackGuid, attributeId, startFrame, endFrame, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Executes an animation timeline mutation guarded by the four-phase lifecycle.
     *
     * @param <T> result type
     * @param operation logical timeline operation
     * @param scope mutation granularity
     * @param subjectGuid primary subject GUID
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param attributeId optional attribute ID
     * @param startFrame optional start frame
     * @param endFrame optional end frame
     * @param action mutation action executed only when allowed
     * @return result produced by {@code action}
     */
    public <T> T execute(
            final AnimationTimelineLifecycleEvent.Operation operation,
            final AnimationTimelineLifecycleEvent.Scope scope,
            final String subjectGuid,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> attributeId,
            final OptionalInt startFrame,
            final OptionalInt endFrame,
            final Supplier<T> action) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(action, "action");
        final String resolvedSubject = (subjectGuid == null || subjectGuid.isBlank()) ? "unknown" : subjectGuid;
        final Optional<String> resolvedScene = sceneGuid == null ? Optional.empty() : sceneGuid;
        final Optional<String> resolvedTrack = trackGuid == null ? Optional.empty() : trackGuid;
        final Optional<String> resolvedAttr = attributeId == null ? Optional.empty() : attributeId;
        final OptionalInt resolvedStart = startFrame == null ? OptionalInt.empty() : startFrame;
        final OptionalInt resolvedEnd = endFrame == null ? OptionalInt.empty() : endFrame;

        final Optional<String> vetoReason = publisher.veto(AnimationTimelineLifecycleEvent.BeforeVeto.class, () -> {
            final AnimationTimelineLifecycleEvent.BeforeVeto.Callback callback =
                    AnimationTimelineLifecycleEvent.BeforeVeto.openCallback(
                            operation,
                            scope,
                            resolvedSubject,
                            resolvedScene,
                            resolvedTrack,
                            resolvedAttr,
                            resolvedStart,
                            resolvedEnd);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public AnimationTimelineLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
        if (vetoReason.isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            throw new AnimationTimelineVetoedException(operation, vetoReason.get());
        }

        publisher.publishSync(new AnimationTimelineLifecycleEvent.Before(
                operation,
                scope,
                resolvedSubject,
                resolvedScene,
                resolvedTrack,
                resolvedAttr,
                resolvedStart,
                resolvedEnd));

        boolean succeeded = false;
        try {
            final T result = action.get();
            succeeded = true;
            publisher.publish(new AnimationTimelineLifecycleEvent.On(
                    operation,
                    scope,
                    resolvedSubject,
                    resolvedScene,
                    resolvedTrack,
                    resolvedAttr,
                    resolvedStart,
                    resolvedEnd));
            return result;
        } finally {
            publisher.publish(new AnimationTimelineLifecycleEvent.After(
                    operation,
                    scope,
                    resolvedSubject,
                    resolvedScene,
                    resolvedTrack,
                    resolvedAttr,
                    resolvedStart,
                    resolvedEnd,
                    succeeded));
        }
    }
}
