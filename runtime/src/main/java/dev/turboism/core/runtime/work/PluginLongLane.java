package dev.turboism.core.runtime.work;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Bounded long-running work lane for one plugin generation, kept separate from
 * {@link PluginWorkExecutor}: no wall-clock time limiter, no circuit breaker, and worker
 * threads are never interrupted — a long task that ignores cancellation is left running on its
 * daemon thread for the lifecycle layer (quiescence timeout and retention) to expose.
 *
 * <p>Cancellation is cooperative. A submission carries the caller-owned
 * {@link RuntimeCancellationToken}: while the item still waits in the bounded queue, cancelling
 * the token dequeues it and settles it {@link PluginWorkStatus#CANCELED}; once running, only the
 * flag is set and the plugin code is expected to observe it. {@link #shutdown()} requests
 * cancellation on every tracked submission, settles the queued ones, and waits a bounded time
 * for running work — it never calls {@code shutdownNow} on the plugin worker pool.
 *
 * <p>A task still running past the configured threshold is reported through
 * {@link RuntimeDiagnostics} once as {@code LONG_TASK_RUNNING} at the threshold, and once as
 * {@code LONG_TASK_FINISHED} with its final elapsed duration when it completes, fails, or ends
 * after cancellation.</p>
 */
public final class PluginLongLane {

    private static final String DIAGNOSTIC_COMPONENT = "turboism.plugin.long-lane";
    private static final String THREAD_NAME_PREFIX = "turboism-plugin-work-";
    private static final String LONG_THREAD_SUFFIX = "-long";
    private static final String MONITOR_THREAD_SUFFIX = "-long-monitor";

    private final Duration shutdownTimeout;
    private final String pluginId;
    private final Consumer<PluginWorkBudgetEvent> diagnosticSink;
    private final ThreadPoolExecutor worker;
    private final ScheduledExecutorService monitor;
    private final Duration longRunningThreshold;
    private final Set<LongWorkItem> active = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean(false);

    PluginLongLane(
            String pluginId,
            int concurrency,
            int queueCapacity,
            Duration longRunningThreshold,
            Duration reportInterval,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            Duration shutdownTimeout) {
        this(
                pluginId,
                concurrency,
                queueCapacity,
                longRunningThreshold,
                reportInterval,
                diagnosticSink,
                shutdownTimeout,
                createMonitor(pluginId));
    }

    /**
     * Creates a long-task lane that owns and shuts down the supplied diagnostic timer.
     *
     * @param pluginId the plugin id
     * @param concurrency the concurrency
     * @param queueCapacity the queue capacity
     * @param longRunningThreshold the long running threshold
     * @param reportInterval the report interval
     * @param diagnosticSink the diagnostic sink
     * @param shutdownTimeout the shutdown timeout
     * @param monitor the monitor
     */
    public PluginLongLane(
            String pluginId,
            int concurrency,
            int queueCapacity,
            Duration longRunningThreshold,
            Duration reportInterval,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            Duration shutdownTimeout,
            ScheduledExecutorService monitor) {
        this.monitor = Objects.requireNonNull(monitor, "monitor");
        this.shutdownTimeout = Objects.requireNonNull(shutdownTimeout, "shutdownTimeout");
        if (shutdownTimeout.isNegative() || shutdownTimeout.isZero()) {
            throw new IllegalArgumentException("shutdownTimeout must be positive");
        }
        this.pluginId = Requirements.text(pluginId, "pluginId");
        if (concurrency < 1) {
            throw new IllegalArgumentException("concurrency must be positive");
        }
        this.longRunningThreshold = Objects.requireNonNull(longRunningThreshold, "longRunningThreshold");
        Objects.requireNonNull(reportInterval, "reportInterval");
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.worker = RuntimeThreads.fixedLane(
                concurrency,
                queueCapacity,
                RuntimeThreads.daemonThreads(THREAD_NAME_PREFIX + this.pluginId + LONG_THREAD_SUFFIX));
    }

    private static ScheduledExecutorService createMonitor(String pluginId) {
        return RuntimeThreads.serialTimer(
                RuntimeThreads.daemonThreads(THREAD_NAME_PREFIX + pluginId + MONITOR_THREAD_SUFFIX));
    }

    /**
     * Admits one unit of long-running work. Never throws for a lane outcome: a full queue or a
     * closed lane comes back as a non-accepted {@link PluginWorkSubmission}; a token that is
     * already cancelled is admitted and immediately settled {@link PluginWorkStatus#CANCELED}.
     *
     * @param task the task being run, used to attribute diagnostics
     * @param token cancellation token bound to this work; cancelling it dequeues a still-queued
     *     item or flags a running one
     * @param work the body to run on a lane worker thread
     * @return the admission decision plus a stage completing with the work's terminal result
     */
    public PluginWorkSubmission submit(PluginTask task, RuntimeCancellationToken token, Runnable work) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(work, "work");
        if (closed.get()) {
            return rejected(PluginWorkStatus.RUNTIME_UNAVAILABLE, "RUNTIME_UNAVAILABLE");
        }
        final LongWorkItem item = new LongWorkItem(task, token, work);
        token.onCancel(item::settleQueuedCancellation);
        if (item.settled.get()) {
            return accepted(item);
        }
        active.add(item);
        try {
            worker.execute(item);
        } catch (RejectedExecutionException exception) {
            active.remove(item);
            if (item.settled.get()) {
                return accepted(item);
            }
            if (closed.get()) {
                return rejected(PluginWorkStatus.RUNTIME_UNAVAILABLE, "RUNTIME_UNAVAILABLE");
            }
            emit(
                    task,
                    PluginWorkBudgetEvent.Phase.REJECTED,
                    PluginWorkBudgetEvent.Decision.REJECTED,
                    PluginWorkBudgetEvent.Severity.WARNING);
            return rejected(PluginWorkStatus.REJECTED_BACKPRESSURE, "BACKPRESSURE");
        }
        return accepted(item);
    }

    /**
     * Requests cooperative cancellation on every tracked submission — queued items settle
     * {@link PluginWorkStatus#CANCELED}, running ones get their token flag set — then stops
     * admitting and waits up to five seconds for running work to finish. Plugin worker threads
     * are never interrupted: a task still running after the wait leaves the lane unterminated
     * for the lifecycle layer to retain and report. Idempotent.
     */
    public void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (LongWorkItem item : active) {
            item.token.cancel();
        }
        worker.shutdown();
        try {
            worker.awaitTermination(shutdownTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        monitor.shutdownNow();
    }

    boolean isTerminated() {
        return worker.isTerminated();
    }

    /**
     * Aborts the lane without waiting for running work.
     *
     * <p>Used only for a generation that already failed: cancellation flags are still set so
     * cooperative work stops at its next checkpoint, but the caller is not made to wait for
     * it. The worker threads are daemon threads and exit once their current body returns.</p>
     */
    void discard() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (LongWorkItem item : active) {
            item.token.cancel();
        }
        worker.shutdownNow();
        monitor.shutdownNow();
    }

    private void emit(
            PluginTask task,
            PluginWorkBudgetEvent.Phase phase,
            PluginWorkBudgetEvent.Decision decision,
            PluginWorkBudgetEvent.Severity severity) {
        diagnosticSink.accept(new PluginWorkBudgetEvent(pluginId, task.taskType(), phase, decision, severity));
    }

    private static PluginWorkSubmission accepted(LongWorkItem item) {
        return new PluginWorkSubmission(true, PluginWorkStatus.SUCCEEDED, item.completion);
    }

    private static PluginWorkSubmission rejected(PluginWorkStatus status, String failureCode) {
        PluginWorkResult result = new PluginWorkResult(status, failureCode);
        return new PluginWorkSubmission(false, status, CompletableFuture.completedFuture(result));
    }

    private final class LongWorkItem implements Runnable {

        private final PluginTask task;
        private final RuntimeCancellationToken token;
        private final Runnable work;
        private final CompletableFuture<PluginWorkResult> completion = new CompletableFuture<>();
        private final AtomicBoolean settled = new AtomicBoolean(false);
        private final AtomicBoolean longRunningReported = new AtomicBoolean(false);
        private volatile long startedNanos;

        private LongWorkItem(PluginTask task, RuntimeCancellationToken token, Runnable work) {
            this.task = task;
            this.token = token;
            this.work = work;
        }

        @Override
        public void run() {
            if (!settled.compareAndSet(false, true)) {
                active.remove(this);
                return;
            }
            startedNanos = System.nanoTime();
            final Runnable thresholdWarning = this::reportLongRunning;
            ScheduledFuture<?> report = null;
            try {
                report = monitor.schedule(thresholdWarning, longRunningThreshold.toMillis(), TimeUnit.MILLISECONDS);
            } catch (RuntimeException ignored) {
                // A shut-down monitor loses only the slow-work diagnostic, never the work itself.
            }
            String outcome = "SUCCEEDED";
            try {
                work.run();
                if (token.isCancellationRequested()) {
                    outcome = "CANCELED";
                }
                completion.complete(PluginWorkResult.succeeded());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                outcome = "FAILED";
                emit(
                        task,
                        PluginWorkBudgetEvent.Phase.FAILED,
                        PluginWorkBudgetEvent.Decision.LIGHTWEIGHT,
                        PluginWorkBudgetEvent.Severity.ERROR);
                completion.complete(new PluginWorkResult(PluginWorkStatus.FAILED, "PLUGIN_WORK_FAILED"));
            } finally {
                if (report != null) {
                    report.cancel(false);
                }
                if (longRunningReported.get()) {
                    reportLongFinished(outcome);
                }
                active.remove(this);
            }
        }

        /**
         * Settles this item when its token is cancelled while it still waits in the queue.
         * A running item has already claimed {@code settled}, so cancellation only leaves the
         * token flag set for the plugin code to observe.
         */
        private void settleQueuedCancellation() {
            if (settled.compareAndSet(false, true)) {
                worker.remove(this);
                active.remove(this);
                completion.complete(new PluginWorkResult(PluginWorkStatus.CANCELED, "TASK_CANCELED"));
            }
        }

        private void reportLongRunning() {
            longRunningReported.set(true);
            final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_COMPONENT,
                    "LONG_TASK_RUNNING plugin=" + pluginId
                            + " task=" + task.taskType()
                            + " elapsedMillis=" + elapsedMillis);
        }

        private void reportLongFinished(final String outcome) {
            final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_COMPONENT,
                    "LONG_TASK_FINISHED plugin=" + pluginId
                            + " task=" + task.taskType()
                            + " outcome=" + outcome
                            + " elapsedMillis=" + elapsedMillis);
        }
    }
}
