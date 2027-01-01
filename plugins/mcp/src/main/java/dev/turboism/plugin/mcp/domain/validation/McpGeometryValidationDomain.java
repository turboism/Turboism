package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.quality.McpGeometryQuality;
import dev.turboism.plugin.mcp.geometry.quality.McpUvAlphaCoverage;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonDiagnostic;
import dev.turboism.sdk.cubism.model.HostConflictPolygonDiagnosticReport;
import dev.turboism.sdk.cubism.model.HostConflictPolygonHighlightState;
import dev.turboism.sdk.cubism.model.HostConflictPolygonQuery;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Read-only findings on an explicitly scoped, live-verified immutable ArtMesh snapshot. */
public final class McpGeometryValidationDomain {
    /** Constant or field for validate. */
    public static final String VALIDATE = "turboism.validation.geometry";
    /** Constant or field for host conflict polygons. */
    public static final String HOST_CONFLICT_POLYGONS = "turboism.validation.host_conflict_polygons";
    /** Constant or field for host conflict polygons control. */
    public static final String HOST_CONFLICT_POLYGONS_CONTROL = "turboism.validation.host_conflict_polygons_control";
    /** Constant or field for interval scan. */
    public static final String INTERVAL_SCAN = "turboism.validation.interval_scan";
    /** Constant or field for max conflict response bytes. */
    public static final int MAX_CONFLICT_RESPONSE_BYTES = 240 * 1024;
    /** Constant or field for max interval scan response bytes. */
    public static final int MAX_INTERVAL_SCAN_RESPONSE_BYTES = 240 * 1024;

    private static final int MAX_VERTICES_PER_DRAWABLE_CAP = 6000;
    private static final int MAX_TOTAL_VERTICES_CAP = 24000;
    private static final int MAX_DRAWABLE_FILTER_IDS = 1024;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final CubismFacade cubism;
    private final McpRenderGeometry.RenderContextSource render;
    private final McpIntervalScanHandler intervalScan;

    /**
     * Creates a new {@link McpGeometryValidationDomain} instance.
     *
     * @param snapshots snapshots
     * @param execution execution
     * @param context context
     */
    public McpGeometryValidationDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this(snapshots, execution, context, null, null, System::nanoTime);
    }

    /**
     * Creates a new {@link McpGeometryValidationDomain} instance.
     *
     * @param snapshots snapshots
     * @param execution execution
     * @param context context
     * @param cubism cubism
     * @param render render
     */
    public McpGeometryValidationDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            CubismFacade cubism,
            McpRenderGeometry.RenderContextSource render) {
        this(snapshots, execution, context, cubism, render, System::nanoTime);
    }

    /**
     * Creates a new {@link McpGeometryValidationDomain} instance.
     *
     * @param snapshots snapshots
     * @param execution execution
     * @param context context
     * @param cubism cubism
     * @param render render
     * @param clockNanos clock nanos
     */
    public McpGeometryValidationDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context,
            CubismFacade cubism,
            McpRenderGeometry.RenderContextSource render,
            LongSupplier clockNanos) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
        this.cubism = cubism;
        this.render = render;
        this.intervalScan = new McpIntervalScanHandler(cubism, render, Objects.requireNonNull(clockNanos));
    }

    /**
     * Handles tools.
     *
     * @return result of tools
     */
    public McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        var conflictVersions =
                ReviewedVersions.since("5.3.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpGeometryValidationSchemas.definition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "stored_artmesh_quality",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Source/stored ArtMesh diagnostics including bounded robust positive-area triangle overlap on live-verified immutable snapshots. Explicit stored reference, ordinary-only comparisons; budget-limited overlap is INCOMPLETE. No boundary contacts, cross-object/evaluated geometry or visual acceptance."),
                                        McpVersionSupport.OperationSupport.available(
                                                "host_conflict_polygons",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                conflictVersions,
                                                "Read-only host ConflictPolygon counts, optional bounded XY vertices, and optional highlight state on Cubism Editor 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03."))),
                        execution,
                        this::validate),
                McpRegisteredTool.typed(
                        McpGeometryValidationSchemas.hostConflictPolygonsDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.host-conflict-polygons.read",
                                conflictVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "host_conflict_polygons",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                conflictVersions,
                                                "Read-only host ConflictPolygon counts, optional bounded XY vertices, and optional highlight state on Cubism Editor 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03."))),
                        execution,
                        this::hostConflictPolygons),
                McpRegisteredTool.typed(
                        McpGeometryValidationSchemas.hostConflictPolygonsControlDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.host-conflict-polygons.control",
                                conflictVersions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "host_conflict_polygons_control",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                conflictVersions,
                                                "Synchronous host ConflictPolygon cache update/clear and editor-global viewport highlight control (persisted to UUConfig(\"conflictPolygon.highlightEnabled\"), non-undoable) on Cubism Editor 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03."))),
                        execution,
                        this::hostConflictPolygonsControl),
                intervalScanTool()));
    }

    /**
     * Handles interval scan tool.
     *
     * @return result of interval scan tool
     */
    public McpRegisteredTool intervalScanTool() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpRegisteredTool.typedUiSnapshot(
                McpGeometryValidationSchemas.intervalScanDefinition(),
                McpOperationEffect.READ,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "interval_scan",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Read-only, zero-rasterization adaptive interval scanner over parameter paths and animation timelines using offline CPU pose evaluation."))),
                execution,
                intervalScan::prepareIntervalScan,
                intervalScan::snapshotIntervalScan,
                intervalScan::computeIntervalScan);
    }

    private Map<String, Object> hostConflictPolygons(Map<String, Object> args) {
        try {
            var required = Set.of("documentId", "modelId");
            var allowed = Set.of(
                    "documentId",
                    "modelId",
                    "includeZeroCounts",
                    "includeVertices",
                    "drawableIds",
                    "maxVerticesPerDrawable",
                    "maxTotalVertices",
                    "includeHighlightState");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException();
            }
            boolean includeZeroCounts = McpToolArgParsers.optionalBoolean(args, "includeZeroCounts", true);
            boolean includeVertices = McpToolArgParsers.optionalBoolean(args, "includeVertices", false);
            boolean includeHighlightState = McpToolArgParsers.optionalBoolean(args, "includeHighlightState", false);
            List<ArtMeshId> drawableIds = optionalDrawableIds(args);
            int maxVerticesPerDrawable = McpToolArgParsers.optionalInt(
                    args,
                    "maxVerticesPerDrawable",
                    HostConflictPolygonQuery.DEFAULT_MAX_VERTICES_PER_DRAWABLE,
                    1,
                    MAX_VERTICES_PER_DRAWABLE_CAP);
            int maxTotalVertices = McpToolArgParsers.optionalInt(
                    args,
                    "maxTotalVertices",
                    HostConflictPolygonQuery.DEFAULT_MAX_TOTAL_VERTICES,
                    1,
                    MAX_TOTAL_VERTICES_CAP);

            var initial = requireBoundContext(args);
            var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("operation", "host_conflict_polygons");
            output.put("state", initial.binding());

            if (!includeVertices && drawableIds.isEmpty()) {
                HostConflictPolygonReport report = initial.model().hostConflictPolygons();
                List<Map<String, Object>> drawables =
                        new ArrayList<>(report.drawables().size());
                for (DrawableConflictPolygonCount entry : report.drawables()) {
                    if (!includeZeroCounts && entry.conflictPolygonCount() == 0) {
                        continue;
                    }
                    drawables.add(Map.of(
                            "drawableId", entry.drawableId().value(),
                            "conflictPolygonCount", entry.conflictPolygonCount()));
                }
                output.put("hasConflictPolygons", report.hasConflictPolygons());
                output.put("totalConflictPolygonCount", report.totalConflictPolygonCount());
                if (includeHighlightState) {
                    output.put("highlight", toHighlightMap(initial.model().hostConflictPolygonHighlight()));
                }
                output.put("drawables", List.copyOf(drawables));
                return envelope(output);
            }

            HostConflictPolygonQuery query = new HostConflictPolygonQuery(
                    includeVertices,
                    includeZeroCounts,
                    drawableIds,
                    includeVertices ? maxVerticesPerDrawable : 0,
                    includeVertices ? maxTotalVertices : 0);
            HostConflictPolygonDiagnosticReport report = initial.model().hostConflictPolygons(query);

            output.put("hasConflictPolygons", report.hasConflictPolygons());
            output.put("totalConflictPolygonCount", report.totalConflictPolygonCount());
            if (includeHighlightState) {
                output.put("highlight", toHighlightMap(initial.model().hostConflictPolygonHighlight()));
            }
            if (includeVertices) {
                output.put("vertexCoordinateLayout", "xy_triangle_list");
                output.put("verticesTruncated", report.verticesTruncated());
            }

            boolean anyTruncated = report.verticesTruncated();
            List<Map<String, Object>> drawables =
                    new ArrayList<>(report.drawables().size());
            output.put("drawables", drawables);
            int baseBytes = Json.stringify(output).getBytes(StandardCharsets.UTF_8).length;
            int estimatedBytes = baseBytes;

            for (DrawableConflictPolygonDiagnostic entry : report.drawables()) {
                if (!includeVertices) {
                    drawables.add(Map.of(
                            "drawableId", entry.drawableId().value(),
                            "conflictPolygonCount", entry.conflictPolygonCount()));
                    continue;
                }
                List<Map<String, Object>> retainedVertices =
                        new ArrayList<>(entry.vertices().size());
                boolean entryTruncated = entry.verticesTruncated();
                var candidate = new LinkedHashMap<String, Object>();
                candidate.put("drawableId", entry.drawableId().value());
                candidate.put("conflictPolygonCount", entry.conflictPolygonCount());
                candidate.put("totalVertexCount", entry.totalVertexCount());
                candidate.put("verticesTruncated", entryTruncated);
                candidate.put("vertices", retainedVertices);
                int entryOverhead = Json.stringify(candidate).getBytes(StandardCharsets.UTF_8).length + 2;
                if (estimatedBytes + entryOverhead > MAX_CONFLICT_RESPONSE_BYTES) {
                    if (entry.totalVertexCount() > 0) {
                        anyTruncated = true;
                        entryTruncated = true;
                    }
                    candidate.put("verticesTruncated", entryTruncated);
                    drawables.add(Collections.unmodifiableMap(candidate));
                    estimatedBytes += entryOverhead;
                    continue;
                }
                estimatedBytes += entryOverhead;
                for (Point2 pt : entry.vertices()) {
                    Map<String, Object> pointMap = Map.of("x", pt.x(), "y", pt.y());
                    int pointBytes = Json.stringify(pointMap).getBytes(StandardCharsets.UTF_8).length + 1;
                    if (estimatedBytes + pointBytes > MAX_CONFLICT_RESPONSE_BYTES) {
                        entryTruncated = true;
                        anyTruncated = true;
                        break;
                    }
                    retainedVertices.add(pointMap);
                    estimatedBytes += pointBytes;
                }
                candidate.put("verticesTruncated", entryTruncated);
                candidate.put("vertices", List.copyOf(retainedVertices));
                drawables.add(Collections.unmodifiableMap(candidate));
            }

            if (includeVertices) {
                output.put("verticesTruncated", anyTruncated);
            }
            output.put("drawables", List.copyOf(drawables));
            return envelope(output);
        } catch (UnsupportedOperationException unsupported) {
            return unsupportedVersionEnvelope(unsupported);
        } catch (RuntimeException failure) {
            String code = McpDomainSupport.errorCode(failure, "READ_FAILED");
            return envelope(
                    Map.of(
                            "ok",
                            false,
                            "error",
                            Map.of(
                                    "code",
                                    code,
                                    "message",
                                    "Host conflict-polygon diagnostics unavailable or rejected; rediscover active document scope.")));
        }
    }

    private Map<String, Object> hostConflictPolygonsControl(Map<String, Object> args) {
        try {
            var required = Set.of("documentId", "modelId", "action");
            var allowed =
                    Set.of("documentId", "modelId", "action", "drawableIds", "highlightEnabled", "highlightColor");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException();
            }
            String action = McpDomainSupport.text(args.get("action"), 64);
            var initial = requireBoundContext(args);

            var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("operation", "host_conflict_polygons_control");
            output.put("action", action);
            output.put("state", initial.binding());

            switch (action) {
                case "update" -> {
                    if (args.containsKey("highlightEnabled") || args.containsKey("highlightColor")) {
                        throw new IllegalArgumentException();
                    }
                    List<ArtMeshId> drawableIds = optionalDrawableIds(args);
                    int affected = initial.model().updateHostConflictPolygons(drawableIds);
                    output.put("scope", "model_runtime_cache_non_undoable");
                    output.put("affectedDrawableCount", affected);
                }
                case "clear" -> {
                    if (args.containsKey("highlightEnabled") || args.containsKey("highlightColor")) {
                        throw new IllegalArgumentException();
                    }
                    List<ArtMeshId> drawableIds = optionalDrawableIds(args);
                    int affected = initial.model().clearHostConflictPolygons(drawableIds);
                    output.put("scope", "model_runtime_cache_non_undoable");
                    output.put("affectedDrawableCount", affected);
                }
                case "set_highlight" -> {
                    if (args.containsKey("drawableIds")) {
                        throw new IllegalArgumentException();
                    }
                    boolean hasEnabled = args.containsKey("highlightEnabled");
                    boolean hasColor = args.containsKey("highlightColor");
                    if (!hasEnabled && !hasColor) {
                        throw new IllegalArgumentException();
                    }
                    boolean enabled;
                    Color color;
                    if (!hasEnabled || !hasColor) {
                        HostConflictPolygonHighlightState current =
                                initial.model().hostConflictPolygonHighlight();
                        enabled = hasEnabled ? requireBoolean(args.get("highlightEnabled")) : current.enabled();
                        color = hasColor ? parseUnitColor(args.get("highlightColor")) : current.color();
                    } else {
                        enabled = requireBoolean(args.get("highlightEnabled"));
                        color = parseUnitColor(args.get("highlightColor"));
                    }
                    HostConflictPolygonHighlightState updated =
                            initial.model().setHostConflictPolygonHighlight(enabled, color);
                    output.put("scope", "editor_global_non_undoable");
                    output.put("highlight", toHighlightMap(updated));
                }
                default -> throw new IllegalArgumentException();
            }
            return envelope(output);
        } catch (UnsupportedOperationException unsupported) {
            return unsupportedVersionEnvelope(unsupported);
        } catch (RuntimeException failure) {
            String code = McpDomainSupport.errorCode(failure, "WRITE_FAILED");
            return envelope(
                    Map.of(
                            "ok",
                            false,
                            "error",
                            Map.of(
                                    "code",
                                    code,
                                    "message",
                                    "Host conflict-polygon control unavailable or rejected; rediscover active document scope.")));
        }
    }

    private McpStoredAuthoringDomain.Context requireBoundContext(Map<String, Object> args) {
        var initial = context.get();
        if (!McpDomainSupport.text(args.get("documentId"), 4096)
                        .equals(initial.binding().get("documentId"))
                || !McpDomainSupport.text(args.get("modelId"), 4096)
                        .equals(initial.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
        return initial;
    }

    private static Map<String, Object> unsupportedVersionEnvelope(UnsupportedOperationException unsupported) {
        String message =
                unsupported.getMessage() == null || unsupported.getMessage().isBlank()
                        ? "Host conflict-polygon operations require Cubism Editor 5.3.00 or later."
                        : unsupported.getMessage();
        return envelope(Map.of("ok", false, "error", Map.of("code", "UNSUPPORTED_VERSION", "message", message)));
    }

    private static boolean requireBoolean(Object raw) {
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException();
        }
        return flag;
    }

    private static List<ArtMeshId> optionalDrawableIds(Map<String, Object> args) {
        if (!args.containsKey("drawableIds")) {
            return List.of();
        }
        if (!(args.get("drawableIds") instanceof List<?> values) || values.size() > MAX_DRAWABLE_FILTER_IDS) {
            throw new IllegalArgumentException();
        }
        List<ArtMeshId> ids = new ArrayList<>(values.size());
        for (Object item : values) {
            ids.add(new ArtMeshId(text(item)));
        }
        return List.copyOf(ids);
    }

    private static Color parseUnitColor(Object raw) {
        var colorFields = fields(raw, "red", "green", "blue", "alpha");
        float red = requireUnitChannel(colorFields.get("red"));
        float green = requireUnitChannel(colorFields.get("green"));
        float blue = requireUnitChannel(colorFields.get("blue"));
        float alpha = requireUnitChannel(colorFields.get("alpha"));
        return new Color(red, green, blue, alpha);
    }

    private static float requireUnitChannel(Object raw) {
        double value = McpDomainSupport.number(raw);
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException();
        }
        return (float) value;
    }

    private static Map<String, Object> toHighlightMap(HostConflictPolygonHighlightState state) {
        Color color = state.color();
        return Map.of(
                "enabled",
                state.enabled(),
                "color",
                Map.of("red", color.red(), "green", color.green(), "blue", color.blue(), "alpha", color.alpha()));
    }

    private Map<String, Object> validate(Map<String, Object> args) {
        try {
            var required = Set.of(
                    "documentId",
                    "modelId",
                    "objectId",
                    "snapshotId",
                    "includeSource",
                    "referenceFormGuid",
                    "formGuids",
                    "thresholds",
                    "maxFindings");
            var allowed = new HashSet<>(required);
            allowed.add("proposedEdits");
            allowed.add("includeTextureCoverage");
            allowed.add("textureCoverageThresholds");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException();
            boolean includeTextureCoverage = McpToolArgParsers.optionalBoolean(args, "includeTextureCoverage", false);
            if (!includeTextureCoverage && args.containsKey("textureCoverageThresholds")) {
                throw new IllegalArgumentException();
            }
            McpUvAlphaCoverage.Thresholds uvThresholds = includeTextureCoverage
                    ? McpUvAlphaCoverage.Thresholds.parse(args.get("textureCoverageThresholds"))
                    : null;
            var initial = context.get();
            if (!McpDomainSupport.text(args.get("documentId"), 4096)
                            .equals(initial.binding().get("documentId"))
                    || !McpDomainSupport.text(args.get("modelId"), 4096)
                            .equals(initial.binding().get("modelId"))) throw new McpDomainSupport.Stale();
            String id = McpDomainSupport.text(args.get("objectId"), 4096),
                    sid = McpDomainSupport.text(args.get("snapshotId"), 4096);
            var snapshot = snapshots.get(sid, McpRequestRegistry.currentSessionId());
            if (!snapshot.kind().equals("art_mesh")
                    || !(snapshot.nativeSnapshot() instanceof ArtMeshAuthoringSnapshot mesh))
                throw new UnsupportedOperationException("Only ArtMesh supported");
            if (!snapshot.objectId().equals(id)
                    || !snapshot.binding().equals(initial.binding())
                    || !mesh.artMeshId().value().equals(id)
                    || !mesh.sourceGuid().equals(snapshot.sourceGuid())) throw new McpDomainSupport.Stale();
            if (!(args.get("includeSource") instanceof Boolean includeSource)) throw new IllegalArgumentException();
            String reference = args.get("referenceFormGuid") == null
                    ? null
                    : McpDomainSupport.text(args.get("referenceFormGuid"), 4096);
            if (!(args.get("formGuids") instanceof List<?> values) || values.size() > 32)
                throw new IllegalArgumentException();
            var selected =
                    values.stream().map(McpGeometryValidationDomain::text).toList();
            var rawThresholds = fields(
                    args.get("thresholds"),
                    "minimumAreaRatio",
                    "maximumEdgeStretch",
                    "minimumEdgeCompression",
                    "maximumTriangleAspectRatio");
            var thresholds = new McpGeometryQuality.Thresholds(
                    McpDomainSupport.number(rawThresholds.get("minimumAreaRatio")),
                    McpDomainSupport.number(rawThresholds.get("maximumEdgeStretch")),
                    McpDomainSupport.number(rawThresholds.get("minimumEdgeCompression")),
                    McpDomainSupport.number(rawThresholds.get("maximumTriangleAspectRatio")));
            int maxFindings = McpDomainSupport.integer(args.get("maxFindings"));
            var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("objectId", id);
            output.put("snapshotId", sid);
            output.put("sourceGuid", McpDomainSupport.text(snapshot.sourceGuid(), 4096));
            output.put("state", initial.binding());
            output.put("includeSource", includeSource);
            output.put("referenceFormGuid", reference);
            output.put("checkedForms", selected);
            output.put("thresholds", rawThresholds);
            if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > 64 * 1024)
                throw new McpGeometryQuality.BudgetExceeded();
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            ArtMeshAuthoringSnapshot analyzed = mesh;
            List<?> proposed = List.of();
            if (args.containsKey("proposedEdits")) {
                if (!(args.get("proposedEdits") instanceof List<?> edits) || edits.isEmpty() || reference == null)
                    throw new IllegalArgumentException();
                proposed = edits;
                for (var edit : proposed) fields(edit, "formGuid", "coordinates", "positions");
                var plan = (McpKeyformWritePlan.Mesh) McpKeyformWritePlan.prepare(mesh, proposed);
                var requested = new HashSet<>(selected);
                if (plan.edits().stream()
                        .anyMatch(e -> e.formGuid().equals(reference) || !requested.contains(e.formGuid())))
                    throw new IllegalArgumentException();
                analyzed = plan.after();
            }
            output.put("proposedEditCount", proposed.size());
            var report =
                    McpGeometryQuality.analyze(analyzed, includeSource, reference, selected, thresholds, maxFindings);
            McpUvAlphaCoverage.Report uvReport = null;
            if (includeTextureCoverage) {
                var drawable = initial.model().drawables().find(new ArtMeshId(id));
                var pixelBatch = new McpTexturePixelBatch(initial.model());
                var sample = pixelBatch.sampleOf(drawable);
                int remainingFindings =
                        Math.max(0, maxFindings - report.findings().size());
                uvReport = McpUvAlphaCoverage.analyze(
                        analyzed.sourceGeometry(),
                        sample.pixels(),
                        sample.textureInput(),
                        uvThresholds,
                        remainingFindings);
            }
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            List<Map<String, Object>> combinedFindings = report.findings();
            int totalFindingCount = report.findingCount();
            boolean findingsTruncated = report.findingsTruncated();
            boolean analysisComplete = report.intersectionCheckComplete();
            String verdict = report.verdict();
            if (uvReport != null) {
                var merged = new ArrayList<>(report.findings());
                merged.addAll(uvReport.findings());
                combinedFindings = List.copyOf(merged);
                totalFindingCount += uvReport.findingCount();
                findingsTruncated = findingsTruncated
                        || uvReport.findingsTruncated()
                        || combinedFindings.size() < totalFindingCount;
                analysisComplete = analysisComplete && !uvReport.budgetExceeded();
                verdict = findingsTruncated || report.skippedComparisons() > 0 || !analysisComplete
                        ? "INCOMPLETE"
                        : totalFindingCount > 0 ? "FINDINGS" : "NO_FINDINGS_FOR_IMPLEMENTED_CHECKS";
            }
            output.put(
                    "coordinateSpace",
                    includeTextureCoverage
                            ? "Native source/stored coordinates analyzed separately; UV alpha coverage maps source UVs via TexturePixels#uvToPixel. No evaluated/canvas conversion."
                            : "Native source/stored coordinates analyzed separately. Only stored forms of this object are compared; no pixel/evaluated/canvas conversion.");
            output.put("implementedChecks", McpGeometryQuality.implementedChecks(includeTextureCoverage));
            output.put("notImplementedChecks", McpGeometryQuality.notImplementedChecks(includeTextureCoverage));
            output.put("verdict", verdict);
            output.put("analysisComplete", analysisComplete);
            output.put("intersectionCheckComplete", report.intersectionCheckComplete());
            output.put("comparisonComplete", report.skippedComparisons() == 0 && report.intersectionCheckComplete());
            output.put("findingsTruncated", findingsTruncated);
            output.put("findings", combinedFindings);
            if (uvReport != null) {
                output.put("textureCoverage", uvReport.toSummaryMap());
            }
            output.put(
                    "statistics",
                    Map.of(
                            "vertices",
                            report.vertices(),
                            "trianglesPerGeometry",
                            report.triangles(),
                            "uniqueEdges",
                            report.uniqueEdges(),
                            "checkedGeometries",
                            report.checkedGeometries(),
                            "findingCount",
                            totalFindingCount,
                            "retainedFindingCount",
                            combinedFindings.size(),
                            "skippedComparisons",
                            report.skippedComparisons(),
                            "intersectionPairsTested",
                            report.intersectionPairsTested(),
                            "intersectionSweepVisits",
                            report.intersectionSweepVisits(),
                            "estimatedWork",
                            report.estimatedWork()));
            if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > 240 * 1024)
                throw new McpGeometryQuality.BudgetExceeded();
            return envelope(output);
        } catch (RuntimeException failure) {
            String code = failure instanceof McpGeometryQuality.BudgetExceeded
                    ? "BUDGET_EXCEEDED"
                    : McpDomainSupport.errorCode(failure, "READ_FAILED");
            return envelope(
                    Map.of(
                            "ok",
                            false,
                            "error",
                            Map.of(
                                    "code",
                                    code,
                                    "message",
                                    "Geometry validation unavailable or rejected; no acceptance verdict was produced. Rediscover scope and snapshots")));
        }
    }

    static Map<String, Object> fields(Object raw, String... keys) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(keys))) throw new IllegalArgumentException();
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    static String text(Object raw) {
        if (!(raw instanceof String value) || value.isBlank() || value.length() > 4096)
            throw new IllegalArgumentException();
        return value;
    }
}
