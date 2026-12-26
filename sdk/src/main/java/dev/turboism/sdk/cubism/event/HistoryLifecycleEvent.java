package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Cubism Undo-history operation.
 *
 * <p>Vetoable runtime and native {@code CUndoManager} entry points first publish
 * {@link BeforeVeto} synchronously inside a thread-bound callback scope; subscribers holding
 * {@code turboism.cubism.history.intercept} may call {@link BeforeVeto#cancel(String)} to abort
 * the operation before the host mutates history. When not cancelled, the runtime publishes
 * {@link Before} synchronously as the operation starts, followed by asynchronous observations
 * {@link On} (when history state moved) and {@link After} (when the operation settled). A
 * cancelled {@link BeforeVeto} is terminal and emits no {@link Before}, {@link On}, or
 * {@link After} event.</p>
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
     * Synchronous pre-operation veto state. Subscribers granted history-intercept permission may
     * call {@link #cancel(String)} within the callback scope to abort the history operation before
     * the host executes it.
     */
    @CubismEditor(from = "5.0.00")
    final class BeforeVeto implements HistoryLifecycleEvent, CancellableEvent {

        private final Kind kind;
        private final Optional<Integer> targetPosition;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param kind the operation that is starting
         * @param targetPosition the requested cursor position, empty when the operation has none
         */
        public BeforeVeto(final Kind kind, final Optional<Integer> targetPosition) {
            this(kind, targetPosition, null);
        }

        private BeforeVeto(final Kind kind, final Optional<Integer> targetPosition, final CallbackScope callbackScope) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.targetPosition = Objects.requireNonNull(targetPosition, "targetPosition");
            this.targetPosition.ifPresent(position -> {
                if (position < 0) {
                    throw new IllegalArgumentException("targetPosition must not be negative");
                }
            });
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous history veto.
         *
         * @param kind the operation that is starting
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
         * Returns the requested cursor position, empty when the operation has none.
         *
         * @return the target position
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
