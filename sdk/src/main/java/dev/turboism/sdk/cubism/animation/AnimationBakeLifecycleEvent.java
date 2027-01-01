package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Tier 1 lifecycle event family emitted around animation baking, effect/MotionSync settings
 * replacement, and audio-driven scene creation ({@code CREATE_SCENE_FROM_SOUNDS}).
 *
 * <p>Modeled on {@link dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent}, four phases are delivered for each guarded
 * animation bake or effect/MotionSync write:
 * <ul>
 *   <li>{@link BeforeVeto} — synchronous intercept before opening a host transaction or starting
 *       background bake work. Requires {@code turboism.cubism.animation-bake.intercept}.</li>
 *   <li>{@link Before} — synchronous read-only observation immediately before execution begins.
 *       Requires {@code turboism.cubism.model.observe}.</li>
 *   <li>{@link On} — asynchronous observation after the bake or write commits, carrying write
 *       counts. Requires {@code turboism.cubism.model.observe}.</li>
 *   <li>{@link After} — asynchronous completion observation carrying write counts and
 *       {@code succeeded}. Requires {@code turboism.cubism.model.observe}.</li>
 * </ul>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AnimationBakeLifecycleEvent extends TurboismEvent
        permits AnimationBakeLifecycleEvent.BeforeVeto,
                AnimationBakeLifecycleEvent.Before,
                AnimationBakeLifecycleEvent.On,
                AnimationBakeLifecycleEvent.After {

    /**
     * Kind of animation bake, effect/MotionSync settings write, or audio-driven scene creation.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    enum Kind {
        /** Baking LipSync volume keyframes from a sound track onto a model track. */
        LIP_SYNC_KEYFRAMES,
        /** Baking LipSync effect curves into target parameter keyframes on a track. */
        LIP_SYNC_TO_PARAMETERS,
        /** Baking EyeBlink effect curves into target parameter keyframes on a track. */
        EYE_BLINK_TO_PARAMETERS,
        /** Baking MotionSync curves on an animation track. */
        MOTION_SYNC_TRACK,
        /** Baking MotionSync curves from a model's MotionSync settings. */
        MOTION_SYNC_MODEL,
        /** Replacing EyeBlink and LipSync effect parameter groups on a model. */
        EFFECT_PARAMETER_GROUPS_REPLACE,
        /** Replacing MotionSync settings on a model. */
        MOTION_SYNC_SETTINGS_REPLACE,
        /** Creating an animation scene from audio files via {@code CREATE_SCENE_FROM_SOUNDS}. */
        CREATE_SCENE_FROM_SOUNDS
    }

    /**
     * Execution mode of the animation bake operation.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    enum Mode {
        /** Synchronous execution on the calling thread / EDT. */
        SYNC,
        /** Asynchronous event-driven execution with off-EDT analysis and EDT commit. */
        ASYNC
    }

    /**
     * Kind of animation bake operation.
     *
     * @return non-null bake kind
     */
    Kind kind();

    /**
     * Execution mode ({@link Mode#SYNC} or {@link Mode#ASYNC}).
     *
     * @return non-null execution mode
     */
    Mode mode();

    /**
     * Target identity (model identity, track GUID, or document identity).
     *
     * @return non-blank target identifier
     */
    String targetId();

    /**
     * Enclosing animation scene GUID, if applicable.
     *
     * @return optional scene GUID
     */
    Optional<String> sceneGuid();

    /**
     * Target animation track GUID, if applicable.
     *
     * @return optional track GUID
     */
    Optional<String> trackGuid();

    /**
     * Audio source identifier (sound track GUID, audio file path, or setting ID), if applicable.
     *
     * @return optional audio source identifier
     */
    Optional<String> audioSourceId();

    /**
     * Synchronous intercept phase delivered before any host transaction opens or background bake
     * worker begins. Subscribers with {@code turboism.cubism.animation-bake.intercept} may cancel
     * the operation via {@link #cancel(String)}.
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AnimationBakeLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final Mode mode;
        private final String targetId;
        private final Optional<String> sceneGuid;
        private final Optional<String> trackGuid;
        private final Optional<String> audioSourceId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind bake operation kind
         * @param mode sync or async execution mode
         * @param targetId primary target identifier
         * @param sceneGuid optional scene GUID
         * @param trackGuid optional track GUID
         * @param audioSourceId optional audio source identifier
         */
        public BeforeVeto(
                final Kind kind,
                final Mode mode,
                final String targetId,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> audioSourceId) {
            this(kind, mode, targetId, sceneGuid, trackGuid, audioSourceId, null);
        }

        private BeforeVeto(
                final Kind kind,
                final Mode mode,
                final String targetId,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> audioSourceId,
                final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.mode = Objects.requireNonNull(mode, "mode");
            this.targetId = requireNonBlank(targetId, "targetId");
            this.sceneGuid = Objects.requireNonNull(sceneGuid, "sceneGuid");
            this.trackGuid = Objects.requireNonNull(trackGuid, "trackGuid");
            this.audioSourceId = Objects.requireNonNull(audioSourceId, "audioSourceId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous animation bake veto.
         *
         * @param kind bake operation kind
         * @param mode sync or async execution mode
         * @param targetId primary target identifier
         * @param sceneGuid optional scene GUID
         * @param trackGuid optional track GUID
         * @param audioSourceId optional audio source identifier
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Kind kind,
                final Mode mode,
                final String targetId,
                final Optional<String> sceneGuid,
                final Optional<String> trackGuid,
                final Optional<String> audioSourceId) {
            return new Callback(kind, mode, targetId, sceneGuid, trackGuid, audioSourceId);
        }

        @Override
        public Kind kind() {
            return kind;
        }

        @Override
        public Mode mode() {
            return mode;
        }

        @Override
        public String targetId() {
            return targetId;
        }

        @Override
        public Optional<String> sceneGuid() {
            return sceneGuid;
        }

        @Override
        public Optional<String> trackGuid() {
            return trackGuid;
        }

        @Override
        public Optional<String> audioSourceId() {
            return audioSourceId;
        }

        @Override
        public void cancel(final String reason) {
            if (callbackScope != null) {
                callbackScope.requireOpen();
            }
            if (cancellationReason != null) {
                return;
            }
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("reason must not be blank");
            }
            cancellationReason = reason;
        }

        @Override
        public boolean isCancelled() {
            return cancellationReason != null;
        }

        @Override
        public Optional<String> cancellationReason() {
            return Optional.ofNullable(cancellationReason);
        }

        /** One Runtime-owned mutable callback scope. */
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(
                    final Kind kind,
                    final Mode mode,
                    final String targetId,
                    final Optional<String> sceneGuid,
                    final Optional<String> trackGuid,
                    final Optional<String> audioSourceId) {
                event = new BeforeVeto(kind, mode, targetId, sceneGuid, trackGuid, audioSourceId, scope);
            }

            /**
             * Returns the cancellable event while this callback scope remains open.
             *
             * @return the event
             */
            public BeforeVeto event() {
                scope.requireOpen();
                return event;
            }

            @Override
            public void close() {
                scope.close();
            }
        }

        private static final class CallbackScope {
            private final Thread ownerThread;
            private boolean open = true;

            private CallbackScope(final Thread ownerThread) {
                this.ownerThread = ownerThread;
            }

            private void requireOpen() {
                if (!open || Thread.currentThread() != ownerThread) {
                    throw new IllegalStateException(
                            "Animation-bake before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * Synchronous read-only observation emitted immediately before an allowed animation bake or
     * settings write begins.
     *
     * @param kind bake operation kind
     * @param mode sync or async execution mode
     * @param targetId primary target identifier
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            Kind kind,
            Mode mode,
            String targetId,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> audioSourceId)
            implements AnimationBakeLifecycleEvent {

        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind bake operation kind
         * @param mode sync or async execution mode
         * @param targetId primary target identifier
         * @param sceneGuid optional scene GUID
         * @param trackGuid optional track GUID
         * @param audioSourceId optional audio source identifier
         */
        public Before {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(mode, "mode");
            requireNonBlank(targetId, "targetId");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(audioSourceId, "audioSourceId");
        }
    }

    /**
     * Asynchronous observation emitted after an animation bake or settings write commits.
     *
     * @param kind bake operation kind
     * @param mode sync or async execution mode
     * @param targetId primary target identifier
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
     * @param totalKeyframesWritten total keyframes written to the timeline ({@code >= 0})
     * @param createdSceneCount number of scenes created ({@code >= 0})
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Kind kind,
            Mode mode,
            String targetId,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> audioSourceId,
            int bakedParameterCount,
            int totalKeyframesWritten,
            int createdSceneCount)
            implements AnimationBakeLifecycleEvent {

        /**
         * Creates a new {@code On} instance.
         *
         * @param kind bake operation kind
         * @param mode sync or async execution mode
         * @param targetId primary target identifier
         * @param sceneGuid optional scene GUID
         * @param trackGuid optional track GUID
         * @param audioSourceId optional audio source identifier
         * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
         * @param totalKeyframesWritten total keyframes written to the timeline ({@code >= 0})
         * @param createdSceneCount number of scenes created ({@code >= 0})
         */
        public On {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(mode, "mode");
            requireNonBlank(targetId, "targetId");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(audioSourceId, "audioSourceId");
            requireNonNegative(bakedParameterCount, "bakedParameterCount");
            requireNonNegative(totalKeyframesWritten, "totalKeyframesWritten");
            requireNonNegative(createdSceneCount, "createdSceneCount");
        }
    }

    /**
     * Asynchronous completion observation emitted after an allowed animation bake or settings write
     * finishes, whether it succeeded or failed.
     *
     * @param kind bake operation kind
     * @param mode sync or async execution mode
     * @param targetId primary target identifier
     * @param sceneGuid optional scene GUID
     * @param trackGuid optional track GUID
     * @param audioSourceId optional audio source identifier
     * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
     * @param totalKeyframesWritten total keyframes written to the timeline ({@code >= 0})
     * @param createdSceneCount number of scenes created ({@code >= 0})
     * @param succeeded {@code true} if the operation completed without error
     */
    @CubismEditor(from = "5.0.00", to = "5.3.99")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Kind kind,
            Mode mode,
            String targetId,
            Optional<String> sceneGuid,
            Optional<String> trackGuid,
            Optional<String> audioSourceId,
            int bakedParameterCount,
            int totalKeyframesWritten,
            int createdSceneCount,
            boolean succeeded)
            implements AnimationBakeLifecycleEvent {

        /**
         * Creates a new {@code After} instance.
         *
         * @param kind bake operation kind
         * @param mode sync or async execution mode
         * @param targetId primary target identifier
         * @param sceneGuid optional scene GUID
         * @param trackGuid optional track GUID
         * @param audioSourceId optional audio source identifier
         * @param bakedParameterCount number of parameters baked or updated ({@code >= 0})
         * @param totalKeyframesWritten total keyframes written to the timeline ({@code >= 0})
         * @param createdSceneCount number of scenes created ({@code >= 0})
         * @param succeeded {@code true} if the operation completed without error
         */
        public After {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(mode, "mode");
            requireNonBlank(targetId, "targetId");
            Objects.requireNonNull(sceneGuid, "sceneGuid");
            Objects.requireNonNull(trackGuid, "trackGuid");
            Objects.requireNonNull(audioSourceId, "audioSourceId");
            requireNonNegative(bakedParameterCount, "bakedParameterCount");
            requireNonNegative(totalKeyframesWritten, "totalKeyframesWritten");
            requireNonNegative(createdSceneCount, "createdSceneCount");
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static void requireNonNegative(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be >= 0: " + value);
        }
    }
}
