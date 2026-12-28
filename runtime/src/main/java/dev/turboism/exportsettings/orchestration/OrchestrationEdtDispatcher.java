package dev.turboism.exportsettings.orchestration;

import java.util.concurrent.Callable;

/** EDT marshalling seam used by protected-export orchestration coordinators. */
public interface OrchestrationEdtDispatcher {

    /**
     * Runs {@code action} on the EDT and returns its result, blocking the caller.
     *
     * @param <T> return value type
     * @param action callable to execute on the EDT
     * @return result produced by {@code action}
     * @throws Exception if {@code action} or EDT dispatch fails
     */
    <T> T call(Callable<T> action) throws Exception;

    /**
     * Posts {@code task} to the EDT without blocking the caller.
     *
     * @param task runnable to enqueue on the EDT
     */
    void submit(Runnable task);
}
