package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one native physics-settings write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the native {@code CPhysicsSettingsSourceSet} is mutated, so a subscriber holding
 * {@code turboism.cubism.physics-settings.intercept} may call {@link BeforeVeto#cancel(String)} to
 * reject the update. {@link Before} is published synchronously once admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface PhysicsSettingsLifecycleEvent extends TurboismEvent
        permits PhysicsSettingsLifecycleEvent.Before,
                PhysicsSettingsLifecycleEvent.BeforeVeto,
                PhysicsSettingsLifecycleEvent.On,
                PhysicsSettingsLifecycleEvent.After {

    /**
     * Returns the physics-settings operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the logical model identity targeted by this physics update.
     *
     * @return the model identity
     */
    String modelIdentity();

    /**
     * Returns the number of physics groups in the target specification.
     *
     * @return the group count
     */
    int groupCount();

    /**
     * Returns the physics calculation FPS in the target specification.
     *
     * @return the setting FPS
     */
    int settingFps();

    /** The physics-settings operation identity. */
    enum Operation {
        /** Replacing the model's native physics settings document. */
        REPLACE,
        /** Applying an input and/or pendulum preset to a physics group. */
        APPLY_PRESET,
        /** Calibrating or resetting physics output scale factors. */
        ADJUST_OUTPUT_SCALE,
        /** Importing a {@code .physics3.json} document into the active model. */
        IMPORT_JSON,
        /** Resetting the active model's physics calculation FPS to default. */
        RESET_CALCULATION_FPS,
        /** Removing physics bindings referencing missing model parameters. */
        CLEAN_INVALID_PARAMETERS,
        /** Running a transient physics simulation audit that retains live output peaks. */
        SIMULATE_TRANSIENT,
        /** Running a physics simulation sweep that retains live output peaks. */
        SIMULATE
    }

    /**
     * State published synchronously when an admitted physics-settings update starts.
     *
     * @param operation the operation that is starting
     * @param modelIdentity the target model identity
     * @param groupCount the number of physics groups
     * @param settingFps the target physics FPS
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, String modelIdentity, int groupCount, int settingFps)
            implements PhysicsSettingsLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param groupCount the group count
         * @param settingFps the setting FPS
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            if (groupCount < 0) {
                throw new IllegalArgumentException("groupCount must be >= 0");
            }
            if (settingFps < 0) {
                throw new IllegalArgumentException("settingFps must be >= 0");
            }
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.physics-settings.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the replacement before the native
     * settings document is mutated. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements PhysicsSettingsLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final String modelIdentity;
        private final int groupCount;
        private final int settingFps;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param groupCount the number of physics groups
         * @param settingFps the target physics FPS
         */
        public BeforeVeto(
                final Operation operation, final String modelIdentity, final int groupCount, final int settingFps) {
            this(operation, modelIdentity, groupCount, settingFps, null);
        }

        private BeforeVeto(
                final Operation operation,
                final String modelIdentity,
                final int groupCount,
                final int settingFps,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            if (groupCount < 0) {
                throw new IllegalArgumentException("groupCount must be >= 0");
            }
            if (settingFps < 0) {
                throw new IllegalArgumentException("settingFps must be >= 0");
            }
            this.groupCount = groupCount;
            this.settingFps = settingFps;
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous physics-settings veto.
         *
         * @param operation the operation that is about to run
         * @param modelIdentity the target model identity
         * @param groupCount the number of physics groups
         * @param settingFps the target physics FPS
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final String modelIdentity, final int groupCount, final int settingFps) {
            return new Callback(operation, modelIdentity, groupCount, settingFps);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public String modelIdentity() {
            return modelIdentity;
        }

        @Override
        public int groupCount() {
            return groupCount;
        }

        @Override
        public int settingFps() {
            return settingFps;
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
                    final Operation operation, final String modelIdentity, final int groupCount, final int settingFps) {
                event = new BeforeVeto(operation, modelIdentity, groupCount, settingFps, scope);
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
                            "Physics-settings before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the physics-settings update took effect.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param groupCount the number of physics groups
     * @param settingFps the target physics FPS
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, String modelIdentity, int groupCount, int settingFps)
            implements PhysicsSettingsLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param groupCount the group count
         * @param settingFps the setting FPS
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            if (groupCount < 0) {
                throw new IllegalArgumentException("groupCount must be >= 0");
            }
            if (settingFps < 0) {
                throw new IllegalArgumentException("settingFps must be >= 0");
            }
        }
    }

    /**
     * State published after the physics-settings update settled.
     *
     * @param operation the operation that ran
     * @param modelIdentity the target model identity
     * @param groupCount the number of physics groups
     * @param settingFps the target physics FPS
     * @param succeeded whether the replacement reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, String modelIdentity, int groupCount, int settingFps, boolean succeeded)
            implements PhysicsSettingsLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param modelIdentity the model identity
         * @param groupCount the group count
         * @param settingFps the setting FPS
         * @param succeeded whether the replacement succeeded
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            modelIdentity = requireNonBlank(modelIdentity, "modelIdentity");
            if (groupCount < 0) {
                throw new IllegalArgumentException("groupCount must be >= 0");
            }
            if (settingFps < 0) {
                throw new IllegalArgumentException("settingFps must be >= 0");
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
