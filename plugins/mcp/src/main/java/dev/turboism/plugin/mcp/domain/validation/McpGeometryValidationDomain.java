package dev.turboism.plugin.mcp.domain.validation;

import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpEvaluatedMeshQuality;
import dev.turboism.plugin.mcp.geometry.McpGeometryQuality;
import dev.turboism.plugin.mcp.geometry.McpIntervalScanEngine;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.McpUvAlphaCoverage;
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
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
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
    private static final int MAX_SCAN_ART_MESH_IDS = 256;
    private static final int MAX_SCAN_SCOPE_IDS = 128;
    private static final int MAX_SCAN_TRACKED_OBJECTS = 64;
    private static final int MAX_SCAN_TRACKED_VERTICES_TOTAL = 256;
    private static final int MAX_SCAN_PARAMETER_ENTRIES = 64;
    private static final int MAX_OUTPUT_POSE_PARAMETERS = 256;
    private static final int MAX_OUTPUT_PROBLEM_MESHES = 256;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;
    private final CubismFacade cubism;
    private final McpRenderGeometry.RenderContextSource render;
    private final LongSupplier clockNanos;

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
        this.clockNanos = Objects.requireNonNull(clockNanos);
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
                this::prepareIntervalScan,
                this::snapshotIntervalScan,
                this::computeIntervalScan);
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

    private static Map<String, Object> fields(Object raw, String... keys) {
        if (!(raw instanceof Map<?, ?> map) || !map.keySet().equals(Set.of(keys))) throw new IllegalArgumentException();
        var result = new LinkedHashMap<String, Object>();
        map.forEach((k, v) -> result.put((String) k, v));
        return result;
    }

    private static String text(Object raw) {
        if (!(raw instanceof String value) || value.isBlank() || value.length() > 4096)
            throw new IllegalArgumentException();
        return value;
    }

    // ---- interval_scan ------------------------------------------------------

    private record IntervalScanRequest(
            String documentId,
            String modelId,
            Object expectedState,
            String mode,
            String parameterId,
            Double from,
            Double to,
            String secondParameterId,
            Double secondFrom,
            Double secondTo,
            Map<String, Float> startParameters,
            Map<String, Float> endParameters,
            Map<String, Float> fixedParameters,
            String animationName,
            String sceneGuid,
            String sceneName,
            String trackGuid,
            Double startFrame,
            Double endFrame,
            Set<String> artMeshIds,
            Set<String> deformerIds,
            Set<String> partIds,
            List<McpIntervalScanEngine.TrackedVertexSpec> trackedVertices,
            McpIntervalScanEngine.ScanThresholds thresholds,
            int initialSamples,
            int budget,
            Double minStep,
            long timeBudgetMs,
            int topK,
            int maxWorstTrianglesPerMesh) {}

    private record IntervalScanSnapshot(
            IntervalScanRequest request,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot,
            McpIntervalScanEngine.ScanSource source,
            double resolvedMinStep,
            Map<String, Object> error) {
        static IntervalScanSnapshot failed(final Map<String, Object> error) {
            return new IntervalScanSnapshot(null, null, null, 0.0, error);
        }
    }

    private McpRegisteredTool.PrepareResult<IntervalScanRequest> prepareIntervalScan(final Map<String, Object> args) {
        try {
            final Set<String> allowed = Set.of(
                    "documentId",
                    "modelId",
                    "expectedState",
                    "mode",
                    "parameterId",
                    "from",
                    "to",
                    "secondParameterId",
                    "secondFrom",
                    "secondTo",
                    "startParameters",
                    "endParameters",
                    "fixedParameters",
                    "animationName",
                    "sceneGuid",
                    "sceneName",
                    "trackGuid",
                    "startFrame",
                    "endFrame",
                    "artMeshIds",
                    "deformerIds",
                    "partIds",
                    "trackedVertices",
                    "thresholds",
                    "initialSamples",
                    "budget",
                    "minStep",
                    "timeBudgetMs",
                    "topK",
                    "maxWorstTrianglesPerMesh");
            if (!allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unexpected argument in interval_scan request");
            }
            final String documentId = optionalText(args.get("documentId"));
            final String modelId = optionalText(args.get("modelId"));
            if ((documentId == null) != (modelId == null)) {
                throw new IllegalArgumentException(
                        "documentId and modelId must either both be supplied or both omitted");
            }
            final Object expectedState = args.get("expectedState");
            final String rawMode = optionalText(args.get("mode"));
            final String mode = rawMode != null
                    ? rawMode
                    : (args.containsKey("animationName")
                                    || args.containsKey("sceneGuid")
                                    || args.containsKey("sceneName")
                                    || args.containsKey("trackGuid")
                                    || args.containsKey("startFrame")
                                    || args.containsKey("endFrame"))
                            ? "animation"
                            : "parameter_path";
            if (!"parameter_path".equals(mode) && !"animation".equals(mode)) {
                throw new IllegalArgumentException("mode must be 'parameter_path' or 'animation'");
            }

            final String parameterId = optionalText(args.get("parameterId"));
            final Double from = optionalFiniteDouble(args.get("from"));
            final Double to = optionalFiniteDouble(args.get("to"));
            final String secondParameterId = optionalText(args.get("secondParameterId"));
            final Double secondFrom = optionalFiniteDouble(args.get("secondFrom"));
            final Double secondTo = optionalFiniteDouble(args.get("secondTo"));
            final Map<String, Float> startParameters = optionalFloatMap(args.get("startParameters"));
            final Map<String, Float> endParameters = optionalFloatMap(args.get("endParameters"));
            final Map<String, Float> fixedParameters = optionalFloatMap(args.get("fixedParameters"));
            final String animationName = optionalText(args.get("animationName"));
            final String sceneGuid = optionalText(args.get("sceneGuid"));
            final String sceneName = optionalText(args.get("sceneName"));
            final String trackGuid = optionalText(args.get("trackGuid"));
            final Double startFrame = optionalFiniteDouble(args.get("startFrame"));
            final Double endFrame = optionalFiniteDouble(args.get("endFrame"));

            if ("parameter_path".equals(mode)) {
                if (animationName != null
                        || sceneGuid != null
                        || sceneName != null
                        || trackGuid != null
                        || startFrame != null
                        || endFrame != null) {
                    throw new IllegalArgumentException("Animation arguments are not permitted in parameter_path mode");
                }
                final boolean hasAxisForm = parameterId != null;
                final boolean hasVectorForm = !startParameters.isEmpty() || !endParameters.isEmpty();
                if (hasAxisForm == hasVectorForm) {
                    throw new IllegalArgumentException(
                            "parameter_path requires either parameterId (with optional secondParameterId) or startParameters/endParameters");
                }
                if (!hasAxisForm
                        && (from != null
                                || to != null
                                || secondParameterId != null
                                || secondFrom != null
                                || secondTo != null)) {
                    throw new IllegalArgumentException(
                            "from/to/secondParameterId cannot be combined with startParameters/endParameters");
                }
                if (secondParameterId == null && (secondFrom != null || secondTo != null)) {
                    throw new IllegalArgumentException("secondFrom/secondTo require secondParameterId");
                }
                if (parameterId != null && parameterId.equals(secondParameterId)) {
                    throw new IllegalArgumentException("parameterId and secondParameterId must be distinct");
                }
                if (hasVectorForm && (startParameters.isEmpty() || endParameters.isEmpty())) {
                    throw new IllegalArgumentException("Both startParameters and endParameters are required");
                }
            } else {
                if (parameterId != null
                        || from != null
                        || to != null
                        || secondParameterId != null
                        || secondFrom != null
                        || secondTo != null
                        || !startParameters.isEmpty()
                        || !endParameters.isEmpty()) {
                    throw new IllegalArgumentException("Parameter path arguments are not permitted in animation mode");
                }
                if (startFrame != null && endFrame != null && startFrame >= endFrame) {
                    throw new IllegalArgumentException("startFrame must be strictly less than endFrame");
                }
            }

            final Set<String> artMeshIds = optionalIdSet(args.get("artMeshIds"), MAX_SCAN_ART_MESH_IDS);
            final Set<String> deformerIds = optionalIdSet(args.get("deformerIds"), MAX_SCAN_SCOPE_IDS);
            final Set<String> partIds = optionalIdSet(args.get("partIds"), MAX_SCAN_SCOPE_IDS);
            final List<McpIntervalScanEngine.TrackedVertexSpec> trackedVertices =
                    parseTrackedVertices(args.get("trackedVertices"));
            final McpIntervalScanEngine.ScanThresholds thresholds = parseScanThresholds(args.get("thresholds"));
            final int budget = McpToolArgParsers.optionalInt(
                    args,
                    "budget",
                    McpIntervalScanEngine.DEFAULT_BUDGET,
                    McpIntervalScanEngine.MIN_BUDGET,
                    McpIntervalScanEngine.MAX_BUDGET);
            final int initialSamples = McpToolArgParsers.optionalInt(
                    args,
                    "initialSamples",
                    Math.min(McpIntervalScanEngine.DEFAULT_INITIAL_SAMPLES, budget),
                    2,
                    McpIntervalScanEngine.MAX_INITIAL_SAMPLES);
            final Double minStep = optionalFiniteDouble(args.get("minStep"));
            if (minStep != null && minStep <= 0.0) {
                throw new IllegalArgumentException("minStep must be positive");
            }
            final long timeBudgetMs = McpToolArgParsers.optionalInt(
                    args, "timeBudgetMs", (int) McpIntervalScanEngine.DEFAULT_TIME_BUDGET_MS, 1, (int)
                            McpIntervalScanEngine.MAX_TIME_BUDGET_MS);
            final int topK = McpToolArgParsers.optionalInt(
                    args, "topK", McpIntervalScanEngine.DEFAULT_TOP_K, 1, McpIntervalScanEngine.MAX_TOP_K);
            final int maxWorstTrianglesPerMesh = McpToolArgParsers.optionalInt(
                    args,
                    "maxWorstTrianglesPerMesh",
                    McpIntervalScanEngine.DEFAULT_MAX_WORST_TRIANGLES_PER_MESH,
                    1,
                    McpIntervalScanEngine.MAX_WORST_TRIANGLES_PER_MESH);

            return new McpRegisteredTool.PrepareResult.Ready<>(new IntervalScanRequest(
                    documentId,
                    modelId,
                    expectedState,
                    mode,
                    parameterId,
                    from,
                    to,
                    secondParameterId,
                    secondFrom,
                    secondTo,
                    startParameters,
                    endParameters,
                    fixedParameters,
                    animationName,
                    sceneGuid,
                    sceneName,
                    trackGuid,
                    startFrame,
                    endFrame,
                    artMeshIds,
                    deformerIds,
                    partIds,
                    trackedVertices,
                    thresholds,
                    initialSamples,
                    budget,
                    minStep,
                    timeBudgetMs,
                    topK,
                    maxWorstTrianglesPerMesh));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(intervalScanError(failure));
        }
    }

    private IntervalScanSnapshot snapshotIntervalScan(final IntervalScanRequest request) {
        try {
            if (cubism == null || render == null) {
                throw new IllegalStateException("Interval scan requires pose evaluator runtime bindings");
            }
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot =
                    McpSoftwarePoseEvaluator.captureSnapshot(cubism, render, request.expectedState());
            if (request.documentId() != null) {
                if (!request.documentId().equals(poseSnapshot.state().get("documentId"))
                        || !request.modelId().equals(poseSnapshot.state().get("modelId"))) {
                    throw new McpDomainSupport.Stale();
                }
            }
            final McpIntervalScanEngine.ScanSource source;
            final double resolvedMinStep;
            if ("parameter_path".equals(request.mode())) {
                source = buildParameterPathSource(request, poseSnapshot);
                final double span = Math.abs(source.rangeEnd() - source.rangeStart());
                resolvedMinStep = request.minStep() != null
                        ? request.minStep()
                        : Math.max(McpIntervalScanEngine.DEFAULT_NORMALIZED_MIN_STEP, span * 1.0e-3);
            } else {
                final CubismModel activeModel = render.context().model();
                final McpIntervalScanEngine.AnimationTimelineSnapshot timeline =
                        captureAnimationTimelineSnapshot(activeModel, request, poseSnapshot);
                final double startFrame =
                        request.startFrame() != null ? request.startFrame() : timeline.sceneStartFrame();
                final double endFrame = request.endFrame() != null
                        ? request.endFrame()
                        : (double) timeline.sceneStartFrame() + timeline.sceneDurationFrames();
                source = new McpIntervalScanEngine.AnimationTimelineSource(
                        timeline, startFrame, endFrame, request.fixedParameters());
                resolvedMinStep = request.minStep() != null
                        ? request.minStep()
                        : McpIntervalScanEngine.DEFAULT_ANIMATION_MIN_STEP;
            }
            return new IntervalScanSnapshot(request, poseSnapshot, source, resolvedMinStep, null);
        } catch (RuntimeException failure) {
            return IntervalScanSnapshot.failed(intervalScanError(failure));
        }
    }

    private Map<String, Object> computeIntervalScan(final IntervalScanSnapshot captured) {
        if (captured.error() != null) {
            return captured.error();
        }
        try {
            final IntervalScanRequest req = captured.request();
            final McpIntervalScanEngine.ScanConfig config = new McpIntervalScanEngine.ScanConfig(
                    captured.source(),
                    req.artMeshIds(),
                    req.deformerIds(),
                    req.partIds(),
                    req.trackedVertices(),
                    req.thresholds(),
                    req.initialSamples(),
                    req.budget(),
                    captured.resolvedMinStep(),
                    req.timeBudgetMs(),
                    req.topK(),
                    req.maxWorstTrianglesPerMesh());
            final McpRequestRegistry.Cancellation cancellation = McpRequestRegistry::cancelled;
            final McpIntervalScanEngine.ScanReport report =
                    McpIntervalScanEngine.scan(captured.poseSnapshot(), config, cancellation::cancelled, clockNanos);
            return buildBoundedIntervalScanEnvelope(captured.poseSnapshot().state(), report);
        } catch (RuntimeException failure) {
            return intervalScanError(failure);
        }
    }

    private static McpIntervalScanEngine.ParameterPathSource buildParameterPathSource(
            final IntervalScanRequest req, final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, McpSoftwarePoseEvaluator.ParameterSpec> params = snapshot.parametersById();
        final List<String> axes = new ArrayList<>();
        final Map<String, Float> startMap = new LinkedHashMap<>();
        final Map<String, Float> endMap = new LinkedHashMap<>();
        final boolean singleNative;

        if (req.parameterId() != null) {
            final McpSoftwarePoseEvaluator.ParameterSpec primary = params.get(req.parameterId());
            if (primary == null) {
                throw new NoSuchElementException("Unknown parameter: " + req.parameterId());
            }
            axes.add(primary.id());
            startMap.put(primary.id(), req.from() != null ? req.from().floatValue() : primary.minimum());
            endMap.put(primary.id(), req.to() != null ? req.to().floatValue() : primary.maximum());
            if (req.secondParameterId() != null) {
                final McpSoftwarePoseEvaluator.ParameterSpec secondary = params.get(req.secondParameterId());
                if (secondary == null) {
                    throw new NoSuchElementException("Unknown parameter: " + req.secondParameterId());
                }
                axes.add(secondary.id());
                startMap.put(
                        secondary.id(),
                        req.secondFrom() != null ? req.secondFrom().floatValue() : secondary.minimum());
                endMap.put(
                        secondary.id(), req.secondTo() != null ? req.secondTo().floatValue() : secondary.maximum());
                singleNative = false;
            } else {
                singleNative = true;
            }
        } else {
            final Set<String> keys = new LinkedHashSet<>(req.startParameters().keySet());
            keys.addAll(req.endParameters().keySet());
            if (keys.isEmpty()) {
                throw new IllegalArgumentException("startParameters and endParameters must not be empty");
            }
            for (String key : keys) {
                final McpSoftwarePoseEvaluator.ParameterSpec spec = params.get(key);
                if (spec == null) {
                    throw new NoSuchElementException("Unknown parameter: " + key);
                }
                axes.add(key);
                final Float s = req.startParameters().get(key);
                final Float e = req.endParameters().get(key);
                startMap.put(key, s != null ? s : spec.baselineValue());
                endMap.put(key, e != null ? e : spec.baselineValue());
            }
            singleNative = false;
        }
        for (String fixedKey : req.fixedParameters().keySet()) {
            if (startMap.containsKey(fixedKey)) {
                throw new IllegalArgumentException("fixedParameters cannot overlap moving axis: " + fixedKey);
            }
        }
        return new McpIntervalScanEngine.ParameterPathSource(
                axes, startMap, endMap, req.fixedParameters(), singleNative);
    }

    private static McpIntervalScanEngine.AnimationTimelineSnapshot captureAnimationTimelineSnapshot(
            final CubismModel model,
            final IntervalScanRequest req,
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot) {
        final List<AnimationDocument> documents = model.animationDocuments();
        if (documents.isEmpty()) {
            throw new NoSuchElementException("No open animation document associated with active model");
        }
        final AnimationDocument doc = req.animationName() == null
                ? documents.get(0)
                : documents.stream()
                        .filter(d -> req.animationName().equals(d.animationName()))
                        .findFirst()
                        .orElseThrow(
                                () -> new NoSuchElementException("Unknown animation document: " + req.animationName()));
        final AnimationScene scene = resolveAnimationScene(doc, req.sceneGuid(), req.sceneName());

        final List<TrackWalkEntry> allTracks = new ArrayList<>();
        collectTracks(scene.tracks(), true, false, allTracks);

        final TrackWalkEntry selected;
        if (req.trackGuid() != null) {
            selected = allTracks.stream()
                    .filter(e -> req.trackGuid().equals(e.track().guid()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation track: " + req.trackGuid()));
            if (selected.track().kind() != AnimationTrackKind.LIVE2D_MODEL) {
                throw new IllegalArgumentException("trackGuid must reference a LIVE2D_MODEL track, got: "
                        + selected.track().kind());
            }
        } else {
            final boolean hasNestedScene =
                    allTracks.stream().anyMatch(e -> e.track().kind() == AnimationTrackKind.SCENE);
            if (hasNestedScene) {
                throw new IllegalArgumentException(
                        "Animation scene contains nested SCENE tracks, which are not supported by interval_scan; specify trackGuid for a single LIVE2D_MODEL track");
            }
            final List<TrackWalkEntry> modelTracks = allTracks.stream()
                    .filter(e -> e.track().kind() == AnimationTrackKind.LIVE2D_MODEL)
                    .toList();
            if (modelTracks.isEmpty()) {
                throw new NoSuchElementException("No LIVE2D_MODEL track found in animation scene: " + scene.guid());
            }
            if (modelTracks.size() > 1) {
                throw new IllegalArgumentException("Animation scene contains multiple LIVE2D_MODEL tracks ("
                        + modelTracks.size()
                        + "); specify trackGuid to scan a single track");
            }
            selected = modelTracks.get(0);
        }

        final AnimationTrack track = selected.track();
        if (selected.effectivelyMuted() || !selected.effectivelyVisible()) {
            throw new IllegalArgumentException("Target animation track '"
                    + track.name()
                    + "' is muted or hidden and does not contribute to playback");
        }
        rejectUnsupportedTrackEffects(track);

        final int trackStartFrame = readTrackStartFrame(track, scene.startFrame());
        final int trackDurationFrames = readTrackDurationFrames(track, scene.durationFrames());
        final int trackInternalOffset = readTrackInternalOffset(track);
        final boolean trackRepeat = readTrackRepeat(track);

        final List<McpIntervalScanEngine.AnimationParameterCurve> curves = new ArrayList<>();
        for (AnimationAttribute attr : track.attributes()) {
            if (!attr.active() || attr.parameterId().isEmpty()) {
                continue;
            }
            if (attr.kind() != AnimationAttributeKind.FLOAT && attr.kind() != AnimationAttributeKind.INTEGER) {
                continue;
            }
            final List<AnimationKeyframe> rawKeys = attr.keyframes();
            if (rawKeys.isEmpty()) {
                continue;
            }
            final List<McpIntervalScanEngine.AnimationCurveKeyframe> copied = new ArrayList<>(rawKeys.size());
            for (AnimationKeyframe kf : rawKeys) {
                if (kf.value().isEmpty()) {
                    continue;
                }
                copied.add(new McpIntervalScanEngine.AnimationCurveKeyframe(
                        kf.frame(),
                        kf.value().getAsDouble(),
                        kf.curveType().orElse(null),
                        kf.outHandle().orElse(null),
                        kf.inHandle().orElse(null)));
            }
            if (!copied.isEmpty()) {
                final String paramId = attr.parameterId().get().value();
                final int fadeInMillis = readFadeInMillis(attr);
                final int fadeOutMillis = readFadeOutMillis(attr);
                final McpSoftwarePoseEvaluator.ParameterSpec spec =
                        poseSnapshot.parametersById().get(paramId);
                final float defaultValue = spec != null ? spec.defaultValue() : 0.0f;
                curves.add(new McpIntervalScanEngine.AnimationParameterCurve(
                        paramId, copied, fadeInMillis, fadeOutMillis, defaultValue));
            }
        }
        return new McpIntervalScanEngine.AnimationTimelineSnapshot(
                doc.animationName(),
                scene.guid(),
                scene.name(),
                track.guid(),
                track.name(),
                scene.framesPerSecond(),
                scene.startFrame(),
                scene.durationFrames(),
                trackStartFrame,
                trackDurationFrames,
                trackInternalOffset,
                trackRepeat,
                curves);
    }

    private record TrackWalkEntry(AnimationTrack track, boolean effectivelyVisible, boolean effectivelyMuted) {}

    private static void collectTracks(
            final List<AnimationTrack> tracks,
            final boolean parentVisible,
            final boolean parentMuted,
            final List<TrackWalkEntry> out) {
        for (AnimationTrack track : tracks) {
            final boolean trackVisible = parentVisible && readTrackEffectiveVisible(track);
            final boolean trackMuted = parentMuted || track.muted();
            out.add(new TrackWalkEntry(track, trackVisible, trackMuted));
            final List<AnimationTrack> children = readTrackChildren(track);
            if (!children.isEmpty()) {
                collectTracks(children, trackVisible, trackMuted, out);
            }
        }
    }

    private static boolean readTrackEffectiveVisible(final AnimationTrack track) {
        try {
            return track.soloOrVisible();
        } catch (UnsupportedOperationException ignored) {
            try {
                return track.visible();
            } catch (UnsupportedOperationException fallbackIgnored) {
                return true;
            }
        }
    }

    private static List<AnimationTrack> readTrackChildren(final AnimationTrack track) {
        try {
            final List<AnimationTrack> children = track.children();
            return children == null ? List.of() : children;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    private static int readTrackStartFrame(final AnimationTrack track, final int fallback) {
        try {
            return track.startFrame();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static int readTrackDurationFrames(final AnimationTrack track, final int fallback) {
        try {
            return track.durationFrames();
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static int readTrackInternalOffset(final AnimationTrack track) {
        try {
            return track.internalOffset();
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static boolean readTrackRepeat(final AnimationTrack track) {
        try {
            return track.repeat();
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static int readFadeInMillis(final AnimationAttribute attr) {
        try {
            return attr.fadeInMillis().orElse(0);
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static int readFadeOutMillis(final AnimationAttribute attr) {
        try {
            return attr.fadeOutMillis().orElse(0);
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    private static void rejectUnsupportedTrackEffects(final AnimationTrack track) {
        try {
            final var formEdit = track.formEditEffect();
            if (formEdit.isPresent() && formEdit.get().applyEditResult()) {
                throw new IllegalArgumentException(
                        "Target animation track has active Form Animation edits, which are not supported by scalar interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose formEditEffect; continue.
        }
        try {
            final var eyeBlink = track.eyeBlinkEffect();
            if (eyeBlink.isPresent() && eyeBlink.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active EyeBlink dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose eyeBlinkEffect; continue.
        }
        try {
            final var lipSync = track.lipSyncEffect();
            if (lipSync.isPresent() && lipSync.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active LipSync dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose lipSyncEffect; continue.
        }
        try {
            final var paramCtrl = track.paramCtrlGroupsEffect();
            if (paramCtrl.isPresent() && paramCtrl.get().active()) {
                throw new IllegalArgumentException(
                        "Target animation track has an active ParamCtrlGroups dynamic effect; bake to keyframes before running interval_scan");
            }
        } catch (UnsupportedOperationException ignored) {
            // Host or mock does not expose paramCtrlGroupsEffect; continue.
        }
    }

    private static AnimationScene resolveAnimationScene(
            final AnimationDocument doc, final String sceneGuid, final String sceneName) {
        final List<AnimationScene> scenes = doc.scenes();
        if (scenes.isEmpty()) {
            throw new NoSuchElementException("Animation document has no scenes: " + doc.animationName());
        }
        if (sceneGuid != null) {
            return scenes.stream()
                    .filter(s -> sceneGuid.equals(s.guid()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation sceneGuid: " + sceneGuid));
        }
        if (sceneName != null) {
            return scenes.stream()
                    .filter(s -> sceneName.equals(s.name()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("Unknown animation sceneName: " + sceneName));
        }
        final Optional<String> currentName = doc.currentSceneName();
        if (currentName.isPresent()) {
            final Optional<AnimationScene> active = scenes.stream()
                    .filter(s -> currentName.get().equals(s.name()))
                    .findFirst();
            if (active.isPresent()) {
                return active.get();
            }
        }
        return scenes.get(0);
    }

    private static Map<String, Object> buildBoundedIntervalScanEnvelope(
            final Map<String, Object> state, final McpIntervalScanEngine.ScanReport report) {
        final Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("targetMeshCount", report.targetMeshCount());
        summary.put("trackedVertexCount", report.trackedVertexCount());
        summary.put("totalFlaggedIntervals", report.totalFlaggedIntervals());
        summary.put("worstSeverity", report.worstSeverity());
        summary.put("maxFlippedTriangles", report.maxFlippedTriangles());
        summary.put("maxDegenerateTriangles", report.maxDegenerateTriangles());
        summary.put("maxEdgeStretch", report.maxEdgeStretch());
        summary.put("maxMidpointDeviation", report.maxMidpointDeviation());
        summary.put("minAngleDegrees", report.minAngleDegrees());
        summary.put("maxAspectRatio", report.maxAspectRatio());

        final List<Map<String, Object>> flagged = new ArrayList<>(report.flaggedIntervals().stream()
                .map(McpIntervalScanEngine.IntervalSummary::toMap)
                .toList());
        boolean truncated =
                report.totalFlaggedIntervals() > report.flaggedIntervals().size();
        final List<Map<String, Object>> worst =
                new ArrayList<>(report.worstPoses().size());
        for (McpIntervalScanEngine.PoseReport poseReport : report.worstPoses()) {
            final Map<String, Object> poseMap = new LinkedHashMap<>(poseReport.toMap());
            if (poseMap.get("parameters") instanceof List<?> params && params.size() > MAX_OUTPUT_POSE_PARAMETERS) {
                poseMap.put("parameters", List.copyOf(params.subList(0, MAX_OUTPUT_POSE_PARAMETERS)));
                truncated = true;
            }
            if (poseMap.get("problemMeshes") instanceof List<?> meshes && meshes.size() > MAX_OUTPUT_PROBLEM_MESHES) {
                poseMap.put("problemMeshes", List.copyOf(meshes.subList(0, MAX_OUTPUT_PROBLEM_MESHES)));
                truncated = true;
            }
            worst.add(Collections.unmodifiableMap(poseMap));
        }

        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", "interval_scan");
        output.put("state", state);
        output.put("mode", report.mode());
        output.put("scanSource", report.scanSource());
        output.put("stopReason", report.stopReason().name());
        output.put("evaluatedSamples", report.evaluatedSamples());
        output.put("initialSamples", report.initialSamples());
        output.put("refinedSamples", report.refinedSamples());
        output.put("budget", report.budget());
        output.put("minStep", report.minStep());
        output.put("timeBudgetMs", report.timeBudgetMs());
        output.put("elapsedMs", report.elapsedMs());
        output.put("thresholds", report.thresholds().toMap());
        output.put("summary", Map.copyOf(summary));
        output.put("flaggedIntervals", flagged);
        output.put("worstPoses", worst);
        output.put("truncated", truncated);

        while (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length > MAX_INTERVAL_SCAN_RESPONSE_BYTES) {
            truncated = true;
            output.put("truncated", true);
            if (!flagged.isEmpty()) {
                flagged.remove(flagged.size() - 1);
            } else if (trimProblemMeshes(worst)) {
                // Trimmed problem mesh entries from worst poses.
            } else if (worst.size() > 1) {
                worst.remove(worst.size() - 1);
            } else if (trimSinglePoseRemainder(worst)) {
                // Trimmed remaining parameters/problemMeshes on last pose.
            } else if (!worst.isEmpty()) {
                worst.clear();
            } else {
                throw new McpDomainSupport.Budget();
            }
        }
        output.put("flaggedIntervals", List.copyOf(flagged));
        output.put("worstPoses", List.copyOf(worst));
        output.put("truncated", truncated);
        return envelope(output);
    }

    private static boolean trimProblemMeshes(final List<Map<String, Object>> worstPoses) {
        for (int i = worstPoses.size() - 1; i >= 0; i--) {
            final Map<String, Object> pose = worstPoses.get(i);
            if (pose.get("problemMeshes") instanceof List<?> meshes && meshes.size() > 1) {
                final Map<String, Object> updated = new LinkedHashMap<>(pose);
                updated.put("problemMeshes", List.copyOf(meshes.subList(0, meshes.size() / 2)));
                worstPoses.set(i, Collections.unmodifiableMap(updated));
                return true;
            }
        }
        return false;
    }

    private static boolean trimSinglePoseRemainder(final List<Map<String, Object>> worstPoses) {
        if (worstPoses.isEmpty()) {
            return false;
        }
        final Map<String, Object> pose = worstPoses.get(0);
        if (pose.get("problemMeshes") instanceof List<?> meshes && !meshes.isEmpty()) {
            final Map<String, Object> updated = new LinkedHashMap<>(pose);
            updated.put("problemMeshes", List.of());
            worstPoses.set(0, Collections.unmodifiableMap(updated));
            return true;
        }
        if (pose.get("parameters") instanceof List<?> params && !params.isEmpty()) {
            final Map<String, Object> updated = new LinkedHashMap<>(pose);
            updated.put("parameters", List.copyOf(params.subList(0, params.size() / 2)));
            worstPoses.set(0, Collections.unmodifiableMap(updated));
            return true;
        }
        return false;
    }

    private static Map<String, Object> intervalScanError(final RuntimeException failure) {
        final String code = McpDomainSupport.errorCode(failure, "READ_FAILED");
        final String message =
                failure.getMessage() == null || failure.getMessage().isBlank()
                        ? "Interval scan unavailable or rejected; verify arguments and active document scope."
                        : failure.getMessage();
        return envelope(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
    }

    private static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        return text(raw);
    }

    private static Double optionalFiniteDouble(final Object raw) {
        if (raw == null) {
            return null;
        }
        final double val = McpDomainSupport.number(raw);
        if (!Double.isFinite(val)) {
            throw new IllegalArgumentException("Numeric value must be finite");
        }
        return val;
    }

    private static Map<String, Float> optionalFloatMap(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map) || map.size() > MAX_SCAN_PARAMETER_ENTRIES) {
            throw new IllegalArgumentException("Parameter map must be an object with at most 64 entries");
        }
        final Map<String, Float> out = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            final String key = text(entry.getKey());
            final double val = McpDomainSupport.number(entry.getValue());
            if (!Double.isFinite(val)) {
                throw new IllegalArgumentException("Parameter value must be finite: " + key);
            }
            out.put(key, (float) val);
        }
        return Collections.unmodifiableMap(out);
    }

    private static Set<String> optionalIdSet(final Object raw, final int cap) {
        if (raw == null) {
            return Set.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > cap) {
            throw new IllegalArgumentException("ID list must be an array with at most " + cap + " entries");
        }
        final Set<String> out = new LinkedHashSet<>(list.size());
        for (Object item : list) {
            out.add(text(item));
        }
        return Set.copyOf(out);
    }

    private static List<McpIntervalScanEngine.TrackedVertexSpec> parseTrackedVertices(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_SCAN_TRACKED_OBJECTS) {
            throw new IllegalArgumentException(
                    "trackedVertices must be an array with at most " + MAX_SCAN_TRACKED_OBJECTS + " entries");
        }
        final List<McpIntervalScanEngine.TrackedVertexSpec> specs = new ArrayList<>(list.size());
        int totalVertices = 0;
        for (Object item : list) {
            final Map<String, Object> obj = fields(item, "objectId", "vertexIndices");
            final String objectId = text(obj.get("objectId"));
            if (!(obj.get("vertexIndices") instanceof List<?> rawIndices) || rawIndices.isEmpty()) {
                throw new IllegalArgumentException("vertexIndices must be a non-empty integer array");
            }
            final List<Integer> indices = new ArrayList<>(rawIndices.size());
            for (Object idx : rawIndices) {
                final int v = McpDomainSupport.integer(idx);
                if (v < 0) {
                    throw new IllegalArgumentException("vertexIndices entries must be non-negative");
                }
                indices.add(v);
                totalVertices++;
                if (totalVertices > MAX_SCAN_TRACKED_VERTICES_TOTAL) {
                    throw new IllegalArgumentException(
                            "Total tracked vertices exceeds cap of " + MAX_SCAN_TRACKED_VERTICES_TOTAL);
                }
            }
            specs.add(new McpIntervalScanEngine.TrackedVertexSpec(objectId, indices));
        }
        return List.copyOf(specs);
    }

    private static McpIntervalScanEngine.ScanThresholds parseScanThresholds(final Object raw) {
        if (raw == null) {
            return McpIntervalScanEngine.ScanThresholds.defaults();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("thresholds must be an object");
        }
        final Set<String> allowed = Set.of(
                "maxEdgeStretch", "degenerateAreaRatio", "minAngleDegrees", "maxAspectRatio", "maxMidpointDeviation");
        if (!allowed.containsAll(map.keySet())) {
            throw new IllegalArgumentException("Unexpected key in thresholds");
        }
        final double maxEdgeStretch = map.containsKey("maxEdgeStretch")
                ? McpDomainSupport.number(map.get("maxEdgeStretch"))
                : McpEvaluatedMeshQuality.DEFAULT_MAX_EDGE_STRETCH;
        final double degenerateAreaRatio = map.containsKey("degenerateAreaRatio")
                ? McpDomainSupport.number(map.get("degenerateAreaRatio"))
                : McpEvaluatedMeshQuality.DEFAULT_DEGENERATE_AREA_RATIO;
        final double minAngleDegrees = map.containsKey("minAngleDegrees")
                ? McpDomainSupport.number(map.get("minAngleDegrees"))
                : McpEvaluatedMeshQuality.DEFAULT_MIN_ANGLE_DEGREES;
        final double maxAspectRatio = map.containsKey("maxAspectRatio")
                ? McpDomainSupport.number(map.get("maxAspectRatio"))
                : McpEvaluatedMeshQuality.DEFAULT_MAX_ASPECT_RATIO;
        final double maxMidpointDeviation = map.containsKey("maxMidpointDeviation")
                ? McpDomainSupport.number(map.get("maxMidpointDeviation"))
                : McpIntervalScanEngine.DEFAULT_MAX_MIDPOINT_DEVIATION;
        return new McpIntervalScanEngine.ScanThresholds(
                new McpEvaluatedMeshQuality.Thresholds(
                        maxEdgeStretch, degenerateAreaRatio, minAngleDegrees, maxAspectRatio),
                maxMidpointDeviation);
    }
}
