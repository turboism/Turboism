package dev.turboism.config;

import dev.turboism.core.runtime.work.BoundedIoLane;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.task.PluginCompletionFuture;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;

/** Runtime-owned typed-config I/O lane with plugin-executor completion. */
final class TypedConfigIoExecutor implements AutoCloseable {

    private static final long CLOSE_TIMEOUT_SECONDS = 5L;
    private static final String THREAD_NAME_PREFIX = "turboism-config-";
    private static final String UNQUIESCED = "Typed config I/O did not quiesce before scope close";
    private static final String INTERRUPTED = "Interrupted while waiting for typed config I/O quiescence";

    /** A config parse can name host paths, so a failed operation publishes this text instead. */
    private static final String SANITIZED_FAILURE = "Typed config operation failed safely.";

    private final RuntimePluginTaskScheduler tasks;

    /** The single daemon worker this service owns; the lane runs it and shuts it down. */
    private final ThreadPoolExecutor executor;

    private final BoundedIoLane lane;

    TypedConfigIoExecutor(final String pluginId, final RuntimePluginTaskScheduler tasks) {
        this.tasks = Objects.requireNonNull(tasks, "tasks");
        this.executor = RuntimeThreads.serialLane(
                BoundedIoLane.QUEUED_OPERATION_BOUND,
                RuntimeThreads.daemonThreads(THREAD_NAME_PREFIX + Requirements.text(pluginId, "pluginId")));
        this.lane = new BoundedIoLane(
                executor,
                this::dispatch,
                () -> new IllegalStateException(UNQUIESCED),
                cause -> new IllegalStateException(INTERRUPTED, cause),
                CLOSE_TIMEOUT_SECONDS);
    }

    /**
     * @param action the typed-config work; it runs on the lane worker
     * @param unavailable the value a submission the closed scope refuses, or an interrupted operation,
     *     reports
     * @return the plugin-facing completion of {@code action}
     */
    <T> CompletionStage<T> submit(final Supplier<T> action, final Supplier<T> unavailable) {
        final PluginCompletionFuture<T> completion = future();
        lane.submit(
                action,
                unavailable,
                unavailable,
                completion::settle,
                failure -> completion.settleExceptionally(new IllegalStateException(SANITIZED_FAILURE)));
        return completion.stage();
    }

    <T> CompletionStage<T> immediate(final T value) {
        final PluginCompletionFuture<T> completion = future();
        dispatch(() -> completion.settle(value));
        return completion.stage();
    }

    <T> CompletionStage<T> failed(final Throwable failure) {
        final PluginCompletionFuture<T> completion = future();
        dispatch(() -> completion.settleExceptionally(failure));
        return completion.stage();
    }

    @Override
    public void close() {
        lane.close();
    }

    private <T> PluginCompletionFuture<T> future() {
        return new PluginCompletionFuture<>(this::dispatch);
    }

    private void dispatch(final Runnable continuation) {
        tasks.dispatchContinuation(continuation);
    }
}
