package dev.turboism.plugin.acp.session;

import java.util.Objects;

/**
 * Immutable UI-facing projection of one ACP turn's native Cubism Undo checkpoint.
 *
 * @param id unique in-memory checkpoint identifier, or blank for read-only historical entries
 * @param stepCount number of native Undo entries created during the turn
 * @param labelsSummary concise comma-separated representative operation labels
 * @param status current lifecycle state of the checkpoint
 * @param invalidationReason reason the checkpoint cannot be invoked when {@link Status#INVALIDATED}
 * @param subsequentSteps number of newer Undo entries that will also be undone when
 *     {@link Status#SUBSEQUENT_EDITS}
 * @param busy whether an ACP turn or history navigation is currently in progress
 */
public record TurnCheckpointState(
        String id,
        int stepCount,
        String labelsSummary,
        Status status,
        InvalidationReason invalidationReason,
        int subsequentSteps,
        boolean busy) {

    /**
     * Validates and normalizes checkpoint state fields.
     *
     * @param id unique in-memory checkpoint identifier, or blank for read-only historical entries
     * @param stepCount number of native Undo entries created during the turn
     * @param labelsSummary concise comma-separated representative operation labels
     * @param status current lifecycle state of the checkpoint
     * @param invalidationReason reason the checkpoint cannot be invoked when {@link Status#INVALIDATED}
     * @param subsequentSteps number of newer Undo entries that will also be undone when
     *     {@link Status#SUBSEQUENT_EDITS}
     * @param busy whether an ACP turn or history navigation is currently in progress
     */
    public TurnCheckpointState {
        id = Objects.requireNonNullElse(id, "");
        if (stepCount <= 0) {
            throw new IllegalArgumentException("stepCount must be positive");
        }
        labelsSummary = Objects.requireNonNullElse(labelsSummary, "");
        status = Objects.requireNonNull(status, "status");
        invalidationReason = Objects.requireNonNull(invalidationReason, "invalidationReason");
        if (subsequentSteps < 0) {
            throw new IllegalArgumentException("subsequentSteps must not be negative");
        }
    }

    /**
     * Creates a read-only summary state restored from persisted conversation history.
     *
     * @param stepCount number of native Undo entries created during the turn
     * @param labelsSummary concise comma-separated representative operation labels
     * @return a historical read-only checkpoint state
     */
    public static TurnCheckpointState historical(final int stepCount, final String labelsSummary) {
        return new TurnCheckpointState(
                "",
                stepCount,
                Objects.requireNonNullElse(labelsSummary, ""),
                Status.HISTORICAL,
                InvalidationReason.NONE,
                0,
                false);
    }

    /**
     * Returns whether the user can currently invoke rollback or redo for this checkpoint.
     *
     * @return {@code true} if rollback or redo can currently be invoked
     */
    public boolean actionable() {
        return !busy
                && !id.isEmpty()
                && (status == Status.READY || status == Status.ROLLED_BACK || status == Status.SUBSEQUENT_EDITS);
    }

    /** Lifecycle state of a turn checkpoint relative to the active document's Undo cursor. */
    public enum Status {
        /** Turn changes are at the top of the Undo stack and can be rolled back directly. */
        READY,
        /** Turn changes have been rolled back to the baseline and can be redone. */
        ROLLED_BACK,
        /** Newer edits exist after this turn; rolling back requires user confirmation. */
        SUBSEQUENT_EDITS,
        /** Checkpoint can no longer be safely applied to the active host Undo stack. */
        INVALIDATED,
        /** Read-only summary restored from persisted conversation history without rollback controls. */
        HISTORICAL
    }

    /** Why an in-memory checkpoint became non-actionable. */
    public enum InvalidationReason {
        /** Not invalidated. */
        NONE,
        /** Host Undo history is currently unavailable. */
        UNAVAILABLE,
        /** Active document or native Undo manager binding changed. */
        DOCUMENT_CHANGED,
        /** Native Undo stack generation reset or changed. */
        HISTORY_CHANGED,
        /** Undo stack diverged or forked before this turn's recorded entries. */
        DIVERGED,
        /** Undo cursor moved before this turn's starting position. */
        CURSOR_BEFORE_TURN
    }
}
