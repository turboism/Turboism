package dev.turboism.sdk.ui.workspace;

import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of a workspace mutation, together with the workspace state observed afterwards.
 *
 * <p>Workspace operations do not throw to report host refusal: an unavailable host or an unknown
 * workspace is reported as an {@link Outcome} value with an optional machine-readable diagnostic
 * code. A present {@code diagnosticCode} is never blank.
 *
 * @param outcome        what the operation did, or why it did nothing
 * @param status         the workspace status observed after the operation
 * @param diagnosticCode stable machine-readable reason code, empty when there is nothing to report
 */
public record WorkspaceOperationResult(Outcome outcome, WorkspaceStatus status, Optional<String> diagnosticCode) {
    /**
     * Creates a new {@code WorkspaceOperationResult} instance.
     *
     * @param outcome the outcome
     * @param status the status
     * @param diagnosticCode the diagnostic code
     */
    public WorkspaceOperationResult {
        outcome = Objects.requireNonNull(outcome, "outcome");
        status = Objects.requireNonNull(status, "status");
        Objects.requireNonNull(diagnosticCode, "diagnosticCode");
        diagnosticCode = diagnosticCode.map(value -> {
            if (value.isBlank()) {
                throw new IllegalArgumentException("diagnosticCode must not be blank");
            }
            return value;
        });
    }

    /**
     * What a workspace operation actually achieved.
     */
    public enum Outcome {
        /** Changed option. */
        CHANGED,
        /** No change option. */
        NO_CHANGE,
        /** Unavailable option. */
        UNAVAILABLE,
        /** Not found option. */
        NOT_FOUND,
        /** Failed option. */
        FAILED,
        /** Operation was synchronously vetoed by a {@link WorkspaceLifecycleEvent.BeforeVeto} subscriber. */
        VETOED
    }
}
