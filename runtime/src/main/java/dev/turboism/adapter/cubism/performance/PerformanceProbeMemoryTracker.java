package dev.turboism.adapter.cubism.performance;

import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.EventQueue;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Aggregates {@code runtime-peak-memory} telemetry across a Cubism Editor performance probe session.
 *
 * <p>Tracks:</p>
 * <ul>
 *   <li>Steady-state (idle) and peak memory usage in MiB across JVM heap, JVM non-heap, combined
 *       JVM memory, and native/process RSS (degrading gracefully when RSS is unavailable).</li>
 *   <li>{@link OutOfMemoryError} occurrences observed during the session.</li>
 *   <li>Swing Event Dispatch Thread (EDT) freezes/stalls via a non-blocking ping/ack state machine
 *       whose dispatcher is injectable for deterministic headless unit tests.</li>
 * </ul>
 */
public final class PerformanceProbeMemoryTracker {

    /** Default EDT stall threshold in milliseconds above which a stall is classified as a freeze. */
    public static final long DEFAULT_EDT_FREEZE_THRESHOLD_MS = 500L;

    private static final int MAX_RETAINED_SAMPLES = 4096;
    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final long edtFreezeThresholdMs;
    private final EdtDispatcher edtDispatcher;

    private final Object lock = new Object();
    private long totalSamples;
    private long peakHeapBytes;
    private long peakNonHeapBytes;
    private long peakJvmTotalBytes;
    private long peakRssBytes = ProcessMemorySampler.UNAVAILABLE_BYTES;
    private boolean rssAvailable;

    private final BoundedLongBuffer idleHeapSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer idleNonHeapSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer idleJvmTotalSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer idleRssSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);

    private final BoundedLongBuffer allHeapSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer allNonHeapSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer allJvmTotalSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);
    private final BoundedLongBuffer allRssSamples = new BoundedLongBuffer(MAX_RETAINED_SAMPLES);

    private final AtomicLong oomCount = new AtomicLong();

    private final Object edtLock = new Object();
    private boolean edtProbeDisabled;
    private boolean edtPingInFlight;
    private long edtPingSentNanos;
    private boolean edtCurrentStallCounted;
    private final AtomicBoolean edtPingCompleted = new AtomicBoolean();
    private final AtomicLong edtPingCompletedNanos = new AtomicLong();
    private long edtFreezeCount;
    private long edtMaxStallMs;

    /** Creates a tracker with the default 500 ms EDT freeze threshold and Swing {@link EventQueue} dispatcher. */
    public PerformanceProbeMemoryTracker() {
        this(DEFAULT_EDT_FREEZE_THRESHOLD_MS, EventQueue::invokeLater);
    }

    /**
     * Creates a tracker with a custom EDT freeze threshold and dispatcher.
     *
     * @param edtFreezeThresholdMs stall duration in milliseconds at or above which an EDT stall counts as a freeze
     * @param edtDispatcher        dispatcher used to schedule EDT liveness pings
     */
    public PerformanceProbeMemoryTracker(final long edtFreezeThresholdMs, final EdtDispatcher edtDispatcher) {
        if (edtFreezeThresholdMs <= 0L) {
            throw new IllegalArgumentException("edtFreezeThresholdMs must be positive");
        }
        this.edtFreezeThresholdMs = edtFreezeThresholdMs;
        this.edtDispatcher = Objects.requireNonNull(edtDispatcher, "edtDispatcher");
    }

    /** Resets all accumulated memory, OOM, and EDT freeze counters for a new capture window. */
    public void reset() {
        synchronized (lock) {
            totalSamples = 0L;
            peakHeapBytes = 0L;
            peakNonHeapBytes = 0L;
            peakJvmTotalBytes = 0L;
            peakRssBytes = ProcessMemorySampler.UNAVAILABLE_BYTES;
            rssAvailable = false;
            idleHeapSamples.reset();
            idleNonHeapSamples.reset();
            idleJvmTotalSamples.reset();
            idleRssSamples.reset();
            allHeapSamples.reset();
            allNonHeapSamples.reset();
            allJvmTotalSamples.reset();
            allRssSamples.reset();
        }
        oomCount.set(0L);
        synchronized (edtLock) {
            edtProbeDisabled = false;
            edtPingInFlight = false;
            edtPingSentNanos = 0L;
            edtCurrentStallCounted = false;
            edtPingCompleted.set(false);
            edtPingCompletedNanos.set(0L);
            edtFreezeCount = 0L;
            edtMaxStallMs = 0L;
        }
    }

    /**
     * Records a memory sample into both peak and steady-state accumulators.
     *
     * @param sample point-in-time memory reading
     * @param idle   {@code true} when no core workflow is currently executing
     */
    public void recordSample(final ProcessMemorySampler.MemorySample sample, final boolean idle) {
        Objects.requireNonNull(sample, "sample");
        final long heap = sample.jvmHeapBytes();
        final long nonHeap = sample.jvmNonHeapBytes();
        final long jvmTotal = sample.totalJvmBytes();
        final boolean hasRss = sample.hasProcessRss();
        final long rss = sample.processRssBytes();

        synchronized (lock) {
            totalSamples++;
            if (heap > peakHeapBytes) {
                peakHeapBytes = heap;
            }
            if (nonHeap > peakNonHeapBytes) {
                peakNonHeapBytes = nonHeap;
            }
            if (jvmTotal > peakJvmTotalBytes) {
                peakJvmTotalBytes = jvmTotal;
            }
            allHeapSamples.add(heap);
            allNonHeapSamples.add(nonHeap);
            allJvmTotalSamples.add(jvmTotal);
            if (idle) {
                idleHeapSamples.add(heap);
                idleNonHeapSamples.add(nonHeap);
                idleJvmTotalSamples.add(jvmTotal);
            }
            if (hasRss) {
                rssAvailable = true;
                if (rss > peakRssBytes) {
                    peakRssBytes = rss;
                }
                allRssSamples.add(rss);
                if (idle) {
                    idleRssSamples.add(rss);
                }
            }
        }
    }

    /**
     * Records an observed {@link OutOfMemoryError} occurrence during the session.
     */
    public void recordOutOfMemoryError() {
        oomCount.incrementAndGet();
    }

    /**
     * Inspects a throwable and its cause chain, recording an OOM occurrence if any link is an
     * {@link OutOfMemoryError}.
     *
     * @param throwable the throwable to inspect
     * @return {@code true} if an {@link OutOfMemoryError} was found and recorded
     */
    public boolean recordIfOutOfMemory(final Throwable throwable) {
        Throwable cursor = throwable;
        int depth = 0;
        while (cursor != null && depth < 16) {
            if (cursor instanceof OutOfMemoryError) {
                recordOutOfMemoryError();
                return true;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return false;
    }

    /**
     * Polls Swing EDT responsiveness at the supplied monotonic timestamp.
     *
     * <p>If no ping is currently in flight, dispatches a lightweight ping onto the EDT. If a
     * previous ping completed, records its round-trip stall duration. If a previous ping is still
     * blocked on the EDT, updates the ongoing stall duration and counts at most one freeze per
     * stall episode.</p>
     *
     * @param nowNanos current monotonic timestamp from {@link System#nanoTime()}
     */
    public void pollEdt(final long nowNanos) {
        synchronized (edtLock) {
            if (edtProbeDisabled) {
                return;
            }
            if (edtPingInFlight) {
                if (edtPingCompleted.get()) {
                    final long completedAt = edtPingCompletedNanos.get();
                    final long stallMs = Math.max(0L, (completedAt - edtPingSentNanos) / NANOS_PER_MILLI);
                    observeStallMillisLocked(stallMs);
                    edtPingInFlight = false;
                    edtCurrentStallCounted = false;
                } else {
                    final long elapsedMs = Math.max(0L, (nowNanos - edtPingSentNanos) / NANOS_PER_MILLI);
                    if (elapsedMs >= edtFreezeThresholdMs) {
                        observeStallMillisLocked(elapsedMs);
                    }
                    return;
                }
            }
            edtPingCompleted.set(false);
            edtPingCompletedNanos.set(0L);
            edtPingSentNanos = nowNanos;
            edtCurrentStallCounted = false;
            edtPingInFlight = true;
            try {
                edtDispatcher.dispatch(() -> {
                    edtPingCompletedNanos.set(System.nanoTime());
                    edtPingCompleted.set(true);
                });
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                edtPingInFlight = false;
                edtProbeDisabled = true;
            }
        }
    }

    /**
     * Directly records an observed EDT stall duration in milliseconds (primarily for testing or
     * external EDT observers).
     *
     * @param stallMillis observed stall duration in milliseconds
     */
    public void recordEdtStallMillis(final long stallMillis) {
        if (stallMillis < 0L) {
            return;
        }
        synchronized (edtLock) {
            if (stallMillis > edtMaxStallMs) {
                edtMaxStallMs = stallMillis;
            }
            if (stallMillis >= edtFreezeThresholdMs) {
                edtFreezeCount++;
            }
        }
    }

    private void observeStallMillisLocked(final long stallMs) {
        if (stallMs > edtMaxStallMs) {
            edtMaxStallMs = stallMs;
        }
        if (stallMs >= edtFreezeThresholdMs && !edtCurrentStallCounted) {
            edtFreezeCount++;
            edtCurrentStallCounted = true;
        }
    }

    /**
     * Produces an immutable snapshot of all aggregated {@code runtime-peak-memory} telemetry.
     *
     * @return immutable {@link RuntimeMemorySnapshot}
     */
    public RuntimeMemorySnapshot snapshot() {
        final long samples;
        final boolean hasRss;
        final MemoryBreakdown steadyState;
        final MemoryBreakdown peak;
        synchronized (lock) {
            samples = totalSamples;
            hasRss = rssAvailable;
            final boolean useIdle = idleHeapSamples.size() > 0;
            final double steadyHeap =
                    ProcessMemorySampler.bytesToMebibytes((useIdle ? idleHeapSamples : allHeapSamples).median());
            final double steadyNonHeap =
                    ProcessMemorySampler.bytesToMebibytes((useIdle ? idleNonHeapSamples : allNonHeapSamples).median());
            final double steadyJvmTotal = ProcessMemorySampler.bytesToMebibytes(
                    (useIdle ? idleJvmTotalSamples : allJvmTotalSamples).median());
            final Double steadyRss;
            if (!hasRss) {
                steadyRss = null;
            } else {
                final BoundedLongBuffer rssBuffer = idleRssSamples.size() > 0 ? idleRssSamples : allRssSamples;
                steadyRss = ProcessMemorySampler.bytesToMebibytes(rssBuffer.median());
            }
            steadyState = new MemoryBreakdown(steadyHeap, steadyNonHeap, steadyJvmTotal, steadyRss);
            peak = new MemoryBreakdown(
                    ProcessMemorySampler.bytesToMebibytes(peakHeapBytes),
                    ProcessMemorySampler.bytesToMebibytes(peakNonHeapBytes),
                    ProcessMemorySampler.bytesToMebibytes(peakJvmTotalBytes),
                    hasRss ? ProcessMemorySampler.bytesToMebibytes(peakRssBytes) : null);
        }
        final long ooms = oomCount.get();
        final long freezes;
        final long maxStall;
        synchronized (edtLock) {
            freezes = edtFreezeCount;
            maxStall = edtMaxStallMs;
        }
        return new RuntimeMemorySnapshot(
                samples,
                hasRss,
                steadyState,
                peak,
                ooms > 0L,
                ooms,
                freezes > 0L,
                freezes,
                maxStall,
                edtFreezeThresholdMs);
    }

    /**
     * Dispatcher abstraction for scheduling a runnable onto the Swing EDT.
     */
    @FunctionalInterface
    public interface EdtDispatcher {
        /**
         * Schedules a task for execution on the EDT.
         *
         * @param task runnable to execute on the EDT
         */
        void dispatch(Runnable task);
    }

    /**
     * Memory usage breakdown in mebibytes (MiB).
     *
     * @param jvmHeapMiB    JVM heap memory usage in MiB
     * @param jvmNonHeapMiB JVM non-heap memory usage in MiB
     * @param jvmTotalMiB   combined JVM heap + non-heap memory usage in MiB
     * @param processRssMiB native/process RSS in MiB, or {@code null} when unavailable on the host OS
     */
    public record MemoryBreakdown(double jvmHeapMiB, double jvmNonHeapMiB, double jvmTotalMiB, Double processRssMiB) {}

    /**
     * Immutable {@code runtime-peak-memory} session telemetry snapshot.
     *
     * @param sampleCount          number of memory samples recorded in the session
     * @param rssAvailable         whether host OS process RSS readings were available
     * @param steadyStateMiB       steady-state (idle median) memory breakdown in MiB
     * @param peakMiB              peak (maximum observed) memory breakdown in MiB
     * @param oomDetected          whether any {@link OutOfMemoryError} occurred during the session
     * @param oomCount             total count of {@link OutOfMemoryError} occurrences
     * @param edtFreezeDetected    whether any Swing EDT freeze/stall met or exceeded {@code edtFreezeThresholdMs}
     * @param edtFreezeCount       number of distinct Swing EDT freeze episodes
     * @param edtMaxStallMs        maximum observed Swing EDT stall duration in milliseconds
     * @param edtFreezeThresholdMs configured freeze threshold in milliseconds
     */
    public record RuntimeMemorySnapshot(
            long sampleCount,
            boolean rssAvailable,
            MemoryBreakdown steadyStateMiB,
            MemoryBreakdown peakMiB,
            boolean oomDetected,
            long oomCount,
            boolean edtFreezeDetected,
            long edtFreezeCount,
            long edtMaxStallMs,
            long edtFreezeThresholdMs) {}

    private static final class BoundedLongBuffer {
        private final long[] values;
        private int count;
        private int cursor;

        private BoundedLongBuffer(final int capacity) {
            this.values = new long[capacity];
        }

        private void reset() {
            count = 0;
            cursor = 0;
        }

        private void add(final long value) {
            values[cursor] = value;
            cursor = (cursor + 1) % values.length;
            if (count < values.length) {
                count++;
            }
        }

        private int size() {
            return count;
        }

        private long median() {
            if (count == 0) {
                return 0L;
            }
            final long[] sorted = Arrays.copyOf(values, count);
            Arrays.sort(sorted);
            final int mid = count / 2;
            if ((count & 1) == 1) {
                return sorted[mid];
            }
            return sorted[mid - 1] + (sorted[mid] - sorted[mid - 1]) / 2L;
        }
    }
}
