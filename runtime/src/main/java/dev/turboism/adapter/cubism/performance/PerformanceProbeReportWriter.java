package dev.turboism.adapter.cubism.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.optimization.clipmask.ClipMaskScissorBridge;
import dev.turboism.core.io.DurableFile;
import dev.turboism.core.io.WriteOptions;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Serializes a probe capture to a pretty-printed JSON report on disk.
 *
 * <p>The report identifies the exact bytes it describes - host artifact, agent, and
 * fixture digests - so a measurement can never be silently attributed to a different
 * build. Output is capped at 256 KiB and published through a uniquely named sibling
 * temporary file, atomically where the filesystem allows.</p>
 */
public final class PerformanceProbeReportWriter {

    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private static final int MAX_BYTES = 256 * 1024;
    /** A report is evidence, not live state: a plain replacing move is better than no report. */
    private static final WriteOptions PREFER_ATOMIC_REPLACE =
            WriteOptions.DEFAULT.withAtomicity(WriteOptions.Atomicity.PREFERRED);

    private final ObjectMapper mapper = RuntimeJson.standard();

    /**
     * Writes a {@code turboism.cubism.performance-probe} JSON document. Camera/edit retain
     * schema v1; the opt-in images scenario uses v2 with sampled latency bounds and explicit
     * measurement limitations. Creates parent directories and replaces an existing file.
     *
     * <p>The exact Cubism version and artifact digest are supplied by the installer profile
     * that selected the independently reviewed target set.</p>
     *
     * @param output             destination path; resolved to an absolute normalized path
     * @param cubismVersion      exact reviewed Cubism Editor version
     * @param artifactSha256     digest of the instrumented Cubism artifact
     * @param scenario           name of the measured scenario
     * @param startedEpochMillis when the capture window opened
     * @param endedEpochMillis   when the capture window closed
     * @param snapshot           the counters to report
     * @throws IOException when the encoded report exceeds 256 KiB, or the file cannot be
     *     created, written, or moved into place
     */
    public void write(
            final Path output,
            final String cubismVersion,
            final String artifactSha256,
            final String scenario,
            final long startedEpochMillis,
            final long endedEpochMillis,
            final PerformanceProbeRecorder.Snapshot snapshot)
            throws IOException {
        final boolean images = "images".equals(scenario);
        final boolean memoryScenario = "memory".equals(scenario);
        final boolean workflowsScenario = "workflows".equals(scenario);
        final boolean startupScenario = "startup".equals(scenario);
        final boolean extendedSession = memoryScenario || workflowsScenario || startupScenario;
        if (!images && !extendedSession && !"camera".equals(scenario) && !"edit".equals(scenario)) {
            throw new IllegalArgumentException("unsupported performance probe scenario");
        }
        if (images
                && (!ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)
                        || artifactSha256 == null
                        || !SHA256_HEX_PATTERN.matcher(artifactSha256).matches())) {
            throw new IllegalArgumentException(
                    "image diagnostics require a reviewed contract and actual artifact digest");
        }
        final Map<String, Object> report = new LinkedHashMap<>();
        report.put("format", "turboism.cubism.performance-probe");
        report.put("schemaVersion", extendedSession ? 3 : (images ? 2 : 1));
        report.put("cubismVersion", requireText(cubismVersion, "cubismVersion"));
        report.put("artifactSha256", artifactSha256);
        report.put("scenario", scenario);
        report.put(
                "capture",
                Map.of(
                        "startEpochMs",
                        startedEpochMillis,
                        "endEpochMs",
                        endedEpochMillis,
                        "dropped",
                        0,
                        "failures",
                        snapshot.failures()));
        final Map<String, Object> metrics = new LinkedHashMap<>();
        snapshot.metrics().forEach((metric, value) -> {
            if (!includeMetricInScenario(metric, images, workflowsScenario)) return;
            final Map<String, Object> reading = new LinkedHashMap<>();
            reading.put("calls", value.calls());
            reading.put("sampled", value.sampled());
            reading.put("totalNanos", value.totalNanos());
            reading.put("maxNanos", value.maxNanos());
            if (images || workflowsScenario) {
                final PerformanceProbeRecorder.LatencySnapshot latency = value.latency();
                reading.put(
                        "latency",
                        Map.of(
                                "samples", latency.samples(),
                                "p50UpperBoundNanos", latency.p50UpperBoundNanos(),
                                "p95UpperBoundNanos", latency.p95UpperBoundNanos(),
                                "p99UpperBoundNanos", latency.p99UpperBoundNanos()));
            }
            metrics.put(metricName(metric), reading);
        });
        report.put("metrics", metrics);
        if (extendedSession) {
            if (snapshot.runtimeMemory() != null) {
                report.put("runtimePeakMemory", serializeRuntimeMemory(snapshot.runtimeMemory()));
            }
            if (workflowsScenario && snapshot.coreWorkflows() != null) {
                report.put("coreWorkflowLatency", serializeCoreWorkflows(snapshot.coreWorkflows()));
            }
            if (snapshot.startupTimeline() != null) {
                report.put("startupTimeline", serializeStartupTimeline(snapshot.startupTimeline()));
            }
        }
        final Map<String, Long> clipMask = ClipMaskProbeBridge.installedSnapshot();
        if (!clipMask.isEmpty()) {
            report.put("clipMask", new LinkedHashMap<>(clipMask));
        }
        final Map<String, Long> clipMaskScissor = ClipMaskScissorBridge.installedSnapshot();
        if (!clipMaskScissor.isEmpty()) {
            report.put("clipMaskScissor", new LinkedHashMap<>(clipMaskScissor));
        }
        if (images)
            report.put(
                    "measurement",
                    Map.of(
                            "timing", "sampled-inclusive-method-wall-time",
                            "quantiles", "base2-bucket-upper-bound",
                            "counts", "method-entries-including-failures",
                            "gpuTime", "not-measured",
                            "uploadBytes", "not-measured"));
        report.put("writtenAt", Instant.now().toString());

        final byte[] bytes = mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(report);
        if (bytes.length > MAX_BYTES) throw new IOException("performance probe report exceeds 256 KiB");
        final Path target = output.toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        DurableFile.at(target).withOptions(PREFER_ATOMIC_REPLACE).replace(bytes);
    }

    private static boolean includeMetricInScenario(
            final PerformanceProbeMetric metric, final boolean images, final boolean workflowsScenario) {
        if (metric.id() <= PerformanceProbeMetric.REINIT_MODEL_INSTANCE_EXE.id()) {
            return true;
        }
        if (images && metric.id() <= PerformanceProbeMetric.TEXTURE_REDRAW.id()) {
            return true;
        }
        return workflowsScenario && metric.isCoreWorkflow();
    }

    private static Map<String, Object> serializeRuntimeMemory(
            final PerformanceProbeMemoryTracker.RuntimeMemorySnapshot memory) {
        final Map<String, Object> section = new LinkedHashMap<>();
        section.put("metricId", "runtime-peak-memory");
        section.put("sampleCount", memory.sampleCount());
        section.put("rssAvailable", memory.rssAvailable());
        section.put("steadyStateMiB", serializeMemoryBreakdown(memory.steadyStateMiB()));
        section.put("peakMiB", serializeMemoryBreakdown(memory.peakMiB()));
        final Map<String, Object> oom = new LinkedHashMap<>();
        oom.put("detected", memory.oomDetected());
        oom.put("count", memory.oomCount());
        section.put("oom", oom);
        final Map<String, Object> edtFreeze = new LinkedHashMap<>();
        edtFreeze.put("detected", memory.edtFreezeDetected());
        edtFreeze.put("count", memory.edtFreezeCount());
        edtFreeze.put("maxStallMs", memory.edtMaxStallMs());
        edtFreeze.put("thresholdMs", memory.edtFreezeThresholdMs());
        section.put("edtFreeze", edtFreeze);
        return section;
    }

    private static Map<String, Object> serializeMemoryBreakdown(
            final PerformanceProbeMemoryTracker.MemoryBreakdown breakdown) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("jvmHeapMiB", breakdown.jvmHeapMiB());
        map.put("jvmNonHeapMiB", breakdown.jvmNonHeapMiB());
        map.put("jvmTotalMiB", breakdown.jvmTotalMiB());
        map.put("processRssMiB", breakdown.processRssMiB());
        return map;
    }

    private static Map<String, Object> serializeCoreWorkflows(
            final PerformanceProbeRecorder.CoreWorkflowTelemetrySnapshot workflows) {
        final Map<String, Object> section = new LinkedHashMap<>();
        section.put("metricId", "core-workflow-latency");
        section.put("combinedWallClockLatencyMs", workflows.combinedWallClockLatencyMs());
        final Map<String, Object> entries = new LinkedHashMap<>();
        workflows.workflows().forEach((name, reading) -> {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("invocations", reading.invocations());
            item.put("wallClockLatencyMs", reading.wallClockLatencyMs());
            item.put("maxWallClockLatencyMs", reading.maxWallClockLatencyMs());
            item.put("peakMemoryDeltaMiB", reading.peakMemoryDeltaMiB());
            entries.put(name, item);
        });
        section.put("workflows", entries);
        return section;
    }

    private static Map<String, Object> serializeStartupTimeline(
            final PerformanceProbeStartupTimeline.Snapshot timeline) {
        final Map<String, Object> section = new LinkedHashMap<>();
        section.put("metricId", "host-startup-time");
        section.put("preRuntimeMs", timeline.preRuntimeMs());
        section.put("hostObservedMs", timeline.hostObservedMs());
        section.put("loadingWindowClosedMs", timeline.loadingWindowClosedMs());
        section.put("complete", timeline.isComplete());
        if (!timeline.hookPhases().isEmpty()) {
            final Map<String, Object> phases = new LinkedHashMap<>();
            timeline.hookPhases().forEach((phase, metrics) -> {
                final Map<String, Object> item = new LinkedHashMap<>();
                item.put("elapsedMs", metrics.elapsedMs());
                item.put("loadedCaptures", metrics.loadedCaptures());
                item.put("loadedCaptureMs", metrics.loadedCaptureMs());
                item.put("batchRetransforms", metrics.batchRetransforms());
                item.put("precaptureMs", metrics.precaptureMs());
                item.put("bindMs", metrics.bindMs());
                item.put("prepareMs", metrics.prepareMs());
                item.put("retransformMs", metrics.retransformMs());
                item.put("referenceReads", metrics.referenceReads());
                item.put("referenceReadMs", metrics.referenceReadMs());
                phases.put(phase, item);
            });
            section.put("hookPhases", phases);
        }
        return section;
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static String metricName(final PerformanceProbeMetric metric) {
        final String name = metric.name().toLowerCase(java.util.Locale.ROOT);
        final StringBuilder result = new StringBuilder(name.length());
        boolean upper = false;
        for (int i = 0; i < name.length(); i++) {
            final char character = name.charAt(i);
            if (character == '_') {
                upper = true;
            } else {
                result.append(upper ? Character.toUpperCase(character) : character);
                upper = false;
            }
        }
        return result.toString();
    }
}
