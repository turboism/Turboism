package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one native Cubism Editor clipboard operation ({@code Copy}, {@code Cut},
 * or {@code Paste}).
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope for
 * every entry the host exposes — the programmatic {@code EditorCommand}, the keyboard shortcut, and
 * the toolbar or menu button — so a subscriber holding the clipboard interception permission may
 * call {@link BeforeVeto#cancel(String)} to abort the operation before it runs. {@link Before} is
 * published synchronously once the operation is admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto. Text-field edits are filtered out by
 * the runtime and never emit this event.</p>
 *
 * <p>Unsupported Cubism versions fail closed and never emit this event.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface EditorClipboardLifecycleEvent extends TurboismEvent
        permits EditorClipboardLifecycleEvent.Before,
                EditorClipboardLifecycleEvent.BeforeVeto,
                EditorClipboardLifecycleEvent.On,
                EditorClipboardLifecycleEvent.After {

    /**
     * Returns the clipboard operation this state describes.
     *
     * @return the clipboard operation
     */
    Operation operation();

    /** The native clipboard operation identity. */
    enum Operation {
        /** Copy the current selection to the editor clipboard. */
        COPY,
        /** Cut the current selection to the editor clipboard. */
        CUT,
        /** Paste from the editor clipboard into the active document. */
        PASTE
    }

    /**
     * State published right before the native clipboard operation starts.
     *
     * @param operation the operation that is starting
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that is starting
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.clipboard.intercept} may call
     * {@link #cancel(String)} inside the callback scope to abort the clipboard operation before the
     * host runs it: no command, shortcut or button action is performed, and the runtime publishes no
     * {@link Before}, {@link On} or {@link After} for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements EditorClipboardLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the clipboard operation that is about to run
         */
        public BeforeVeto(final Operation operation) {
            this(operation, null);
        }

        private BeforeVeto(final Operation operation, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous clipboard veto.
         *
         * @param operation the clipboard operation that is about to run
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation) {
            return new Callback(operation);
        }

        @Override
        public Operation operation() {
            return operation;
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

            private Callback(final Operation operation) {
                event = new BeforeVeto(operation, scope);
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
                            "Clipboard before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published while the native clipboard operation runs.
     *
     * @param operation the operation that ran
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that ran
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published after the native clipboard operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, boolean succeeded) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that ran
         * @param succeeded whether the operation reached its requested result
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }
}
