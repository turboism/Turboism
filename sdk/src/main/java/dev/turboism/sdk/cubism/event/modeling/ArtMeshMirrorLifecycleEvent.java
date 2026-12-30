package dev.turboism.sdk.cubism.event.modeling;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one ArtMesh mirror write operation.
 *
 * <p>The family mixes one synchronous veto scope with three observation states.
 * {@link BeforeVeto} is delivered synchronously on the calling thread inside a callback scope
 * before {@code ArtMeshMirrorService} enables/disables ArtMesh mirroring or resets the mirror
 * axis, so a subscriber holding {@code turboism.cubism.art-mesh-mirror.intercept} may call
 * {@link BeforeVeto#cancel(String)} to reject the write before any host mirror state change
 * occurs. {@link Before} is published synchronously once admitted, while {@link On} and
 * {@link After} are asynchronous observations. Only {@code BeforeVeto} can veto.</p>
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public sealed interface ArtMeshMirrorLifecycleEvent extends TurboismEvent
        permits ArtMeshMirrorLifecycleEvent.Before,
                ArtMeshMirrorLifecycleEvent.BeforeVeto,
                ArtMeshMirrorLifecycleEvent.On,
                ArtMeshMirrorLifecycleEvent.After {

    /**
     * Returns the ArtMesh mirror write operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /**
     * Returns the target enabled state when enabling or disabling ArtMesh mirroring.
     *
     * @return the target enabled state, empty when not applicable
     */
    Optional<Boolean> targetEnabled();

    /**
     * Returns an optional human-readable detail describing the operation context.
     *
     * @return the operation detail, empty when not applicable
     */
    Optional<String> detail();

    /** The ArtMesh mirror write operation identity. */
    enum Operation {
        /** Enabling or disabling ArtMesh symmetry mirroring. */
        SET_ENABLED,
        /** Resetting the ArtMesh symmetry mirror axis. */
        RESET_AXIS
    }

    /**
     * State published synchronously when an admitted ArtMesh mirror write operation starts.
     *
     * @param operation the operation that is starting
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<Boolean> targetEnabled, Optional<String> detail)
            implements ArtMeshMirrorLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param targetEnabled optional target enabled state
         * @param detail optional operation detail
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            targetEnabled = Objects.requireNonNull(targetEnabled, "targetEnabled");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Synchronous pre-operation veto state.
     *
     * <p>A subscriber granted {@code turboism.cubism.art-mesh-mirror.intercept} may call
     * {@link #cancel(String)} inside the callback scope to reject the ArtMesh mirror write before
     * any host mirror state change begins. When vetoed, no {@link Before}, {@link On}, or
     * {@link After} phase is published for that invocation.</p>
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ArtMeshMirrorLifecycleEvent, CancellableEvent {

        private final Operation operation;
        private final Optional<Boolean> targetEnabled;
        private final Optional<String> detail;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance.
         *
         * @param operation the operation that is about to run
         * @param targetEnabled optional target enabled state
         * @param detail optional operation detail
         */
        public BeforeVeto(
                final Operation operation, final Optional<Boolean> targetEnabled, final Optional<String> detail) {
            this(operation, targetEnabled, detail, null);
        }

        private BeforeVeto(
                final Operation operation,
                final Optional<Boolean> targetEnabled,
                final Optional<String> detail,
                final CallbackScope callbackScope) {
            this.operation = Objects.requireNonNull(operation, "operation");
            this.targetEnabled = Objects.requireNonNull(targetEnabled, "targetEnabled");
            this.detail = requireNonBlankOptional(detail, "detail");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous ArtMesh mirror veto.
         *
         * @param operation the operation that is about to run
         * @param targetEnabled optional target enabled state
         * @param detail optional operation detail
         * @return the callback scope and its event
         */
        public static Callback openCallback(
                final Operation operation, final Optional<Boolean> targetEnabled, final Optional<String> detail) {
            return new Callback(operation, targetEnabled, detail);
        }

        @Override
        public Operation operation() {
            return operation;
        }

        @Override
        public Optional<Boolean> targetEnabled() {
            return targetEnabled;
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

            private Callback(
                    final Operation operation, final Optional<Boolean> targetEnabled, final Optional<String> detail) {
                event = new BeforeVeto(operation, targetEnabled, detail, scope);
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
                            "ArtMesh mirror before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                open = false;
            }
        }
    }

    /**
     * State published asynchronously once the ArtMesh mirror write has been applied by the host.
     *
     * @param operation the operation that ran
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<Boolean> targetEnabled, Optional<String> detail)
            implements ArtMeshMirrorLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param targetEnabled optional target enabled state
         * @param detail optional operation detail
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            targetEnabled = Objects.requireNonNull(targetEnabled, "targetEnabled");
            detail = requireNonBlankOptional(detail, "detail");
        }
    }

    /**
     * Terminal state published asynchronously once the ArtMesh mirror write settles.
     *
     * @param operation the operation that settled
     * @param targetEnabled optional target enabled state
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, Optional<Boolean> targetEnabled, Optional<String> detail, boolean succeeded)
            implements ArtMeshMirrorLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param targetEnabled optional target enabled state
         * @param detail optional operation detail
         * @param succeeded whether the write completed successfully
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            targetEnabled = Objects.requireNonNull(targetEnabled, "targetEnabled");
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
