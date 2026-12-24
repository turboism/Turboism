package dev.turboism.sdk.appearance;

import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of an {@link AppearanceService#apply} call.
 *
 * <p>When {@code apply} returns a result, business failures are reported through it:
 * {@code REJECTED} means the request was refused (for example on a stale
 * {@code expectedRevision}), {@code UNAVAILABLE} means the host exposes no appearance control,
 * {@code FAILED_RESTORED} means the apply failed but the previous appearance was put back, and
 * {@code FAILED_RESTORE} means even that rollback failed. This type does not cover synchronous
 * validation failures — permission denial or a {@code null} argument may be thrown by the service
 * before a stage is returned. The compact constructor rejects {@code null} components and a blank
 * diagnostic id.
 *
 * @param outcome what happened to the request
 * @param status the appearance state observed after the attempt
 * @param diagnosticId host diagnostic reference for a non-clean outcome, never blank when present
 */
public record AppearanceApplyResult(Outcome outcome, AppearanceStatus status, Optional<String> diagnosticId) {
    /**
     * Creates a new {@code AppearanceApplyResult} instance.
     *
     * @param outcome the outcome
     * @param status the status
     * @param diagnosticId the diagnostic ID
     */
    public AppearanceApplyResult {
        outcome = Objects.requireNonNull(outcome, "outcome");
        status = Objects.requireNonNull(status, "status");
        diagnosticId = Objects.requireNonNull(diagnosticId, "diagnosticId").map(value -> {
            if (value.isBlank()) {
                throw new IllegalArgumentException("diagnosticId must not be blank");
            }
            return value;
        });
    }

    /** What happened to an apply request; the business outcome of a completed attempt. */
    public enum Outcome {
        /** Applied option. */
        APPLIED,
        /** No change option. */
        NO_CHANGE,
        /** Rejected option. */
        REJECTED,
        /** Unavailable option. */
        UNAVAILABLE,
        /** Failed restored option. */
        FAILED_RESTORED,
        /** Failed restore option. */
        FAILED_RESTORE
    }
}
