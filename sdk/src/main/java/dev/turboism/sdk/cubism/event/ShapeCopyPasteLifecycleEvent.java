package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one shape copy/paste write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ShapeCopyPasteService} opens a host paste mutation or updates paste blend settings,
 * so a subscriber holding {@code turboism.cubism.shape-copy-paste.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write before the host undo transaction is
 * opened. {@link Before} is published synchronously once admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ShapeCopyPasteLifecycleEvent extends TurboismEvent
        permits ShapeCopyPasteLifecycleEvent.Before,
                ShapeCopyPasteLifecycleEvent.BeforeVeto,
                ShapeCopyPasteLifecycleEvent.On,
                ShapeCopyPasteLifecycleEvent.After {

    /**
     * Returns the shape copy/paste operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns an optional human-readable detail describing the paste mode or settings payload.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The shape copy/paste write operation identity. */
    enum Operation {
        /** Applying a blended shape paste onto the active selection. */
        BLEND_PASTE,
        /** Applying a parameter-mapped shape paste onto the active selection. */
        MAPPED_PASTE,
        /** Applying a constraint-filtered shape paste onto the active selection. */
        CONSTRAINT_PASTE,
        /** Updating the Editor's shape paste blend settings. */
        UPDATE_BLEND_SETTINGS,
        /** Copying the current shape onto the Editor shape clipboard. */
        COPY_SHAPE,
        /** Pasting a previously copied shape onto the active selection. */
        PASTE_SHAPE
    }

    /**
     * State published synchronously when an admitted shape copy/paste operation starts.
     *
     * @param operation the operation that is starting
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> detail) implements ShapeCopyPasteLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.shape-copy-paste.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the shape paste or blend-settings
     * update before any host mutation or undo transaction is opened. When vetoed, no
     * {@link Before}, {@link On}, or {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ShapeCopyPasteLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param detail optional operation detail
         */
        public BeforeVeto(final Operation operation, final Optional<String> detail) {
            this(operation, detail, null);
        }

        private BeforeVeto(
                final Operation operation, final Optional<String> detail, final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous shape copy/paste veto.
         *
         * @param operation the operation that is about to run
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Operation operation, final Optional<String> detail) {
            return new Callback(operation, detail);
        }

        @Override
        public Operation operation() {
            return operation;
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
        @CubismEditor(from = "5.0.00", to = "5.3.99")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final Operation operation, final Optional<String> detail) {
                event = new BeforeVeto(operation, detail, scope);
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
                            "Shape copy/paste before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * State published asynchronously when the shape copy/paste mutation took effect.
     *
     * @param operation the operation that ran
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> detail) implements ShapeCopyPasteLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * State published asynchronously after the shape copy/paste operation settled.
     *
     * @param operation the operation that ran
     * @param detail optional operation detail
     * @param succeeded whether the operation committed cleanly
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<String> detail, boolean succeeded)
            implements ShapeCopyPasteLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param detail optional operation detail
         * @param succeeded whether the operation committed cleanly
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            detail = requireNonBlankOptional(detail, "detail");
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
