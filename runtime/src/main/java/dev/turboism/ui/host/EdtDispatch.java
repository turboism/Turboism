package dev.turboism.ui.host;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Bounded synchronous dispatch to the host's AWT event dispatch thread.
 *
 * <p>Four entry points share the same contract split:</p>
 * <ul>
 *   <li>{@link #call} — install/query/mutation work whose result the caller needs. If the EDT
 *       does not <em>start</em> the task within the acceptance bound, the queued task is marked
 *       abandoned and its body never runs; the caller receives an {@link EdtDispatchException}.
 *       Once the task has started it is always awaited to completion — {@code call} only returns
 *       early when it can guarantee the body will not execute, so a completed host mutation can
 *       never lose its handle/registration.</li>
 *   <li>{@link #callExact} — {@code call} for boundaries that must propagate checked task
 *       failures unchanged (checked exceptions are rethrown instead of wrapped).</li>
 *   <li>{@link #runEventually} — idempotent removal/cleanup work. On acceptance timeout (or while
 *       the EDT is known unresponsive, or the JVM is exiting) the task stays queued and runs when
 *       the EDT drains — exactly once — while the caller returns immediately with a diagnostic.
 *       If the task starts within the bound the caller still waits for completion, so the happy
 *       path keeps synchronous semantics and failure propagation.</li>
 *   <li>{@link #post} — fire-and-forget UI work: queued on the EDT and never awaited, with
 *       failures reported through runtime diagnostics.</li>
 * </ul>
 *
 * <p>Interruption: an interrupt while still queued abandons a {@code call} with a typed failure
 * and returns {@code runEventually} with the task left queued. After a task starts, the interrupt
 * is deferred until completion and then restored. {@link #runEventuallyInterruptibly} stops
 * waiting with {@code false}, restores the interrupt, and leaves its idempotent cleanup running.
 * {@link #call} variants carrying an abandon compensation schedule it on the EDT instead — used by
 * modal dialogs whose nested event pump dispatches the compensation (e.g.
 * {@code dialog.dispose()}) to release the caller.</p>
 *
 * <p>An acceptance timeout at or above {@link #DEFAULT_ACCEPT_TIMEOUT} trips a circuit breaker:
 * a probe runnable is queued behind the wedged work, and until it executes all subsequent
 * dispatches use {@link #UNRESPONSIVE_ACCEPT_TIMEOUT} ({@code runEventually} returns without
 * waiting). Callers racing a shorter bound (status probes, attach deadlines) only evidence a
 * busy EDT, not a wedged one, so their timeouts never trip the breaker for everyone else. A JVM
 * shutdown hook switches to the same short bound so exit-time UI cleanup cannot stall process
 * teardown.</p>
 */
public final class EdtDispatch {

    /** Acceptance bound while the EDT is believed healthy. */
    public static final Duration DEFAULT_ACCEPT_TIMEOUT = Duration.ofSeconds(30);
    /** Acceptance bound while the EDT is suspected unresponsive or the JVM is exiting. */
    public static final Duration UNRESPONSIVE_ACCEPT_TIMEOUT = Duration.ofSeconds(1);

    static final int QUEUED = 0;
    static final int RUNNING = 1;
    static final int DONE = 2;
    private static final java.util.concurrent.atomic.LongAdder DISPATCH_COUNT =
            new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.LongAdder DISPATCH_WAIT_NANOS =
            new java.util.concurrent.atomic.LongAdder();
    /**
     * Per-calling-thread dispatch cost, so a lifecycle worker can attribute the hand-off it
     * caused instead of reading a process-wide counter other threads are also moving.
     */
    private static final ThreadLocal<long[]> THREAD_COST = ThreadLocal.withInitial(() -> new long[2]);
    /**
     * Per-label dispatch cost, so startup attribution can name the hand-offs that dominate instead
     * of only counting them.
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, long[]> LABEL_COST =
            new java.util.concurrent.ConcurrentHashMap<>();

    static final int ABANDONED = 3;

    private static final String COMPONENT = "host-edt-dispatch";
    private static final long COMPLETION_TICK_MILLIS = 250;
    private static final long SLOW_COMPLETION_WARN_MILLIS = 60_000;

    private static final AtomicBoolean EDT_UNRESPONSIVE = new AtomicBoolean();
    private static final AtomicBoolean EXITING = new AtomicBoolean();

    /**
     * Per-thread widening of the default acceptance bound. The runtime-owned shell uses a scope
     * while it builds host UI during editor startup: its work must wait out host startup tasks
     * and must not inherit the unresponsive circuit tripped by an unrelated background dispatch.
     */
    private static final ThreadLocal<Duration> DEFAULT_ACCEPT_TIMEOUT_OVERRIDE = new ThreadLocal<>();

    /**
     * Caller acceptance bound at or above which an acceptance timeout marks the EDT
     * unresponsive. A short-bounded caller that times out only proves the EDT was busy for a
     * few seconds, so tripping the breaker on it would degrade every unrelated dispatch.
     */
    private static volatile Duration breakerTripBound = DEFAULT_ACCEPT_TIMEOUT;

    static {
        try {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> EXITING.set(true), "turboism-edt-exit"));
        } catch (IllegalStateException alreadyExiting) {
            EXITING.set(true);
        } catch (RuntimeException unavailable) {
            // Shutdown hooks unavailable (e.g. restricted test harness): keep normal bounds.
        }
    }

    private EdtDispatch() {}

    /**
     * Runs {@code task} inline when called on the EDT; otherwise queues it and waits up to
     * {@link #DEFAULT_ACCEPT_TIMEOUT} for the EDT to start it.
     *
     * @param label diagnostic label carried by failures and log records
     * @param task work to execute on the EDT
     * @return the task's result
     * @param <T> the element or value type
     * @throws EdtDispatchException when the task never started (acceptance timeout/interrupt)
     */
    public static <T> T call(final String label, final Callable<T> task) {
        final Duration override = DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.get();
        return dispatch(
                label, override == null ? DEFAULT_ACCEPT_TIMEOUT : override, task, null, false, override != null);
    }

    /**
     * Widens the acceptance bound used by default-bound {@link #call} dispatches on the calling
     * thread until the returned scope is closed. Explicitly bounded calls keep their own bound,
     * nested scopes restore the previous value, and a timeout inside the scope never trips the
     * global unresponsive circuit — the scope's caller owns the longer wait.
     *
     * <p>The runtime-owned shell uses this while the host is still completing startup work, so
     * shell construction waits for the host instead of failing on an unrelated background task's
     * timeout or on the circuit that timeout would otherwise trip for every caller.</p>
     *
     * @param bound acceptance bound for default-bound dispatches inside the scope
     * @return a closeable scope; closing it restores the previous bound
     */
    public static AutoCloseable defaultAcceptTimeoutScope(final Duration bound) {
        Objects.requireNonNull(bound, "bound");
        if (bound.isNegative() || bound.isZero()) {
            throw new IllegalArgumentException("bound must be positive");
        }
        final Duration previous = DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.get();
        DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.set(bound);
        return new AutoCloseable() {
            private boolean closed;

            @Override
            public void close() {
                if (closed) return;
                closed = true;
                if (previous == null) {
                    DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.remove();
                } else {
                    DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.set(previous);
                }
            }
        };
    }

    /**
     * {@link #call(String, Callable)} with an explicit acceptance bound.
     *
     * @param <T> the element or value type
     * @param label the label
     * @param acceptTimeout the accept timeout
     * @param task the task
     * @return the call
     */
    public static <T> T call(final String label, final Duration acceptTimeout, final Callable<T> task) {
        return call(label, acceptTimeout, task, null);
    }

    /**
     * {@link #call(String, Duration, Callable)} plus an abandon compensation: when the caller is
     * interrupted after the task started, {@code abandonCompensation} is scheduled on the EDT
     * (where a modal dialog's nested pump will run it, e.g. {@code dialog.dispose()}), completion
     * is still awaited, and the caller finally receives an {@link EdtDispatchException} with
     * {@link EdtDispatchException.Reason#INTERRUPTED}. The compensation must be idempotent and
     * safe to run on the EDT.
     *
     * @param <T> the element or value type
     * @param label the label
     * @param acceptTimeout the accept timeout
     * @param task the task
     * @param abandonCompensation the abandon compensation
     * @return the call
     */
    public static <T> T call(
            final String label,
            final Duration acceptTimeout,
            final Callable<T> task,
            final Runnable abandonCompensation) {
        return dispatch(label, acceptTimeout, task, abandonCompensation, false, false);
    }

    /**
     * {@link #call(String, Duration, Callable)} variant for boundaries whose contract propagates
     * checked task failures: an {@link Exception} thrown by the task is rethrown to the caller
     * unchanged instead of being wrapped in {@link IllegalStateException}. Dispatch failures
     * still surface as {@link EdtDispatchException}; runtime exceptions and errors propagate
     * unchanged either way.
     *
     * @param <T> the element or value type
     * @param label the label
     * @param acceptTimeout the accept timeout
     * @param task the task
     * @return the call exact
     * @throws java.lang.Exception if an error occurs
     */
    public static <T> T callExact(final String label, final Duration acceptTimeout, final Callable<T> task)
            throws Exception {
        return dispatch(label, acceptTimeout, task, null, true, false);
    }

    private static <T> T dispatch(
            final String label,
            final Duration acceptTimeout,
            final Callable<T> task,
            final Runnable abandonCompensation,
            final boolean exact,
            final boolean scopedDefault) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(acceptTimeout, "acceptTimeout");
        if (SwingUtilities.isEventDispatchThread()) {
            return runInline(label, task, exact);
        }
        final long startedNanos = System.nanoTime();
        try {
            return dispatchToEventThread(label, acceptTimeout, task, abandonCompensation, exact, scopedDefault);
        } finally {
            final long waited = System.nanoTime() - startedNanos;
            DISPATCH_COUNT.increment();
            DISPATCH_WAIT_NANOS.add(waited);
            final long[] mine = THREAD_COST.get();
            mine[0]++;
            mine[1] += waited;
            final long[] cost = LABEL_COST.computeIfAbsent(label, ignored -> new long[2]);
            synchronized (cost) {
                cost[0]++;
                cost[1] += waited;
            }
        }
    }

    /**
     * The costliest dispatch labels so far, as {@code label=calls/waitMs} entries, most expensive
     * first.
     *
     * @param limit how many labels to report
     * @param sinceMillisOnly skip labels whose total wait is below this threshold
     * @return immutable list of rendered entries
     */
    public static List<String> costliestLabels(final int limit, final long sinceMillisOnly) {
        return LABEL_COST.entrySet().stream()
                .map(entry -> {
                    final long[] cost = entry.getValue();
                    synchronized (cost) {
                        return new LabelCost(entry.getKey(), cost[0], cost[1]);
                    }
                })
                .filter(cost -> java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(cost.waitNanos()) >= sinceMillisOnly)
                .sorted(java.util.Comparator.comparingLong(LabelCost::waitNanos).reversed())
                .limit(limit)
                .map(cost -> cost.label() + "=" + cost.calls() + "/"
                        + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(cost.waitNanos()) + "ms")
                .toList();
    }

    private record LabelCost(String label, long calls, long waitNanos) {}

    /**
     * Immutable snapshot of the per-label dispatch cost, taken to measure a bounded window.
     *
     * @return label to {@code [calls, waitNanos]} snapshot
     */
    public static java.util.Map<String, long[]> labelSnapshot() {
        final java.util.Map<String, long[]> snapshot = new java.util.LinkedHashMap<>();
        LABEL_COST.forEach((label, cost) -> {
            synchronized (cost) {
                snapshot.put(label, new long[] {cost[0], cost[1]});
            }
        });
        return snapshot;
    }

    /**
     * Dispatch labels that grew since {@code baseline}, most expensive first.
     *
     * @param baseline snapshot taken before the measured window
     * @param limit how many labels to report
     * @return immutable list of {@code label=calls/waitMs} entries
     */
    public static List<String> costliestLabelsSince(final java.util.Map<String, long[]> baseline, final int limit) {
        final java.util.List<LabelCost> deltas = new java.util.ArrayList<>();
        LABEL_COST.forEach((label, cost) -> {
            final long[] before = baseline.getOrDefault(label, new long[] {0L, 0L});
            synchronized (cost) {
                final long calls = cost[0] - before[0];
                final long waitNanos = cost[1] - before[1];
                if (calls > 0L) {
                    deltas.add(new LabelCost(label, calls, waitNanos));
                }
            }
        });
        deltas.sort(java.util.Comparator.comparingLong(LabelCost::waitNanos).reversed());
        return deltas.stream()
                .limit(limit)
                .map(cost -> cost.label() + "=" + cost.calls() + "/"
                        + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(cost.waitNanos()) + "ms")
                .toList();
    }

    /**
     * Dispatch cost paid by the calling thread so far.
     *
     * @return that thread's off-EDT dispatch count and total wait
     */
    public static Contention threadContention() {
        final long[] mine = THREAD_COST.get();
        return new Contention(mine[0], java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(mine[1]));
    }

    /**
     * Cumulative off-EDT dispatch contention: how many round trips callers made and how much
     * wall time they spent blocked on them.
     *
     * <p>Startup attribution uses the delta across a plugin load wave: plugins that register UI
     * contributions synchronously serialize on this single thread, so a large share here means
     * the cost is host-thread hand-off rather than plugin work.</p>
     *
     * @return the contention
     */
    public static Contention contention() {
        return new Contention(
                DISPATCH_COUNT.sum(), java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(DISPATCH_WAIT_NANOS.sum()));
    }

    /**
     * Cumulative off-EDT dispatch contention.
     *
     * @param calls dispatches made from a non-EDT thread
     * @param waitMillis total wall time those callers spent waiting
     */
    public record Contention(long calls, long waitMillis) {}

    private static <T> T dispatchToEventThread(
            final String label,
            final Duration acceptTimeout,
            final Callable<T> task,
            final Runnable abandonCompensation,
            final boolean exact,
            final boolean scopedDefault) {
        final Queued<T> queued = new Queued<>(label, task, DeferredSemanticLifecycleScope.capture());
        SwingUtilities.invokeLater(queued);
        final boolean shortBound = EXITING.get() || (!scopedDefault && EDT_UNRESPONSIVE.get());
        final Duration bound = shortBound ? UNRESPONSIVE_ACCEPT_TIMEOUT : acceptTimeout;
        boolean interrupted = false;
        try {
            if (!queued.awaitStart(bound)) {
                if (tryAbandon(queued.state)) {
                    if (!shortBound && !scopedDefault && acceptTimeout.compareTo(breakerTripBound) >= 0) {
                        markEdtUnresponsive(label);
                    }
                    throw new EdtDispatchException(
                            shortBound
                                    ? EdtDispatchException.Reason.EDT_UNRESPONSIVE
                                    : EdtDispatchException.Reason.ACCEPT_TIMEOUT,
                            label,
                            label + " was not accepted by the EDT within " + bound.toMillis() + "ms");
                }
                // Lost the CAS: the task is RUNNING (or DONE) — fall through to completion.
            }
        } catch (InterruptedException interruptedWait) {
            if (tryAbandon(queued.state)) {
                Thread.currentThread().interrupt();
                throw new EdtDispatchException(
                        EdtDispatchException.Reason.INTERRUPTED,
                        label,
                        label + " was interrupted while queued for the EDT");
            }
            // The task started concurrently; defer the interrupt until it completes.
            interrupted = true;
        }
        return awaitCompletion(label, queued, abandonCompensation, interrupted, exact, WaitPolicy.FINISH_STARTED);
    }

    /**
     * Posts {@code task} on the EDT without blocking the caller; runs inline when already on the
     * EDT. A failure on the EDT is reported to {@link RuntimeDiagnostics} instead of surfacing
     * through the AWT uncaught-exception path, so a posted task never dies silently.
     *
     * @param label the label
     * @param task the task
     */
    public static void post(final String label, final Runnable task) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(task, "task");
        if (SwingUtilities.isEventDispatchThread()) {
            HostReadEpoch.enter();
            try {
                DeferredSemanticLifecycleScope.runWithSnapshot(DeferredSemanticLifecycleScope.emptySnapshot(), task);
            } finally {
                HostReadEpoch.exit();
            }
            return;
        }
        postDeferred(label, task);
    }

    /**
     * Always enqueues {@code task} for execution on a subsequent turn of the EDT event queue
     * without blocking the caller, even when invoked on the EDT. Execution runs inside a fresh
     * {@link HostReadEpoch} with an empty {@link DeferredSemanticLifecycleScope}, and non-fatal
     * failures are reported to {@link RuntimeDiagnostics} instead of escaping to the AWT uncaught
     * exception path.
     *
     * @param label diagnostic label carried by failures and log records
     * @param task work to execute on a subsequent EDT turn
     */
    public static void postDeferred(final String label, final Runnable task) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(task, "task");
        SwingUtilities.invokeLater(() -> {
            HostReadEpoch.enter();
            try {
                DeferredSemanticLifecycleScope.runWithSnapshot(DeferredSemanticLifecycleScope.emptySnapshot(), task);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.error(COMPONENT, label + " posted EDT task failed", failure);
            } finally {
                HostReadEpoch.exit();
            }
        });
    }

    /**
     * Internal controlled EDT enqueue entry point for runtime schedulers (such as
     * {@code RuntimeUiScheduler}) that own their own {@link HostReadEpoch}, cancellation token,
     * and completion-wait handshake.
     *
     * @param task scheduler-owned callback to enqueue onto the EDT
     */
    public static void enqueueScheduled(final Runnable task) {
        SwingUtilities.invokeLater(Objects.requireNonNull(task, "task"));
    }

    /**
     * Queues idempotent cleanup {@code task} on the EDT. When the task starts within the
     * acceptance bound the caller waits for completion (same failure propagation as
     * {@link #call}); on acceptance timeout, in unresponsive mode, or while the JVM is exiting,
     * the caller returns immediately and the queued task still runs exactly once when the EDT
     * drains — deferred failures are logged, never dropped silently.
     *
     * @param label the label
     * @param task the task
     */
    public static void runEventually(final String label, final Runnable task) {
        runEventually(label, DEFAULT_ACCEPT_TIMEOUT, task);
    }

    /**
     * {@link #runEventually(String, Runnable)} with an explicit acceptance bound.
     *
     * @param label the label
     * @param acceptTimeout the accept timeout
     * @param task the task
     */
    public static void runEventually(final String label, final Duration acceptTimeout, final Runnable task) {
        runCleanup(label, acceptTimeout, task, WaitPolicy.FINISH_STARTED);
    }

    /**
     * Allows an interrupted plugin teardown to stop waiting even after the EDT starts cleanup.
     * The timeout bounds acceptance only. The EDT still runs the cleanup exactly once.
     *
     * @param label the label
     * @param acceptTimeout the accept timeout
     * @param task the task
     * @return {@code true} if run eventually interruptibly succeeds
     */
    public static boolean runEventuallyInterruptibly(
            final String label, final Duration acceptTimeout, final Runnable task) {
        return runCleanup(label, acceptTimeout, task, WaitPolicy.INTERRUPTIBLE);
    }

    private enum WaitPolicy {
        FINISH_STARTED,
        INTERRUPTIBLE
    }

    private static boolean runCleanup(
            final String label, final Duration acceptTimeout, final Runnable task, final WaitPolicy policy) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(acceptTimeout, "acceptTimeout");
        if (SwingUtilities.isEventDispatchThread()) {
            HostReadEpoch.enter();
            try {
                DeferredSemanticLifecycleScope.runWithSnapshot(DeferredSemanticLifecycleScope.emptySnapshot(), task);
                return true;
            } finally {
                HostReadEpoch.exit();
            }
        }
        final Queued<Void> queued = new Queued<>(
                label,
                () -> {
                    task.run();
                    return null;
                },
                DeferredSemanticLifecycleScope.emptySnapshot());
        SwingUtilities.invokeLater(queued);
        if (EXITING.get() || EDT_UNRESPONSIVE.get()) {
            queued.callerGone.set(true);
            RuntimeDiagnostics.debug(
                    COMPONENT, label + " deferred while the EDT is unresponsive or the JVM is exiting");
            return false;
        }
        try {
            if (!queued.awaitStart(acceptTimeout)) {
                if (acceptTimeout.compareTo(breakerTripBound) >= 0) {
                    markEdtUnresponsive(label);
                }
                queued.callerGone.set(true);
                RuntimeDiagnostics.debug(
                        COMPONENT, label + " deferred: EDT did not accept within " + acceptTimeout.toMillis() + "ms");
                return false;
            }
        } catch (InterruptedException interruptedWait) {
            // The caller's lane must not stall; the cleanup still runs when the EDT drains.
            queued.callerGone.set(true);
            Thread.currentThread().interrupt();
            return false;
        }
        awaitCompletion(label, queued, null, false, false, policy);
        return !queued.callerGone.get();
    }

    /**
     * QUEUED -&gt; ABANDONED transition used to skip a queued task body. Package-private so the
     * state machine can be tested deterministically without timing races.
     */
    static boolean tryAbandon(final AtomicInteger state) {
        return state.compareAndSet(QUEUED, ABANDONED);
    }

    static boolean edtUnresponsiveForTesting() {
        return EDT_UNRESPONSIVE.get();
    }

    static void enterExitModeForTesting() {
        EXITING.set(true);
    }

    static void breakerTripBoundForTesting(final Duration bound) {
        breakerTripBound = Objects.requireNonNull(bound, "bound");
    }

    static void resetStateForTesting() {
        EDT_UNRESPONSIVE.set(false);
        EXITING.set(false);
        breakerTripBound = DEFAULT_ACCEPT_TIMEOUT;
        DEFAULT_ACCEPT_TIMEOUT_OVERRIDE.remove();
    }

    private static <T> T runInline(final String label, final Callable<T> task, final boolean exact) {
        // A dispatched body is its own host-read epoch: it may mutate the host, so
        // closing it marks any enclosing epoch as potentially stale.
        HostReadEpoch.enter();
        try {
            return task.call();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception checked) {
            if (exact) throwChecked(checked);
            throw new IllegalStateException(label + " host EDT operation failed", checked);
        } finally {
            HostReadEpoch.exit();
        }
    }

    /** Rethrows a checked task failure without a wrapper for {@code callExact} dispatches. */
    // Type-erased rethrow propagates checked task failures without wrapping.
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void throwChecked(final Throwable failure) throws E {
        throw (E) failure;
    }

    private static <T> T awaitCompletion(
            final String label,
            final Queued<T> queued,
            final Runnable abandonCompensation,
            final boolean alreadyInterrupted,
            final boolean exact,
            final WaitPolicy policy) {
        boolean interrupted = alreadyInterrupted;
        boolean compensated = false;
        boolean warned = false;
        final long waitStart = System.nanoTime();
        while (true) {
            // The acceptance wait may already have consumed an interrupt after the EDT
            // started. Compensate that handoff too, without requiring a second interrupt.
            if (interrupted && abandonCompensation != null && !compensated) {
                compensated = true;
                try {
                    SwingUtilities.invokeLater(abandonCompensation);
                } catch (RuntimeException rejected) {
                    RuntimeDiagnostics.warn(COMPONENT, label + " abandon compensation could not be scheduled");
                }
            }
            try {
                if (queued.awaitDone(COMPLETION_TICK_MILLIS)) {
                    break;
                }
            } catch (InterruptedException interruptedWait) {
                if (policy == WaitPolicy.INTERRUPTIBLE) {
                    queued.callerGone.set(true);
                    Thread.currentThread().interrupt();
                    return null;
                }
                interrupted = true;
            }
            if (!warned
                    && System.nanoTime() - waitStart >= TimeUnit.MILLISECONDS.toNanos(SLOW_COMPLETION_WARN_MILLIS)) {
                warned = true;
                final Thread edt = findEdtThread(queued.runningThread());
                final String stack = dumpThreadStack(edt);
                RuntimeDiagnostics.warn(
                        COMPONENT,
                        label + " is still running on the EDT after " + SLOW_COMPLETION_WARN_MILLIS
                                + "ms; wait continues to preserve host mutation correctness. EDT stack:\n"
                                + stack);
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (interrupted && abandonCompensation != null) {
            throw new EdtDispatchException(
                    EdtDispatchException.Reason.INTERRUPTED,
                    label,
                    label + " was abandoned by interrupt after starting on the EDT");
        }
        return queued.outcome(label, exact);
    }

    /**
     * Locates the AWT Event Dispatch Thread using the provided thread hint or thread inspection.
     *
     * @param hint the hint
     * @return the edt thread
     */
    public static Thread findEdtThread(final Thread hint) {
        if (hint != null && hint.isAlive()) {
            return hint;
        }
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && thread.getName().startsWith("AWT-EventQueue")) {
                return thread;
            }
        }
        return null;
    }

    /**
     * Formats a stack dump of the specified thread for diagnostic watchdogs.
     *
     * @param thread the thread
     * @return the dump thread stack
     */
    public static String dumpThreadStack(final Thread thread) {
        if (thread == null) {
            return "\t(EDT thread not found or already terminated)";
        }
        final StringBuilder builder = new StringBuilder();
        builder.append('\t')
                .append(thread.getName())
                .append(" (state=")
                .append(thread.getState())
                .append("):\n");
        for (final StackTraceElement element : thread.getStackTrace()) {
            builder.append("\t\tat ").append(element).append('\n');
        }
        return builder.toString().stripTrailing();
    }

    private static void markEdtUnresponsive(final String label) {
        if (!EDT_UNRESPONSIVE.compareAndSet(false, true)) {
            return;
        }
        RuntimeDiagnostics.warn(
                COMPONENT,
                label + " timed out waiting for EDT acceptance; subsequent dispatches use a "
                        + UNRESPONSIVE_ACCEPT_TIMEOUT.toMillis() + "ms bound until a probe completes");
        try {
            SwingUtilities.invokeLater(() -> {
                EDT_UNRESPONSIVE.set(false);
                RuntimeDiagnostics.debug(
                        COMPONENT, "EDT responsiveness probe completed; normal dispatch bounds restored");
            });
        } catch (RuntimeException rejected) {
            // The probe could not even be queued; let the next timeout re-trip the circuit.
            EDT_UNRESPONSIVE.set(false);
        }
    }

    private static final class Queued<T> implements Runnable {

        private final String label;
        private final Callable<T> task;
        private final DeferredSemanticLifecycleScope.Snapshot semanticScope;
        private final AtomicInteger state = new AtomicInteger(QUEUED);
        private final AtomicBoolean callerGone = new AtomicBoolean();
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch done = new CountDownLatch(1);
        private final AtomicReference<T> result = new AtomicReference<>();
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        private volatile Thread runningThread;

        private Queued(
                final String label,
                final Callable<T> task,
                final DeferredSemanticLifecycleScope.Snapshot semanticScope) {
            this.label = label;
            this.task = task;
            this.semanticScope = Objects.requireNonNull(semanticScope, "semanticScope");
        }

        @Override
        public void run() {
            if (!state.compareAndSet(QUEUED, RUNNING)) {
                RuntimeDiagnostics.debug(COMPONENT, label + " skipped on the EDT: dispatch was abandoned");
                done.countDown();
                return;
            }
            runningThread = Thread.currentThread();
            started.countDown();
            // One queued body is one host-read epoch: it may mutate the host, so a
            // frame keeps it coherent and its exit invalidates any enclosing epoch.
            HostReadEpoch.enter();
            try {
                result.set(DeferredSemanticLifecycleScope.callWithSnapshot(semanticScope, task));
            } catch (Throwable throwable) {
                // @containment-exempt: failure recorded before rethrowIfFatal so fatal Error reaches caller via
                // outcome()
                failure.set(throwable);
                FatalErrors.rethrowIfFatal(throwable);
            } finally {
                HostReadEpoch.exit();
                state.set(DONE);
                done.countDown();
            }
            final Throwable failed = failure.get();
            if (failed != null && callerGone.get()) {
                RuntimeDiagnostics.error(COMPONENT, label + " deferred EDT task failed safely", failed);
            }
        }

        private boolean awaitStart(final Duration bound) throws InterruptedException {
            final boolean startedNow = started.await(bound.toNanos(), TimeUnit.NANOSECONDS);
            return startedNow || state.get() == RUNNING || state.get() == DONE;
        }

        private boolean awaitDone(final long tickMillis) throws InterruptedException {
            return done.await(tickMillis, TimeUnit.MILLISECONDS);
        }

        Thread runningThread() {
            return runningThread;
        }

        private T outcome(final String label, final boolean exact) {
            final Throwable failed = failure.get();
            if (failed instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failed instanceof Error error) {
                throw error;
            }
            if (failed != null) {
                if (exact && failed instanceof Exception) {
                    throwChecked(failed);
                }
                throw new IllegalStateException(label + " host EDT operation failed", failed);
            }
            return result.get();
        }
    }
}
