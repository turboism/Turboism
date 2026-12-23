package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class PerformanceProbeMemoryTrackerTest {

    private static final long MIB = 1024L * 1024L;

    @Test
    void aggregatesSteadyStateIdleMedianAndSessionPeakAcrossHeapNonHeapAndRss() {
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, Runnable::run);

        // Idle baseline samples: heap 200, 210, 205 -> median 205 MiB
        tracker.recordSample(new ProcessMemorySampler.MemorySample(200 * MIB, 80 * MIB, 400 * MIB), true);
        tracker.recordSample(new ProcessMemorySampler.MemorySample(210 * MIB, 84 * MIB, 420 * MIB), true);
        tracker.recordSample(new ProcessMemorySampler.MemorySample(205 * MIB, 82 * MIB, 410 * MIB), true);

        // Active workflow spike (not idle): should raise peak without distorting steady-state idle median
        tracker.recordSample(new ProcessMemorySampler.MemorySample(640 * MIB, 120 * MIB, 1024 * MIB), false);
        tracker.recordSample(new ProcessMemorySampler.MemorySample(512 * MIB, 110 * MIB, 900 * MIB), false);

        final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot snapshot = tracker.snapshot();
        assertEquals(5L, snapshot.sampleCount());
        assertTrue(snapshot.rssAvailable());

        assertEquals(205.0, snapshot.steadyStateMiB().jvmHeapMiB(), 0.001);
        assertEquals(82.0, snapshot.steadyStateMiB().jvmNonHeapMiB(), 0.001);
        assertEquals(287.0, snapshot.steadyStateMiB().jvmTotalMiB(), 0.001);
        assertEquals(410.0, snapshot.steadyStateMiB().processRssMiB(), 0.001);

        assertEquals(640.0, snapshot.peakMiB().jvmHeapMiB(), 0.001);
        assertEquals(120.0, snapshot.peakMiB().jvmNonHeapMiB(), 0.001);
        assertEquals(760.0, snapshot.peakMiB().jvmTotalMiB(), 0.001);
        assertEquals(1024.0, snapshot.peakMiB().processRssMiB(), 0.001);
    }

    @Test
    void degradesGracefullyWhenProcessRssIsUnavailable() {
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, Runnable::run);
        tracker.recordSample(
                new ProcessMemorySampler.MemorySample(128 * MIB, 64 * MIB, ProcessMemorySampler.UNAVAILABLE_BYTES),
                true);
        tracker.recordSample(
                new ProcessMemorySampler.MemorySample(256 * MIB, 64 * MIB, ProcessMemorySampler.UNAVAILABLE_BYTES),
                false);

        final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot snapshot = tracker.snapshot();
        assertFalse(snapshot.rssAvailable());
        assertNull(snapshot.steadyStateMiB().processRssMiB());
        assertNull(snapshot.peakMiB().processRssMiB());
        assertEquals(128.0, snapshot.steadyStateMiB().jvmHeapMiB(), 0.001);
        assertEquals(256.0, snapshot.peakMiB().jvmHeapMiB(), 0.001);
    }

    @Test
    void detectsOutOfMemoryErrorsDirectlyAndInCauseChains() {
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, Runnable::run);
        assertFalse(tracker.snapshot().oomDetected());
        assertEquals(0L, tracker.snapshot().oomCount());

        assertFalse(tracker.recordIfOutOfMemory(new IllegalStateException("regular failure")));
        assertFalse(tracker.snapshot().oomDetected());

        assertTrue(tracker.recordIfOutOfMemory(new OutOfMemoryError("Java heap space")));
        assertTrue(tracker.recordIfOutOfMemory(new RuntimeException("wrapped", new OutOfMemoryError("Direct buffer"))));

        final var snapshot = tracker.snapshot();
        assertTrue(snapshot.oomDetected());
        assertEquals(2L, snapshot.oomCount());

        tracker.reset();
        assertFalse(tracker.snapshot().oomDetected());
        assertEquals(0L, tracker.snapshot().oomCount());
    }

    @Test
    void detectsEdtFreezeEpisodesAndTracksMaxStallDuration() {
        final AtomicReference<Runnable> pendingPing = new AtomicReference<>();
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, pendingPing::set);

        final long t0 = 1_000_000_000L;
        // First poll dispatches a ping onto the EDT.
        tracker.pollEdt(t0);
        assertFalse(tracker.snapshot().edtFreezeDetected());

        // 250ms later, still pending -> below 500ms threshold, no freeze yet.
        tracker.pollEdt(t0 + 250_000_000L);
        assertFalse(tracker.snapshot().edtFreezeDetected());

        // 600ms later, still pending -> counts as 1 freeze episode with 600ms stall.
        tracker.pollEdt(t0 + 600_000_000L);
        assertTrue(tracker.snapshot().edtFreezeDetected());
        assertEquals(1L, tracker.snapshot().edtFreezeCount());
        assertEquals(600L, tracker.snapshot().edtMaxStallMs());

        // 1200ms later, SAME ping still blocked -> still 1 freeze episode, max stall updated to 1200ms.
        tracker.pollEdt(t0 + 1_200_000_000L);
        assertEquals(1L, tracker.snapshot().edtFreezeCount());
        assertEquals(1200L, tracker.snapshot().edtMaxStallMs());

        // Record a second distinct freeze directly.
        tracker.recordEdtStallMillis(750L);
        final var snapshot = tracker.snapshot();
        assertTrue(snapshot.edtFreezeDetected());
        assertEquals(2L, snapshot.edtFreezeCount());
        assertEquals(1200L, snapshot.edtMaxStallMs());
        assertEquals(500L, snapshot.edtFreezeThresholdMs());
    }

    @Test
    void degradesSafelyWhenEdtDispatcherThrows() {
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, task -> {
            throw new IllegalStateException("headless environment");
        });
        tracker.pollEdt(1_000_000_000L);
        tracker.pollEdt(2_000_000_000L);
        final var snapshot = tracker.snapshot();
        assertFalse(snapshot.edtFreezeDetected());
        assertEquals(0L, snapshot.edtFreezeCount());
    }
}
