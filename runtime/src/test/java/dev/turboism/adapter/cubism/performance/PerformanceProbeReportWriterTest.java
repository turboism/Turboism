package dev.turboism.adapter.cubism.performance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PerformanceProbeReportWriterTest {

    private static final String ARTIFACT_SHA = ReviewedHostArtifacts.CUBISM_5_3_02.sha256();
    private static final Set<String> METRIC_NAMES = Set.of(
            "renderScene",
            "modelingPreRenderUpdate",
            "renderSystem",
            "sceneTraversal",
            "rendererDispatch",
            "updateModelInstances",
            "reinitModelInstanceExe");

    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path temporary;

    @Test
    void reportBindsExactIdentitiesScenarioFailuresAndStableMetricNames() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        assertTrue(recorder.startCapture());
        for (int i = 0; i < 10; i++) {
            final long started = recorder.enter(PerformanceProbeMetric.RENDER_SCENE);
            recorder.exit(PerformanceProbeMetric.RENDER_SCENE, started);
        }
        recorder.fail();
        recorder.stopCapture();
        final PerformanceProbeRecorder.Snapshot snapshot = recorder.snapshot();

        final long startedEpochMillis = 1_700_000_000_000L;
        final long endedEpochMillis = startedEpochMillis + 30_000L;
        final Path output = temporary.resolve("logs/performance-probe.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "edit",
                        startedEpochMillis,
                        endedEpochMillis,
                        snapshot);

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals("turboism.cubism.performance-probe", root.path("format").asText());
        assertEquals(1, root.path("schemaVersion").asInt());
        assertEquals("5.3.02", root.path("cubismVersion").asText());
        assertEquals(ARTIFACT_SHA, root.path("artifactSha256").asText());
        assertEquals("edit", root.path("scenario").asText());

        final JsonNode capture = root.path("capture");
        assertEquals(startedEpochMillis, capture.path("startEpochMs").asLong());
        assertEquals(endedEpochMillis, capture.path("endEpochMs").asLong());
        assertEquals(0, capture.path("dropped").asInt());
        assertEquals(1L, capture.path("failures").asLong());

        final JsonNode metrics = root.path("metrics");
        assertEquals(METRIC_NAMES.size(), metrics.size());
        for (String name : METRIC_NAMES) {
            final JsonNode metric = metrics.path(name);
            assertFalse(metric.isMissingNode(), "missing metric " + name);
            assertTrue(metric.isObject());
            assertEquals(4, metric.size(), "unexpected fields for " + name);
            assertTrue(metric.path("calls").isIntegralNumber());
            assertTrue(metric.path("sampled").isIntegralNumber());
            assertTrue(metric.path("totalNanos").isIntegralNumber());
            assertTrue(metric.path("maxNanos").isIntegralNumber());
        }
        assertEquals(10L, metrics.path("renderScene").path("calls").asLong());
        assertEquals(0L, metrics.path("updateModelInstances").path("calls").asLong());
        assertEquals(0L, metrics.path("reinitModelInstanceExe").path("calls").asLong());

        // A report that carries failures or omits metrics must remain visibly
        // rejectable: failures is explicit, and no metric is silently dropped.
        assertTrue(root.path("capture").path("failures").asLong() > 0);
        assertTrue(root.path("capture").path("endEpochMs").asLong()
                > root.path("capture").path("startEpochMs").asLong());
        assertFalse(root.path("writtenAt").asText().isBlank());
    }

    @Test
    void imageReportExplicitlyNamesSampledWallTimeAndDoesNotClaimUploadBytes() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        recorder.startCapture();
        final long token = recorder.enter(PerformanceProbeMetric.IMAGE_DECODE);
        recorder.exit(PerformanceProbeMetric.IMAGE_DECODE, token);
        recorder.stopCapture();
        final Path output = temporary.resolve("images.json");
        new PerformanceProbeReportWriter()
                .write(output, "5.3.02", ARTIFACT_SHA, "images", 1000, 2000, recorder.snapshot());
        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals(2, root.path("schemaVersion").asInt());
        assertEquals(12, root.path("metrics").size());
        assertEquals(
                "sampled-inclusive-method-wall-time",
                root.path("measurement").path("timing").asText());
        assertEquals(
                "not-measured", root.path("measurement").path("uploadBytes").asText());
        final JsonNode decode = root.path("metrics").path("imageDecode");
        assertEquals(1, decode.path("sampled").asLong());
        assertEquals(1, decode.path("latency").path("samples").asLong());
        assertTrue(decode.path("latency").path("p95UpperBoundNanos").asLong()
                >= decode.path("maxNanos").asLong());
    }

    @Test
    void imageReportPreservesRepackedIdentityAndRejectsUnsupportedGeneration() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final Path output = temporary.resolve("images-repacked.json");
        final String repackedSha = "c".repeat(64);
        final PerformanceProbeReportWriter writer = new PerformanceProbeReportWriter();
        writer.write(output, "5.3.02", repackedSha, "images", 1000, 2000, recorder.snapshot());
        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals("5.3.02", root.path("cubismVersion").asText());
        assertEquals(repackedSha, root.path("artifactSha256").asText());
        assertThrows(
                IllegalArgumentException.class,
                () -> writer.write(output, "5.3.99", repackedSha, "images", 1000, 2000, recorder.snapshot()));
        assertThrows(
                IllegalArgumentException.class,
                () -> writer.write(output, "5.3.02", "missing", "images", 1000, 2000, recorder.snapshot()));
    }

    @Test
    void reportCarriesTheExact5303ProfileIdentity() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final Path output = temporary.resolve("logs/performance-probe-5303.json");

        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_03_VERSION,
                        ReviewedHostArtifacts.CUBISM_5_3_03.sha256(),
                        "camera",
                        1_700_000_000_000L,
                        1_700_000_030_000L,
                        recorder.snapshot());

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals("5.3.03", root.path("cubismVersion").asText());
        assertEquals(
                ReviewedHostArtifacts.CUBISM_5_3_03.sha256(),
                root.path("artifactSha256").asText());
    }

    @Test
    void workflowsReportEmitsRuntimePeakMemoryAndCoreWorkflowLatencyTelemetry() throws Exception {
        final long mib = 1024L * 1024L;
        final var currentSample = new java.util.concurrent.atomic.AtomicReference<>(
                new ProcessMemorySampler.MemorySample(256 * mib, 96 * mib, 512 * mib));
        final PerformanceProbeRecorder recorder =
                new PerformanceProbeRecorder(new ProcessMemorySampler(currentSample::get));
        final PerformanceProbeMemoryTracker memoryTracker = new PerformanceProbeMemoryTracker(500L, Runnable::run);
        memoryTracker.recordSample(currentSample.get(), true);

        assertTrue(recorder.startCapture());
        final long open = recorder.enter(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL);
        currentSample.set(new ProcessMemorySampler.MemorySample(384 * mib, 100 * mib, 640 * mib));
        memoryTracker.recordSample(currentSample.get(), false);
        recorder.exit(PerformanceProbeMetric.WORKFLOW_OPEN_MODEL, open);

        final long export = recorder.enter(PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME);
        currentSample.set(new ProcessMemorySampler.MemorySample(416 * mib, 104 * mib, 704 * mib));
        memoryTracker.recordSample(currentSample.get(), false);
        recorder.exit(PerformanceProbeMetric.WORKFLOW_EXPORT_RUNTIME, export);
        recorder.stopCapture();

        final Path output = temporary.resolve("logs/workflows-probe.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "workflows",
                        1_700_000_000_000L,
                        1_700_000_030_000L,
                        recorder.snapshot(memoryTracker.snapshot()));

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals("turboism.cubism.performance-probe", root.path("format").asText());
        assertEquals(3, root.path("schemaVersion").asInt());
        assertEquals("workflows", root.path("scenario").asText());
        assertEquals(11, root.path("metrics").size());
        assertEquals(
                1L, root.path("metrics").path("workflowOpenModel").path("calls").asLong());

        final JsonNode memory = root.path("runtimePeakMemory");
        assertEquals("runtime-peak-memory", memory.path("metricId").asText());
        assertTrue(memory.path("rssAvailable").asBoolean());
        assertEquals(3L, memory.path("sampleCount").asLong());
        assertEquals(256.0, memory.path("steadyStateMiB").path("jvmHeapMiB").asDouble(), 0.001);
        assertEquals(512.0, memory.path("steadyStateMiB").path("processRssMiB").asDouble(), 0.001);
        assertEquals(416.0, memory.path("peakMiB").path("jvmHeapMiB").asDouble(), 0.001);
        assertEquals(704.0, memory.path("peakMiB").path("processRssMiB").asDouble(), 0.001);
        assertFalse(memory.path("oom").path("detected").asBoolean());
        assertEquals(0L, memory.path("oom").path("count").asLong());
        assertFalse(memory.path("edtFreeze").path("detected").asBoolean());
        assertEquals(0L, memory.path("edtFreeze").path("count").asLong());

        final JsonNode workflows = root.path("coreWorkflowLatency");
        assertEquals("core-workflow-latency", workflows.path("metricId").asText());
        assertTrue(workflows.path("combinedWallClockLatencyMs").asDouble() >= 0.0);
        final JsonNode items = workflows.path("workflows");
        assertEquals(4, items.size());
        assertEquals(1L, items.path("openModelProject").path("invocations").asLong());
        assertEquals(
                128.0, items.path("openModelProject").path("peakMemoryDeltaMiB").asDouble(), 0.001);
        assertEquals(1L, items.path("exportRuntimeFiles").path("invocations").asLong());
        assertEquals(
                64.0,
                items.path("exportRuntimeFiles").path("peakMemoryDeltaMiB").asDouble(),
                0.001);
        assertEquals(0L, items.path("openTextureAtlas").path("invocations").asLong());
        assertEquals(0L, items.path("animationBaking").path("invocations").asLong());
    }

    @Test
    void memoryReportDegradesGracefullyWithoutRssAndReportsOomAndEdtFreezes() throws Exception {
        final long mib = 1024L * 1024L;
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final PerformanceProbeMemoryTracker tracker = new PerformanceProbeMemoryTracker(500L, Runnable::run);
        tracker.recordSample(
                new ProcessMemorySampler.MemorySample(128 * mib, 64 * mib, ProcessMemorySampler.UNAVAILABLE_BYTES),
                true);
        tracker.recordOutOfMemoryError();
        tracker.recordEdtStallMillis(820L);

        final Path output = temporary.resolve("logs/memory-probe.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "memory",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(tracker.snapshot()));

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals(3, root.path("schemaVersion").asInt());
        assertEquals("memory", root.path("scenario").asText());
        assertTrue(root.path("coreWorkflowLatency").isMissingNode());

        final JsonNode memory = root.path("runtimePeakMemory");
        assertFalse(memory.path("rssAvailable").asBoolean());
        assertTrue(memory.path("steadyStateMiB").path("processRssMiB").isNull());
        assertTrue(memory.path("peakMiB").path("processRssMiB").isNull());
        assertTrue(memory.path("oom").path("detected").asBoolean());
        assertEquals(1L, memory.path("oom").path("count").asLong());
        assertTrue(memory.path("edtFreeze").path("detected").asBoolean());
        assertEquals(1L, memory.path("edtFreeze").path("count").asLong());
        assertEquals(820L, memory.path("edtFreeze").path("maxStallMs").asLong());
        assertTrue(root.path("startupTimeline").isMissingNode());
    }

    @Test
    void startupScenarioEmitsStructuredStartupTimelineInSchemaV3() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final PerformanceProbeStartupTimeline.Snapshot timeline =
                new PerformanceProbeStartupTimeline.Snapshot(45L, 320L, 1450L);

        final Path output = temporary.resolve("logs/startup-probe.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "startup",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, timeline));

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        assertEquals("turboism.cubism.performance-probe", root.path("format").asText());
        assertEquals(3, root.path("schemaVersion").asInt());
        assertEquals("startup", root.path("scenario").asText());
        assertTrue(root.path("runtimePeakMemory").isMissingNode());
        assertTrue(root.path("coreWorkflowLatency").isMissingNode());

        final JsonNode startup = root.path("startupTimeline");
        assertEquals("host-startup-time", startup.path("metricId").asText());
        assertEquals(45L, startup.path("preRuntimeMs").asLong());
        assertEquals(320L, startup.path("hostObservedMs").asLong());
        assertEquals(1450L, startup.path("loadingWindowClosedMs").asLong());
        assertTrue(startup.path("complete").asBoolean());
    }

    @Test
    void startupTimelineIsEmittedInWorkflowsAndOmittedInLegacyV1AndV2Scenarios() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final PerformanceProbeStartupTimeline.Snapshot partialTimeline =
                new PerformanceProbeStartupTimeline.Snapshot(30L, 210L, null);

        final Path workflowsOutput = temporary.resolve("logs/workflows-with-startup.json");
        new PerformanceProbeReportWriter()
                .write(
                        workflowsOutput,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "workflows",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, partialTimeline));
        final JsonNode workflowsRoot = JSON.readTree(Files.readAllBytes(workflowsOutput));
        assertEquals(3, workflowsRoot.path("schemaVersion").asInt());
        assertEquals(
                30L, workflowsRoot.path("startupTimeline").path("preRuntimeMs").asLong());
        assertEquals(
                210L,
                workflowsRoot.path("startupTimeline").path("hostObservedMs").asLong());
        assertTrue(workflowsRoot
                .path("startupTimeline")
                .path("loadingWindowClosedMs")
                .isNull());
        assertFalse(workflowsRoot.path("startupTimeline").path("complete").asBoolean());

        final Path cameraOutput = temporary.resolve("logs/camera-v1.json");
        new PerformanceProbeReportWriter()
                .write(
                        cameraOutput,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "camera",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, partialTimeline));
        final JsonNode cameraRoot = JSON.readTree(Files.readAllBytes(cameraOutput));
        assertEquals(1, cameraRoot.path("schemaVersion").asInt());
        assertTrue(cameraRoot.path("startupTimeline").isMissingNode());

        final Path imagesOutput = temporary.resolve("logs/images-v2.json");
        new PerformanceProbeReportWriter()
                .write(
                        imagesOutput,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "images",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, partialTimeline));
        final JsonNode imagesRoot = JSON.readTree(Files.readAllBytes(imagesOutput));
        assertEquals(2, imagesRoot.path("schemaVersion").asInt());
        assertTrue(imagesRoot.path("startupTimeline").isMissingNode());
    }

    @Test
    void startupScenarioEmitsHookPhasesWhenRecorded() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());
        timeline.recordPreRuntime();
        timeline.recordHostObserved();
        timeline.recordHookPhase("HOST_RESOLVED", 75L, 1L, 14L, 1L);
        timeline.recordHookPhase("RUNTIME_STARTED", 35L, 0L, 0L, 1L);
        timeline.recordLoadingWindowClosed();

        final Path output = temporary.resolve("logs/startup-hook-phases.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "startup",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, timeline.snapshot()));

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        final JsonNode hookPhases = root.path("startupTimeline").path("hookPhases");
        assertEquals(2, hookPhases.size());
        final JsonNode hostResolved = hookPhases.path("HOST_RESOLVED");
        assertEquals(75L, hostResolved.path("elapsedMs").asLong());
        assertEquals(1L, hostResolved.path("loadedCaptures").asLong());
        assertEquals(14L, hostResolved.path("loadedCaptureMs").asLong());
        assertEquals(1L, hostResolved.path("batchRetransforms").asLong());
        final JsonNode runtimeStarted = hookPhases.path("RUNTIME_STARTED");
        assertEquals(35L, runtimeStarted.path("elapsedMs").asLong());
        assertEquals(0L, runtimeStarted.path("loadedCaptures").asLong());
        assertEquals(0L, runtimeStarted.path("loadedCaptureMs").asLong());
        assertEquals(1L, runtimeStarted.path("batchRetransforms").asLong());
    }

    @Test
    void startupScenarioEmitsExtendedHookPhaseSubPhaseMetrics() throws Exception {
        final PerformanceProbeRecorder recorder = new PerformanceProbeRecorder();
        final PerformanceProbeStartupTimeline timeline = new PerformanceProbeStartupTimeline(System.nanoTime());
        timeline.recordPreRuntime();
        timeline.recordHostObserved();
        timeline.recordHookPhase("HOST_RESOLVED", 140L, 2L, 19L, 1L, 24L, 17L, 48L, 41L, 16L, 29L);
        timeline.recordHookPhase("RUNTIME_STARTED", 35L, 0L, 0L, 1L);
        timeline.recordLoadingWindowClosed();

        final Path output = temporary.resolve("logs/startup-hook-subphases.json");
        new PerformanceProbeReportWriter()
                .write(
                        output,
                        ReviewedHostArtifacts.CUBISM_5_3_02_VERSION,
                        ARTIFACT_SHA,
                        "startup",
                        1_700_000_000_000L,
                        1_700_000_010_000L,
                        recorder.snapshot(null, timeline.snapshot()));

        final JsonNode root = JSON.readTree(Files.readAllBytes(output));
        final JsonNode hostResolved =
                root.path("startupTimeline").path("hookPhases").path("HOST_RESOLVED");
        assertEquals(140L, hostResolved.path("elapsedMs").asLong());
        assertEquals(2L, hostResolved.path("loadedCaptures").asLong());
        assertEquals(19L, hostResolved.path("loadedCaptureMs").asLong());
        assertEquals(1L, hostResolved.path("batchRetransforms").asLong());
        assertEquals(24L, hostResolved.path("precaptureMs").asLong());
        assertEquals(17L, hostResolved.path("bindMs").asLong());
        assertEquals(48L, hostResolved.path("prepareMs").asLong());
        assertEquals(41L, hostResolved.path("retransformMs").asLong());
        assertEquals(16L, hostResolved.path("referenceReads").asLong());
        assertEquals(29L, hostResolved.path("referenceReadMs").asLong());

        final JsonNode runtimeStarted =
                root.path("startupTimeline").path("hookPhases").path("RUNTIME_STARTED");
        assertEquals(0L, runtimeStarted.path("precaptureMs").asLong());
        assertEquals(0L, runtimeStarted.path("bindMs").asLong());
        assertEquals(0L, runtimeStarted.path("prepareMs").asLong());
        assertEquals(0L, runtimeStarted.path("retransformMs").asLong());
        assertEquals(0L, runtimeStarted.path("referenceReads").asLong());
        assertEquals(0L, runtimeStarted.path("referenceReadMs").asLong());
    }
}
