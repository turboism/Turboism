package dev.turboism.kernel.lifecycle;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The single bounded lane every plugin lifecycle body runs on.
 *
 * <p>A fixed worker pool with a bounded queue executes one plugin's construct/init/enable (or
 * disable/shutdown/unload) sequence per task. The caller awaits each task with a deadline; on
 * timeout the task is interrupted and fenced rather than joined forever, and {@code workerDone}
 * — not the cancelled Future — records when the worker thread actually exits. Saturation and
 * shutdown reject admissions explicitly; lifecycle work never falls back to the caller thread.</p>
 */
public final class PluginLifecycleLane {

    private final ThreadPoolExecutor executor;
    private final AtomicBoolean accepting = new AtomicBoolean(true);

    /**
     * Creates a bounded lifecycle lane.
     *
     * @param policy lifecycle bounds
     */
    public PluginLifecycleLane(final LifecycleBounds policy) {
        Objects.requireNonNull(policy, "policy");
        executor = RuntimeThreads.fixedLane(
                policy.workerCount(),
                policy.queueCapacity(),
                RuntimeThreads.daemonThreads(
                        "turboism-plugin-lifecycle", RuntimeThreads.contextClassLoader(PluginLifecycleLane.class)));
    }

    /**
     * Admits one lifecycle task.
     *
     * @param <T> task result type
     * @param pluginId plugin identifier
     * @param phase lifecycle phase label
     * @param work lifecycle callable
     * @return the invocation handle; {@link Invocation#rejected} is set when the lane stopped
     *     accepting work or the bounded queue is full — the task never runs in that case
     */
    public <T> Invocation<T> submit(final String pluginId, final String phase, final Callable<T> work) {
        final Invocation<T> invocation = new Invocation<>(pluginId, phase);
        if (!accepting.get()) {
            invocation.rejected = true;
            invocation.workerDone.complete(null);
            return invocation;
        }
        return dispatch(invocation, work);
    }

    /**
     * Admits one task on behalf of the retention watcher. Retained cleanup keeps a bounded claim
     * on the lane after public admission stops — its generations are already tracked and still
     * hold plugin resources — so this bypasses the admission flag but not the bounded queue.
     *
     * @param <T> task result type
     * @param pluginId plugin identifier
     * @param phase lifecycle phase label
     * @param work retained cleanup callable
     * @return invocation handle
     */
    public <T> Invocation<T> submitRetained(final String pluginId, final String phase, final Callable<T> work) {
        return dispatch(new Invocation<>(pluginId, phase), work);
    }

    private <T> Invocation<T> dispatch(final Invocation<T> invocation, final Callable<T> work) {
        try {
            final LaneTask task = new LaneTask(() -> {
                if (!invocation.state.compareAndSet(Invocation.PENDING, Invocation.RUNNING)) {
                    // Cancellation won the handshake before this worker entered the body: plugin
                    // work must not start, but workerDone is still owed to retention waiters.
                    invocation.workerDone.complete(null);
                    return null;
                }
                try {
                    invocation.result.complete(work.call());
                } catch (Throwable failure) {
                    // @containment-exempt: settles result before rethrowing fatal JVM conditions
                    invocation.result.completeExceptionally(failure);
                    FatalErrors.rethrowIfFatal(failure);
                } finally {
                    invocation.workerDone.complete(null);
                }
                return null;
            });
            invocation.raw = task;
            executor.execute(task);
        } catch (RejectedExecutionException rejected) {
            invocation.rejected = true;
            invocation.workerDone.complete(null);
        }
        return invocation;
    }

    /**
     * Waits for one invocation up to {@code timeout} and resolves the success/timeout race
     * against {@code lease} when given.
     *
     * <p>On timeout the lease is fenced first; if the commit section already won, the outcome is
     * reported as success instead. The worker is then interrupted — advisory only — and the
     * caller must consult {@link Invocation#workerDone} before reclaiming resources.</p>
     *
     * @param <T> task result type
     * @param invocation submitted lifecycle invocation
     * @param timeout maximum wait duration
     * @param lease optional lifecycle lease to fence on timeout
     * @return terminal await result
     */
    public <T> AwaitResult<T> await(
            final Invocation<T> invocation, final Duration timeout, final PluginLifecycleLease lease) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(timeout, "timeout");
        if (invocation.rejected) {
            return AwaitResult.rejected();
        }
        try {
            return AwaitResult.succeeded(invocation.result.get(timeout.toNanos(), TimeUnit.NANOSECONDS));
        } catch (TimeoutException timeoutExpired) {
            if (lease != null && !lease.expire()) {
                // expire() loses only when the commit section already won (COMMITTED); an
                // already-EXPIRED lease — fenced by an earlier timeout on the same generation —
                // still means this invocation timed out.
                if (lease.isCommitted()) {
                    return committedBeforeTimeout(invocation);
                }
            }
            interrupt(invocation);
            return AwaitResult.timedOut();
        } catch (ExecutionException failure) {
            return AwaitResult.failed(failure.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (lease != null) {
                lease.expire();
            }
            interrupt(invocation);
            return AwaitResult.timedOut();
        }
    }

    /** Stops admitting new work. Running and queued tasks are unaffected. */
    public void stopAdmission() {
        accepting.set(false);
    }

    /** Shuts the worker pool down; running tasks are interrupted. */
    public void shutdown() {
        accepting.set(false);
        executor.shutdownNow();
    }

    private void interrupt(final Invocation<?> invocation) {
        final Future<?> raw = invocation.raw;
        if (raw == null) {
            return;
        }
        raw.cancel(true);
        // Only cancellation that wins the PENDING handshake may settle workerDone here: a
        // wrapper that already entered RUNNING completes it in its own finally block, and a
        // cancelled wrapper completes it without running plugin work.
        if (invocation.state.compareAndSet(Invocation.PENDING, Invocation.CANCELLED)) {
            invocation.workerDone.complete(null);
        }
    }

    private <T> AwaitResult<T> committedBeforeTimeout(final Invocation<T> invocation) {
        try {
            return AwaitResult.succeeded(invocation.result.get(5, TimeUnit.SECONDS));
        } catch (ExecutionException failure) {
            return AwaitResult.failed(failure.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return AwaitResult.timedOut();
        } catch (TimeoutException impossible) {
            return AwaitResult.failed(new IllegalStateException("Committed lifecycle task did not publish its result"));
        }
    }

    /** Keeps fatal errors visible to the worker's uncaught exception handler after the caller times out. */
    private static final class LaneTask extends FutureTask<Void> {
        private LaneTask(final Callable<Void> body) {
            super(body);
        }

        @Override
        protected void setException(final Throwable failure) {
            super.setException(failure);
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Terminal verdict for awaiting a lifecycle lane invocation. */
    public enum Outcome {
        /** Task completed normally within its deadline. */
        SUCCEEDED,
        /** Task threw an exception. */
        FAILED,
        /** Task did not finish before its deadline and was fenced. */
        TIMED_OUT,
        /** Task was refused because the lane stopped admitting or its queue was full. */
        REJECTED
    }

    /**
     * Result of awaiting a {@link PluginLifecycleLane} invocation.
     *
     * @param <T> task result type
     */
    public static final class AwaitResult<T> {
        /** Terminal outcome classification. */
        public final Outcome outcome;
        /** Return value when {@link #outcome} is {@link Outcome#SUCCEEDED}, otherwise {@code null}. */
        public final T value;
        /** Failure cause when {@link #outcome} is {@link Outcome#FAILED}, otherwise {@code null}. */
        public final Throwable failure;

        private AwaitResult(final Outcome outcome, final T value, final Throwable failure) {
            this.outcome = outcome;
            this.value = value;
            this.failure = failure;
        }

        /**
         * Creates a succeeded result carrying {@code value}.
         *
         * @param <T> result type
         * @param value task return value
         * @return succeeded await result
         */
        public static <T> AwaitResult<T> succeeded(final T value) {
            return new AwaitResult<>(Outcome.SUCCEEDED, value, null);
        }

        /**
         * Propagates fatal errors without transferring worker interruption to the caller.
         *
         * @param <T> result type
         * @param failure exception thrown by the task
         * @return failed await result
         */
        public static <T> AwaitResult<T> failed(final Throwable failure) {
            if (FatalErrors.isFatal(failure)) {
                FatalErrors.rethrowIfFatal(failure);
            }
            return new AwaitResult<>(Outcome.FAILED, null, failure);
        }

        /**
         * Creates a timed-out result.
         *
         * @param <T> result type
         * @return timed-out await result
         */
        public static <T> AwaitResult<T> timedOut() {
            return new AwaitResult<>(Outcome.TIMED_OUT, null, null);
        }

        /**
         * Creates a rejected result.
         *
         * @param <T> result type
         * @return rejected await result
         */
        public static <T> AwaitResult<T> rejected() {
            return new AwaitResult<>(Outcome.REJECTED, null, null);
        }
    }

    /**
     * One admitted (or refused) lifecycle task.
     *
     * <p>{@code result} completes when the task body returns or throws — possibly long after the
     * caller stopped waiting. {@code workerDone} completes only when the worker thread exits the
     * task body, which is the quiescence signal retention waits for; a cancelled future is not
     * evidence the code stopped. {@code workerDone} completes immediately for rejected tasks.</p>
     *
     * @param <T> task result type
     */
    public static final class Invocation<T> {
        static final int PENDING = 0;
        static final int RUNNING = 1;
        static final int CANCELLED = 2;

        final String pluginId;
        final String phase;
        /** Future completed with the task's return value or thrown exception. */
        public final CompletableFuture<T> result = new CompletableFuture<>();
        /** Future completed once the worker thread has exited the task body. */
        public final CompletableFuture<Void> workerDone = new CompletableFuture<>();
        /** PENDING → RUNNING is claimed by the wrapper; PENDING → CANCELLED by the canceller. */
        final AtomicInteger state = new AtomicInteger(PENDING);

        volatile Future<?> raw;
        /** {@code true} when the lane refused to admit this invocation. */
        public volatile boolean rejected;

        private Invocation(final String pluginId, final String phase) {
            this.pluginId = pluginId;
            this.phase = phase;
        }
    }
}
