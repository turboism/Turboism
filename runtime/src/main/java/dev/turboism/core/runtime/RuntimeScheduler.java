package dev.turboism.core.runtime;

import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.contract.PluginTask;
import dev.turboism.core.runtime.contract.RuntimeCancellationToken;
import dev.turboism.core.runtime.work.PluginExecutorSet;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.core.runtime.work.PluginWorkResult;
import dev.turboism.core.runtime.work.PluginWorkStatus;
import dev.turboism.core.runtime.work.PluginWorkSubmission;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.plugin.WorkBudget;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The runtime's single dispatch point for plugin work and delayed callbacks.
 *
 * <p>Every submission is first classified by the {@link WorkBudgetPolicy}: lightweight work goes
 * to the plugin's own executor, heavy work runs on the plugin's long-task lane (except
 * {@code transaction.*}, which is rejected because there is no hand-off lane), and rejected
 * work is dropped after a diagnostic event. Rejection is reported as a return value,
 * never as an exception, so one misbehaving plugin cannot abort the caller.
 *
 * <p>Delayed callbacks share a single daemon timer thread and a global budget of 1024 concurrent
 * timers; a request beyond that budget is refused rather than queued.
 *
 * <p>Safe for concurrent use. Shutdown is guarded by outstanding plugin task scheduler leases: a
 * scheduler with live leases refuses to close.
 */
public final class RuntimeScheduler {

    private static final int GLOBAL_TIMER_LIMIT = 1024;

    private final WorkBudgetPolicy policy;
    private final PluginWorkExecutorRegistry executorRegistry;
    private final Consumer<PluginWorkBudgetEvent> diagnosticSink;
    private final ScheduledExecutorService timer;
    private final Semaphore timerPermits = new Semaphore(GLOBAL_TIMER_LIMIT);
    private final Set<RuntimeTimerToken> activeTimers = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();
    private int pluginTaskSchedulerLeases;

    /**
     * Creates a new {@code RuntimeScheduler} instance.
     *
     * @param policy the policy
     * @param executorRegistry the executor registry
     * @param diagnosticSink the diagnostic sink
     */
    public RuntimeScheduler(
            WorkBudgetPolicy policy,
            PluginWorkExecutorRegistry executorRegistry,
            Consumer<PluginWorkBudgetEvent> diagnosticSink) {
        this(policy, executorRegistry, diagnosticSink, createTimer());
    }

    /**
     * Creates a scheduler that owns and shuts down the supplied delayed-callback timer.
     *
     * @param policy the policy
     * @param executorRegistry the executor registry
     * @param diagnosticSink the diagnostic sink
     * @param timer the timer
     */
    public RuntimeScheduler(
            WorkBudgetPolicy policy,
            PluginWorkExecutorRegistry executorRegistry,
            Consumer<PluginWorkBudgetEvent> diagnosticSink,
            ScheduledExecutorService timer) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.executorRegistry = Objects.requireNonNull(executorRegistry, "executorRegistry");
        this.diagnosticSink = Objects.requireNonNull(diagnosticSink, "diagnosticSink");
        this.timer = Objects.requireNonNull(timer, "timer");
    }

    private static ScheduledExecutorService createTimer() {
        return RuntimeThreads.serialTimer(
                RuntimeThreads.daemonThreadsWithFixedName("turboism-runtime-scheduler-timer"));
    }

    /**
     * Classifies and dispatches a task, running {@code callback} on whichever lane the budget
     * policy selects, with a fresh cancellation token bound for its duration.
     *
     * @param task the work to classify and run
     * @param callback the body to execute once a lane accepts it
     * @return {@code true} if some lane accepted the work; {@code false} when the scheduler is
     *     closed or the policy rejected the task — a diagnostic event is emitted in each of
     *     those cases
     * @throws NullPointerException if either argument is {@code null}
     */
    public boolean dispatch(PluginTask task, Runnable callback) {
        return dispatch(task, callback, () -> {});
    }

    /**
     * Dispatches a user-initiated action invocation.
     *
     * <p>An action handler runs because the operator clicked a menu entry, pressed a shortcut or
     * used a toolbar button, and it routinely hops to the host EDT to open a dialog or touch host
     * UI. Its wall time is therefore dominated by host EDT latency, which the plugin does not own:
     * charging that to the plugin opened its breaker while a large model loaded and left the plugin
     * inert for the rest of the session. Lightweight actions therefore run on the UI-bound path.
     * Actions the budget policy classifies as heavy keep the ordinary protected path, so a genuinely
     * expensive handler is still bounded and circuit-broken.</p>
     *
     * @param task the action work to run
     * @param callback the body to execute once a lane accepts it
     * @param timeoutAction idempotent cancellation for lightweight work that is abandoned
     * @return {@code true} if some lane accepted the work
     * @throws NullPointerException if any argument is {@code null}
     */
    public boolean dispatchAction(final PluginTask task, final Runnable callback, final Runnable timeoutAction) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(timeoutAction, "timeoutAction");
        if (closed.get()) {
            emitRejected(task);
            return false;
        }
        // Only the lightweight lane is re-routed. Heavy, sidecar and rejected classifications keep
        // their own policy outcome, so this must not become a blanket bypass.
        if (policy.classify(task) != WorkBudget.LIGHTWEIGHT) {
            return dispatch(task, callback, timeoutAction);
        }
        return dispatchUiBound(task, callback);
    }

    /**
     * Dispatches EDT-bound work outside the plugin work budget and its circuit breaker.
     *
     * <p>The wall time of this work is host EDT queue latency, which the plugin does not own.
     * Charging it to the plugin opened the breaker whenever a large model stalled the host, and
     * every later submission was then rejected for the rest of the session. The work still runs on
     * the plugin's bulkhead, so concurrency stays bounded and shutdown still waits for it.</p>
     *
     * @param task the EDT-bound work to run
     * @param callback the body to execute once the bulkhead accepts it
     * @return {@code true} when the work was admitted; {@code false} when the scheduler is closed
     *     or the bulkhead rejected it
     * @throws NullPointerException if either argument is {@code null}
     */
    public boolean dispatchUiBound(final PluginTask task, final Runnable callback) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(callback, "callback");
        if (closed.get()) {
            emitRejected(task);
            return false;
        }
        return executorRegistry
                .get(task.pluginId())
                .submitUiBound(task, bindCancellation(callback))
                .accepted();
    }

    /**
     * Classifies and dispatches a task with an action invoked when lightweight work times out.
     * The timeout action runs before the worker is interrupted, allowing queued downstream work
     * to be cancelled before it becomes runnable.
     *
     * @param task the work to classify and run
     * @param callback the body to execute once a lane accepts it
     * @param timeoutAction idempotent action that cancels work queued beyond the runtime worker
     * @return {@code true} if some lane accepted the work; {@code false} otherwise
     */
    public boolean dispatch(PluginTask task, Runnable callback, Runnable timeoutAction) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(timeoutAction, "timeoutAction");
        if (closed.get()) {
            emitRejected(task);
            return false;
        }
        WorkBudget budget = policy.classify(task);
        return switch (budget) {
            case LIGHTWEIGHT ->
                executorRegistry
                        .get(task.pluginId())
                        .submit(task, bindCancellation(callback), timeoutAction)
                        .accepted();
            case HEAVY -> dispatchHeavy(task, callback);
            case SIDECAR -> {
                emitRejected(task);
                yield false;
            }
            case REJECTED -> {
                emitRejected(task);
                yield false;
            }
        };
    }

    /**
     * Submits work that the caller already believes is lightweight, under a cancellation token
     * the caller owns and can trip later.
     *
     * <p>Unlike {@link #dispatch}, this does not fall back to the long lane: a task the policy does
     * not classify as {@link WorkBudget#LIGHTWEIGHT} is refused outright — except an explicit
     * {@code plugin.long.*} task, which is rerouted to the plugin's long-task lane (bounded,
     * interrupt-free, cooperatively cancelled).
     *
     * @param task the work to run
     * @param token cancellation token bound to the executing thread for the duration of the
     *     callback
     * @param callback the body to execute
     * @return the executor's submission; a rejected submission carrying
     *     {@code RUNTIME_UNAVAILABLE} when the scheduler is closed, or {@code POLICY_REJECTED}
     *     when the policy did not classify the task as lightweight or long
     * @throws NullPointerException if any argument is {@code null}
     */
    public PluginWorkSubmission submitLightweight(PluginTask task, RuntimeCancellationToken token, Runnable callback) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(callback, "callback");
        if (closed.get()) {
            return rejected(PluginWorkStatus.RUNTIME_UNAVAILABLE, "RUNTIME_UNAVAILABLE");
        }
        final WorkBudget budget = policy.classify(task);
        if (budget == WorkBudget.LIGHTWEIGHT) {
            return executorRegistry.get(task.pluginId()).submit(task, bindCancellation(token, callback));
        }
        if (budget == WorkBudget.HEAVY && isLongLaneTask(task)) {
            return executorRegistry.longLane(task.pluginId()).submit(task, token, bindCancellation(token, callback));
        }
        emitRejected(task);
        return rejected(PluginWorkStatus.POLICY_REJECTED, "POLICY_REJECTED");
    }

    /**
     * Submits one event-delivery drain on the plugin's dedicated event lane, kept separate from
     * the task executor so subscriber callbacks never consume the task lane's worker, queue,
     * timeout budget, or circuit-breaker window.
     *
     * <p>The same admission checks as {@link #submitLightweight} apply: a closed scheduler or a
     * non-lightweight task is refused. The lane itself applies no wall-clock timeout and no
     * circuit breaker — a slow or failing subscriber is reported through delivery diagnostics
     * rather than interrupted.
     *
     * @param task the drain task, used to attribute diagnostics
     * @param token cancellation token bound to the delivering thread for the drain's duration
     * @param callback the drain body
     * @return the lane's submission; rejected with {@code RUNTIME_UNAVAILABLE} when the
     *     scheduler is closed, {@code POLICY_REJECTED} when the task is not lightweight, or
     *     {@code REJECTED_BACKPRESSURE} when the lane queue is full
     */
    public PluginWorkSubmission submitEventDelivery(
            PluginTask task, RuntimeCancellationToken token, Runnable callback) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(callback, "callback");
        if (closed.get()) {
            return rejected(PluginWorkStatus.RUNTIME_UNAVAILABLE, "RUNTIME_UNAVAILABLE");
        }
        if (policy.classify(task) != WorkBudget.LIGHTWEIGHT) {
            emitRejected(task);
            return rejected(PluginWorkStatus.POLICY_REJECTED, "POLICY_REJECTED");
        }
        return executorRegistry.eventLane(task.pluginId()).submit(task, bindCancellation(token, callback));
    }

    /**
     * Claims the plugin's executor set for one lifecycle generation. The returned handle is what
     * {@link #releasePluginExecutors} must name at the generation's terminal cleanup so the
     * release is compare-and-remove safe against a newer generation's replacement set.
     *
     * @param pluginId the owning plugin, must not be blank
     * @return the executor set currently mapped for the plugin
     */
    public PluginExecutorSet claimPluginExecutors(String pluginId) {
        return executorRegistry.claim(pluginId);
    }

    /**
     * Releases the executor set captured by {@link #claimPluginExecutors}: removed from the
     * registry if still mapped, then shut down either way. A stale claim never closes a newer
     * generation's set.
     *
     * @param pluginId the owning plugin, must not be blank
     * @param expected the set captured at fencing
     */
    public void releasePluginExecutors(String pluginId, PluginExecutorSet expected) {
        executorRegistry.release(pluginId, expected);
    }

    /**
     * Aborts the executor set captured by {@link #claimPluginExecutors} without waiting for
     * running work.
     *
     * <p>Reserved for a generation that already failed and was fenced: nothing its pools could
     * still deliver is admissible, so a graceful drain has no value and would only delay the
     * startup path that reported the failure.</p>
     *
     * @param pluginId the owning plugin, must not be blank
     * @param expected the set captured at fencing
     */
    public void discardPluginExecutors(String pluginId, PluginExecutorSet expected) {
        executorRegistry.discard(pluginId, expected);
    }

    /**
     * Queues a settlement callback on a plugin's completion lane, kept separate from ordinary
     * work so a saturated plugin can still finish work already in flight.
     *
     * <p>The task is synthesised internally with task type {@code sidecar.complete} and no
     * declared capability.
     *
     * @param pluginId plugin whose completion lane should run the callback; non-blank
     * @param callback the settlement body
     * @return the executor's submission, or a rejected submission carrying
     *     {@code RUNTIME_UNAVAILABLE} when the scheduler is closed
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if {@code pluginId} is blank
     */
    public PluginWorkSubmission submitCompletion(String pluginId, Runnable callback) {
        Requirements.text(pluginId, "pluginId");
        Objects.requireNonNull(callback, "callback");
        if (closed.get()) {
            return rejected(PluginWorkStatus.RUNTIME_UNAVAILABLE, "RUNTIME_UNAVAILABLE");
        }
        PluginTask task = new PluginTask("sidecar.complete", pluginId, "plugin completion settlement", "none");
        return executorRegistry.submitCompletion(pluginId, task, bindCancellation(callback));
    }

    /**
     * Registers callbacks notified when a plugin's completion lane releases a queue slot or closes.
     *
     * <p>If this scheduler is already closed, {@code onLaneClosed} is invoked immediately and a
     * no-op unsubscribe handle is returned.
     *
     * @param pluginId plugin whose completion lane should be observed; non-blank
     * @param onSlotReleased callback invoked when a completion-lane queue slot becomes available
     * @param onLaneClosed callback invoked when the completion lane or scheduler closes
     * @return an idempotent unsubscribe callback
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code pluginId} is blank
     */
    public Runnable onCompletionLaneActivity(String pluginId, Runnable onSlotReleased, Runnable onLaneClosed) {
        Requirements.text(pluginId, "pluginId");
        Objects.requireNonNull(onSlotReleased, "onSlotReleased");
        Objects.requireNonNull(onLaneClosed, "onLaneClosed");
        if (closed.get()) {
            onLaneClosed.run();
            return () -> {};
        }
        return executorRegistry.onCompletionLaneActivity(pluginId, onSlotReleased, onLaneClosed);
    }

    /**
     * Registers a one-shot deadline callback to run once after {@code delay} on the shared timer
     * thread.
     *
     * <p>This is a semantic alias for {@link #schedule(Duration, Runnable)} intended for bounded
     * single-shot grace windows and timeouts that callers cancel immediately upon normal
     * completion.
     *
     * @param delay how long to wait before the deadline expires; zero is allowed, negative is not
     * @param callback the body to run if the deadline is not cancelled first
     * @return an accepted submission with a cancellable handle, or a rejected submission with an
     *     inert handle when the scheduler is closed or the global 1024-timer budget is exhausted
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if {@code delay} is negative
     */
    public RuntimeTimerSubmission scheduleDeadline(Duration delay, Runnable callback) {
        return schedule(delay, callback);
    }

    /**
     * Schedules a callback to run once after {@code delay} on the shared timer thread.
     *
     * <p>The callback runs off the Cubism host thread and outside any cancellation context. Its
     * timer permit is released once it has run, been cancelled, or failed to bind.
     *
     * @param delay how long to wait; zero is allowed, negative is not
     * @param callback the body to run
     * @return an accepted submission with a live handle, or a rejected submission with an inert
     *     handle when the scheduler is closed or the global 1024-timer budget is exhausted
     * @throws NullPointerException if either argument is {@code null}
     * @throws IllegalArgumentException if {@code delay} is negative
     */
    public RuntimeTimerSubmission schedule(Duration delay, Runnable callback) {
        Objects.requireNonNull(delay, "delay");
        Objects.requireNonNull(callback, "callback");
        if (delay.isNegative()) {
            throw new IllegalArgumentException("delay must not be negative");
        }
        final RuntimeTimerToken token;
        synchronized (lifecycleLock) {
            if (closed.get() || !timerPermits.tryAcquire()) {
                return new RuntimeTimerSubmission(false, () -> false);
            }
            token = new RuntimeTimerToken(released -> {
                activeTimers.remove(released);
                timerPermits.release();
            });
            activeTimers.add(token);
        }
        try {
            // ast-grep-ignore: no-self-rescheduling-timer (shared runtime timer infrastructure scheduling wrapper)
            token.bind(timer.schedule(
                    () -> {
                        try {
                            callback.run();
                        } finally {
                            token.executed();
                        }
                    },
                    delay.toNanos(),
                    TimeUnit.NANOSECONDS));
            return new RuntimeTimerSubmission(true, token);
        } catch (RuntimeException exception) {
            token.rejected();
            return new RuntimeTimerSubmission(false, () -> false);
        }
    }

    /**
     * Registers a plugin task scheduler as depending on this runtime scheduler.
     *
     * <p>While any lease is outstanding {@link #shutdown()} refuses to run, so a plugin scheduler
     * cannot be left holding a closed runtime. The caller must release the returned lease exactly
     * once; releasing more often than acquired is an error.
     *
     * @return the lease to release when the dependent scheduler is done
     * @throws IllegalStateException if this scheduler is already closed
     */
    public RuntimeSchedulerLease acquirePluginTaskSchedulerLease() {
        synchronized (lifecycleLock) {
            if (closed.get()) {
                throw new IllegalStateException("Runtime scheduler is already closed");
            }
            pluginTaskSchedulerLeases++;
            return new RuntimeSchedulerLease(this::releasePluginTaskSchedulerLease);
        }
    }

    /**
     * @return {@code true} once {@link #shutdown()} has completed its state transition, after
     *     which every submission is refused
     */
    public boolean isClosed() {
        return closed.get();
    }

    int activeTimerCount() {
        return activeTimers.size();
    }

    int availableTimerPermits() {
        return timerPermits.availablePermits();
    }

    /**
     * Closes the scheduler: refuses further submissions, cancels every pending timer, stops the
     * timer thread and shuts down all plugin executors.
     *
     * <p>Idempotent — a second call returns without effect. Does not wait for work already
     * running to finish.
     *
     * @throws IllegalStateException if any plugin task scheduler lease is still outstanding; the
     *     scheduler is left open in that case
     */
    public void shutdown() {
        final RuntimeTimerToken[] timersToCancel;
        synchronized (lifecycleLock) {
            if (closed.get()) {
                return;
            }
            if (pluginTaskSchedulerLeases != 0) {
                throw new IllegalStateException(
                        "Runtime scheduler cannot close while plugin task schedulers are active");
            }
            closed.set(true);
            timersToCancel = activeTimers.toArray(RuntimeTimerToken[]::new);
        }
        for (RuntimeTimerToken token : timersToCancel) {
            token.cancel();
        }
        timer.shutdownNow();
        executorRegistry.shutdownAll();
    }

    private void releasePluginTaskSchedulerLease() {
        synchronized (lifecycleLock) {
            if (pluginTaskSchedulerLeases <= 0) {
                throw new IllegalStateException("Runtime scheduler lease accounting underflow");
            }
            pluginTaskSchedulerLeases--;
        }
    }

    /**
     * Routes heavy work. An explicit {@code plugin.long.*} task always runs on the plugin's
     * long-task lane, and so does every other heavy task — except {@code transaction.*}, which is
     * rejected: host-write transactions have no hand-off lane and must never degrade onto the
     * plugin's own long lane (a dedicated host-write lane is a separate wave).
     */
    private boolean dispatchHeavy(PluginTask task, Runnable callback) {
        if (isLongLaneTask(task)) {
            return submitToLongLane(task, callback);
        }
        if (isTransactionTask(task)) {
            emitRejected(task);
            return false;
        }
        return submitToLongLane(task, callback);
    }

    private boolean submitToLongLane(PluginTask task, Runnable callback) {
        final RuntimeCancellationToken token = new RuntimeCancellationToken();
        return executorRegistry
                .longLane(task.pluginId())
                .submit(task, token, bindCancellation(token, callback))
                .accepted();
    }

    private static boolean isLongLaneTask(PluginTask task) {
        final String type = task.taskType();
        return type != null && type.startsWith("plugin.long.");
    }

    private static boolean isTransactionTask(PluginTask task) {
        final String type = task.taskType();
        return type != null && type.startsWith("transaction.");
    }

    private Runnable bindCancellation(Runnable callback) {
        return bindCancellation(new RuntimeCancellationToken(), callback);
    }

    private Runnable bindCancellation(RuntimeCancellationToken token, Runnable callback) {
        return () -> {
            CancellationContext.set(token);
            try {
                callback.run();
            } finally {
                CancellationContext.clear();
            }
        };
    }

    private static PluginWorkSubmission rejected(PluginWorkStatus status, String failureCode) {
        PluginWorkResult result = new PluginWorkResult(status, failureCode);
        return new PluginWorkSubmission(false, status, CompletableFuture.completedFuture(result));
    }

    private void emitRejected(PluginTask task) {
        emit(
                task,
                PluginWorkBudgetEvent.Phase.REJECTED,
                PluginWorkBudgetEvent.Decision.REJECTED,
                PluginWorkBudgetEvent.Severity.WARNING);
    }

    private void emit(
            PluginTask task,
            PluginWorkBudgetEvent.Phase phase,
            PluginWorkBudgetEvent.Decision decision,
            PluginWorkBudgetEvent.Severity severity) {
        diagnosticSink.accept(new PluginWorkBudgetEvent(task.pluginId(), task.taskType(), phase, decision, severity));
    }
}
