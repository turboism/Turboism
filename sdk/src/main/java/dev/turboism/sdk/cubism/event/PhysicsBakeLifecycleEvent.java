package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one programmatic physics-to-animation bake operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before Stage 1 of {@code bake} or {@code bakeAsync}, so a subscriber holding
 * {@code turboism.cubism.physics-bake.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the bake before snapshot or simulation begins. {@link Before} is published synchronously
 * once admitted, while {@link On} and {@link After} are asynchronous observations. Failure cleanup
 * paths never publish {@link BeforeVeto}.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface PhysicsBakeLifecycleEvent extends TurboismEvent
        permits PhysicsBakeLifecycleEvent.Before,
                PhysicsBakeLifecycleEvent.BeforeVeto,
                PhysicsBakeLifecycleEvent.On,
                PhysicsBakeLifecycleEvent.After {

    /**
     * Returns whether this bake ran synchronously or asynchronously.
     *
     * @return the execution mode
     */
    Mode mode();

    /**
     * Returns the logical model identity targeted by this bake.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the target scene identifier or name when supplied.
     *
     * @return the target scene identifier, empty when defaulted
     */
    Optional<String> targetScene();

    /** The physics-bake execution mode. */
    enum Mode {
        /** Synchronous background-thread bake. */
        SYNC,
        /** Asynchronous event-driven bake. */
        ASYNC
    }

    /**
     * State published synchronously when an admitted physics bake starts.
     *
     * @param mode the execution mode
     * @param modelIdentity the target model identity
     * @param targetScene the target scene identifier when specified
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Mode mode, String modelIdentity, Optional<String> targetScene) implements PhysicsBakeLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param mode the execution mode
         * @param modelIdentity the model identity
         * @param targetScene the target scene identifier
         */
        public Before {
            mode = Objects.requireNonNull(mode, "mode");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetScene = Objects.requireNonNull(targetScene, "targetScene");
        }
    }

    /**
     * Synchronous pre-bake veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.physics-bake.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the bake before Stage 1 snapshot
     * capture. When vetoed, no {@link Before}, {@link On}, or {@link After} phase is published for
     * that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements PhysicsBakeLifecycleEvent, CancellableEvent {

        private final Mode mode;
        private final String modelIdentity;
        private final Optional<String> targetScene;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param mode the execution mode
         * @param modelIdentity the target model identity
         * @param targetScene the target scene identifier when specified
         */
        public BeforeVeto(final Mode mode, final String modelIdentity, final Optional<String> targetScene) {
            this(mode, modelIdentity, targetScene, null);
        }

        private BeforeVeto(
                final Mode mode,
                final String modelIdentity,
                final Optional<String> targetScene,
                final CallbackScope callbackScope) {
            this.mode = Objects.requireNonNull(mode, "mode");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            this.targetScene = Objects.requireNonNull(targetScene, "targetScene");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous physics-bake veto.
         *
         * @param mode the execution mode
         * @param modelIdentity the target model identity
         * @param targetScene the target scene identifier when specified
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Mode mode, final String modelIdentity, final Optional<String> targetScene) {
            return new Callback(mode, modelIdentity, targetScene);
        }

        @Override
        public Mode mode() {
            return mode;
        }

        @Override
        public String modelIdentity() {
            return modelIdentity;
        }

        @Override
        public Optional<String> targetScene() {
            return targetScene;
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

            private Callback(final Mode mode, final String modelIdentity, final Optional<String> targetScene) {
                event = new BeforeVeto(mode, modelIdentity, targetScene, scope);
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
                            "Physics-bake before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when baked keyframes were committed to the animation timeline.
     *
     * @param mode the execution mode
     * @param modelIdentity the target model identity
     * @param targetScene the target scene identifier when known
     * @param bakedParameterCount number of output parameters written
     * @param totalKeyframesWritten total keyframes written across baked parameters
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            Mode mode,
            String modelIdentity,
            Optional<String> targetScene,
            int bakedParameterCount,
            int totalKeyframesWritten)
            implements PhysicsBakeLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param mode the execution mode
         * @param modelIdentity the model identity
         * @param targetScene the target scene identifier
         * @param bakedParameterCount the baked parameter count
         * @param totalKeyframesWritten the total keyframes written
         */
        public On {
            mode = Objects.requireNonNull(mode, "mode");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetScene = Objects.requireNonNull(targetScene, "targetScene");
            if (bakedParameterCount < 0) {
                throw new IllegalArgumentException("bakedParameterCount must be >= 0");
            }
            if (totalKeyframesWritten < 0) {
                throw new IllegalArgumentException("totalKeyframesWritten must be >= 0");
            }
        }
    }

    /**
     * State published after the physics bake settled (commit completed or failed/cancelled).
     *
     * @param mode the execution mode
     * @param modelIdentity the target model identity
     * @param targetScene the target scene identifier when known
     * @param succeeded whether the bake committed keyframes successfully
     * @param bakedParameterCount number of output parameters written (0 on failure)
     * @param totalKeyframesWritten total keyframes written (0 on failure)
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            Mode mode,
            String modelIdentity,
            Optional<String> targetScene,
            boolean succeeded,
            int bakedParameterCount,
            int totalKeyframesWritten)
            implements PhysicsBakeLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param mode the execution mode
         * @param modelIdentity the model identity
         * @param targetScene the target scene identifier
         * @param succeeded whether the bake succeeded
         * @param bakedParameterCount the baked parameter count
         * @param totalKeyframesWritten the total keyframes written
         */
        public After {
            mode = Objects.requireNonNull(mode, "mode");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            targetScene = Objects.requireNonNull(targetScene, "targetScene");
            if (bakedParameterCount < 0) {
                throw new IllegalArgumentException("bakedParameterCount must be >= 0");
            }
            if (totalKeyframesWritten < 0) {
                throw new IllegalArgumentException("totalKeyframesWritten must be >= 0");
            }
        }
    }

    private static String requireNonBlank(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
