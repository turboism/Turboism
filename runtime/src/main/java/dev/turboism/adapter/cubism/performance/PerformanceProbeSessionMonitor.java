package dev.turboism.adapter.cubism.performance;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Background session monitor for {@code runtime-peak-memory} and in-flight workflow peak memory.
 *
 * <p>Only starts its daemon scheduler and uncaught-exception observer when explicitly started for
 * an active capture window, ensuring zero overhead when the performance probe is disabled. Closing
 * the monitor stops the scheduler and restores the previous default uncaught exception handler.</p>
 */
public final class PerformanceProbeSessionMonitor implements AutoCloseable {

    /** Default periodic sampling interval for memory and EDT liveness checks. */
    public static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofMillis(250L);

    private final ProcessMemorySampler memorySampler;
    private final PerformanceProbeMemoryTracker memoryTracker;
    private final PerformanceProbeRecorder recorder;
    private final Duration sampleInterval;
    private final AtomicBoolean running = new AtomicBoolean();
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> task;
    private Thread.UncaughtExceptionHandler previousUncaughtHandler;
    private Thread.UncaughtExceptionHandler installedUncaughtHandler;

    /**
     * Creates a session monitor sharing the recorder's memory sampler with a 250 ms sampling cadence.
     *
     * @param recorder active performance probe recorder
     */
    public PerformanceProbeSessionMonitor(final PerformanceProbeRecorder recorder) {
        this(
                Objects.requireNonNull(recorder, "recorder").memorySampler(),
                new PerformanceProbeMemoryTracker(),
                recorder,
                DEFAULT_SAMPLE_INTERVAL);
    }

    /**
     * Creates a session monitor with explicit collaborators and sampling cadence.
     *
     * @param memorySampler  point-in-time memory sampler
     * @param memoryTracker  session memory, OOM, and EDT freeze aggregator
     * @param recorder       performance probe recorder notified of periodic memory samples
     * @param sampleInterval positive sampling period
     */
    public PerformanceProbeSessionMonitor(
            final ProcessMemorySampler memorySampler,
            final PerformanceProbeMemoryTracker memoryTracker,
            final PerformanceProbeRecorder recorder,
            final Duration sampleInterval) {
        this.memorySampler = Objects.requireNonNull(memorySampler, "memorySampler");
        this.memoryTracker = Objects.requireNonNull(memoryTracker, "memoryTracker");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        this.sampleInterval = Objects.requireNonNull(sampleInterval, "sampleInterval");
        if (sampleInterval.isZero() || sampleInterval.isNegative()) {
            throw new IllegalArgumentException("sampleInterval must be positive");
        }
    }

    /**
     * Starts periodic memory/EDT sampling and installs the delegating OOM observer. Idempotent.
     */
    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        memoryTracker.reset();
        installOomHandler();
        // Take an immediate initial sample so even short sessions have at least one reading.
        sampleOnce();
        scheduler =
                RuntimeThreads.serialTimer(RuntimeThreads.daemonThreadsWithFixedName("turboism-probe-memory-monitor"));
        final long periodMillis = Math.max(1L, sampleInterval.toMillis());
        task = scheduler.scheduleAtFixedRate(this::sampleOnce, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * Executes a single memory + EDT poll cycle, updating both the session tracker and any
     * in-flight core workflow peak memory observers.
     */
    void sampleOnce() {
        if (!running.get()) {
            return;
        }
        try {
            final ProcessMemorySampler.MemorySample sample = memorySampler.sample();
            final boolean idle = recorder.activeWorkflowCount() == 0;
            memoryTracker.recordSample(sample, idle);
            recorder.observeMemorySample(sample);
            memoryTracker.pollEdt(System.nanoTime());
        } catch (OutOfMemoryError oom) {
            memoryTracker.recordOutOfMemoryError();
            recorder.recordOutOfMemoryError();
            throw oom;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Captures the latest {@code runtime-peak-memory} snapshot, merging any OOM count recorded
     * directly on the {@link PerformanceProbeRecorder}.
     *
     * @return immutable {@link PerformanceProbeMemoryTracker.RuntimeMemorySnapshot}
     */
    public PerformanceProbeMemoryTracker.RuntimeMemorySnapshot snapshot() {
        final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot base = memoryTracker.snapshot();
        final long combinedOom = Math.max(base.oomCount(), recorder.oomCount());
        if (combinedOom == base.oomCount()) {
            return base;
        }
        return new PerformanceProbeMemoryTracker.RuntimeMemorySnapshot(
                base.sampleCount(),
                base.rssAvailable(),
                base.steadyStateMiB(),
                base.peakMiB(),
                combinedOom > 0L,
                combinedOom,
                base.edtFreezeDetected(),
                base.edtFreezeCount(),
                base.edtMaxStallMs(),
                base.edtFreezeThresholdMs());
    }

    /**
     * Stops periodic sampling and restores the original default uncaught exception handler.
     */
    @Override
    public synchronized void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        restoreOomHandler();
    }

    private void installOomHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        final Thread.UncaughtExceptionHandler observer = (thread, throwable) -> {
            if (memoryTracker.recordIfOutOfMemory(throwable)) {
                recorder.recordOutOfMemoryError();
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        };
        previousUncaughtHandler = previous;
        installedUncaughtHandler = observer;
        Thread.setDefaultUncaughtExceptionHandler(observer);
    }

    private void restoreOomHandler() {
        if (installedUncaughtHandler != null
                && Thread.getDefaultUncaughtExceptionHandler() == installedUncaughtHandler) {
            Thread.setDefaultUncaughtExceptionHandler(previousUncaughtHandler);
        }
        installedUncaughtHandler = null;
        previousUncaughtHandler = null;
    }
}
