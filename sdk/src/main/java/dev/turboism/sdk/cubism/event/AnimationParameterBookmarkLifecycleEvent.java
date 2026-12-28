package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one animation parameter bookmark write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code AnimationParameterBookmarkService} opens {@code ACEditMode.beginEdit} or mutates
 * bookmark labels or carrier tracks, so a subscriber holding
 * {@code turboism.cubism.animation-parameter-bookmark.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write before any Animator edit session or undo
 * entry is opened. {@link Before} is published synchronously once admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface AnimationParameterBookmarkLifecycleEvent extends TurboismEvent
        permits AnimationParameterBookmarkLifecycleEvent.Before,
                AnimationParameterBookmarkLifecycleEvent.BeforeVeto,
                AnimationParameterBookmarkLifecycleEvent.On,
                AnimationParameterBookmarkLifecycleEvent.After {

    /**
     * Returns the animation parameter bookmark operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target bookmark label or carrier track identifier when known.
     *
     * @return the target identifier, empty when not applicable
     */
    Optional<String> targetId();

    /** The animation parameter bookmark write operation identity. */
    enum Operation {
        /** Creating a new animation parameter bookmark label. */
        CREATE_LABEL,
        /** Renaming an existing animation parameter bookmark label. */
        RENAME_LABEL,
        /** Updating the parameters stored on an animation parameter bookmark label. */
        UPDATE_LABEL_PARAMETERS,
        /** Updating the timeline position of an animation parameter bookmark label. */
        UPDATE_LABEL_POSITION,
        /** Deleting an animation parameter bookmark label. */
        DELETE_LABEL,
        /** Moving an animation parameter bookmark label to another track or position. */
        MOVE_LABEL,
        /** Reordering an animation parameter bookmark carrier track. */
        MOVE_CARRIER_TRACK,
        /** Copying animation parameter bookmark labels. */
        COPY_LABELS
    }

    /**
     * State published synchronously when an admitted animation parameter bookmark operation starts.
     *
     * @param operation the operation that is starting
     * @param targetId optional target label or track identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> targetId) implements AnimationParameterBookmarkLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param targetId optional target identifier
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = requireNonBlankOptional(targetId, "targetId");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.animation-parameter-bookmark.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the bookmark mutation before
     * {@code ACEditMode.beginEdit} or any undo entry is opened. When vetoed, no {@link Before},
     * {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements AnimationParameterBookmarkLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> targetId;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param targetId optional target label or track identifier
         */
        public BeforeVeto(final Operation operation, final Optional<String> targetId) {
            this(operation, targetId, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> targetId, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.targetId = requireNonBlankOptional(targetId, "targetId");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous animation parameter
         * bookmark veto.
         *
         * @param operation the operation that is about to run
         * @param targetId optional target label or track identifier
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> targetId) {
            return new Callback(operation, targetId);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<String> targetId() {
            return targetId;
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

            private Callback(final Operation operation, final Optional<String> targetId) {
                event = new BeforeVeto(operation, targetId, scope);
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
                            "Animation parameter bookmark before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the animation parameter bookmark mutation took effect.
     *
     * @param operation the operation that ran
     * @param targetId optional target label or track identifier
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> targetId) implements AnimationParameterBookmarkLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param targetId optional target identifier
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = requireNonBlankOptional(targetId, "targetId");
        }
    }

    /**
     * State published asynchronously after the animation parameter bookmark operation settled.
     *
     * @param operation the operation that ran
     * @param targetId optional target label or track identifier
     * @param succeeded whether the operation committed cleanly
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<String> targetId, boolean succeeded)
            implements AnimationParameterBookmarkLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param targetId optional target identifier
         * @param succeeded whether the operation committed cleanly
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            targetId = requireNonBlankOptional(targetId, "targetId");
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
