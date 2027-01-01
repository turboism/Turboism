package dev.turboism.plugin.mcp.domain.session.export;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityLoss;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelitySummary;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightIssue;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightOptions;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightReport;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageStatus;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStageSummary;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;

/**
 * Read-only MCP tool domain exposing {@link RuntimeExportPreflightEngine} via
 * {@code turboism.export.preflight}. Never mutates model state, never writes files, and never
 * requires or consumes file grants.
 */
public final class McpExportPreflightDomain {

    /** Constant or field for preflight. */
    public static final String PREFLIGHT = "turboism.export.preflight";

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpExportPreflightDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpExportPreflightDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpExportPreflightSchemas.definition(),
                McpOperationEffect.READ,
                McpExecutionAffinity.UI_THREAD,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.export-preflight.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "runtime_export_preflight",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Zero-side-effect multi-stage Cubism runtime export preflight across moc3, textures, motion3, exp3, pose3, userdata3, fade, cdi3, model3, and physics3."))),
                execution,
                this::preflight)));
    }

    private Map<String, Object> preflight(final Map<String, Object> args) {
        try {
            final RuntimeExportPreflightOptions options = parseOptions(args);
            final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                    cubism, options, () -> Thread.currentThread().isInterrupted());
            return McpWriteResults.envelope(projectReport(report));
        } catch (CancellationException cancelled) {
            return error("CANCELLED");
        } catch (IllegalArgumentException invalid) {
            return error("INVALID_ARGUMENT");
        } catch (IllegalStateException unavailable) {
            return error("NO_ACTIVE_MODEL");
        } catch (UnsupportedOperationException unsupported) {
            return error("UNAVAILABLE");
        } catch (RuntimeException failure) {
            return error("PREFLIGHT_FAILED");
        }
    }

    /**
     * Handles parse options.
     *
     * @param args args
     * @return result of parse options
     */
    public static RuntimeExportPreflightOptions parseOptions(final Map<String, Object> args) {
        if (args == null || args.isEmpty()) {
            return RuntimeExportPreflightOptions.defaults();
        }
        final Optional<CubismMocFormat> targetFormat = parseTargetFormat(args.get("targetFormat"));
        final Set<RuntimeExportPreflightStage> stages = parseStages(args.get("stages"));
        final int maxFindings = parseInt(args.get("maxFindings"), RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS);
        final long maxTotalTexturePixels = parseLong(
                args.get("maxTotalTexturePixels"), RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS);
        final int maxTextureDimension =
                parseInt(args.get("maxTextureDimension"), RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION);
        final boolean runInMemoryMocTrial = Boolean.TRUE.equals(args.get("runInMemoryMocTrial"));
        final Optional<String> sceneGuid = parseOptionalText(args.get("sceneGuid"));
        final boolean includePhysics = parseBoolDefaultTrue(args.get("includePhysics"));
        final boolean includeExpressions = parseBoolDefaultTrue(args.get("includeExpressions"));
        final boolean includePose = parseBoolDefaultTrue(args.get("includePose"));
        final boolean includeUserData = parseBoolDefaultTrue(args.get("includeUserData"));
        final boolean includeHitAreas = parseBoolDefaultTrue(args.get("includeHitAreas"));
        final boolean includeDisplayInfo = parseBoolDefaultTrue(args.get("includeDisplayInfo"));
        final boolean checkLoopContinuity = Boolean.TRUE.equals(args.get("checkLoopContinuity"));

        return new RuntimeExportPreflightOptions(
                targetFormat,
                stages,
                maxFindings,
                maxTotalTexturePixels,
                maxTextureDimension,
                runInMemoryMocTrial,
                Optional.empty(),
                Optional.empty(),
                sceneGuid,
                includePhysics,
                includeExpressions,
                includePose,
                includeUserData,
                includeHitAreas,
                includeDisplayInfo,
                checkLoopContinuity);
    }

    /**
     * Handles project report.
     *
     * @param report report
     * @return result of project report
     */
    public static Map<String, Object> projectReport(final RuntimeExportPreflightReport report) {
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("decision", report.decision().id());
        out.put("targetFormat", report.targetFormat().name());
        out.put("sourceSnapshotId", report.sourceSnapshotId());
        out.put(
                "stages",
                report.stages().stream()
                        .map(McpExportPreflightDomain::projectStage)
                        .toList());
        out.put(
                "issues",
                report.issues().stream()
                        .map(McpExportPreflightDomain::projectIssue)
                        .toList());
        out.put("totalIssueCount", report.totalIssueCount());
        out.put("errorCount", report.errorCount());
        out.put("warningCount", report.warningCount());
        out.put("truncated", report.truncated());
        out.put("maxFindings", report.maxFindings());
        out.put(
                "fidelityLosses",
                report.fidelityLosses().stream()
                        .map(McpExportPreflightDomain::projectFidelityLoss)
                        .toList());
        out.put("fidelitySummary", projectFidelitySummary(report.fidelitySummary()));
        return out;
    }

    /**
     * Handles compact summary.
     *
     * @param report report
     * @return result of compact summary
     */
    public static Map<String, Object> compactSummary(final RuntimeExportPreflightReport report) {
        final List<String> blockingStages = report.stages().stream()
                .filter(s -> s.status() == RuntimeExportPreflightStageStatus.BLOCKED)
                .map(s -> s.stage().id())
                .toList();
        final var out = new LinkedHashMap<String, Object>();
        out.put("decision", report.decision().id());
        out.put("targetFormat", report.targetFormat().name());
        out.put("sourceSnapshotId", report.sourceSnapshotId());
        out.put("errorCount", report.errorCount());
        out.put("warningCount", report.warningCount());
        out.put("totalIssueCount", report.totalIssueCount());
        out.put("truncated", report.truncated());
        out.put("blockingStages", blockingStages);
        out.put("fidelitySummary", projectFidelitySummary(report.fidelitySummary()));
        return out;
    }

    private static Map<String, Object> projectStage(final RuntimeExportPreflightStageSummary summary) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("stage", summary.stage().id());
        map.put("status", summary.status().id());
        map.put("issueCount", summary.errorCount() + summary.warningCount() + summary.infoCount());
        map.put("errorCount", summary.errorCount());
        map.put("warningCount", summary.warningCount());
        map.put("infoCount", summary.infoCount());
        map.put("summary", summary.summary());
        return map;
    }

    private static Map<String, Object> projectIssue(final RuntimeExportPreflightIssue issue) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("stage", issue.stage().id());
        map.put("objectId", issue.objectId());
        map.put("objectKind", issue.objectKind());
        map.put("objectName", issue.objectName());
        map.put("code", issue.code());
        map.put("severity", issue.severity().id());
        map.put("message", issue.message());
        map.put("suggestion", issue.suggestion());
        map.put("relatedIds", issue.relatedIds());
        return map;
    }

    private static Map<String, Object> projectFidelityLoss(final RuntimeExportFidelityLoss loss) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("stage", loss.stage().id());
        map.put("objectId", loss.objectId());
        map.put("objectKind", loss.objectKind());
        map.put("objectName", loss.objectName());
        map.put("feature", loss.feature());
        map.put("requiredFormat", loss.requiredFormat().name());
        map.put("targetFormat", loss.targetFormat().name());
        map.put("handling", loss.handling().id());
        map.put("note", loss.note());
        map.put("suggestion", loss.suggestion());
        return map;
    }

    private static Map<String, Object> projectFidelitySummary(final RuntimeExportFidelitySummary summary) {
        final var map = new LinkedHashMap<String, Object>();
        map.put("lossless", summary.lossless());
        map.put("totalLossCount", summary.totalLossCount());
        map.put("bakedCount", summary.bakedCount());
        map.put("approximatedCount", summary.approximatedCount());
        map.put("droppedCount", summary.droppedCount());
        map.put("truncated", summary.truncated());
        return map;
    }

    private static Optional<CubismMocFormat> parseTargetFormat(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("targetFormat must be a non-blank string");
        }
        return Optional.of(CubismMocFormat.valueOf(text.trim().toUpperCase(Locale.ROOT)));
    }

    private static Set<RuntimeExportPreflightStage> parseStages(final Object raw) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("stages must be an array");
        }
        if (list.isEmpty()) {
            return Set.of();
        }
        final EnumSet<RuntimeExportPreflightStage> selected = EnumSet.noneOf(RuntimeExportPreflightStage.class);
        for (final Object item : list) {
            if (!(item instanceof String text)) {
                throw new IllegalArgumentException("stage entry must be a string");
            }
            selected.add(RuntimeExportPreflightStage.fromId(text));
        }
        return Set.copyOf(selected);
    }

    private static int parseInt(final Object raw, final int defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Number n) {
            return n.intValue();
        }
        throw new IllegalArgumentException("Expected integer");
    }

    private static long parseLong(final Object raw, final long defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Number n) {
            return n.longValue();
        }
        throw new IllegalArgumentException("Expected integer");
    }

    private static Optional<String> parseOptionalText(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException("Expected string");
        }
        final String trimmed = text.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    private static boolean parseBoolDefaultTrue(final Object raw) {
        if (raw == null) {
            return true;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException("Expected boolean");
    }

    private static Map<String, Object> error(final String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }
}
