package dev.turboism.adapter.cubism.performance;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.management.ListenerNotFoundException;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;

/**
 * Event-driven session monitor for {@code runtime-peak-memory} and in-flight workflow peak memory.
 *
 * <p>Only attaches JVM GC notifications, workflow lifecycle callbacks, and the uncaught-exception
 * observer when explicitly started for an active capture window, ensuring zero background timer
 * overhead. Samples are captured on session start, GC completion notifications, core workflow
 * enter/exit transitions, and on-demand when {@link #snapshot()} is read. Closing the monitor
 * detaches all listeners and restores the previous default uncaught exception handler.</p>
 */
public final class PerformanceProbeSessionMonitor implements AutoCloseable {

    /** Retained default interval constant for API compatibility with callers. */
    public static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofMillis(250L);

    private final ProcessMemorySampler memorySampler;
    private final PerformanceProbeMemoryTracker memoryTracker;
    private final PerformanceProbeRecorder recorder;
    private final AtomicBoolean running = new AtomicBoolean();
    private final List<GcListenerBinding> gcListeners = new ArrayList<>();
    private AutoCloseable workflowSubscription;
    private Thread.UncaughtExceptionHandler previousUncaughtHandler;
    private Thread.UncaughtExceptionHandler installedUncaughtHandler;

    /**
     * Creates a session monitor sharing the recorder's memory sampler.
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
     * Creates a session monitor with explicit collaborators.
     *
     * @param memorySampler  point-in-time memory sampler
     * @param memoryTracker  session memory, OOM, and EDT freeze aggregator
     * @param recorder       performance probe recorder notified of memory samples
     * @param sampleInterval positive interval retained for constructor contract compatibility
     */
    public PerformanceProbeSessionMonitor(
            final ProcessMemorySampler memorySampler,
            final PerformanceProbeMemoryTracker memoryTracker,
            final PerformanceProbeRecorder recorder,
            final Duration sampleInterval) {
        this.memorySampler = Objects.requireNonNull(memorySampler, "memorySampler");
        this.memoryTracker = Objects.requireNonNull(memoryTracker, "memoryTracker");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
        Objects.requireNonNull(sampleInterval, "sampleInterval");
        if (sampleInterval.isZero() || sampleInterval.isNegative()) {
            throw new IllegalArgumentException("sampleInterval must be positive");
        }
    }

    /**
     * Starts event-driven memory/EDT monitoring and installs the delegating OOM observer. Idempotent.
     */
    public synchronized void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        memoryTracker.reset();
        installOomHandler();
        // Take an immediate initial sample so even short sessions have at least one reading.
        sampleOnce();
        installGcListeners();
        workflowSubscription = recorder.addWorkflowActivityListener(this::sampleOnce);
    }

    /**
     * Executes a single memory + EDT sample cycle, updating both the session tracker and any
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
     * Captures the latest {@code runtime-peak-memory} snapshot, refreshing on demand while running
     * and merging any OOM count recorded directly on the {@link PerformanceProbeRecorder}.
     *
     * @return immutable {@link PerformanceProbeMemoryTracker.RuntimeMemorySnapshot}
     */
    public PerformanceProbeMemoryTracker.RuntimeMemorySnapshot snapshot() {
        if (running.get()) {
            sampleOnce();
        }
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
     * Stops event-driven monitoring and restores the original default uncaught exception handler.
     */
    @Override
    public synchronized void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (workflowSubscription != null) {
            try {
                workflowSubscription.close();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            } finally {
                workflowSubscription = null;
            }
        }
        removeGcListeners();
        restoreOomHandler();
    }

    private void installGcListeners() {
        final NotificationListener listener = (notification, handback) -> sampleOnce();
        for (final GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (bean instanceof NotificationEmitter emitter) {
                emitter.addNotificationListener(listener, null, null);
                gcListeners.add(new GcListenerBinding(emitter, listener));
            }
        }
    }

    private void removeGcListeners() {
        for (final GcListenerBinding binding : gcListeners) {
            try {
                binding.emitter().removeNotificationListener(binding.listener());
            } catch (ListenerNotFoundException ignored) {
                // Already detached.
            }
        }
        gcListeners.clear();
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

    private record GcListenerBinding(NotificationEmitter emitter, NotificationListener listener) {}
}
