package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of Physics Simulator preset store, session state, and window operations.
 *
 * <p>Covers app-global physics preset CRUD/import/reset, cursor-tracking binding updates,
 * parameter default resets, scene-blending playlist mutations, random-pose configuration and
 * execution, and Physics Simulator window open/close/configure actions. Model-level
 * {@code CPhysicsSettingsSourceSet} writes remain covered by {@link dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent}.</p>
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the native simulator write or window mutation begins, so a subscriber holding
 * {@code turboism.cubism.physics-simulator.intercept} may call {@link BeforeVeto#cancel(String)}
 * to reject the operation. {@link Before} is published synchronously once admitted, while
 * {@link On} and {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface PhysicsSimulatorLifecycleEvent extends TurboismEvent
        permits PhysicsSimulatorLifecycleEvent.BeforeVeto,
                PhysicsSimulatorLifecycleEvent.Before,
                PhysicsSimulatorLifecycleEvent.On,
                PhysicsSimulatorLifecycleEvent.After {

    /**
     * Returns the Physics Simulator operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the optional stable subject identifier associated with this operation.
     *
     * @return optional subject identifier
     */
    Optional<String> subjectId();

    /** The Physics Simulator preset, state, or window write operation identity. */
    enum Operation {
        /** Creates a user-defined physics preset in the global preset store. */
        CREATE_PRESET,
        /** Overwrites an existing user-defined physics preset in the global preset store. */
        UPDATE_PRESET,
        /** Renames an existing user-defined physics preset in the global preset store. */
        RENAME_PRESET,
        /** Deletes a user-defined physics preset from the global preset store. */
        DELETE_PRESET,
        /** Imports physics presets from an XML payload into the global preset store. */
        IMPORT_PRESETS_XML,
        /** Resets one physics preset category back to factory defaults. */
        RESET_PRESETS,
        /** Replaces cursor-tracking parameter bindings on the active model. */
        REPLACE_CURSOR_TRACKING_SETTINGS,
        /** Resets all parameters of the active model to their default values. */
        RESET_PARAMETERS_TO_DEFAULT,
        /** Mutates scene-blending playlists or scene groups in the simulator session. */
        MANAGE_PLAYLISTS,
        /** Updates random-pose preset configuration on the active model. */
        UPDATE_RANDOM_POSE_CONFIG,
        /** Executes random-pose randomization on enabled parameters. */
        EXECUTE_RANDOM_POSE,
        /** Opens or focuses the native Physics Simulator window. */
        OPEN_WINDOW,
        /** Closes the native Physics Simulator window. */
        CLOSE_WINDOW,
        /** Configures preview, playback, menu, or editing controls on the simulator window. */
        CONFIGURE_WINDOW
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.physics-simulator.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the operation before native
     * mutation begins; no {@link Before}, {@link On}, or {@link After} is published for a vetoed
     * invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements PhysicsSimulatorLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> subjectId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param subjectId optional stable subject identifier
         */
        public BeforeVeto(final Operation operation, final Optional<String> subjectId) {
            this(operation, subjectId, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> subjectId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.subjectId = Objects.requireNonNull(subjectId, "subjectId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous Physics Simulator veto.
         *
         * @param operation the operation that is about to run
         * @param subjectId optional stable subject identifier
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> subjectId) {
            return new Callback(operation, subjectId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> subjectId() {
            return subjectId;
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

            private Callback(final Operation operation, final Optional<String> subjectId) {
                event = new BeforeVeto(operation, subjectId, scope);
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
                            "Physics-simulator before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published synchronously when an admitted Physics Simulator operation starts.
     *
     * @param operation the operation that is starting
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> subjectId) implements PhysicsSimulatorLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param subjectId optional stable subject identifier
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            subjectId = Objects.requireNonNull(subjectId, "subjectId");
        }
    }

    /**
     * State published asynchronously when the Physics Simulator operation took effect.
     *
     * @param operation the operation that ran
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> subjectId) implements PhysicsSimulatorLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param subjectId optional stable subject identifier
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            subjectId = Objects.requireNonNull(subjectId, "subjectId");
        }
    }

    /**
     * State published asynchronously after the Physics Simulator operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, boolean succeeded, Optional<String> subjectId)
            implements PhysicsSimulatorLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param succeeded whether the operation succeeded
         * @param subjectId optional stable subject identifier
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            subjectId = Objects.requireNonNull(subjectId, "subjectId");
        }
    }
}
