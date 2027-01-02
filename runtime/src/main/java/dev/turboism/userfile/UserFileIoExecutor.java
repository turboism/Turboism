package dev.turboism.userfile;

import dev.turboism.core.runtime.work.BoundedIoLane;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.task.PluginCompletionFuture;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;

/** Runtime-owned blocking user-file I/O with plugin-executor completion delivery. */
final class UserFileIoExecutor implements AutoCloseable {

    private static final long CLOSE_TIMEOUT_SECONDS = 5L;
    private static final String THREAD_NAME_PREFIX = "turboism-user-file-";
    private static final String UNQUIESCED = "User-file I/O did not quiesce before scope close";
    private static final String INTERRUPTED = "Interrupted while waiting for user-file I/O quiescence";

    private final RuntimePluginTaskScheduler tasks;

    /** The single daemon worker this service owns; the lane runs it and shuts it down. */
    private final ThreadPoolExecutor executor;

    private final BoundedIoLane lane;

    UserFileIoExecutor(final String pluginId, final RuntimePluginTaskScheduler tasks) {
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
     * @param action the blocking user-file work; it runs on the lane worker
     * @param canceled the value an interrupted operation and a close-cancelled operation report
     * @param unavailable the value a submission the closed scope refuses reports
     * @param failed the value a failed operation reports, so the plugin never sees the host path
     * @return the plugin-facing completion of {@code action}
     */
    <T> CompletionStage<T> submit(
            final Supplier<T> action,
            final Supplier<T> canceled,
            final Supplier<T> unavailable,
            final Supplier<T> failed) {
        final PluginCompletionFuture<T> completion = future();
        lane.submit(action, canceled, unavailable, completion::settle, failure -> completion.settle(failed.get()));
        return completion.stage();
    }

    <T> CompletionStage<T> immediate(final T value) {
        final PluginCompletionFuture<T> completion = future();
        dispatch(() -> completion.settle(value));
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
