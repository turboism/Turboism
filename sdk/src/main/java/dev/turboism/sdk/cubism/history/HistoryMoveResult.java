package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Result of attempting to move the active document's native history cursor.
 *
 * @param outcome the outcome
 * @param snapshot the snapshot
 * @param diagnosticId the diagnostic ID
 */
@CubismEditor
public record HistoryMoveResult(Outcome outcome, HistorySnapshot snapshot, Optional<String> diagnosticId) {

    /**
     * Creates a new {@code HistoryMoveResult} instance.
     *
     * @param outcome the outcome
     * @param snapshot the snapshot
     * @param diagnosticId the diagnostic ID
     */
    public HistoryMoveResult {
        outcome = Objects.requireNonNull(outcome, "outcome");
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
        diagnosticId = Objects.requireNonNull(diagnosticId, "diagnosticId")
                .map(String::strip)
                .filter(value -> !value.isEmpty());
    }

    /**
     * What happened to a history-cursor move attempt. {@code MOVED} means the cursor
     * read back at the requested position. {@code PARTIAL_MOVE} means the move threw
     * or read back at a different position, so the cursor may have changed;
     * {@code FAILED_UNKNOWN_POSITION} means the resulting position could not be
     * determined — whether or not the move threw — and the returned snapshot may
     * itself report {@code UNAVAILABLE}.
     */
    @CubismEditor
    public enum Outcome {
        /** Moved option. */
        MOVED,
        /** No change option. */
        NO_CHANGE,
        /** Rejected stale option. */
        REJECTED_STALE,
        /** Invalid position option. */
        INVALID_POSITION,
        /** Partial move option. */
        PARTIAL_MOVE,
        /** Unavailable option. */
        UNAVAILABLE,
        /** Failed unknown position option. */
        FAILED_UNKNOWN_POSITION
    }
}
