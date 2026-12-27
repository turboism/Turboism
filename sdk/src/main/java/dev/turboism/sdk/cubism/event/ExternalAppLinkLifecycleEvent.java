package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed four-phase lifecycle events for write operations on the Cubism Editor external-application
 * WebSocket link service ({@code ExternalAppLinkService}).
 *
 * <p>Every write operation begins with a synchronous {@link BeforeVeto} check requiring
 * {@code turboism.cubism.external-app-link.intercept}. When any authorized subscriber calls
 * {@link BeforeVeto#cancel(String)} inside the callback scope, the host write operation is skipped
 * and no {@link Before}, {@link On}, or {@link After} phase is published for that invocation.</p>
 *
 * <p>When permitted to proceed, the runtime publishes {@link Before} synchronously on the calling
 * thread, followed by {@link On} (only when the host mutation succeeds) and {@link After} with the
 * final {@link ExternalAppOperationResult}. All payloads are immutable and privacy-safe: client
 * tokens are strictly redacted via {@code ExternalAppAuthorizedClient.maskToken(...)} and raw
 * plaintext tokens never cross the event bus.</p>
 */
@CubismEditor(from = "5.1.00")
public sealed interface ExternalAppLinkLifecycleEvent extends TurboismEvent
        permits ExternalAppLinkLifecycleEvent.BeforeVeto,
                ExternalAppLinkLifecycleEvent.Before,
                ExternalAppLinkLifecycleEvent.On,
                ExternalAppLinkLifecycleEvent.After {

    /**
     * Returns the immutable, redacted descriptor shared across all phases of this write operation.
     *
     * @return the operation descriptor
     */
    Descriptor descriptor();

    /**
     * Returns the write operation identity.
     *
     * @return the operation
     */
    default Operation operation() {
        return descriptor().operation();
    }

    /** Write operations covered by {@link ExternalAppLinkLifecycleEvent}. */
    @CubismEditor(from = "5.1.00")
    enum Operation {
        /** Starts the external-application WebSocket server. */
        START,
        /** Stops the external-application WebSocket server. */
        STOP,
        /** Restarts the external-application WebSocket server with updated configuration. */
        RESTART,
        /** Updates an external client's authorization state. */
        SET_AUTH,
        /** Revokes and persists an external client's authorization state. */
        REVOKE_AUTH,
        /** Persists the external-application authorization table. */
        SAVE_AUTH,
        /** Removes expired entries from the external-application authorization table. */
        CLEAR_OLD_AUTH,
        /** Resets the external-application authorization table. */
        RESET_AUTH
    }

    /**
     * Immutable, redacted descriptor for one external-application link write operation.
     *
     * @param operation the write operation identity
     * @param targetPort optional requested TCP port ({@code 1..65535}) for start/restart operations
     * @param allowRemoteConnections optional remote-connection flag for start/restart operations
     * @param maskedClientToken optional redacted client token (never a raw plaintext token)
     * @param origin optional client origin for authorization operations
     * @param authorized optional requested authorization decision for {@link Operation#SET_AUTH} or
     *     {@link Operation#REVOKE_AUTH}
     */
    @CubismEditor(from = "5.1.00")
    record Descriptor(
            Operation operation,
            Optional<Integer> targetPort,
            Optional<Boolean> allowRemoteConnections,
            Optional<String> maskedClientToken,
            Optional<String> origin,
            Optional<Boolean> authorized) {

        /**
         * Validates and constructs an immutable {@code Descriptor}.
         *
         * @param operation the write operation identity
         * @param targetPort optional requested TCP port
         * @param allowRemoteConnections optional remote-connection policy flag
         * @param maskedClientToken optional redacted client token
         * @param origin optional client origin
         * @param authorized optional requested authorization flag
         */
        public Descriptor {
            operation = Objects.requireNonNull(operation, "operation");
            targetPort = Objects.requireNonNull(targetPort, "targetPort");
            if (targetPort.isPresent()) {
                final int port = targetPort.get();
                if (port < ExternalAppLinkConfig.MIN_PORT || port > ExternalAppLinkConfig.MAX_PORT) {
                    throw new IllegalArgumentException("targetPort must be between "
                            + ExternalAppLinkConfig.MIN_PORT
                            + " and "
                            + ExternalAppLinkConfig.MAX_PORT
                            + ", got "
                            + port);
                }
            }
            allowRemoteConnections = Objects.requireNonNull(allowRemoteConnections, "allowRemoteConnections");
            maskedClientToken = validateOptionalText(maskedClientToken, "maskedClientToken");
            origin = validateOptionalText(origin, "origin");
            authorized = Objects.requireNonNull(authorized, "authorized");
        }

        /**
         * Creates a descriptor for an operation without extra parameters (such as {@link Operation#STOP},
         * {@link Operation#SAVE_AUTH}, {@link Operation#CLEAR_OLD_AUTH}, or {@link Operation#RESET_AUTH}).
         *
         * @param operation the write operation identity
         * @return operation descriptor
         */
        public static Descriptor simple(final Operation operation) {
            return new Descriptor(
                    operation,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());
        }

        private static Optional<String> validateOptionalText(final Optional<String> value, final String name) {
            Objects.requireNonNull(value, name);
            if (value.isPresent() && value.get().isBlank()) {
                throw new IllegalArgumentException(name + " must not be blank when present");
            }
            return value;
        }
    }

    /**
     * Synchronous pre-operation veto state. Subscribers granted
     * {@code turboism.cubism.external-app-link.intercept} may call {@link #cancel(String)} inside
     * the callback scope to block the write operation before host execution.
     */
    @CubismEditor(from = "5.1.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
    final class BeforeVeto implements ExternalAppLinkLifecycleEvent, CancellableEvent {

        private final Descriptor descriptor;
        private final ExternalAppLinkStatus beforeStatus;
        private final CallbackScope callbackScope;
        private volatile String cancellationReason;

        /**
         * Creates a new {@code BeforeVeto} instance without a runtime callback scope.
         *
         * @param descriptor redacted operation descriptor
         * @param beforeStatus status snapshot captured before the operation
         */
        public BeforeVeto(final Descriptor descriptor, final ExternalAppLinkStatus beforeStatus) {
            this(descriptor, beforeStatus, null);
        }

        private BeforeVeto(
                final Descriptor descriptor,
                final ExternalAppLinkStatus beforeStatus,
                final CallbackScope callbackScope) {
            this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
            this.beforeStatus = Objects.requireNonNull(beforeStatus, "beforeStatus");
            this.callbackScope = callbackScope;
        }

        /**
         * Opens one Runtime-controlled callback scope for a synchronous external-app-link veto.
         *
         * @param descriptor redacted operation descriptor
         * @param beforeStatus status snapshot captured before the operation
         * @return the callback scope and its event
         */
        public static Callback openCallback(final Descriptor descriptor, final ExternalAppLinkStatus beforeStatus) {
            return new Callback(descriptor, beforeStatus);
        }

        @Override
        public Descriptor descriptor() {
            return descriptor;
        }

        /**
         * Returns the status snapshot captured immediately before the operation.
         *
         * @return pre-operation status snapshot
         */
        public ExternalAppLinkStatus beforeStatus() {
            return beforeStatus;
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
        @CubismEditor(from = "5.1.00")
        public static final class Callback implements AutoCloseable {
            private final CallbackScope scope = new CallbackScope(Thread.currentThread());
            private final BeforeVeto event;

            private Callback(final Descriptor descriptor, final ExternalAppLinkStatus beforeStatus) {
                event = new BeforeVeto(descriptor, beforeStatus, scope);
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
                            "External-app-link before-veto cancellation is outside its callback scope.");
                }
            }

            private void close() {
                requireOpen();
                open = false;
            }
        }
    }

    /**
     * Observational state published synchronously on the calling thread after veto checks pass
     * and immediately before the host write operation runs.
     *
     * @param descriptor redacted operation descriptor
     * @param beforeStatus status snapshot captured before the operation
     */
    @CubismEditor(from = "5.1.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Descriptor descriptor, ExternalAppLinkStatus beforeStatus) implements ExternalAppLinkLifecycleEvent {

        /**
         * Validates non-null fields.
         *
         * @param descriptor redacted operation descriptor
         * @param beforeStatus pre-operation status snapshot
         */
        public Before {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            beforeStatus = Objects.requireNonNull(beforeStatus, "beforeStatus");
        }
    }

    /**
     * Observational state published when the host write operation succeeded.
     *
     * @param descriptor redacted operation descriptor
     * @param status status snapshot captured once the host mutation applied
     */
    @CubismEditor(from = "5.1.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Descriptor descriptor, ExternalAppLinkStatus status) implements ExternalAppLinkLifecycleEvent {

        /**
         * Validates non-null fields.
         *
         * @param descriptor redacted operation descriptor
         * @param status post-mutation status snapshot
         */
        public On {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            status = Objects.requireNonNull(status, "status");
        }
    }

    /**
     * Observational state published after the write operation settled.
     *
     * @param descriptor redacted operation descriptor
     * @param beforeStatus status snapshot captured before the operation
     * @param result settled operation result (never contains plaintext tokens)
     */
    @CubismEditor(from = "5.1.00")
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Descriptor descriptor, ExternalAppLinkStatus beforeStatus, ExternalAppOperationResult result)
            implements ExternalAppLinkLifecycleEvent {

        /**
         * Validates non-null fields.
         *
         * @param descriptor redacted operation descriptor
         * @param beforeStatus pre-operation status snapshot
         * @param result settled operation result
         */
        public After {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            beforeStatus = Objects.requireNonNull(beforeStatus, "beforeStatus");
            result = Objects.requireNonNull(result, "result");
        }

        /**
         * Returns whether the settled operation succeeded ({@link ExternalAppOperationResult#succeeded()}).
         *
         * @return {@code true} when {@code result.succeeded()} is {@code true}
         */
        public boolean succeeded() {
            return result.succeeded();
        }
    }
}
