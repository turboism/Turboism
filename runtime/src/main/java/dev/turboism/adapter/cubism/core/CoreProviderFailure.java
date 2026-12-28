package dev.turboism.adapter.cubism.core;

import dev.turboism.internal.Requirements;
import java.util.Objects;

/**
 * Sanitized, fail-closed reason for Core provider admission or probing failure.
 *
 * @param code the code
 * @param message the message
 */
public record CoreProviderFailure(Code code, String message) {

    /**
     * Creates a new {@code CoreProviderFailure} instance.
     *
     * @param code the code
     * @param message the message
     */
    public CoreProviderFailure {
        code = Objects.requireNonNull(code, "code");
        message = Requirements.text(message, "message");
    }

    /** The fail-closed failure category surfaced to callers of the Core provider seam. */
    public enum Code {
        /** Adapter unavailable. */
        ADAPTER_UNAVAILABLE,
        /** Evidence rejected. */
        EVIDENCE_REJECTED,
        /** Resolution failed. */
        RESOLUTION_FAILED,
        /** Invocation failed. */
        INVOCATION_FAILED,
        /** Invalid version. */
        INVALID_VERSION,
        /** Version mismatch. */
        VERSION_MISMATCH,
        /** Lease closed. */
        LEASE_CLOSED,
        /** Stale generation. */
        STALE_GENERATION,
        /** Invalid structure. */
        INVALID_STRUCTURE
    }
}
