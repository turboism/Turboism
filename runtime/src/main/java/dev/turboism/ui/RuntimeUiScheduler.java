package dev.turboism.ui;

import dev.turboism.core.runtime.CancellationContext;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.RuntimeTimerHandle;
import dev.turboism.core.runtime.RuntimeTimerSubmission;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.HostReadEpoch;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Per-plugin {@link UiScheduler} that funnels UI work through the runtime scheduler.
 *
 * <p>Work is never run inline on the caller's thread: it is dispatched as a plugin task attributed to
 * this scheduler's plugin id, so it is subject to the runtime's ordering and accounting. Delays are
 * timed on the shared {@link RuntimeScheduler} deadline timer, and a negative delay is treated as
 * zero.
 *
 * <p>Every schedule returns a {@link Registration} that cancels the pending work; cancelling after the
 * work has started does not interrupt it. {@link #close()} cancels all pending delayed handles
 * immediately, so already-delayed work that has not yet been dispatched never runs — it does not
 * cancel work already handed to the runtime scheduler.
 */
public final class RuntimeUiScheduler implements UiScheduler, AutoCloseable {

    private static final String UI_TASK_TYPE = "ui.schedule";
    private static final String DEFAULT_CAPABILITY = "none";
    static final long SLOW_AWAIT_WARN_MILLIS = 60_000;

    private final RuntimeScheduler scheduler;
    private final String pluginId;
    private final long slowAwaitWarnMillis;
    private final Set<RuntimeTimerHandle> pendingDelayed = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates a new {@code RuntimeUiScheduler} instance.
     *
     * @param scheduler the scheduler
     * @param pluginId the plugin id
     */
    public RuntimeUiScheduler(RuntimeScheduler scheduler, String pluginId) {
        this(scheduler, pluginId, SLOW_AWAIT_WARN_MILLIS);
    }

    RuntimeUiScheduler(RuntimeScheduler scheduler, String pluginId, long slowAwaitWarnMillis) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.pluginId = Requirements.text(pluginId, "pluginId");
        if (slowAwaitWarnMillis <= 0L) {
            throw new IllegalArgumentException("slowAwaitWarnMillis must be positive");
        }
        this.slowAwaitWarnMillis = slowAwaitWarnMillis;
    }

    @Override
    public Registration runOnUiThread(Runnable work) {
        Objects.requireNonNull(work, "work");
        AtomicBoolean cancelled = new AtomicBoolean();
        final boolean accepted = scheduler.dispatchUiBound(
                task("immediate UI work"), () -> dispatchOnEdt(work, cancelled, slowAwaitWarnMillis));
        if (!accepted) {
            throw new IllegalStateException("UI_SCHEDULER_REJECTED");
        }
        return () -> cancelled.set(true);
    }

    @Override
    public Registration runOnUiThreadLater(Runnable work, Duration delay) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(delay, "delay");
        if (closed.get()) {
            throw new IllegalStateException("UI_SCHEDULER_CLOSED");
        }
        final Duration effectiveDelay = delay.isNegative() ? Duration.ZERO : delay;
        final AtomicBoolean cancelled = new AtomicBoolean();
        final AtomicBoolean completed = new AtomicBoolean();
        final AtomicReference<RuntimeTimerHandle> handleRef = new AtomicReference<>();
        final RuntimeTimerSubmission submission = scheduler.scheduleDeadline(effectiveDelay, () -> {
            completed.set(true);
            final RuntimeTimerHandle handle = handleRef.get();
            if (handle != null) {
                pendingDelayed.remove(handle);
            }
            if (cancelled.get() || closed.get()) {
                return;
            }
            scheduler.dispatchUiBound(
                    task("delayed UI work"), () -> dispatchOnEdt(work, cancelled, slowAwaitWarnMillis));
        });
        if (!submission.accepted()) {
            throw new IllegalStateException("UI_SCHEDULER_REJECTED");
        }
        final RuntimeTimerHandle handle = submission.handle();
        handleRef.set(handle);
        if (!completed.get()) {
            pendingDelayed.add(handle);
            if (completed.get()) {
                pendingDelayed.remove(handle);
            }
        }
        if (closed.get() || cancelled.get()) {
            pendingDelayed.remove(handle);
            handle.cancel();
        }
        return () -> {
            cancelled.set(true);
            pendingDelayed.remove(handle);
            handle.cancel();
        };
    }

    /**
     * Runs {@code work} synchronously on the EDT through {@link EdtDispatch#call}, bounding how
     * long the caller waits for the EDT to start the task. Runs inline on the EDT; when called off
     * the EDT, acceptance timeout or caller interrupt abandons the queued task without executing
     * it.
     */
    @Override
    public <T> T callOnUiThread(final Supplier<T> work, final Duration timeout) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (closed.get()) {
            throw new IllegalStateException("UI_SCHEDULER_CLOSED");
        }
        return EdtDispatch.call(pluginId + " ui call", timeout, work::get);
    }

    /**
     * Runs idempotent plugin UI cleanup through {@link EdtDispatch#runEventuallyInterruptibly},
     * deliberately bypassing the runtime scheduler: teardown executes during unload, when worker
     * budgets and queues are not guaranteed to admit new work. Runs inline on the EDT; otherwise
     * the caller waits up to {@code timeout} for the EDT to start the cleanup. Timeout or caller
     * interrupt returns {@code false} with the interrupt restored while the cleanup still runs
     * exactly once.
     */
    @Override
    public boolean runUiTeardown(final Runnable cleanup, final Duration timeout) {
        Objects.requireNonNull(cleanup, "cleanup");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (closed.get()) {
            throw new IllegalStateException("UI_SCHEDULER_CLOSED");
        }
        return EdtDispatch.runEventuallyInterruptibly(pluginId + " ui teardown", timeout, cleanup);
    }

    @Override
    public void close() {
        closed.set(true);
        for (RuntimeTimerHandle handle : pendingDelayed.toArray(RuntimeTimerHandle[]::new)) {
            pendingDelayed.remove(handle);
            handle.cancel();
        }
    }

    /**
     * Enqueues work on the EDT and waits for that work to settle from the runtime
     * worker. This makes the runtime work budget cover the callback itself rather
     * than merely the enqueue operation.
     *
     * <p>A timeout is cooperative: the queued callback is cancelled before it
     * starts, but a callback already running on the EDT is never interrupted or
     * otherwise preempted.
     */
    private static void dispatchOnEdt(
            final Runnable work, final AtomicBoolean cancelled, final long slowAwaitWarnMillis) {
        if (SwingUtilities.isEventDispatchThread()) {
            runGuarded(work, cancelled, CancellationContext.get());
            return;
        }

        RuntimeCancellationToken token = CancellationContext.get();
        EdtCallback callback = new EdtCallback(work, cancelled, token, slowAwaitWarnMillis);
        EdtDispatch.enqueueScheduled(callback);
        try {
            callback.awaitCompletion();
        } catch (InterruptedException exception) {
            cancelled.set(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("UI callback was interrupted while awaiting the EDT", exception);
        }
    }

    private static void runGuarded(
            final Runnable work, final AtomicBoolean cancelled, final RuntimeCancellationToken token) {
        if (cancelled.get()) {
            return;
        }
        if (token != null) {
            CancellationContext.set(token);
        }
        // One dispatched UI task is one coherent host-read epoch: appearance
        // projections may reuse a single observation for the whole run, and any
        // nested dispatched body marks the epoch as potentially mutated.
        HostReadEpoch.enter();
        try {
            if (!cancelled.get()) {
                work.run();
            }
        } finally {
            HostReadEpoch.exit();
            if (token != null) {
                CancellationContext.clear();
            }
        }
    }

    private static final class EdtCallback implements Runnable {

        private final Runnable work;
        private final AtomicBoolean cancelled;
        private final RuntimeCancellationToken token;
        private final long slowAwaitWarnMillis;
        private final CountDownLatch settled = new CountDownLatch(1);
        private volatile Throwable failure;
        private volatile Thread runningThread;

        private EdtCallback(
                final Runnable work,
                final AtomicBoolean cancelled,
                final RuntimeCancellationToken token,
                final long slowAwaitWarnMillis) {
            this.work = work;
            this.cancelled = cancelled;
            this.token = token;
            this.slowAwaitWarnMillis = slowAwaitWarnMillis;
        }

        @Override
        public void run() {
            runningThread = Thread.currentThread();
            try {
                runGuarded(work, cancelled, token);
            } catch (Throwable exception) {
                FatalErrors.rethrowIfFatal(exception);
                failure = exception;
            } finally {
                settled.countDown();
            }
        }

        private void awaitCompletion() throws InterruptedException {
            if (!settled.await(slowAwaitWarnMillis, TimeUnit.MILLISECONDS)) {
                final Thread edt = EdtDispatch.findEdtThread(runningThread);
                final String stack = EdtDispatch.dumpThreadStack(edt);
                // Unbounded wait is a deliberate correctness requirement: a callback already
                // running on the EDT is never interrupted or preempted to prevent host mutations
                // from completing after the caller gave up.
                RuntimeDiagnostics.warn(
                        "ui-scheduler",
                        "UI callback is still running on the EDT after " + slowAwaitWarnMillis
                                + "ms; wait continues to preserve host mutation correctness. EDT stack:\n"
                                + stack);
                settled.await();
            }
            if (failure != null) {
                throwUnchecked(failure);
            }
        }

        private static void throwUnchecked(final Throwable failure) {
            EdtCallback.<RuntimeException>throwAny(failure);
        }

        // Type-erased rethrow propagates the original exception from the scheduled UI task.
        @SuppressWarnings("unchecked")
        private static <T extends Throwable> void throwAny(final Throwable failure) throws T {
            throw (T) failure;
        }
    }

    private PluginTask task(String payloadDescription) {
        return new PluginTask(UI_TASK_TYPE, pluginId, payloadDescription, DEFAULT_CAPABILITY);
    }
}
