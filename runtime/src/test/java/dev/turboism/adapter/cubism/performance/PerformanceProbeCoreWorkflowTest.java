package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
}
