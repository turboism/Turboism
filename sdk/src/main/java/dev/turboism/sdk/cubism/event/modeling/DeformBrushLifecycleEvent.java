package dev.turboism.sdk.cubism.event.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Deform Brush write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code DeformBrushService} updates brush settings, changes the brush shape, or updates
 * the brush rotation, so a subscriber holding {@code turboism.cubism.deform-brush.intercept} may
 * call {@link BeforeVeto#cancel(String)} to reject the write before any host brush mutation occurs.
 * {@link Before} is published synchronously once admitted, while {@link On} and {@link After} are
 * asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface DeformBrushLifecycleEvent extends TurboismEvent
        permits DeformBrushLifecycleEvent.Before,
                DeformBrushLifecycleEvent.BeforeVeto,
                DeformBrushLifecycleEvent.On,
                DeformBrushLifecycleEvent.After {

    /**
     * Returns the deform brush write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target deform brush kind for this operation.
     *
     * @return the deform brush kind
     */
    DeformBrushKind kind();

    /**
     * Returns an optional human-readable detail describing the brush update context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The deform brush write operation identity. */
    enum Operation {
        /** Applying a general settings update to a deform brush. */
        UPDATE_SETTINGS,
        /** Setting the brush shape of a deform brush. */
        SET_SHAPE,
        /** Setting the rotation angle (in degrees) of a deform brush. */
        SET_ROTATION
    }

    /**
     * State published synchronously when an admitted deform brush write operation starts.
     *
     * @param operation the operation that is starting
     * @param kind target deform brush kind
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, DeformBrushKind kind, Optional<String> detail)
            implements DeformBrushLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param kind target deform brush kind
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.deform-brush.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the deform brush write before
     * any host brush mutation begins. When vetoed, no {@link Before}, {@link On}, or {@link After}
     * phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements DeformBrushLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final DeformBrushKind kind;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param kind target deform brush kind
         * @param detail optional operation detail
         */
        public BeforeVeto(final Operation operation, final DeformBrushKind kind, final Optional<String> detail) {
            this(operation, kind, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final DeformBrushKind kind,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous deform brush veto.
         *
         * @param operation the operation that is about to run
         * @param kind target deform brush kind
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final DeformBrushKind kind, final Optional<String> detail) {
            return new Callback(operation, kind, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public DeformBrushKind kind() {
            return kind;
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

            private Callback(final Operation operation, final DeformBrushKind kind, final Optional<String> detail) {
                event = new BeforeVeto(operation, kind, detail, scope);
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
                            "Deform brush before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the deform brush write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param kind target deform brush kind
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, DeformBrushKind kind, Optional<String> detail) implements DeformBrushLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param kind target deform brush kind
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the deform brush write settles.
     *
     * @param operation the operation that settled
     * @param kind target deform brush kind
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, DeformBrushKind kind, Optional<String> detail, boolean succeeded)
            implements DeformBrushLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param kind target deform brush kind
         * @param detail optional operation detail
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            kind = Objects.requireNonNull(kind, "kind");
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
