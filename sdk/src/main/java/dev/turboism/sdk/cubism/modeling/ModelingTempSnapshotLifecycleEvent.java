package dev.turboism.sdk.cubism.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one modeling-view temporary snapshot write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ModelingTempSnapshotService} saves, shows, toggles, or hides a temporary snapshot
 * slot, so a subscriber holding {@code turboism.cubism.temp-snapshot.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write before any host snapshot mutation occurs.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ModelingTempSnapshotLifecycleEvent extends TurboismEvent
        permits ModelingTempSnapshotLifecycleEvent.Before,
                ModelingTempSnapshotLifecycleEvent.BeforeVeto,
                ModelingTempSnapshotLifecycleEvent.On,
                ModelingTempSnapshotLifecycleEvent.After {

    /**
     * Returns the temporary snapshot write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the zero-based target snapshot slot index ({@code 0..3}), or {@code -1} when the
     * operation is not slot-specific (such as {@link Operation#HIDE}).
     *
     * @return target slot index or {@code -1}
     */
    int slotIndex();

    /**
     * Returns an optional human-readable detail describing the operation context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The modeling temporary snapshot write operation identity. */
    enum Operation {
        /** Capturing the current modeling canvas into a temporary snapshot slot. */
        SAVE,
        /** Displaying a saved temporary snapshot slot. */
        SHOW,
        /** Toggling display of a saved temporary snapshot slot. */
        TOGGLE,
        /** Hiding whichever temporary snapshot slot is currently visible. */
        HIDE
    }

    /**
     * State published synchronously when an admitted temporary snapshot write operation starts.
     *
     * @param operation the operation that is starting
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, int slotIndex, Optional<String> detail)
            implements ModelingTempSnapshotLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param slotIndex target slot index or {@code -1}
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            slotIndex = requireValidSlotIndex(slotIndex);
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.temp-snapshot.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the temporary snapshot write
     * before any host mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ModelingTempSnapshotLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final int slotIndex;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param slotIndex target slot index or {@code -1}
         * @param detail optional operation detail
         */
        public BeforeVeto(final Operation operation, final int slotIndex, final Optional<String> detail) {
            this(operation, slotIndex, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final int slotIndex,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.slotIndex = requireValidSlotIndex(slotIndex);
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous temporary snapshot veto.
         *
         * @param operation the operation that is about to run
         * @param slotIndex target slot index or {@code -1}
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final int slotIndex, final Optional<String> detail) {
            return new Callback(operation, slotIndex, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public int slotIndex() {
            return slotIndex;
        }

        @Override
        public Optional<String> detail() {
            return detail;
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

            private Callback(final Operation operation, final int slotIndex, final Optional<String> detail) {
                event = new BeforeVeto(operation, slotIndex, detail, scope);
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
                            "Modeling temp snapshot before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the temporary snapshot write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, int slotIndex, Optional<String> detail)
            implements ModelingTempSnapshotLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param slotIndex target slot index or {@code -1}
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            slotIndex = requireValidSlotIndex(slotIndex);
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the temporary snapshot write settles.
     *
     * @param operation the operation that settled
     * @param slotIndex target slot index or {@code -1}
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, int slotIndex, Optional<String> detail, boolean succeeded)
            implements ModelingTempSnapshotLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param slotIndex target slot index or {@code -1}
         * @param detail optional operation detail
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            slotIndex = requireValidSlotIndex(slotIndex);
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    private static int requireValidSlotIndex(final int slotIndex) {
        if (slotIndex < -1) {
            throw new IllegalArgumentException("slotIndex must be >= -1: " + slotIndex);
        }
        return slotIndex;
    }

    private static Optional<String> requireNonBlankOptional(final Optional<String> value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isPresent() && value.get().isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
