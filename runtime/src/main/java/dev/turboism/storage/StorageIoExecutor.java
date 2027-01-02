package dev.turboism.storage;

import dev.turboism.core.runtime.work.BoundedIoLane;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.task.PluginCompletionFuture;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;

/** Runtime-owned blocking-I/O executor with plugin-executor completion dispatch. */
final class StorageIoExecutor implements AutoCloseable {

    private static final long CLOSE_TIMEOUT_SECONDS = 5L;
    private static final String THREAD_NAME_PREFIX = "turboism-storage-";
    private static final String UNQUIESCED = "Plugin storage I/O did not quiesce before scope close";
    private static final String INTERRUPTED = "Interrupted while waiting for plugin storage I/O quiescence";

    /** A storage failure can name host paths, so a failed operation publishes this text instead. */
    private static final String SANITIZED_FAILURE = "Plugin storage operation failed safely.";

    private final RuntimePluginTaskScheduler taskScheduler;

    /** The single daemon worker this service owns; the lane runs it and shuts it down. */
    private final ThreadPoolExecutor executor;

    private final BoundedIoLane lane;

    StorageIoExecutor(
            final String pluginId,
            final RuntimePluginTaskScheduler taskScheduler,
            final DisposableScope disposableScope) {
        this.taskScheduler = Objects.requireNonNull(taskScheduler, "taskScheduler");
        this.executor = RuntimeThreads.serialLane(
                BoundedIoLane.QUEUED_OPERATION_BOUND,
                RuntimeThreads.daemonThreads(THREAD_NAME_PREFIX + Requirements.text(pluginId, "pluginId")));
        this.lane = new BoundedIoLane(
                executor,
                this::dispatch,
                () -> new IllegalStateException(UNQUIESCED),
                cause -> new IllegalStateException(INTERRUPTED, cause),
                CLOSE_TIMEOUT_SECONDS);
        try {
            Objects.requireNonNull(disposableScope, "disposableScope").register(this);
        } catch (final RuntimeException exception) {
            executor.shutdownNow();
            throw exception;
        }
    }

    /**
     * @param action the blocking storage work; it runs on the lane worker
     * @param canceled the value an interrupted operation and a close-cancelled operation report
     * @param unavailable the value a submission the closed scope refuses reports
     * @return the plugin-facing completion of {@code action}
     */
    <T> CompletionStage<T> submit(final Supplier<T> action, final Supplier<T> canceled, final Supplier<T> unavailable) {
        final PluginCompletionFuture<T> completion = completionFuture();
        lane.submit(
                action,
                canceled,
                unavailable,
                completion::settle,
                failure -> completion.settleExceptionally(new IllegalStateException(SANITIZED_FAILURE)));
        return completion.stage();
    }

    <T> CompletionStage<T> immediate(final T value) {
        final PluginCompletionFuture<T> completion = completionFuture();
        dispatch(() -> completion.settle(value));
        return completion.stage();
    }

    @Override
    public void close() {
        lane.close();
    }

    private <T> PluginCompletionFuture<T> completionFuture() {
        return new PluginCompletionFuture<>(this::dispatch);
    }

    private void dispatch(final Runnable continuation) {
        taskScheduler.dispatchContinuation(continuation);
    }
}
