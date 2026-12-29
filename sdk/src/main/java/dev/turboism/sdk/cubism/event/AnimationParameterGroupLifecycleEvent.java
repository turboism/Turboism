package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of animation parameter group state and native frame-step
 * ({@code attrFrameStep}) mutations and undo/redo notifications.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before an Animator {@code ACEditMode.beginEdit} transaction opens, so a subscriber holding
 * {@code turboism.cubism.model.intercept} may call {@link BeforeVeto#cancel(String)} to reject the
 * mutation before any host state or undo entry is touched. {@link Before} is published
 * synchronously once admitted, while {@link On} and {@link After} are asynchronous observations.
 * Host Undo/Redo callbacks also publish {@link On} with
 * {@link Operation#UNDO_REDO_STATE_CHANGED} so listeners refresh without polling.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AnimationParameterGroupLifecycleEvent extends TurboismEvent
        permits AnimationParameterGroupLifecycleEvent.Before,
                AnimationParameterGroupLifecycleEvent.BeforeVeto,
                AnimationParameterGroupLifecycleEvent.On,
                AnimationParameterGroupLifecycleEvent.After {

    /**
     * Returns the parameter group or native frame-step operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target animation track GUID when known.
     *
     * @return optional track guid
     */
    Optional<String> trackGuid();

    /**
     * Returns the target parameter group ID when applicable (empty for visual-default track
     * frame-step operations).
     *
     * @return optional parameter group id
     */
    Optional<String> groupId();

    /** The animation parameter group or native frame-step operation identity. */
    enum Operation {
        /** Updating {@code CMvParameter_Group.setShyMode}. */
        SET_SHY_MODE,
        /** Updating {@code CMvParameter_Group.setFreezeMode}. */
        SET_FREEZE_MODE,
        /** Updating {@code CMvParameter_Group.setExpanded}. */
        SET_EXPANDED,
        /** Creating and attaching {@code CMvParameter_Group.attrFrameStep} via {@code UndoAddOrRemove_StepFrame}. */
        CREATE_FRAME_STEP_ATTRIBUTE,
        /** Replacing {@code CMvParameter_Group.attrFrameStep} via {@code UndoAddOrRemove_StepFrame}. */
        SET_FRAME_STEP_ATTRIBUTE,
        /** Deleting {@code CMvParameter_Group.attrFrameStep} via {@code UndoAddOrRemove_StepFrame}. */
        DELETE_FRAME_STEP_ATTRIBUTE,
        /** Updating {@code CMvEffect_VisualDefault.setAttrFrameStep}. */
        SET_VISUAL_FRAME_STEP_ATTRIBUTE,
        /** Host Undo or Redo callback notification for a parameter group or native frame-step change. */
        UNDO_REDO_STATE_CHANGED
    }

    /**
     * State published synchronously when an admitted operation starts.
     *
     * @param operation the operation that is starting
     * @param trackGuid optional target track guid
     * @param groupId optional target parameter group id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> trackGuid, Optional<String> groupId)
            implements AnimationParameterGroupLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param trackGuid optional track guid
         * @param groupId optional parameter group id
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            trackGuid = requireNonBlankOptional(trackGuid, "trackGuid");
            groupId = requireNonBlankOptional(groupId, "groupId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the mutation before
     * {@code ACEditMode.beginEdit} or any undo entry is opened. When vetoed, no {@link Before},
     * {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AnimationParameterGroupLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> trackGuid;
        private final Optional<String> groupId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation about to run
         * @param trackGuid optional target track guid
         * @param groupId optional target parameter group id
         */
        public BeforeVeto(final Operation operation, final Optional<String> trackGuid, final Optional<String> groupId) {
            this(operation, trackGuid, groupId, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Optional<String> trackGuid,
                final Optional<String> groupId,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.trackGuid = requireNonBlankOptional(trackGuid, "trackGuid");
            this.groupId = requireNonBlankOptional(groupId, "groupId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous veto.
         *
         * @param operation the operation about to run
         * @param trackGuid optional target track guid
         * @param groupId optional target parameter group id
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final Optional<String> trackGuid, final Optional<String> groupId) {
            return new Callback(operation, trackGuid, groupId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> trackGuid() {
            return trackGuid;
        }

        @Override
        public Optional<String> groupId() {
            return groupId;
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
                    final Operation operation, final Optional<String> trackGuid, final Optional<String> groupId) {
                event = new BeforeVeto(operation, trackGuid, groupId, scope);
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
                            "Animation parameter group before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the mutation or host undo/redo took effect.
     *
     * @param operation the operation that ran
     * @param trackGuid optional target track guid
     * @param groupId optional target parameter group id
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> trackGuid, Optional<String> groupId)
            implements AnimationParameterGroupLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param trackGuid optional track guid
         * @param groupId optional parameter group id
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            trackGuid = requireNonBlankOptional(trackGuid, "trackGuid");
            groupId = requireNonBlankOptional(groupId, "groupId");
        }
    }

    /**
     * State published asynchronously after the operation settled.
     *
     * @param operation the operation that ran
     * @param trackGuid optional target track guid
     * @param groupId optional target parameter group id
     * @param succeeded whether the operation committed cleanly
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<String> trackGuid, Optional<String> groupId, boolean succeeded)
            implements AnimationParameterGroupLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param trackGuid optional track guid
         * @param groupId optional parameter group id
         * @param succeeded whether the operation committed cleanly
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            trackGuid = requireNonBlankOptional(trackGuid, "trackGuid");
            groupId = requireNonBlankOptional(groupId, "groupId");
        }
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
