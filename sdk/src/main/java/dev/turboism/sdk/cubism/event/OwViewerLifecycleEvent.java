package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of Cubism Viewer (OW) and MotionSync preset write operations.
 *
 * <p>Covers document and session write operations across Expression/Pose, MotionSync presets and
 * OW audio, OW hit areas, OW motions, OW user data, OW model settings (physics apply, model/part
 * settings, and texture settings), and OW project persistence/dirty state. Transient view-only
 * preview controls on {@code OwPreviewService} ({@code setCameraScale}, {@code showFullModel},
 * {@code centerCamera}, {@code clearMouseMotion}, {@code setBackgroundColor},
 * {@code setTranslucentBackgroundColor}, {@code setTranslucent}, and {@code setFps}) are
 * intentionally excluded because they adjust viewport rendering state without mutating OW document
 * or preset data (camera scale changes are observable via
 * {@code OwPreviewService.onCameraScaleChanged}); window and playback operations that belong to
 * Expression/Pose or Motion session workflows ({@link Operation#OPEN_EXPRESSION_POSE_WINDOW},
 * {@link Operation#CLOSE_EXPRESSION_POSE_WINDOW}, {@link Operation#PREVIEW_EXPRESSION},
 * {@link Operation#SYNC_POSE_PREVIEW}, {@link Operation#PLAY_OW_MOTION_PREVIEW},
 * {@link Operation#STOP_OW_MOTION_PREVIEW}, and {@link Operation#CONTROL_OW_AUDIO}) remain
 * included for session-lifecycle consistency.</p>
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before the host OW or MotionSync preset write begins, so a subscriber holding
 * {@code turboism.cubism.ow-viewer.intercept} may call {@link BeforeVeto#cancel(String)} to reject
 * the mutation. {@link Before} is published synchronously once the operation is admitted, while
 * {@link On} and {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface OwViewerLifecycleEvent extends TurboismEvent
        permits OwViewerLifecycleEvent.BeforeVeto,
                OwViewerLifecycleEvent.Before,
                OwViewerLifecycleEvent.On,
                OwViewerLifecycleEvent.After {

    /**
     * Returns the OW viewer or MotionSync preset operation this state describes.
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

    /** The OW viewer or MotionSync preset write operation identity. */
    enum Operation {
        /** Opens the native Expression/Pose OW window. */
        OPEN_EXPRESSION_POSE_WINDOW,
        /** Closes the native Expression/Pose OW window. */
        CLOSE_EXPRESSION_POSE_WINDOW,
        /** Opens a model project in the Expression/Pose OW window. */
        OPEN_EXPRESSION_POSE_PROJECT,
        /** Saves the active Expression/Pose OW project. */
        SAVE_EXPRESSION_POSE_PROJECT,
        /** Saves the active Expression/Pose OW project to a target path. */
        SAVE_EXPRESSION_POSE_PROJECT_AS,
        /** Creates a new expression in the Expression/Pose OW session. */
        CREATE_EXPRESSION,
        /** Imports an expression into the Expression/Pose OW session. */
        IMPORT_EXPRESSION,
        /** Deletes an expression from the Expression/Pose OW session. */
        DELETE_EXPRESSION,
        /** Updates an expression in the Expression/Pose OW session. */
        UPDATE_EXPRESSION,
        /** Saves an expression in the Expression/Pose OW session. */
        SAVE_EXPRESSION,
        /** Saves an expression to a target path. */
        SAVE_EXPRESSION_TO,
        /** Previews an expression in the Expression/Pose OW session. */
        PREVIEW_EXPRESSION,
        /** Creates a new pose in the Expression/Pose OW session. */
        CREATE_POSE,
        /** Imports a pose into the Expression/Pose OW session. */
        IMPORT_POSE,
        /** Deletes a pose from the Expression/Pose OW session. */
        DELETE_POSE,
        /** Updates a pose in the Expression/Pose OW session. */
        UPDATE_POSE,
        /** Saves a pose in the Expression/Pose OW session. */
        SAVE_POSE,
        /** Saves a pose to a target path. */
        SAVE_POSE_TO,
        /** Synchronizes pose preview state in the Expression/Pose OW session. */
        SYNC_POSE_PREVIEW,
        /** Creates a MotionSync preset. */
        CREATE_MOTION_SYNC_PRESET,
        /** Renames a MotionSync preset. */
        RENAME_MOTION_SYNC_PRESET,
        /** Deletes one or more MotionSync presets. */
        DELETE_MOTION_SYNC_PRESETS,
        /** Saves MotionSync presets to persistent storage. */
        SAVE_MOTION_SYNC_PRESETS,
        /** Resets MotionSync presets to defaults. */
        RESET_MOTION_SYNC_PRESETS,
        /** Imports MotionSync JSON settings. */
        IMPORT_MOTION_SYNC_JSON,
        /** Loads an audio file into the OW audio player. */
        LOAD_OW_AUDIO,
        /** Controls OW audio playback state. */
        CONTROL_OW_AUDIO,
        /** Creates an OW hit area. */
        CREATE_OW_HIT_AREA,
        /** Renames an OW hit area. */
        RENAME_OW_HIT_AREA,
        /** Binds a drawable to an OW hit area. */
        BIND_OW_HIT_AREA_DRAWABLE,
        /** Deletes an OW hit area. */
        DELETE_OW_HIT_AREA,
        /** Imports a motion into the OW session. */
        IMPORT_OW_MOTION,
        /** Assigns a motion to a motion group in the OW session. */
        ASSIGN_OW_MOTION_GROUP,
        /** Updates motion settings in the OW session. */
        UPDATE_OW_MOTION_SETTINGS,
        /** Binds an audio file to an OW motion. */
        BIND_OW_MOTION_AUDIO,
        /** Clears the audio binding from an OW motion. */
        CLEAR_OW_MOTION_AUDIO,
        /** Deletes a motion from the OW session. */
        DELETE_OW_MOTION,
        /** Starts OW motion preview playback. */
        PLAY_OW_MOTION_PREVIEW,
        /** Stops OW motion preview playback. */
        STOP_OW_MOTION_PREVIEW,
        /** Imports user data into the OW session. */
        IMPORT_OW_USER_DATA,
        /** Unloads user data from the OW session. */
        UNLOAD_OW_USER_DATA,
        /** Saves the active OW project to its current path. */
        SAVE_OW_PROJECT,
        /** Saves the active OW project to a target path. */
        SAVE_OW_PROJECT_AS,
        /** Updates the dirty flag of the active OW project. */
        SET_OW_PROJECT_DIRTY,
        /** Applies a physics evaluation step to the active OW model. */
        APPLY_OW_PHYSICS_TO_MODEL,
        /** Updates model-level or part-opacity settings on the active OW model. */
        UPDATE_OW_MODEL_SETTINGS,
        /** Updates texture settings (mipmap or texture replacement) on the active OW model. */
        UPDATE_OW_TEXTURE_SETTINGS
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.ow-viewer.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the write before host mutation
     * begins; no {@link Before}, {@link On}, or {@link After} is published for a vetoed
     * invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements OwViewerLifecycleEvent, CancellableEvent {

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
         * Opens one Runtime-controlled callback scope for a synchronous OW viewer veto.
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
        @CubismEditor(from = "5.0.00")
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
                            "OW viewer before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published synchronously when an admitted OW viewer operation starts.
     *
     * @param operation the operation that is starting
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> subjectId) implements OwViewerLifecycleEvent {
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
     * State published asynchronously when the OW viewer operation took effect.
     *
     * @param operation the operation that ran
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> subjectId) implements OwViewerLifecycleEvent {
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
     * State published asynchronously after the OW viewer operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param subjectId optional stable subject identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, boolean succeeded, Optional<String> subjectId) implements OwViewerLifecycleEvent {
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
