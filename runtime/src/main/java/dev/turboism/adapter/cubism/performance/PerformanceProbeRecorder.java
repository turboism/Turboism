package dev.turboism.adapter.cubism.performance;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;

/**
 * Accumulates probe timings written from the Cubism render thread and core workflow threads.
 *
 * <p>Counters are lock-free atomics, so the enter/exit path adds no blocking to host
 * code. Capture is a toggle: only one {@link #startCapture()} can win, and starting
 * resets all metrics. Because a call may be in flight when capture stops,
 * {@link #awaitQuiescence(long)} lets a reporter wait for the outstanding exits before
 * taking a snapshot.</p>
 *
 * <p>For core workflow metrics ({@link PerformanceProbeMetric#isCoreWorkflow()}), the
 * recorder also captures baseline and peak memory deltas in MiB across each workflow
 * invocation, combining enter/exit readings with periodic samples pushed via
 * {@link #observeMemorySample(ProcessMemorySampler.MemorySample)}.</p>
 *
 * <p>Any failure inside the probe calls {@link #fail()}, which stops capture rather
 * than risk skewed or unsafe measurement.</p>
 */
public final class PerformanceProbeRecorder {

    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final double NANOS_PER_MILLI_DOUBLE = 1_000_000.0;
    private static final long QUIESCENCE_PARK_NANOS = 1_000_000L;

    private final ProcessMemorySampler memorySampler;
    private final AtomicBoolean capturing = new AtomicBoolean();
    private final AtomicLong inFlight = new AtomicLong();
    private volatile long captureGeneration;
    private final EnumMap<PerformanceProbeMetric, Metric> metrics = new EnumMap<>(PerformanceProbeMetric.class);
    private final EnumMap<PerformanceProbeMetric, WorkflowState> workflows =
            new EnumMap<>(PerformanceProbeMetric.class);
    private final Set<ActiveWorkflowFrame> activeWorkflows = ConcurrentHashMap.newKeySet();
    private final CopyOnWriteArrayList<Runnable> workflowActivityListeners = new CopyOnWriteArrayList<>();
    private final ThreadLocal<Deque<ActiveWorkflowFrame>> threadWorkflowStack =
            ThreadLocal.withInitial(ArrayDeque::new);
    private final LongAdder failures = new LongAdder();
    private final LongAdder oomCount = new LongAdder();
    private final LongAdder renderSceneCalls = new LongAdder();

    /** Creates a recorder backed by the default platform {@link ProcessMemorySampler}. */
    public PerformanceProbeRecorder() {
        this(new ProcessMemorySampler());
    }

    /**
     * Creates a recorder backed by a custom {@link ProcessMemorySampler}, primarily for tests.
     *
     * @param memorySampler point-in-time memory sampler used for core workflow memory deltas
     */
    public PerformanceProbeRecorder(final ProcessMemorySampler memorySampler) {
        this.memorySampler = Objects.requireNonNull(memorySampler, "memorySampler");
        for (PerformanceProbeMetric metric : PerformanceProbeMetric.values()) {
            metrics.put(metric, new Metric());
            if (metric.isCoreWorkflow()) {
                workflows.put(metric, new WorkflowState());
            }
        }
    }

    ProcessMemorySampler memorySampler() {
        return memorySampler;
    }

    AutoCloseable addWorkflowActivityListener(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        workflowActivityListeners.add(listener);
        return () -> workflowActivityListeners.remove(listener);
    }

    private void notifyWorkflowActivity() {
        for (final Runnable listener : workflowActivityListeners) {
            try {
                listener.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    /**
     * Begins a capture window only after the previous window has drained, clearing metrics
     * and failures before publishing admission. The cumulative renderScene count is not reset.
     *
     * @return {@code true} when this call started the capture; {@code false} when a
     *     capture was already running, in which case nothing was reset
     */
    public synchronized boolean startCapture() {
        if (capturing.get() || inFlight.get() != 0L) return false;
        captureGeneration++;
        metrics.values().forEach(Metric::reset);
        workflows.values().forEach(WorkflowState::reset);
        activeWorkflows.clear();
        failures.reset();
        oomCount.reset();
        capturing.set(true);
        return true;
    }

    /**
     * Ends the capture window. Calls already inside an instrumented method may still
     * record their exit, so accumulated values keep changing briefly; use
     * {@link #awaitQuiescence(long)} before snapshotting. Idempotent.
     */
    public synchronized void stopCapture() {
        capturing.set(false);
    }

    /**
     * Waits for every instrumented call that already entered to finish, parking in 1 ms
     * steps rather than spinning so the render thread keeps its core.
     *
     * @param timeoutMillis how long to wait at most
     * @return {@code true} when no calls are in flight; {@code false} when the deadline
     *     passed first, meaning a snapshot taken now may still change
     */
    public boolean awaitQuiescence(final long timeoutMillis) {
        final long deadline = System.nanoTime() + timeoutMillis * NANOS_PER_MILLI;
        while (inFlight.get() != 0L && System.nanoTime() < deadline) {
            // Bounded park instead of a tight spin: the reporter thread must not
            // burn a CPU core while waiting for late exits.
            LockSupport.parkNanos(QUIESCENCE_PARK_NANOS);
        }
        return inFlight.get() == 0L;
    }

    /**
     * Records that the probe itself misbehaved and stops the capture, so a damaged
     * measurement is never reported as a good one. The failure count survives into the
     * snapshot.
     */
    public void fail() {
        failures.increment();
        stopCapture();
    }

    /** Records an observed {@link OutOfMemoryError} occurrence during the capture window. */
    public void recordOutOfMemoryError() {
        oomCount.increment();
    }

    /**
     * @return total number of {@link OutOfMemoryError} occurrences recorded during this capture window
     */
    public long oomCount() {
        return oomCount.sum();
    }

    /**
     * @return number of core workflow invocations currently in flight
     */
    public int activeWorkflowCount() {
        return activeWorkflows.size();
    }

    /**
     * Feeds a periodic memory sample to any in-flight core workflow invocations so transient
     * mid-workflow memory peaks are captured even if memory is reclaimed before workflow exit.
     *
     * @param sample point-in-time memory reading
     */
    public void observeMemorySample(final ProcessMemorySampler.MemorySample sample) {
        if (sample == null || activeWorkflows.isEmpty()) {
            return;
        }
        for (final ActiveWorkflowFrame frame : activeWorkflows) {
            frame.observe(sample);
        }
    }

    /**
     * Cumulative real-time renderScene call counter. Incremented on every
     * RENDER_SCENE entry regardless of {@link #startCapture() capture state},
     * so FPS can be derived as calls per wall-clock window while the probe is
     * installed but not capturing. Never reset by the capture lifecycle.
     *
     * @return the render scene calls
     */
    public long renderSceneCalls() {
        return renderSceneCalls.sum();
    }

    long enter(final PerformanceProbeMetric metric) {
        if (metric == PerformanceProbeMetric.RENDER_SCENE) {
            renderSceneCalls.increment();
        }
        final long generation = captureGeneration;
        if (!capturing.get()) return 0L;
        inFlight.incrementAndGet();
        if (!capturing.get() || generation != captureGeneration) {
            inFlight.decrementAndGet();
            return 0L;
        }
        final Metric state = metrics.get(metric);
        final long call = state.calls.incrementAndGet();
        if ((call - 1L) % metric.sampleEvery() != 0L) return Long.MIN_VALUE;
        state.sampled.increment();
        if (metric.isCoreWorkflow()) {
            final ActiveWorkflowFrame frame = new ActiveWorkflowFrame(metric, memorySampler.sampleNonBlocking());
            activeWorkflows.add(frame);
            threadWorkflowStack.get().push(frame);
            notifyWorkflowActivity();
        }
        return System.nanoTime();
    }

    void exit(final PerformanceProbeMetric metric, final long started) {
        try {
            if (started > 0L) {
                final long elapsed = Math.max(0L, System.nanoTime() - started);
                final Metric state = metrics.get(metric);
                state.totalNanos.add(elapsed);
                state.maxNanos.accumulateAndGet(elapsed, Math::max);
                state.latency.record(elapsed);
                if (metric.isCoreWorkflow()) {
                    completeWorkflow(metric, elapsed);
                }
            }
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private void completeWorkflow(final PerformanceProbeMetric metric, final long elapsedNanos) {
        final Deque<ActiveWorkflowFrame> stack = threadWorkflowStack.get();
        final ActiveWorkflowFrame frame = popMatchingFrame(stack, metric);
        long peakDeltaBytes = 0L;
        if (frame != null) {
            activeWorkflows.remove(frame);
            frame.observe(memorySampler.sampleNonBlocking());
            peakDeltaBytes = frame.peakDeltaBytes();
        }
        if (stack.isEmpty()) {
            threadWorkflowStack.remove();
        }
        final WorkflowState workflow = workflows.get(metric);
        if (workflow != null) {
            workflow.record(elapsedNanos, peakDeltaBytes);
        }
        notifyWorkflowActivity();
    }

    private static ActiveWorkflowFrame popMatchingFrame(
            final Deque<ActiveWorkflowFrame> stack, final PerformanceProbeMetric metric) {
        final ActiveWorkflowFrame top = stack.peek();
        if (top != null && top.metric == metric) {
            return stack.pop();
        }
        for (final var iterator = stack.iterator(); iterator.hasNext(); ) {
            final ActiveWorkflowFrame candidate = iterator.next();
            if (candidate.metric == metric) {
                iterator.remove();
                return candidate;
            }
        }
        return null;
    }

    /**
     * @return an immutable copy of every metric counters plus the failure count, taken
     *     without stopping the capture; values are only mutually consistent once
     *     {@link #awaitQuiescence(long)} has confirmed quiescence
     */
    public Snapshot snapshot() {
        return snapshot(null);
    }

    /**
     * Captures an immutable snapshot of all metric counters, core workflow latency telemetry, and
     * an optional {@code runtime-peak-memory} session snapshot.
     *
     * @param runtimeMemory optional runtime memory session telemetry, or {@code null}
     * @return immutable {@link Snapshot}
     */
    public Snapshot snapshot(final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot runtimeMemory) {
        return snapshot(runtimeMemory, null);
    }

    /**
     * Captures an immutable snapshot of all metric counters, core workflow latency telemetry, an
     * optional {@code runtime-peak-memory} session snapshot, and an optional
     * {@code host-startup-time} timeline snapshot.
     *
     * @param runtimeMemory   optional runtime memory session telemetry, or {@code null}
     * @param startupTimeline optional host startup timeline snapshot, or {@code null}
     * @return immutable {@link Snapshot}
     */
    public Snapshot snapshot(
            final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot runtimeMemory,
            final PerformanceProbeStartupTimeline.Snapshot startupTimeline) {
        final EnumMap<PerformanceProbeMetric, MetricSnapshot> copy = new EnumMap<>(PerformanceProbeMetric.class);
        metrics.forEach((metric, value) -> copy.put(metric, value.snapshot()));
        return new Snapshot(Map.copyOf(copy), failures.sum(), workflowSnapshot(), runtimeMemory, startupTimeline);
    }

    private CoreWorkflowTelemetrySnapshot workflowSnapshot() {
        final Map<String, WorkflowReading> readings = new LinkedHashMap<>();
        long combinedNanos = 0L;
        for (final Map.Entry<PerformanceProbeMetric, WorkflowState> entry : workflows.entrySet()) {
            final WorkflowState state = entry.getValue();
            final long totalNanos = state.totalNanos.sum();
            combinedNanos += totalNanos;
            readings.put(
                    entry.getKey().coreWorkflowKey(),
                    new WorkflowReading(
                            state.invocations.sum(),
                            totalNanos / NANOS_PER_MILLI_DOUBLE,
                            state.maxNanos.get() / NANOS_PER_MILLI_DOUBLE,
                            ProcessMemorySampler.bytesToMebibytes(state.peakMemoryDeltaBytes.get())));
        }
        return new CoreWorkflowTelemetrySnapshot(combinedNanos / NANOS_PER_MILLI_DOUBLE, Map.copyOf(readings));
    }

    /**
     * One immutable reading of the whole recorder.
     *
     * @param metrics         per-metric counters, one entry for every
     *                        {@link PerformanceProbeMetric}
     * @param failures        how many probe failures occurred during the capture; any non-zero
     *                        value means the capture was cut short
     * @param coreWorkflows   aggregated {@code core-workflow-latency} telemetry across the four
     *                        core Cubism Editor workflows, or {@code null} for legacy snapshots
     * @param runtimeMemory   aggregated {@code runtime-peak-memory} telemetry for the session,
     *                        or {@code null} when memory session monitoring was not active
     * @param startupTimeline structured {@code host-startup-time} milestones measured from
     *                        {@code timelineStartNanos}, or {@code null} when absent
     */
    public record Snapshot(
            Map<PerformanceProbeMetric, MetricSnapshot> metrics,
            long failures,
            CoreWorkflowTelemetrySnapshot coreWorkflows,
            PerformanceProbeMemoryTracker.RuntimeMemorySnapshot runtimeMemory,
            PerformanceProbeStartupTimeline.Snapshot startupTimeline) {

        /**
         * Creates a legacy counter-only reading with no workflow, memory, or startup timeline
         * telemetry.
         *
         * @param metrics  per-metric counters, one entry for every {@link PerformanceProbeMetric}
         * @param failures how many probe failures occurred during the capture
         */
        public Snapshot(final Map<PerformanceProbeMetric, MetricSnapshot> metrics, final long failures) {
            this(metrics, failures, null, null, null);
        }

        /**
         * Creates a reading with optional workflow and memory telemetry and no startup timeline.
         *
         * @param metrics       per-metric counters, one entry for every
         *                      {@link PerformanceProbeMetric}
         * @param failures      how many probe failures occurred during the capture
         * @param coreWorkflows aggregated core workflow telemetry, or {@code null}
         * @param runtimeMemory aggregated runtime memory telemetry, or {@code null}
         */
        public Snapshot(
                final Map<PerformanceProbeMetric, MetricSnapshot> metrics,
                final long failures,
                final CoreWorkflowTelemetrySnapshot coreWorkflows,
                final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot runtimeMemory) {
            this(metrics, failures, coreWorkflows, runtimeMemory, null);
        }
    }

    /**
     * Aggregated {@code core-workflow-latency} telemetry across the four core workflows.
     *
     * @param combinedWallClockLatencyMs summed wall-clock latency in milliseconds across all four workflows
     * @param workflows                  per-workflow readings keyed by canonical workflow name
     */
    public record CoreWorkflowTelemetrySnapshot(
            double combinedWallClockLatencyMs, Map<String, WorkflowReading> workflows) {}

    /**
     * Wall-clock latency and peak memory delta reading for one core Cubism Editor workflow.
     *
     * @param invocations           number of completed invocations recorded during the capture window
     * @param wallClockLatencyMs    total wall-clock latency in milliseconds across invocations
     * @param maxWallClockLatencyMs maximum single-invocation wall-clock latency in milliseconds
     * @param peakMemoryDeltaMiB    maximum observed positive memory delta in MiB during an invocation
     */
    public record WorkflowReading(
            long invocations, double wallClockLatencyMs, double maxWallClockLatencyMs, double peakMemoryDeltaMiB) {}

    /**
     * Counters for one metric within a capture window.
     *
     * @param calls      how many times the instrumented method was entered while capturing
     * @param sampled    how many of those calls were actually timed; for sampled metrics
     *                   this is roughly {@code calls / sampleEvery}
     * @param totalNanos summed elapsed time over the sampled calls only - divide by
     *                   {@code sampled}, not {@code calls}, for a mean
     * @param maxNanos   the longest single sampled call, or {@code 0} when nothing was sampled
     * @param latency    fixed-bucket estimates over completed sampled calls, including failures
     */
    public record MetricSnapshot(long calls, long sampled, long totalNanos, long maxNanos, LatencySnapshot latency) {
        /**
         * Creates a legacy counter-only reading with no histogram observations.
         *
         * @param calls the calls
         * @param sampled the sampled
         * @param totalNanos the total nanos
         * @param maxNanos the max nanos
         */
        public MetricSnapshot(final long calls, final long sampled, final long totalNanos, final long maxNanos) {
            this(calls, sampled, totalNanos, maxNanos, new LatencySnapshot(0, 0, 0, 0));
        }
    }

    /**
     * Conservative base-2 bucket upper bounds, not exact percentiles or GPU timing.
     *
     * @param samples completed timing observations; excludes unsampled calls
     * @param p50UpperBoundNanos upper bound for the sampled median
     * @param p95UpperBoundNanos upper bound for the sampled 95th percentile
     * @param p99UpperBoundNanos upper bound for the sampled 99th percentile
     */
    public record LatencySnapshot(
            long samples, long p50UpperBoundNanos, long p95UpperBoundNanos, long p99UpperBoundNanos) {}

    private static final class ActiveWorkflowFrame {
        private final PerformanceProbeMetric metric;
        private final boolean trackRss;
        private final long baselineBytes;
        private final AtomicLong peakBytes;

        private ActiveWorkflowFrame(
                final PerformanceProbeMetric metric, final ProcessMemorySampler.MemorySample baseline) {
            this.metric = metric;
            this.trackRss = baseline.hasProcessRss();
            this.baselineBytes = trackRss ? baseline.processRssBytes() : baseline.totalJvmBytes();
            this.peakBytes = new AtomicLong(baselineBytes);
        }

        private void observe(final ProcessMemorySampler.MemorySample sample) {
            if (sample == null) {
                return;
            }
            if (trackRss && !sample.hasProcessRss()) {
                return;
            }
            final long observed = trackRss ? sample.processRssBytes() : sample.totalJvmBytes();
            peakBytes.accumulateAndGet(observed, Math::max);
        }

        private long peakDeltaBytes() {
            return Math.max(0L, peakBytes.get() - baselineBytes);
        }
    }

    private static final class WorkflowState {
        private final LongAdder invocations = new LongAdder();
        private final LongAdder totalNanos = new LongAdder();
        private final AtomicLong maxNanos = new AtomicLong();
        private final AtomicLong peakMemoryDeltaBytes = new AtomicLong();

        private void record(final long elapsedNanos, final long peakDeltaBytes) {
            invocations.increment();
            totalNanos.add(elapsedNanos);
            maxNanos.accumulateAndGet(elapsedNanos, Math::max);
            peakMemoryDeltaBytes.accumulateAndGet(peakDeltaBytes, Math::max);
        }

        private void reset() {
            invocations.reset();
            totalNanos.reset();
            maxNanos.set(0L);
            peakMemoryDeltaBytes.set(0L);
        }
    }

    private static final class Metric {
        private final AtomicLong calls = new AtomicLong();
        private final LongAdder sampled = new LongAdder();
        private final LongAdder totalNanos = new LongAdder();
        private final AtomicLong maxNanos = new AtomicLong();
        private final PerformanceLatencyHistogram latency = new PerformanceLatencyHistogram();

        private void reset() {
            calls.set(0L);
            sampled.reset();
            totalNanos.reset();
            maxNanos.set(0L);
            latency.reset();
        }

        private MetricSnapshot snapshot() {
            return new MetricSnapshot(calls.get(), sampled.sum(), totalNanos.sum(), maxNanos.get(), latency.snapshot());
        }
    }
}
