package dev.turboism.performance;

import com.sun.management.OperatingSystemMXBean;
import dev.turboism.adapter.cubism.performance.PerformanceFpsHook;
import dev.turboism.adapter.cubism.performance.PerformanceFpsHookRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.performance.PerformanceProbeService;
import dev.turboism.sdk.performance.PerformanceSnapshot;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.panel.ChartDataRegistry;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runtime implementation of {@link PerformanceProbeService}: composes process
 * CPU (JDK {@link OperatingSystemMXBean}), JVM heap/non-heap memory
 * ({@link MemoryMXBean}), and FPS derived from the agent's renderScene
 * counter into snapshots, and runs the periodic sampling loop on a background
 * daemon thread. The renderScene counter hook is mounted while at least one
 * sampling registration is active and unmounted (bytecode restored and
 * verified) when the last registration closes.
 *
 * <p>While sampling, rolling series values are published to
 * {@link ChartDataRegistry} under the canonical chart ids
 * ({@link #CHART_CPU}, {@link #CHART_FPS}, {@link #CHART_HEAP},
 * {@link #CHART_NONHEAP}, {@link #CHART_MEMORY}, {@link #CHART_FRAMES},
 * {@link #CHART_GC}) so
 * embedded-panel {@code PanelView.Chart} components render the same data as
 * sampling consumers. GC totals come from the JVM garbage-collector MXBeans
 * as cumulative counters; the sampling tick diffs them against the previous
 * tick baseline and publishes the per-window pause (ms) as the GC Pause
 * series. Disk I/O stays unbound this phase.
 */
public final class RuntimePerformanceProbeService implements PerformanceProbeService, AutoCloseable {

    /** Chart cpu. */
    public static final String CHART_CPU = "cpu";
    /** Chart fps. */
    public static final String CHART_FPS = "fps";
    /** Chart heap. */
    public static final String CHART_HEAP = "heap";
    /** Chart nonheap. */
    public static final String CHART_NONHEAP = "nonheap";
    /** Chart memory. */
    public static final String CHART_MEMORY = "memory";
    /** Chart frames. */
    public static final String CHART_FRAMES = "frames";
    /** Chart gc. */
    public static final String CHART_GC = "gc";

    /** Series cpu. */
    public static final String SERIES_CPU = "CPU %";
    /** Series fps. */
    public static final String SERIES_FPS = "FPS";
    /** Series heap. */
    public static final String SERIES_HEAP = "JVM Heap";
    /** Series nonheap. */
    public static final String SERIES_NONHEAP = "JVM Non-Heap";
    /** Series frames. */
    public static final String SERIES_FRAMES = "Rendered Frames";
    /** Series gc pause. */
    public static final String SERIES_GC_PAUSE = "GC Pause";

    /** Rolling window capacity; the displayed window is the last maxPoints (>= 120 at 1s). */
    private static final int BUFFER_CAPACITY = 240;

    /** Consecutive invalid getProcessCpuLoad results before latching the time-delta fallback. */
    private static final int INVALID_CPU_LOAD_LATCH_THRESHOLD = 2;

    /**
     * Upper bound for a single {@code getProcessCpuLoad()} call before the probe is
     * latched off in favour of the {@code getProcessCpuTime()} delta.
     *
     * <p>On Windows the platform implementation collects a PDH query and measured
     * 65 ms per call on the reviewed host, while {@code getProcessCpuTime()} costs
     * under a microsecond. At a one-second sampling period the expensive query burns
     * roughly 6 % of one core for the whole session and inflates the very CPU figure
     * it reports, so the probe pays for itself on the first sample.</p>
     */
    private static final long CPU_LOAD_PROBE_BUDGET_NANOS = 2_000_000L;

    private final String pluginId;
    private final PermissionChecker permissionChecker;
    private final Clock clock;
    private final Object lifecycle = new Object();
    private final List<Subscription> consumers = new ArrayList<>();
    private final Map<String, RollingSeries> buffers = new LinkedHashMap<>();
    private ScheduledExecutorService sampler;
    private ScheduledFuture<?> samplingTask;
    private long samplingPeriodNanos;
    private long samplingGeneration;
    private boolean closed;
    private PerformanceFpsHook hook;
    private long lastTickNanos = -1L;
    private long lastRenderCalls = -1L;
    private long lastGcCollections = -1L;
    private long lastGcPauseMillis = -1L;
    private final OperatingSystemMXBean osBean;
    private boolean cpuLoadApiInvalid;
    private boolean cpuLoadApiTooSlow;
    private int invalidCpuLoadCount;
    private long lastCpuTimeNanos = -1L;
    private long lastCpuSampleNanos = -1L;

    /**
     * Creates a new {@code RuntimePerformanceProbeService} instance.
     *
     * @param pluginId the plugin id
     * @param permissionChecker the permission checker
     * @param clock the clock
     */
    public RuntimePerformanceProbeService(
            final String pluginId, final PermissionChecker permissionChecker, final Clock clock) {
        this(pluginId, permissionChecker, clock, ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class));
    }

    RuntimePerformanceProbeService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final Clock clock,
            final OperatingSystemMXBean osBean) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.osBean = Objects.requireNonNull(osBean, "osBean");
        for (String series :
                List.of(SERIES_CPU, SERIES_FPS, SERIES_HEAP, SERIES_NONHEAP, SERIES_FRAMES, SERIES_GC_PAUSE)) {
            buffers.put(series, new RollingSeries(BUFFER_CAPACITY));
        }
    }

    @Override
    public PerformanceSnapshot snapshot() {
        checkPermission();
        final long now = clock.millis();
        synchronized (lifecycle) {
            requireOpen();
            return buildSnapshot(now, renderCalls(), System.nanoTime());
        }
    }

    @Override
    public Registration sample(final Duration interval, final Consumer<PerformanceSnapshot> consumer) {
        checkPermission();
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(consumer, "consumer");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive");
        }
        final long intervalNanos;
        try {
            intervalNanos = interval.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("interval exceeds the supported nanosecond range", overflow);
        }
        synchronized (lifecycle) {
            requireOpen();
            final Subscription subscription = new Subscription(intervalNanos, consumer);
            consumers.add(subscription);
            try {
                if (sampler == null) startSampling();
                updateCadence();
                return subscription;
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: stops sampling before rethrowing with fatal error prioritized
                Throwable toThrow = failure;
                consumers.remove(subscription);
                subscription.cancel();
                if (consumers.isEmpty()) {
                    try {
                        stopSampling();
                    } catch (RuntimeException | Error cleanup) {
                        // @containment-exempt: cleanup failure merged, prioritizing fatal error
                        toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                    }
                }
                throw FatalErrors.propagate(toThrow);
            }
        }
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("Performance sampling service is closed");
    }

    private void startSampling() {
        if (hook != null) {
            throw new IllegalStateException("Previous performance hook cleanup is incomplete");
        }
        final long[] gc = gcCounters();
        lastGcCollections = gc[0];
        lastGcPauseMillis = gc[1];
        captureCpuBaseline();
        final PerformanceFpsHook published =
                PerformanceFpsHookRegistry.installed().orElse(null);
        if (published != null) {
            try {
                published.install();
                hook = published;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "performance", "Performance FPS hook disabled safely", failure);
            }
        }
        sampler = RuntimeThreads.serialTimer(
                RuntimeThreads.daemonThreadsWithFixedName("turboism-perf-stats-" + pluginId));
        lastRenderCalls = renderCalls();
        // The first window starts after hook installation: retransformation time
        // must never dilute the first FPS sample, and the window is monotonic.
        lastTickNanos = System.nanoTime();
    }

    /** Changes collection cadence without changing the mounted hook's ownership. */
    private void updateCadence() {
        final long period =
                consumers.stream().mapToLong(value -> value.intervalNanos).min().orElseThrow();
        if (samplingTask != null && period == samplingPeriodNanos) return;
        final long generation = samplingGeneration + 1;
        final long now = System.nanoTime();
        final long initialDelay = consumers.stream()
                .mapToLong(value -> Math.max(0L, value.nextDeliveryNanos - now))
                .min()
                .orElseThrow();
        final ScheduledFuture<?> replacement =
                // ast-grep-ignore: no-fixed-delay-polling (user-enabled performance probe frame-rate sampling)
                sampler.scheduleAtFixedRate(() -> tick(generation), initialDelay, period, TimeUnit.NANOSECONDS);
        if (samplingTask != null) samplingTask.cancel(false);
        samplingTask = replacement;
        samplingPeriodNanos = period;
        samplingGeneration = generation;
    }

    private void stopSampling() {
        samplingGeneration++;
        if (samplingTask != null) samplingTask.cancel(false);
        samplingTask = null;
        samplingPeriodNanos = 0L;
        final ScheduledExecutorService executor = sampler;
        sampler = null;
        if (executor != null) {
            executor.shutdownNow();
        }
        final PerformanceFpsHook mounted = hook;
        lastTickNanos = -1L;
        lastRenderCalls = -1L;
        lastGcCollections = -1L;
        lastGcPauseMillis = -1L;
        lastCpuTimeNanos = -1L;
        lastCpuSampleNanos = -1L;
        Throwable failure = null;
        try {
            if (mounted != null) {
                mounted.close();
                hook = null;
            }
        } catch (Throwable closeFailure) {
            FatalErrors.rethrowIfFatal(closeFailure);
            failure = closeFailure;
        } finally {
            unpublishCharts();
        }
        if (failure instanceof Error fatal) throw fatal;
        if (failure != null) {
            throw new IllegalStateException("performance sampling stopped but FPS hook restoration failed", failure);
        }
    }

    private void tick(final long generation) {
        // One executor serializes each sampling session. Do not let an in-flight callback
        // from a retired executor own admission to a replacement session.
        final long now = clock.millis();
        final PerformanceSnapshot snapshot;
        final double gcPauseWindowMillis;
        final List<Subscription> due = new ArrayList<>();
        synchronized (lifecycle) {
            if (closed || generation != samplingGeneration || consumers.isEmpty()) return;
            final long monotonicNow = System.nanoTime();
            for (Subscription subscription : consumers) {
                if (monotonicNow - subscription.nextDeliveryNanos >= 0L) {
                    // Keep the subscriber's phase instead of accumulating timer jitter.
                    // Missed periods are coalesced, never replayed as a callback burst.
                    final long lateness = monotonicNow - subscription.nextDeliveryNanos;
                    subscription.nextDeliveryNanos =
                            monotonicNow + subscription.intervalNanos - lateness % subscription.intervalNanos;
                    due.add(subscription);
                }
            }
            snapshot = buildSnapshot(now, renderCalls(), monotonicNow);
            lastTickNanos = monotonicNow;
            lastRenderCalls = snapshot.renderedFrames();
            gcPauseWindowMillis = lastGcPauseMillis < 0L
                    ? 0.0
                    : Math.max(0.0, (double) (snapshot.gcPauseMillis() - lastGcPauseMillis));
            lastGcCollections = snapshot.gcCollections();
            lastGcPauseMillis = snapshot.gcPauseMillis();
            // Publication belongs to the same generation as collection and cannot race close.
            appendBuffers(snapshot, gcPauseWindowMillis);
            publishCharts();
        }
        for (Subscription subscription : due) {
            final Consumer<PerformanceSnapshot> consumer = subscription.admit();
            if (consumer == null) continue;
            try {
                consumer.accept(snapshot);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "performance", "Performance sampling consumer failed safely", failure);
            }
        }
    }

    @Override
    public boolean isAvailable() {
        synchronized (lifecycle) {
            return !closed;
        }
    }

    @Override
    public void close() {
        synchronized (lifecycle) {
            closed = true;
            consumers.forEach(Subscription::cancel);
            consumers.clear();
            if (sampler != null || hook != null) {
                // A failed hook restoration keeps ownership here for a later close retry.
                stopSampling();
            }
        }
    }

    /** A callback admitted before cancellation may finish; no subsequent callback is admitted. */
    private final class Subscription implements Registration {
        private final long intervalNanos;
        private long nextDeliveryNanos;
        private Consumer<PerformanceSnapshot> consumer;

        private Subscription(final long intervalNanos, final Consumer<PerformanceSnapshot> consumer) {
            this.intervalNanos = intervalNanos;
            this.nextDeliveryNanos = System.nanoTime() + intervalNanos;
            this.consumer = consumer;
        }

        private synchronized Consumer<PerformanceSnapshot> admit() {
            return consumer;
        }

        private synchronized void cancel() {
            consumer = null;
        }

        @Override
        public void close() {
            synchronized (lifecycle) {
                if (!consumers.remove(this)) return;
                cancel();
                if (consumers.isEmpty()) stopSampling();
                else updateCadence();
            }
        }
    }

    private long renderCalls() {
        final PerformanceFpsHook active = hook;
        return active == null ? 0L : active.renderSceneCalls();
    }

    private PerformanceSnapshot buildSnapshot(final long now, final long calls, final long monotonicNow) {
        final double fps;
        final long renderedFrames = calls;
        if (lastTickNanos >= 0L && lastRenderCalls >= 0L) {
            final double windowSeconds = Math.max(0.001, (monotonicNow - lastTickNanos) / 1_000_000_000.0);
            fps = Math.max(0.0, (calls - lastRenderCalls) / windowSeconds);
        } else {
            fps = 0.0;
        }
        final MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        final MemoryUsage nonHeap = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
        final long[] gc = gcCounters();
        return new PerformanceSnapshot(
                now, processCpuPercent(), heap.getUsed(), nonHeap.getUsed(), fps, renderedFrames, 0L, 0L, gc[0], gc[1]);
    }

    /**
     * Sums collection count and collection time across all registered GC
     * MXBeans. Beans without a valid counter (-1) contribute zero so the
     * cumulative totals stay monotonic and fail closed.
     */
    private static long[] gcCounters() {
        long collections = 0L;
        long pauseMillis = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            final long count = bean.getCollectionCount();
            final long time = bean.getCollectionTime();
            collections += count < 0L ? 0L : count;
            pauseMillis += time < 0L ? 0L : time;
        }
        return new long[] {collections, pauseMillis};
    }

    /**
     * Process CPU percent in [0,100]. The JDK {@link OperatingSystemMXBean}
     * getProcessCpuLoad value is used while it is both valid and affordable; once it
     * reports invalid values (NaN/negative — e.g. the PDH query failure under
     * Wine/Proton) on two consecutive samples, or one call exceeds
     * {@link #CPU_LOAD_PROBE_BUDGET_NANOS}, the query is latched off and samples are
     * derived from getProcessCpuTime() deltas over monotonic elapsed time, normalized
     * by available processors. A sample with no prior baseline is 0; the next sample is
     * non-zero whenever process CPU time advanced.
     */
    private double processCpuPercent() {
        if (!cpuLoadApiInvalid && !cpuLoadApiTooSlow) {
            final long startedNanos = System.nanoTime();
            final double load = osBean.getProcessCpuLoad();
            final boolean overBudget = System.nanoTime() - startedNanos > CPU_LOAD_PROBE_BUDGET_NANOS;
            if (!Double.isNaN(load) && load >= 0.0) {
                if (overBudget) {
                    // Keep this real measurement, then never pay the query again: the
                    // delta path below is exact for the sampling interval and ~5 orders
                    // of magnitude cheaper on the reviewed Windows host.
                    cpuLoadApiTooSlow = true;
                    captureCpuBaseline();
                }
                return Math.min(100.0, load * 100.0);
            }
            if (++invalidCpuLoadCount < INVALID_CPU_LOAD_LATCH_THRESHOLD) {
                captureCpuBaseline();
                return 0.0;
            }
            cpuLoadApiInvalid = true;
        }
        return cpuPercentByTimeDelta();
    }

    private void captureCpuBaseline() {
        lastCpuTimeNanos = osBean.getProcessCpuTime();
        lastCpuSampleNanos = System.nanoTime();
    }

    private double cpuPercentByTimeDelta() {
        final long cpuTimeNanos = osBean.getProcessCpuTime();
        final long nowNanos = System.nanoTime();
        final long previousCpuTime = lastCpuTimeNanos;
        final long previousSample = lastCpuSampleNanos;
        lastCpuTimeNanos = cpuTimeNanos;
        lastCpuSampleNanos = nowNanos;
        if (cpuTimeNanos < 0L || previousCpuTime < 0L || previousSample < 0L) {
            return 0.0;
        }
        return cpuPercentFromDeltas(
                cpuTimeNanos - previousCpuTime,
                nowNanos - previousSample,
                Runtime.getRuntime().availableProcessors());
    }

    /** Process CPU percent from a CPU-time delta over an elapsed window. Package-private for focused tests. */
    static double cpuPercentFromDeltas(final long cpuTimeDeltaNanos, final long elapsedNanos, final int processors) {
        if (cpuTimeDeltaNanos <= 0L || elapsedNanos <= 0L || processors <= 0) {
            return 0.0;
        }
        return Math.min(100.0, (double) cpuTimeDeltaNanos / (double) elapsedNanos * 100.0 / processors);
    }

    private void appendBuffers(final PerformanceSnapshot snapshot, final double gcPauseWindowMillis) {
        buffers.get(SERIES_CPU).append(snapshot.cpuPercent());
        buffers.get(SERIES_FPS).append(snapshot.fps());
        buffers.get(SERIES_HEAP).append(bytesToMebibytes(snapshot.jvmHeapBytes()));
        buffers.get(SERIES_NONHEAP).append(bytesToMebibytes(snapshot.jvmNonHeapBytes()));
        buffers.get(SERIES_FRAMES).append((double) snapshot.renderedFrames());
        buffers.get(SERIES_GC_PAUSE).append(gcPauseWindowMillis);
    }

    private void publishCharts() {
        ChartDataRegistry.publish(CHART_CPU, chartData(SERIES_CPU));
        ChartDataRegistry.publish(CHART_FPS, chartData(SERIES_FPS));
        ChartDataRegistry.publish(CHART_HEAP, chartData(SERIES_HEAP));
        ChartDataRegistry.publish(CHART_NONHEAP, chartData(SERIES_NONHEAP));
        ChartDataRegistry.publish(
                CHART_MEMORY,
                new ChartDataRegistry.ChartData(List.of(
                        new ChartDataRegistry.ChartSeriesData(
                                SERIES_HEAP, buffers.get(SERIES_HEAP).snapshot()),
                        new ChartDataRegistry.ChartSeriesData(
                                SERIES_NONHEAP, buffers.get(SERIES_NONHEAP).snapshot()))));
        ChartDataRegistry.publish(CHART_FRAMES, chartData(SERIES_FRAMES));
        ChartDataRegistry.publish(CHART_GC, chartData(SERIES_GC_PAUSE));
    }

    private void unpublishCharts() {
        for (String chartId :
                List.of(CHART_CPU, CHART_FPS, CHART_HEAP, CHART_NONHEAP, CHART_MEMORY, CHART_FRAMES, CHART_GC)) {
            ChartDataRegistry.unpublish(chartId);
        }
    }

    private ChartDataRegistry.ChartData chartData(final String seriesName) {
        return new ChartDataRegistry.ChartData(List.of(new ChartDataRegistry.ChartSeriesData(
                seriesName, buffers.get(seriesName).snapshot())));
    }

    private static double bytesToMebibytes(final long bytes) {
        return bytes / (1024.0 * 1024.0);
    }

    private void checkPermission() {
        permissionChecker.check(PermissionIds.TURBOISM_PERFORMANCE_STATS_READ, "performance.stats.read");
    }

    private static final class RollingSeries {
        private final int capacity;
        private final ArrayDeque<Double> values = new ArrayDeque<>();

        private RollingSeries(final int capacity) {
            this.capacity = capacity;
        }

        private synchronized void append(final double value) {
            if (values.size() == capacity) {
                values.removeFirst();
            }
            values.addLast(value);
        }

        private synchronized List<Double> snapshot() {
            return List.copyOf(values);
        }
    }
}
