package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PerformanceProbeStartupTimelineTest {

    @Test
    void recordsAllMilestonesAndComputesPhaseDurations() {
        final long startNanos = 1_000_000_000L;
        final AtomicLong clock = new AtomicLong(startNanos);
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(startNanos, clock::get);

        final PerformanceProbeStartupTimeline.Snapshot initial = timeline.snapshot();
        assertFalse(initial.hasAnyPhase());
        assertFalse(initial.isComplete());
        assertNull(initial.preRuntimeMs());
        assertNull(initial.hostObservedMs());
        assertNull(initial.loadingWindowClosedMs());
        assertNull(initial.hostObservationDurationMs());
        assertNull(initial.runtimeInitDurationMs());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(42));
        assertEquals(42L, timeline.recordPreRuntime());

        final PerformanceProbeStartupTimeline.Snapshot partial = timeline.snapshot();
        assertTrue(partial.hasAnyPhase());
        assertFalse(partial.isComplete());
        assertEquals(42L, partial.preRuntimeMs());
        assertNull(partial.hostObservedMs());
        assertNull(partial.hostObservationDurationMs());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(310));
        assertEquals(310L, timeline.recordHostObserved());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(1480));
        assertEquals(1480L, timeline.recordLoadingWindowClosed());

        final PerformanceProbeStartupTimeline.Snapshot complete = timeline.snapshot();
        assertTrue(complete.hasAnyPhase());
        assertTrue(complete.isComplete());
        assertEquals(42L, complete.preRuntimeMs());
        assertEquals(310L, complete.hostObservedMs());
        assertEquals(1480L, complete.loadingWindowClosedMs());
        assertEquals(268L, complete.hostObservationDurationMs());
        assertEquals(1170L, complete.runtimeInitDurationMs());
    }

    @Test
    void firstWriteWinsForRepeatedMilestoneCallsAndClampsNegativeElapsed() {
        final long startNanos = 5_000_000_000L;
        final AtomicLong clock = new AtomicLong(startNanos - TimeUnit.MILLISECONDS.toNanos(10));
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(startNanos, clock::get);

        assertEquals(0L, timeline.recordPreRuntime());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(999));
        assertEquals(0L, timeline.recordPreRuntime());
        assertEquals(999L, timeline.recordHostObserved());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(2000));
        assertEquals(999L, timeline.recordHostObserved());
        assertEquals(2000L, timeline.recordLoadingWindowClosed());

        clock.set(startNanos + TimeUnit.MILLISECONDS.toNanos(3000));
        assertEquals(2000L, timeline.recordLoadingWindowClosed());

        final PerformanceProbeStartupTimeline.Snapshot snapshot = timeline.snapshot();
        assertEquals(0L, snapshot.preRuntimeMs());
        assertEquals(999L, snapshot.hostObservedMs());
        assertEquals(2000L, snapshot.loadingWindowClosedMs());
    }

    @Test
    void snapshotRejectsNegativeMilestones() {
        assertThrows(IllegalArgumentException.class, () -> new PerformanceProbeStartupTimeline.Snapshot(-1L, 10L, 20L));
        assertThrows(IllegalArgumentException.class, () -> new PerformanceProbeStartupTimeline.Snapshot(10L, -1L, 20L));
        assertThrows(IllegalArgumentException.class, () -> new PerformanceProbeStartupTimeline.Snapshot(10L, 20L, -1L));
    }

    @Test
    void recordsPerPhaseHookMetricsWithFirstWriteWinsAndValidation() {
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());
        assertTrue(timeline.snapshot().hookPhases().isEmpty());

        timeline.recordHookPhase("HOST_RESOLVED", 85L, 1L, 12L, 1L);
        timeline.recordHookPhase("RUNTIME_STARTED", 40L, 0L, 0L, 1L);
        timeline.recordHookPhase("HOST_RESOLVED", 999L, 9L, 99L, 9L);

        final PerformanceProbeStartupTimeline.Snapshot snapshot = timeline.snapshot();
        assertTrue(snapshot.hasAnyPhase());
        assertEquals(2, snapshot.hookPhases().size());
        assertEquals(
                new PerformanceProbeStartupTimeline.HookPhaseMetrics(85L, 1L, 12L, 1L),
                snapshot.hookPhases().get("HOST_RESOLVED"));
        assertEquals(
                new PerformanceProbeStartupTimeline.HookPhaseMetrics(40L, 0L, 0L, 1L),
                snapshot.hookPhases().get("RUNTIME_STARTED"));

        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(-1L, 0L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, -1L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, -1L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, -1L));
    }

    @Test
    void recordsExtendedSubPhaseHookMetricsAndRejectsNegativeValues() {
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());

        timeline.recordHookPhase("HOST_RESOLVED", 120L, 2L, 18L, 1L, 22L, 15L, 40L, 35L, 14L, 27L);
        // First-write wins for the same phase.
        timeline.recordHookPhase("HOST_RESOLVED", 999L, 9L, 99L, 9L, 99L, 99L, 99L, 99L, 99L, 99L);
        // Negative values passed to recordHookPhase are clamped to 0.
        timeline.recordHookPhase("RUNTIME_STARTED", -5L, -1L, -2L, -3L, -4L, -5L, -6L, -7L, -8L, -9L);

        final PerformanceProbeStartupTimeline.Snapshot snapshot = timeline.snapshot();
        assertEquals(
                new PerformanceProbeStartupTimeline.HookPhaseMetrics(120L, 2L, 18L, 1L, 22L, 15L, 40L, 35L, 14L, 27L),
                snapshot.hookPhases().get("HOST_RESOLVED"));
        assertEquals(
                new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L),
                snapshot.hookPhases().get("RUNTIME_STARTED"));

        // Backward-compatible 4-arg constructor defaults sub-phase fields to 0.
        final PerformanceProbeStartupTimeline.HookPhaseMetrics legacy =
                new PerformanceProbeStartupTimeline.HookPhaseMetrics(10L, 1L, 2L, 3L);
        assertEquals(0L, legacy.precaptureMs());
        assertEquals(0L, legacy.bindMs());
        assertEquals(0L, legacy.prepareMs());
        assertEquals(0L, legacy.retransformMs());
        assertEquals(0L, legacy.referenceReads());
        assertEquals(0L, legacy.referenceReadMs());

        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, -1L, 0L, 0L, 0L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, -1L, 0L, 0L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, 0L, -1L, 0L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, 0L, 0L, -1L, 0L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, -1L, 0L));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PerformanceProbeStartupTimeline.HookPhaseMetrics(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, -1L));
    }
}
