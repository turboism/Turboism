package dev.turboism.plugin.deformerbatchrename.ui;

import java.util.Objects;

/**
 * Structured commit result returned to the batch-rename workbench dialog so it can stay open on
 * failure or stale-snapshot detection.
 *
 * @param status outcome status
 * @param detail optional human-readable failure detail
 */
public record RenameApplyResult(Status status, String detail) {

    /** Structured outcome status of a batch-rename commit attempt. */
    public enum Status {
        /** Commit succeeded (or required no changes). */
        COMMITTED,
        /** Model state drifted since the preview snapshot was captured. */
        STALE,
        /** No active model is currently open in the editor. */
        NO_MODEL,
        /** Commit failed with an execution or transaction error. */
        FAILED
    }

    /**
     * Validates the status and normalizes null detail strings.
     *
     * @param status outcome status
     * @param detail optional failure detail
     */
    public RenameApplyResult {
        Objects.requireNonNull(status, "status");
        detail = detail == null ? "" : detail;
    }

    /**
     * Creates a committed result.
     *
     * @return committed apply result
     */
    public static RenameApplyResult committed() {
        return new RenameApplyResult(Status.COMMITTED, "");
    }

    /**
     * Creates a stale-snapshot result.
     *
     * @return stale apply result
     */
    public static RenameApplyResult stale() {
        return new RenameApplyResult(Status.STALE, "");
    }

    /**
     * Creates a no-active-model result.
     *
     * @return no-model apply result
     */
    public static RenameApplyResult noModel() {
        return new RenameApplyResult(Status.NO_MODEL, "");
    }

    /**
     * Creates a failed result with optional detail text.
     *
     * @param detail failure detail message
     * @return failed apply result
     */
    public static RenameApplyResult failed(final String detail) {
        return new RenameApplyResult(Status.FAILED, detail);
    }

    /**
     * Returns whether this result represents a committed batch.
     *
     * @return {@code true} when {@link #status()} is {@link Status#COMMITTED}
     */
    public boolean isCommitted() {
        return status == Status.COMMITTED;
    }
}
