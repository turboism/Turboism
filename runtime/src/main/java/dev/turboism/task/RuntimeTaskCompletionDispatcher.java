package dev.turboism.task;

import dev.turboism.cleanup.CleanupEvidenceCollector;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkStatus;
import dev.turboism.core.runtime.work.PluginWorkSubmission;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class RuntimeTaskCompletionDispatcher {

    enum DispatchKind {
        TASK_HANDLE_SETTLEMENT,
        PLUGIN_CONTINUATION
    }

    static final int DEFAULT_MAX_PENDING_WAITERS = 1024;
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(5);

    private final String pluginId;
    private final RuntimeScheduler runtimeScheduler;
    private final CleanupEvidenceCollector cleanupEvidence;
    private final int maxPendingWaiters;
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicReference<IllegalStateException> dispatchFailure = new AtomicReference<>();
    private final Object quiescenceMonitor = new Object();
    private final Object waitQueueLock = new Object();
    private final ArrayDeque<DispatchedAction> pendingWaiters = new ArrayDeque<>();
    private final AtomicBoolean draining = new AtomicBoolean(false);
    private final AtomicBoolean drainRequested = new AtomicBoolean(false);
    private final Runnable unsubscribeCompletionLane;
    private volatile boolean cleanup;
    private boolean closed;

    RuntimeTaskCompletionDispatcher(
            final String pluginId,
            final RuntimeScheduler runtimeScheduler,
            final CleanupEvidenceCollector cleanupEvidence) {
        this(pluginId, runtimeScheduler, cleanupEvidence, DEFAULT_MAX_PENDING_WAITERS);
    }

    RuntimeTaskCompletionDispatcher(
            final String pluginId,
            final RuntimeScheduler runtimeScheduler,
            final CleanupEvidenceCollector cleanupEvidence,
            final int maxPendingWaiters) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.runtimeScheduler = Objects.requireNonNull(runtimeScheduler, "runtimeScheduler");
        this.cleanupEvidence = Objects.requireNonNull(cleanupEvidence, "cleanupEvidence");
        if (maxPendingWaiters < 1) {
            throw new IllegalArgumentException("maxPendingWaiters must be positive: " + maxPendingWaiters);
        }
        this.maxPendingWaiters = maxPendingWaiters;
        this.unsubscribeCompletionLane =
                this.runtimeScheduler.onCompletionLaneActivity(this.pluginId, this::drainPending, this::failDispatch);
    }

    void dispatchTaskHandleSettlement(final Runnable action) {
        dispatch(DispatchKind.TASK_HANDLE_SETTLEMENT, action);
    }

    void dispatchPluginContinuation(final Runnable action) {
        dispatch(DispatchKind.PLUGIN_CONTINUATION, action);
    }

    void beginCleanup() {
        synchronized (quiescenceMonitor) {
            if (!closed) {
                cleanup = true;
            }
        }
    }

    void awaitQuiescence() {
        awaitQuiescence(CLOSE_TIMEOUT, false);
    }

    void awaitQuiescence(final Duration timeout) {
        awaitQuiescence(timeout, false);
    }

    void closeAndAwaitQuiescence() {
        awaitQuiescence(CLOSE_TIMEOUT, true);
    }

    int pendingCount() {
        return pending.get();
    }

    private void dispatch(final DispatchKind kind, final Runnable action) {
        synchronized (quiescenceMonitor) {
            if (closed) {
                throw new IllegalStateException("Plugin task completion dispatcher is already closed.");
            }
            pending.incrementAndGet();
        }
        final DispatchedAction dispatched = new DispatchedAction(kind, action);
        if (dispatchFailure.get() != null) {
            return;
        }
        final boolean enqueuedToTail;
        synchronized (waitQueueLock) {
            if (!pendingWaiters.isEmpty()) {
                if (pendingWaiters.size() >= maxPendingWaiters) {
                    failDispatch();
                    return;
                }
                pendingWaiters.addLast(dispatched);
                enqueuedToTail = true;
            } else {
                enqueuedToTail = false;
            }
        }
        if (enqueuedToTail) {
            drainPending();
            return;
        }
        if (!trySubmitOrEnqueue(dispatched, false) && dispatchFailure.get() == null) {
            drainPending();
        }
    }

    private void awaitQuiescence(final Duration timeout, final boolean closeAfterWait) {
        Objects.requireNonNull(timeout, "timeout");
        final long deadline = System.nanoTime() + timeout.toNanos();
        try {
            synchronized (quiescenceMonitor) {
                while (pending.get() > 0) {
                    final IllegalStateException failure = dispatchFailure.get();
                    if (failure != null) {
                        if (closeAfterWait) {
                            closed = true;
                        }
                        throw failure;
                    }
                    final long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        if (closeAfterWait) {
                            closed = true;
                        }
                        throw new IllegalStateException("Plugin task completions did not quiesce before scope close.");
                    }
                    try {
                        TimeUnit.NANOSECONDS.timedWait(quiescenceMonitor, remaining);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        if (closeAfterWait) {
                            closed = true;
                        }
                        throw new IllegalStateException(
                                "Interrupted while waiting for plugin task completion quiescence.", exception);
                    }
                }
                if (closeAfterWait) {
                    closed = true;
                }
            }
        } finally {
            if (closeAfterWait) {
                unsubscribeCompletionLane.run();
                clearWaiters();
            }
        }
    }

    private boolean trySubmitOrEnqueue(final DispatchedAction dispatched, final boolean fromHead) {
        if (dispatched.started.get() || dispatchFailure.get() != null) {
            return true;
        }
        final PluginWorkSubmission submission = runtimeScheduler.submitCompletion(pluginId, dispatched::run);
        if (!submission.accepted()) {
            if (submission.rejectionStatus() == PluginWorkStatus.RUNTIME_UNAVAILABLE) {
                // The lane is closed, so no later attempt can run the callback either.
                failDispatch();
                return false;
            }
            if (!requeue(dispatched, fromHead)) {
                failDispatch();
            }
            return false;
        }
        submission.completion().whenComplete((result, failure) -> {
            if (dispatched.started.get()) {
                return;
            }
            if (result != null && result.status() == PluginWorkStatus.RUNTIME_UNAVAILABLE) {
                failDispatch();
                return;
            }
            if (failure != null || result == null || result.status() != PluginWorkStatus.SUCCEEDED) {
                if (!requeue(dispatched, false)) {
                    failDispatch();
                    return;
                }
                drainPending();
            }
        });
        return true;
    }

    private boolean requeue(final DispatchedAction dispatched, final boolean atHead) {
        synchronized (waitQueueLock) {
            if (dispatchFailure.get() != null) {
                return false;
            }
            if (pendingWaiters.size() >= maxPendingWaiters) {
                return false;
            }
            if (atHead) {
                pendingWaiters.addFirst(dispatched);
            } else {
                pendingWaiters.addLast(dispatched);
            }
            return true;
        }
    }

    private void drainPending() {
        drainRequested.set(true);
        while (draining.compareAndSet(false, true)) {
            boolean blocked = false;
            try {
                while (dispatchFailure.get() == null) {
                    drainRequested.set(false);
                    final DispatchedAction next;
                    synchronized (waitQueueLock) {
                        next = pendingWaiters.pollFirst();
                    }
                    if (next == null) {
                        break;
                    }
                    if (!trySubmitOrEnqueue(next, true)) {
                        blocked = true;
                        break;
                    }
                }
                if (dispatchFailure.get() != null) {
                    clearWaiters();
                }
            } finally {
                draining.set(false);
            }
            if (dispatchFailure.get() != null) {
                return;
            }
            if (!drainRequested.get() && (blocked || !hasPendingWaiters())) {
                return;
            }
            if (!hasPendingWaiters()) {
                return;
            }
        }
    }

    private boolean hasPendingWaiters() {
        synchronized (waitQueueLock) {
            return !pendingWaiters.isEmpty();
        }
    }

    private void clearWaiters() {
        synchronized (waitQueueLock) {
            pendingWaiters.clear();
        }
    }

    private void failDispatch() {
        dispatchFailure.compareAndSet(
                null,
                new IllegalStateException(
                        "Plugin task completion could not be dispatched through the plugin executor."));
        clearWaiters();
        synchronized (quiescenceMonitor) {
            quiescenceMonitor.notifyAll();
        }
    }

    private void finished(final DispatchKind kind) {
        if (cleanup) {
            if (kind == DispatchKind.TASK_HANDLE_SETTLEMENT) {
                cleanupEvidence.taskCompletionSettled();
            } else {
                cleanupEvidence.pluginContinuationDrained();
            }
        }
        if (pending.decrementAndGet() == 0) {
            synchronized (quiescenceMonitor) {
                quiescenceMonitor.notifyAll();
            }
        }
    }

    private final class DispatchedAction {
        private final DispatchKind kind;
        private final Runnable action;
        private final AtomicBoolean started = new AtomicBoolean(false);

        private DispatchedAction(final DispatchKind kind, final Runnable action) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.action = Objects.requireNonNull(action, "action");
        }

        private void run() {
            if (!started.compareAndSet(false, true)) {
                return;
            }
            try {
                action.run();
            } finally {
                finished(kind);
            }
        }
    }
}
