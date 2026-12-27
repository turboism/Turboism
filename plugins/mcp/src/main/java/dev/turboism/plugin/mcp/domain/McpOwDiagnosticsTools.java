package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.DiagnosticsCapabilities;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.ModelStatisticsSnapshot;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderEntry;
import dev.turboism.sdk.cubism.owdiagnostics.OwDiagnosticsService.RenderOrderSnapshot;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Independent MCP tool domain for on-demand Cubism Original Workflow ({@code OWViewer}) model
 * statistics and render order diagnostics ({@value #TOOL}).
 */
public final class McpOwDiagnosticsTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.diagnostics";

    private static final String ARG_ACTION = "action";

    private static final String ACTION_CAPABILITIES = "capabilities";
    private static final String ACTION_READ_STATISTICS = "read_statistics";
    private static final String ACTION_READ_RENDER_ORDER = "read_render_order";

    private static final List<String> ACTIONS =
            List.of(ACTION_CAPABILITIES, ACTION_READ_STATISTICS, ACTION_READ_RENDER_ORDER);

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwDiagnosticsTools} instance.
     *
     * @param cubism the cubism facade
     * @param execution the execution bridge
     */
    public McpOwDiagnosticsTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the tool catalog for Original Workflow diagnostics.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.preview-diagnostics");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Read on-demand Original Workflow model statistics and render order diagnostics",
                        "Queries diagnostics capabilities and reads on-demand model statistics and 5.3.00+ "
                                + "render order snapshots from Cubism Original Workflow Viewer (OWViewer) with "
                                + "explicit degradation on earlier releases.",
                        inputSchema(),
                        true,
                        false),
                McpOperationEffect.READ,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.preview-diagnostics",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CAPABILITIES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Queries Original Workflow diagnostics capability flags."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_STATISTICS,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.diagnostics.statistics"),
                                        "Reads on-demand model statistics across all reviewed releases."),
                                McpVersionSupport.OperationSupport.available(
                                        "read_statistics_offscreen_depth",
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.diagnostics.offscreen_depth"),
                                        "Offscreen rendering depth diagnostics are available on Cubism 5.3.00+."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_RENDER_ORDER,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.operationStep("ow.diagnostics.render_order"),
                                        "Render order widget diagnostics are available on Cubism 5.3.00+."))),
                execution,
                this::dispatch)));
    }

    private OwDiagnosticsService service() {
        return cubism.owDiagnostics();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            return switch (action) {
                case ACTION_CAPABILITIES -> {
                    final DiagnosticsCapabilities caps =
                            execution.ui(() -> service().capabilities());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("statisticsSupported", caps.statisticsSupported());
                    out.put("offscreenDepthSupported", caps.offscreenDepthSupported());
                    out.put("renderOrderSupported", caps.renderOrderSupported());
                    out.put("unavailableReason", caps.unavailableReason());
                    yield envelope(out);
                }
                case ACTION_READ_STATISTICS -> {
                    final ModelStatisticsSnapshot stats =
                            execution.ui(() -> service().readStatistics());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("statisticsText", stats.statisticsText());
                    out.put("canvasWidth", stats.canvasWidth());
                    out.put("canvasHeight", stats.canvasHeight());
                    out.put("parameterCount", stats.parameterCount());
                    out.put("partCount", stats.partCount());
                    out.put("drawableCount", stats.drawableCount());
                    out.put("offscreenCount", stats.offscreenCount());
                    out.put("maxOffscreenDepth", stats.maxOffscreenDepth());
                    out.put("offscreenDepthSupported", stats.offscreenDepthSupported());
                    yield envelope(out);
                }
                case ACTION_READ_RENDER_ORDER -> {
                    final RenderOrderSnapshot ro = execution.ui(() -> service().readRenderOrder());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("supported", ro.supported());
                    out.put("count", ro.entries().size());
                    out.put(
                            "entries",
                            ro.entries().stream()
                                    .map(McpOwDiagnosticsTools::entryMap)
                                    .toList());
                    out.put("unavailableReason", ro.unavailableReason());
                    yield envelope(out);
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static Map<String, Object> entryMap(final RenderOrderEntry entry) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("index", entry.index());
        out.put("id", entry.id());
        out.put("type", entry.type().name());
        out.put("renderOrder", entry.renderOrder());
        return out;
    }

    private static String requiredText(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-empty string");
        }
        return text.trim();
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        return envelope(out);
    }

    private static Map<String, Object> inputSchema() {
        return object(properties(entry(ARG_ACTION, enumSchema(ACTIONS))), List.of(ARG_ACTION));
    }
}
