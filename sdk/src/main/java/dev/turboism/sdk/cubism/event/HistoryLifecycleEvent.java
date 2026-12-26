package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Cubism Undo-history operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope, so a
 * subscriber holding the history interception permission may call {@link BeforeVeto#cancel(String)}
 * to abort the operation before it touches the host stack. {@link Before} is published
 * synchronously once the operation is admitted, while {@link On} and {@link After} are asynchronous
 * observations of a history state that already moved. Only {@code BeforeVeto} can veto.</p>
 *
 * <p>{@link On#position()} and {@link After#position()} report the number of applied Undo entries.
 * Each state reports its entry count and cursor from the same history snapshot.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface HistoryLifecycleEvent extends TurboismEvent
        permits HistoryLifecycleEvent.Before,
                HistoryLifecycleEvent.BeforeVeto,
                HistoryLifecycleEvent.On,
                HistoryLifecycleEvent.After {

    /**
     * Returns the history operation this state describes.
     *
     * @return the kind
     */
    Kind kind();

    /**
     * The history operation identity.
     *
     * <p>{@link #RECORD} covers a newly recorded native entry; {@link #TRANSACTION} covers the
     * runtime-committed authoring transaction that produced one or more entries.</p>
     */
    enum Kind {
        /** Undo option. */
        UNDO,
        /** Redo option. */
        REDO,
        /** Move to option. */
        MOVE_TO,
        /** Record option. */
        RECORD,
        /** Transaction option. */
        TRANSACTION
    }

    /**
     * State published when the operation starts.
     *
     * @param kind the operation that is starting
     * @param targetPosition the requested cursor position, empty when the operation has none
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Kind kind, Optional<Integer> targetPosition) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind the kind
         * @param targetPosition the target position
         */
        public Before {
            kind = Objects.requireNonNull(kind, "kind");
            targetPosition = Objects.requireNonNull(targetPosition, "targetPosition");
            targetPosition.ifPresent(position -> {
                if (position < 0) {
                    throw new IllegalArgumentException("targetPosition must not be negative");
                }
            });
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.history.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the history operation before the
     * host runs it: the Undo stack and its cursor stay untouched, and the runtime publishes no
     * {@link Before}, {@link On}, {@link After} or derived phase for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements HistoryLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final Optional<Integer> targetPosition;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind the operation that is about to run
         * @param targetPosition the requested cursor position, empty when the operation has none
         */
        public BeforeVeto(final Kind kind, final Optional<Integer> targetPosition) {
            this(kind, targetPosition, null);
        }

        private BeforeVeto(final Kind kind, final Optional<Integer> targetPosition, final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.targetPosition = Objects.requireNonNull(targetPosition, "targetPosition");
            targetPosition.ifPresent(position -> {
                if (position < 0) {
                    throw new IllegalArgumentException("targetPosition must not be negative");
                }
            });
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous history veto.
         *
         * @param kind the operation that is about to run
         * @param targetPosition the requested cursor position, empty when the operation has none
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Kind kind, final Optional<Integer> targetPosition) {
            return new Callback(kind, targetPosition);
        }

        @Override
        public Kind kind() {
            return kind;
        }

        /**
         * Returns the requested cursor position.
         *
         * @return the target position, empty when the operation has none
         */
        public Optional<Integer> targetPosition() {
            return targetPosition;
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

            private Callback(final Kind kind, final Optional<Integer> targetPosition) {
                event = new BeforeVeto(kind, targetPosition, scope);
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
                    throw new IllegalStateException("History before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published when the operation moved the history state.
     *
     * @param kind the operation that ran
     * @param entryCount the projected entry total after the operation
     * @param position the Undo cursor after the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Kind kind, int entryCount, int position) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param kind the kind
         * @param entryCount the entry count
         * @param position the position
         */
        public On {
            kind = Objects.requireNonNull(kind, "kind");
            entryCount = requireCount(entryCount, "entryCount");
            position = requireCount(position, "position");
        }
    }

    /**
     * State published after the operation settled.
     *
     * @param kind the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param entryCount the projected entry total when the operation settled
     * @param position the Undo cursor when the operation settled
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Kind kind, boolean succeeded, int entryCount, int position) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param kind the kind
         * @param succeeded the succeeded
         * @param entryCount the entry count
         * @param position the position
         */
        public After {
            kind = Objects.requireNonNull(kind, "kind");
            entryCount = requireCount(entryCount, "entryCount");
            position = requireCount(position, "position");
        }
    }

    private static int requireCount(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
