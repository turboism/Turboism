package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Outcome of a lifecycle or authorization mutation on {@link ExternalAppLinkService}.
 *
 * @param status typed outcome status
 * @param message human-readable diagnostic detail (never contains raw client tokens)
 * @param snapshot current service status snapshot after the operation, or unavailable snapshot
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppOperationResult(Status status, String message, ExternalAppLinkStatus snapshot) {

    /** Typed outcome categories for external-application link operations. */
    @CubismEditor(from = "5.1.00")
    public enum Status {
        /** Operation completed and verified. */
        OK,
        /** Start was requested while the WebSocket service is already running. */
        ALREADY_CONNECTED,
        /** Stop was requested while the WebSocket service is not running. */
        NOT_CONNECTED,
        /** External-application WebSocket integration is unavailable on this host (e.g. Cubism 5.0.x). */
        UNAVAILABLE,
        /** Operation is not supported on the active Cubism version (e.g. {@code resetAuth} on 5.1.00–5.1.01). */
        UNSUPPORTED_VERSION,
        /** Operation failed during execution or rollback. */
        FAILED,
        /** Operation was synchronously vetoed by a {@code BeforeVeto} subscriber before host execution. */
        CANCELLED
    }

    /**
     * Validates non-null {@code status} and normalizes {@code message} and {@code snapshot}.
     *
     * @param status outcome status
     * @param message diagnostic detail
     * @param snapshot post-operation status snapshot
     */
    public ExternalAppOperationResult {
        status = Objects.requireNonNull(status, "status");
        message = message == null ? "" : message;
        snapshot = snapshot == null ? ExternalAppLinkStatus.unavailable() : snapshot;
    }

    /**
     * Returns whether this operation completed with {@link Status#OK}.
     *
     * @return {@code true} when {@link #status()} is {@link Status#OK}
     */
    public boolean succeeded() {
        return status == Status.OK;
    }

    /**
     * Creates an {@link Status#UNAVAILABLE} result with the given message.
     *
     * @param message explanation of why the service is unavailable
     * @return unavailable operation result
     */
    public static ExternalAppOperationResult unavailable(final String message) {
        return new ExternalAppOperationResult(Status.UNAVAILABLE, message, ExternalAppLinkStatus.unavailable());
    }

    /**
     * Creates a {@link Status#CANCELLED} result carrying the veto reason and pre-operation snapshot.
     *
     * @param reason cancellation reason supplied by the vetoing subscriber
     * @param snapshot status snapshot captured before the vetoed operation
     * @return cancelled operation result
     */
    public static ExternalAppOperationResult cancelled(final String reason, final ExternalAppLinkStatus snapshot) {
        return new ExternalAppOperationResult(Status.CANCELLED, reason, snapshot);
    }
}
