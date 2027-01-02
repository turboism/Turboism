package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one deformer shape, original-shape, or topology mutation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before a deformer original-shape flag/snapshot mutation, Bezier grid replacement, smart expand,
 * or reshape begins, so a subscriber holding {@code turboism.cubism.model.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the mutation before host state is modified.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface DeformerShapeLifecycleEvent extends TurboismEvent
        permits DeformerShapeLifecycleEvent.Before,
                DeformerShapeLifecycleEvent.BeforeVeto,
                DeformerShapeLifecycleEvent.On,
                DeformerShapeLifecycleEvent.After {

    /**
     * Returns the strongly-typed identifier of the target deformer.
     *
     * @return the deformer ID
     */
    DeformerId deformerId();

    /**
     * Returns the deformer shape or topology operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the requested Bezier edit level when applicable (for example,
     * {@link Operation#REPLACE_BEZIER_GRID}), or empty otherwise.
     *
     * @return the optional Bezier edit level
     */
    Optional<Integer> editLevel();

    /**
     * Returns the requested auto-refresh availability flag when applicable (for example,
     * {@link Operation#SET_ORIGINAL_SHAPE_AUTO_REFRESH}), or empty otherwise.
     *
     * @return the optional auto-refresh availability flag
     */
    Optional<Boolean> autoRefreshAvailable();

    /** The deformer shape or topology write operation identity. */
    enum Operation {
        /** Enabling or disabling automatic original-shape refresh. */
        SET_ORIGINAL_SHAPE_AUTO_REFRESH,
        /** Locking automatic original-shape refresh. */
        LOCK_ORIGINAL_SHAPE_AUTO_REFRESH,
        /** Restoring the deformer to its recorded original shape. */
        RESTORE_ORIGINAL_SHAPE,
        /** Updating the deformer's recorded original shape from its current shape. */
        UPDATE_ORIGINAL_SHAPE,
        /** Deleting the deformer's recorded original shape. */
        DELETE_ORIGINAL_SHAPE,
        /** Replacing a Warp Deformer's Bezier grid at a given edit level. */
        REPLACE_BEZIER_GRID,
        /** Expanding a Warp Deformer's bounds to enclose its children. */
        SMART_EXPAND,
        /** Reshaping a Warp Deformer's grid topology. */
        RESHAPE
    }

    /**
     * State published synchronously when an admitted deformer shape operation starts.
     *
     * @param deformerId the target deformer ID
     * @param operation the operation that is starting
     * @param editLevel the optional Bezier edit level when applicable
     * @param autoRefreshAvailable the optional auto-refresh flag when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(
            DeformerId deformerId,
            Operation operation,
            Optional<Integer> editLevel,
            Optional<Boolean> autoRefreshAvailable)
            implements DeformerShapeLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param deformerId the target deformer ID
         * @param operation the operation
         * @param editLevel the optional Bezier edit level
         * @param autoRefreshAvailable the optional auto-refresh flag
         */
        public Before {
            deformerId = Objects.requireNonNull(deformerId, "deformerId");
            operation = Objects.requireNonNull(operation, "operation");
            editLevel = Objects.requireNonNull(editLevel, "editLevel");
            autoRefreshAvailable = Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.model.intercept} may call
     * {@link #cancel(String)} inside the callback scope to refuse the deformer shape mutation
     * before host state is modified. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements DeformerShapeLifecycleEvent, CancellableEvent {

        private final DeformerId deformerId;
        private final Operation operation;
        private final Optional<Integer> editLevel;
        private final Optional<Boolean> autoRefreshAvailable;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param deformerId the target deformer ID
         * @param operation the operation that is about to run
         * @param editLevel the optional Bezier edit level when applicable
         * @param autoRefreshAvailable the optional auto-refresh flag when applicable
         */
        public BeforeVeto(
                final DeformerId deformerId,
                final Operation operation,
                final Optional<Integer> editLevel,
                final Optional<Boolean> autoRefreshAvailable) {
            this(deformerId, operation, editLevel, autoRefreshAvailable, null);
        }

        private BeforeVeto(
                final DeformerId deformerId,
                final Operation operation,
                final Optional<Integer> editLevel,
                final Optional<Boolean> autoRefreshAvailable,
                final CallbackScope callbackScope) {
            this.deformerId = Objects.requireNonNull(deformerId, "deformerId");
            this.operation = Objects.requireNonNull(operation, "operation");
            this.editLevel = Objects.requireNonNull(editLevel, "editLevel");
            this.autoRefreshAvailable = Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous deformer-shape veto.
         *
         * @param deformerId the target deformer ID
         * @param operation the operation that is about to run
         * @param editLevel the optional Bezier edit level when applicable
         * @param autoRefreshAvailable the optional auto-refresh flag when applicable
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final DeformerId deformerId,
                final Operation operation,
                final Optional<Integer> editLevel,
                final Optional<Boolean> autoRefreshAvailable) {
            return new Callback(deformerId, operation, editLevel, autoRefreshAvailable);
        }

        @Override
        public DeformerId deformerId() {
            return deformerId;
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<Integer> editLevel() {
            return editLevel;
        }

        @Override
        public Optional<Boolean> autoRefreshAvailable() {
            return autoRefreshAvailable;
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
                    final DeformerId deformerId,
                    final Operation operation,
                    final Optional<Integer> editLevel,
                    final Optional<Boolean> autoRefreshAvailable) {
                event = new BeforeVeto(deformerId, operation, editLevel, autoRefreshAvailable, scope);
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
                            "Deformer-shape before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the deformer shape operation took effect.
     *
     * @param deformerId the target deformer ID
     * @param operation the operation that ran
     * @param editLevel the optional Bezier edit level when applicable
     * @param autoRefreshAvailable the optional auto-refresh flag when applicable
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(
            DeformerId deformerId,
            Operation operation,
            Optional<Integer> editLevel,
            Optional<Boolean> autoRefreshAvailable)
            implements DeformerShapeLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param deformerId the target deformer ID
         * @param operation the operation
         * @param editLevel the optional Bezier edit level
         * @param autoRefreshAvailable the optional auto-refresh flag
         */
        public On {
            deformerId = Objects.requireNonNull(deformerId, "deformerId");
            operation = Objects.requireNonNull(operation, "operation");
            editLevel = Objects.requireNonNull(editLevel, "editLevel");
            autoRefreshAvailable = Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
        }
    }

    /**
     * State published after the deformer shape operation settled.
     *
     * @param deformerId the target deformer ID
     * @param operation the operation that ran
     * @param editLevel the optional Bezier edit level when applicable
     * @param autoRefreshAvailable the optional auto-refresh flag when applicable
     * @param succeeded whether the operation completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(
            DeformerId deformerId,
            Operation operation,
            Optional<Integer> editLevel,
            Optional<Boolean> autoRefreshAvailable,
            boolean succeeded)
            implements DeformerShapeLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param deformerId the target deformer ID
         * @param operation the operation
         * @param editLevel the optional Bezier edit level
         * @param autoRefreshAvailable the optional auto-refresh flag
         * @param succeeded whether the operation completed successfully
         */
        public After {
            deformerId = Objects.requireNonNull(deformerId, "deformerId");
            operation = Objects.requireNonNull(operation, "operation");
            editLevel = Objects.requireNonNull(editLevel, "editLevel");
            autoRefreshAvailable = Objects.requireNonNull(autoRefreshAvailable, "autoRefreshAvailable");
        }
    }
}
