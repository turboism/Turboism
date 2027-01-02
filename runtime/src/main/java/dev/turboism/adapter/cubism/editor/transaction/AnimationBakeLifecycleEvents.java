package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runtime publisher for the four-phase {@link AnimationBakeLifecycleEvent} family covering
 * LipSync/EyeBlink/MotionSync baking, Effect/MotionSync model settings replacement, and
 * {@code CREATE_SCENE_FROM_SOUNDS}.
 */
public final class AnimationBakeLifecycleEvents {

    /** Shared no-op publisher used when no runtime event broker is attached. */
    public static final AnimationBakeLifecycleEvents NO_OP = new AnimationBakeLifecycleEvents();

    /**
     * Summary write counts reported on {@link AnimationBakeLifecycleEvent.On} and
     * {@link AnimationBakeLifecycleEvent.After}.
     *
     * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
     * @param totalKeyframesWritten total keyframes written ({@code >= 0})
     * @param createdSceneCount number of scenes created ({@code >= 0})
     */
    public record BakeMetrics(int bakedParameterCount, int totalKeyframesWritten, int createdSceneCount) {

        /** Zero-count metrics. */
        public static final BakeMetrics ZERO = new BakeMetrics(0, 0, 0);

        /**
         * Validates non-negative bake metrics counts.
         *
         * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
         * @param totalKeyframesWritten total keyframes written ({@code >= 0})
         * @param createdSceneCount number of scenes created ({@code >= 0})
         */
        public BakeMetrics {
            if (bakedParameterCount < 0) {
                throw new IllegalArgumentException("bakedParameterCount must be >= 0: " + bakedParameterCount);
            }
            if (totalKeyframesWritten < 0) {
                throw new IllegalArgumentException("totalKeyframesWritten must be >= 0: " + totalKeyframesWritten);
            }
            if (createdSceneCount < 0) {
                throw new IllegalArgumentException("createdSceneCount must be >= 0: " + createdSceneCount);
            }
        }
    }

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Animation-bake lifecycle events");

    /** Creates an unbound publisher until attached to a runtime {@link RuntimeEventBroker}. */
    public AnimationBakeLifecycleEvents() {}

    /**
     * Attaches the session broker used for runtime-owned animation-bake observations and vetoes.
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
     * Executes a synchronous animation bake or settings write guarded by the four-phase lifecycle.
     *
     * @param <T> result type
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @param action action executed when allowed
     * @param metricsExtractor extracts write counts from the successful result
     * @return result produced by {@code action}
     */
    public <T> T execute(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId,
            final Supplier<T> action,
            final Function<T, BakeMetrics> metricsExtractor) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(metricsExtractor, "metricsExtractor");
        final String resolvedTarget = requireNonBlank(targetId, "targetId");
        final Optional<String> resolvedScene = sceneGuid == null ? Optional.empty() : sceneGuid;
        final Optional<String> resolvedTrack = trackGuid == null ? Optional.empty() : trackGuid;
        final Optional<String> resolvedAudio = audioSourceId == null ? Optional.empty() : audioSourceId;

        final Optional<String> vetoReason = checkBeforeVetoAndPublishBefore(
                kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio);
        if (vetoReason.isPresent()) {
            throw new AnimationBakeVetoedException(kind, vetoReason.get());
        }

        BakeMetrics metrics = BakeMetrics.ZERO;
        boolean succeeded = false;
        try {
            final T result = action.get();
            succeeded = true;
            try {
                metrics = Objects.requireNonNullElse(metricsExtractor.apply(result), BakeMetrics.ZERO);
            } finally {
                publishOn(kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio, metrics);
            }
            return result;
        } finally {
            publishAfter(kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio, metrics, succeeded);
        }
    }

    /**
     * Consults the synchronous {@link AnimationBakeLifecycleEvent.BeforeVeto} state.
     *
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(mode, "mode");
        final String resolvedTarget = requireNonBlank(targetId, "targetId");
        final Optional<String> resolvedScene = sceneGuid == null ? Optional.empty() : sceneGuid;
        final Optional<String> resolvedTrack = trackGuid == null ? Optional.empty() : trackGuid;
        final Optional<String> resolvedAudio = audioSourceId == null ? Optional.empty() : audioSourceId;
        return publisher.veto(AnimationBakeLifecycleEvent.BeforeVeto.class, () -> {
            final AnimationBakeLifecycleEvent.BeforeVeto.Callback callback =
                    AnimationBakeLifecycleEvent.BeforeVeto.openCallback(
                            kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public AnimationBakeLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted animation bake or settings write is starting.
     *
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     */
    public void before(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId) {
        publisher.publishSync(new AnimationBakeLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(mode, "mode"),
                requireNonBlank(targetId, "targetId"),
                sceneGuid == null ? Optional.empty() : sceneGuid,
                trackGuid == null ? Optional.empty() : trackGuid,
                audioSourceId == null ? Optional.empty() : audioSourceId));
    }

    /**
     * Checks {@link AnimationBakeLifecycleEvent.BeforeVeto} synchronously and, if allowed,
     * publishes {@link AnimationBakeLifecycleEvent.Before}. If vetoed, records the veto on
     * {@link DeferredSemanticLifecycleScope} and returns the cancellation reason.
     *
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @return cancellation reason if vetoed, or empty if allowed
     */
    public Optional<String> checkBeforeVetoAndPublishBefore(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(mode, "mode");
        final String resolvedTarget = requireNonBlank(targetId, "targetId");
        final Optional<String> resolvedScene = sceneGuid == null ? Optional.empty() : sceneGuid;
        final Optional<String> resolvedTrack = trackGuid == null ? Optional.empty() : trackGuid;
        final Optional<String> resolvedAudio = audioSourceId == null ? Optional.empty() : audioSourceId;

        final Optional<String> vetoReason =
                veto(kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio);
        if (vetoReason.isPresent()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return vetoReason;
        }
        before(kind, mode, resolvedTarget, resolvedScene, resolvedTrack, resolvedAudio);
        return Optional.empty();
    }

    /**
     * Publishes {@link AnimationBakeLifecycleEvent.On} for an already-allowed operation.
     *
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @param metrics write counts produced by the operation
     */
    public void publishOn(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId,
            final BakeMetrics metrics) {
        final BakeMetrics resolvedMetrics = metrics == null ? BakeMetrics.ZERO : metrics;
        publisher.publish(new AnimationBakeLifecycleEvent.On(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(mode, "mode"),
                requireNonBlank(targetId, "targetId"),
                sceneGuid == null ? Optional.empty() : sceneGuid,
                trackGuid == null ? Optional.empty() : trackGuid,
                audioSourceId == null ? Optional.empty() : audioSourceId,
                resolvedMetrics.bakedParameterCount(),
                resolvedMetrics.totalKeyframesWritten(),
                resolvedMetrics.createdSceneCount()));
    }

    /**
     * Publishes {@link AnimationBakeLifecycleEvent.After} for an already-allowed operation.
     *
     * @param kind bake operation kind
     * @param mode execution mode
     * @param targetId primary target identity
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @param metrics write counts produced by the operation
     * @param succeeded whether the operation completed without error
     */
    public void publishAfter(
            final AnimationBakeLifecycleEvent.Kind kind,
            final AnimationBakeLifecycleEvent.Mode mode,
            final String targetId,
            final Optional<String> sceneGuid,
            final Optional<String> trackGuid,
            final Optional<String> audioSourceId,
            final BakeMetrics metrics,
            final boolean succeeded) {
        final BakeMetrics resolvedMetrics = metrics == null ? BakeMetrics.ZERO : metrics;
        publisher.publish(new AnimationBakeLifecycleEvent.After(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(mode, "mode"),
                requireNonBlank(targetId, "targetId"),
                sceneGuid == null ? Optional.empty() : sceneGuid,
                trackGuid == null ? Optional.empty() : trackGuid,
                audioSourceId == null ? Optional.empty() : audioSourceId,
                resolvedMetrics.bakedParameterCount(),
                resolvedMetrics.totalKeyframesWritten(),
                resolvedMetrics.createdSceneCount(),
                succeeded));
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
