package dev.turboism.plugin.mcp.transport;

import java.util.concurrent.CompletableFuture;

/** Minimal lifecycle contract implemented by domain job objects managed by {@link McpAsyncJobCoordinator}. */
public interface McpAsyncJobState {

    /**
     * Completion signal completed when the job reaches a terminal state, is dropped, or the domain closes.
     *
     * @return the result
     */
    CompletableFuture<Void> completed();

    /**
     * Returns {@code true} once the job has recorded a terminal completion timestamp.
     *
     * @return the result
     */
    boolean isCompleted();

    /**
     * Returns {@code true} if cancellation has been requested for this job.
     *
     * @return the result
     */
    boolean isCancelRequested();

    /** Marks cancellation as requested on this job. Caller holds the coordinator lock. */
    void requestCancel();
}
