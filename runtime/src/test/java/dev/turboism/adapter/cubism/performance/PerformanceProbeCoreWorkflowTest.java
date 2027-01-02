package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;

class PerformanceProbeCoreWorkflowTest {

    private static final long MIB = 1024L * 1024L;

    @Test
    void recordsWallClockLatencyPeakMemoryDeltaAndCombinedLatencyForAllFourCoreWorkflows() throws Exception {
        final AtomicReference<ProcessMemorySampler.MemorySample> currentSample =
                new AtomicReference<>(new ProcessMemorySampler.MemorySample(200 * MIB, 80 * MIB, 400 * MIB));
        final PerformanceProbeRecorder recorder =
                new PerformanceProbeRecorder(new ProcessMemorySampler(currentSample::get));
        assertTrue(recorder.startCapture());

        // 1. Open model project: baseline 400 MiB RSS, transient peak 560 MiB (+160 MiB), exit 500 MiB
        final long openToken = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL);
        assertEquals(1, recorder.activeWorkflowCount());
        Thread.sleep(5L);
        recorder.observeMemorySample(new ProcessMemorySampler.MemorySample(340 * MIB, 90 * MIB, 560 * MIB));
        currentSample.set(new ProcessMemorySampler.MemorySample(300 * MIB, 90 * MIB, 500 * MIB));
        recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, openToken);
        assertEquals(0, recorder.activeWorkflowCount());

        // 2. Export runtime files: baseline 500 MiB RSS, exit 540 MiB (+40 MiB)
        final long exportToken = recorder.enter(PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME);
        Thread.sleep(5L);
        currentSample.set(new ProcessMemorySampler.MemorySample(330 * MIB, 90 * MIB, 540 * MIB));
        recorder.exit(PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME, exportToken);

        // 3. Open texture atlas: baseline 540 MiB RSS, peak 660 MiB (+120 MiB)
        final long atlasToken = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_TEXTURE_ATLAS);
        Thread.sleep(5L);
        currentSample.set(new ProcessMemorySampler.MemorySample(420 * MIB, 95 * MIB, 660 * MIB));
        recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_TEXTURE_ATLAS, atlasToken);

        // 4. Animation baking: baseline 660 MiB RSS, exit 690 MiB (+30 MiB)
        final long bakeToken = recorder.enter(PerformanceProbeMetric.WORKFLOW_ANIMATION_BAKING);
        Thread.sleep(5L);
        currentSample.set(new ProcessMemorySampler.MemorySample(450 * MIB, 95 * MIB, 690 * MIB));
        recorder.exit(PerformanceProbeMetric.WORKFLOW_ANIMATION_BAKING, bakeToken);

        recorder.stopCapture();
        assertTrue(recorder.awaitQuiescence(1_000L));

        final PerformanceProbeRecorder.CoreWorkflowTelemetrySnapshot workflows =
                recorder.snapshot().coreWorkflows();
        assertEquals(4, workflows.workflows().size());

        final var open = workflows.workflows().get("openModelProject");
        final var export = workflows.workflows().get("exportRuntimeFiles");
        final var atlas = workflows.workflows().get("openTextureAtlas");
        final var bake = workflows.workflows().get("animationBaking");

        assertEquals(1L, open.invocations());
        assertEquals(160.0, open.peakMemoryDeltaMiB(), 0.001);
        assertTrue(open.wallClockLatencyMs() > 0.0);

        assertEquals(1L, export.invocations());
        assertEquals(40.0, export.peakMemoryDeltaMiB(), 0.001);
        assertTrue(export.wallClockLatencyMs() > 0.0);

        assertEquals(1L, atlas.invocations());
        assertEquals(120.0, atlas.peakMemoryDeltaMiB(), 0.001);
        assertTrue(atlas.wallClockLatencyMs() > 0.0);

        assertEquals(1L, bake.invocations());
        assertEquals(30.0, bake.peakMemoryDeltaMiB(), 0.001);
        assertTrue(bake.wallClockLatencyMs() > 0.0);

        final double expectedCombined = open.wallClockLatencyMs()
                + export.wallClockLatencyMs()
                + atlas.wallClockLatencyMs()
                + bake.wallClockLatencyMs();
        assertEquals(expectedCombined, workflows.combinedWallClockLatencyMs(), 0.001);
    }

    @Test
    void fallsBackToJvmMemoryDeltaWhenProcessRssIsUnavailable() {
        final AtomicReference<ProcessMemorySampler.MemorySample> currentSample = new AtomicReference<>(
                new ProcessMemorySampler.MemorySample(100 * MIB, 50 * MIB, ProcessMemorySampler.UNAVAILABLE_BYTES));
        final PerformanceProbeRecorder recorder =
                new PerformanceProbeRecorder(new ProcessMemorySampler(currentSample::get));
        assertTrue(recorder.startCapture());

        final long token = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL);
        currentSample.set(
                new ProcessMemorySampler.MemorySample(175 * MIB, 65 * MIB, ProcessMemorySampler.UNAVAILABLE_BYTES));
        recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, token);
        recorder.stopCapture();

        // Delta = (175 + 65) - (100 + 50) = 90 MiB
        assertEquals(
                90.0,
                recorder.snapshot()
                        .coreWorkflows()
                        .workflows()
                        .get("openModelProject")
                        .peakMemoryDeltaMiB(),
                0.001);
    }

    @Test
    void disabledCapturePerformsZeroMemorySamplingForCoreWorkflows() {
        final AtomicInteger sampleCalls = new AtomicInteger();
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder(new ProcessMemorySampler(() -> {
            sampleCalls.incrementAndGet();
            return new ProcessMemorySampler.MemorySample(100 * MIB, 50 * MIB, 200 * MIB);
        }));

        // Capture is NOT started: enter must return 0L without sampling memory.
        assertEquals(0L, recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL));
        assertEquals(0, sampleCalls.get());
        assertEquals(0, recorder.activeWorkflowCount());
    }

    @Test
    void coreWorkflowTargetsResolveAcrossReviewedVersionsAndDegradeSafelyWhenHooksAreAbsent() {
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final List<PerformanceProbeMethodTransformer.Target> workflowTargets =
                    PerformanceProbeTargets.coreWorkflowTargets(version);
            assertEquals(4, workflowTargets.size(), version);
        }

        // Unreviewed version degrades safely to empty list.
        assertTrue(PerformanceProbeTargets.coreWorkflowTargets("9.9.99").isEmpty());

        // Partial table row omits missing/blank workflow hooks without throwing.
        final List<PerformanceProbeMethodTransformer.Target> partial =
                PerformanceProbeTargets.coreWorkflowTargetsFrom(Map.of(
                        "workflowOpenModelOwner", "com/live2d/cubism/CEAppCtrl",
                        "workflowOpenModelMethod", "openModelDocument",
                        "workflowOpenModelDescriptor", "()V",
                        "workflowExportRuntimeOwner", "com/live2d/cubism/doc/model/exporter/w",
                        "workflowExportRuntimeMethod", ""));
        assertEquals(1, partial.size());
        assertEquals(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, partial.get(0).metric());
    }

    @Test
    void coreWorkflowHooksUseNonBlockingSamplingAndReuseCachedRssFromSessionMonitor() {
        final AtomicInteger blockingSampleCalls = new AtomicInteger();
        final AtomicInteger nonBlockingSampleCalls = new AtomicInteger();
        final AtomicLong currentHeap = new AtomicLong(200 * MIB);
        final AtomicLong nextRss = new AtomicLong(400 * MIB);
        final AtomicLong cachedRss = new AtomicLong(ProcessMemorySampler.UNAVAILABLE_BYTES);

        final ProcessMemorySampler sampler = new ProcessMemorySampler(new ProcessMemorySampler.MemorySource() {
            @Override
            public ProcessMemorySampler.MemorySample sample() {
                blockingSampleCalls.incrementAndGet();
                final long rss = nextRss.get();
                cachedRss.set(rss);
                return new ProcessMemorySampler.MemorySample(currentHeap.get(), 80 * MIB, rss);
            }

            @Override
            public ProcessMemorySampler.MemorySample sampleNonBlocking() {
                nonBlockingSampleCalls.incrementAndGet();
                return new ProcessMemorySampler.MemorySample(currentHeap.get(), 80 * MIB, cachedRss.get());
            }
        });

        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder(sampler);
        assertTrue(recorder.startCapture());

        try (PerformanceProbeSessionMonitor monitor = new PerformanceProbeSessionMonitor(recorder)) {
            // start() performs an immediate sampleOnce() on the shared sampler, warming cachedRss to 400 MiB.
            monitor.start();
            assertTrue(blockingSampleCalls.get() >= 1, "Monitor start() must warm the shared sampler cache");
            assertEquals(0, nonBlockingSampleCalls.get());

            final long openToken = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL);
            assertEquals(1, nonBlockingSampleCalls.get());

            // Simulate a background monitor tick observing a 560 MiB peak (+160 MiB above 400 MiB baseline).
            currentHeap.set(340 * MIB);
            nextRss.set(560 * MIB);
            monitor.sampleOnce();

            // Simulate exit after RSS settles to 500 MiB (refreshed by another monitor tick).
            currentHeap.set(300 * MIB);
            nextRss.set(500 * MIB);
            monitor.sampleOnce();

            recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, openToken);
            assertEquals(2, nonBlockingSampleCalls.get());
        }

        recorder.stopCapture();
        assertTrue(recorder.awaitQuiescence(1_000L));

        final var open = recorder.snapshot().coreWorkflows().workflows().get("openModelProject");
        assertEquals(1L, open.invocations());
        assertEquals(160.0, open.peakMemoryDeltaMiB(), 0.001);
    }

    @Test
    void coreWorkflowsFallbackToFreshJvmDeltaWhenSessionMonitorIsNotRunning() {
        final AtomicInteger blockingSampleCalls = new AtomicInteger();
        final AtomicLong currentHeap = new AtomicLong(100 * MIB);

        final ProcessMemorySampler sampler = new ProcessMemorySampler(new ProcessMemorySampler.MemorySource() {
            @Override
            public ProcessMemorySampler.MemorySample sample() {
                blockingSampleCalls.incrementAndGet();
                return new ProcessMemorySampler.MemorySample(currentHeap.get(), 50 * MIB, 400 * MIB);
            }

            @Override
            public ProcessMemorySampler.MemorySample sampleNonBlocking() {
                return new ProcessMemorySampler.MemorySample(
                        currentHeap.get(), 50 * MIB, ProcessMemorySampler.UNAVAILABLE_BYTES);
            }
        });

        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder(sampler);
        assertTrue(recorder.startCapture());

        final long token = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL);
        currentHeap.set(190 * MIB);
        recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, token);
        recorder.stopCapture();

        assertEquals(0, blockingSampleCalls.get());
        assertEquals(
                90.0,
                recorder.snapshot()
                        .coreWorkflows()
                        .workflows()
                        .get("openModelProject")
                        .peakMemoryDeltaMiB(),
                0.001);
    }

    @Test
    void twentyCoreWorkflowInvocationsAvoidBlockingSampleCallsAndLatency() {
        final AtomicInteger blockingSampleCalls = new AtomicInteger();
        final AtomicInteger nonBlockingSampleCalls = new AtomicInteger();
        final AtomicLong cachedRss = new AtomicLong(400 * MIB);

        final ProcessMemorySampler sampler = new ProcessMemorySampler(new ProcessMemorySampler.MemorySource() {
            @Override
            public ProcessMemorySampler.MemorySample sample() {
                blockingSampleCalls.incrementAndGet();
                LockSupport.parkNanos(25_000_000L);
                return new ProcessMemorySampler.MemorySample(200 * MIB, 80 * MIB, cachedRss.get());
            }

            @Override
            public ProcessMemorySampler.MemorySample sampleNonBlocking() {
                nonBlockingSampleCalls.incrementAndGet();
                return new ProcessMemorySampler.MemorySample(200 * MIB, 80 * MIB, cachedRss.get());
            }
        });

        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder(sampler);
        assertTrue(recorder.startCapture());

        final PerformanceProbeMetric[] coreMetrics = {
            PerformanceProbeMetric.WORKFLOW_OPEN_MODEL,
            PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME,
            PerformanceProbeMetric.WORKFLOW_OPEN_TEXTURE_ATLAS,
            PerformanceProbeMetric.WORKFLOW_ANIMATION_BAKING
        };

        final long startedNanos = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            final PerformanceProbeMetric metric = coreMetrics[i % coreMetrics.length];
            final long token = recorder.enter(metric);
            recorder.exit(metric, token);
        }
        final long elapsedMillis = (System.nanoTime() - startedNanos) / 1_000_000L;

        recorder.stopCapture();
        assertTrue(recorder.awaitQuiescence(1_000L));

        assertEquals(0, blockingSampleCalls.get(), "Workflow threads must never invoke blocking sample()");
        assertEquals(40, nonBlockingSampleCalls.get(), "20 workflow invocations should perform 40 non-blocking reads");
        assertTrue(
                elapsedMillis < 500L,
                "20 workflow invocations should complete without 40x25ms blocking stalls, took " + elapsedMillis
                        + "ms");

        final var workflows = recorder.snapshot().coreWorkflows().workflows();
        for (final PerformanceProbeMetric metric : coreMetrics) {
            assertEquals(5L, workflows.get(metric.coreWorkflowKey()).invocations());
        }
    }
}
