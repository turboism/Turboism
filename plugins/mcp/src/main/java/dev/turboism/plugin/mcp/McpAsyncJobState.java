package dev.turboism.plugin.mcp;

import java.util.concurrent.CompletableFuture;

/** Minimal lifecycle contract implemented by domain job objects managed by {@link McpAsyncJobCoordinator}. */
interface McpAsyncJobState {

    /** Completion signal completed when the job reaches a terminal state, is dropped, or the domain closes. */
    CompletableFuture<Void> completed();

    /** Returns {@code true} once the job has recorded a terminal completion timestamp. */
    boolean isCompleted();

    /** Returns {@code true} if cancellation has been requested for this job. */
    boolean isCancelRequested();

    /** Marks cancellation as requested on this job. Caller holds the coordinator lock. */
    void requestCancel();
}
