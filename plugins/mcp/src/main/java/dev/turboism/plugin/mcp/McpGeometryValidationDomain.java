package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.DrawableConflictPolygonCount;
import dev.turboism.sdk.cubism.model.HostConflictPolygonReport;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/** Read-only findings on an explicitly scoped, live-verified immutable ArtMesh snapshot. */
final class McpGeometryValidationDomain {
    static final String VALIDATE = "turboism.validation.geometry";
    static final String HOST_CONFLICT_POLYGONS = "turboism.validation.host_conflict_polygons";
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpGeometryValidationDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
    }

    McpToolCatalog tools() {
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
                                                "Read-only host ConflictPolygon counts per drawable on Cubism Editor 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03."))),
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
                                                "Read-only host ConflictPolygon counts per drawable on Cubism Editor 5.3.00..5.3.05. Fails closed with UNSUPPORTED_VERSION on Cubism 5.0.00..5.2.03."))),
                        execution,
                        this::hostConflictPolygons)));
    }

    private Map<String, Object> hostConflictPolygons(Map<String, Object> args) {
        try {
            var required = Set.of("documentId", "modelId");
            var allowed = Set.of("documentId", "modelId", "includeZeroCounts");
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet())) {
                throw new IllegalArgumentException();
            }
            boolean includeZeroCounts = true;
            if (args.containsKey("includeZeroCounts")) {
                if (!(args.get("includeZeroCounts") instanceof Boolean flag)) {
                    throw new IllegalArgumentException();
                }
                includeZeroCounts = flag;
            }
            var initial = context.get();
            if (!McpDomainSupport.text(args.get("documentId"), 4096)
                            .equals(initial.binding().get("documentId"))
                    || !McpDomainSupport.text(args.get("modelId"), 4096)
                            .equals(initial.binding().get("modelId"))) {
                throw new McpDomainSupport.Stale();
            }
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
            var output = new LinkedHashMap<String, Object>();
            output.put("ok", true);
            output.put("operation", "host_conflict_polygons");
            output.put("state", initial.binding());
            output.put("hasConflictPolygons", report.hasConflictPolygons());
            output.put("totalConflictPolygonCount", report.totalConflictPolygonCount());
            output.put("drawables", List.copyOf(drawables));
            return envelope(output);
        } catch (UnsupportedOperationException unsupported) {
            String message =
                    unsupported.getMessage() == null || unsupported.getMessage().isBlank()
                            ? "Host conflict-polygon diagnostics require Cubism Editor 5.3.00 or later."
                            : unsupported.getMessage();
            return envelope(Map.of("ok", false, "error", Map.of("code", "UNSUPPORTED_VERSION", "message", message)));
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
            if (!args.keySet().containsAll(required) || !allowed.containsAll(args.keySet()))
                throw new IllegalArgumentException();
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
            McpStoredSnapshotVerification.verify(snapshot, initial, context);
            output.put(
                    "coordinateSpace",
                    "Native source/stored coordinates analyzed separately. Only stored forms of this object are compared; no pixel/evaluated/canvas conversion.");
            output.put("implementedChecks", McpGeometryQuality.IMPLEMENTED);
            output.put("notImplementedChecks", McpGeometryQuality.NOT_IMPLEMENTED);
            output.put("verdict", report.verdict());
            output.put("analysisComplete", report.intersectionCheckComplete());
            output.put("intersectionCheckComplete", report.intersectionCheckComplete());
            output.put("comparisonComplete", report.skippedComparisons() == 0 && report.intersectionCheckComplete());
            output.put("findingsTruncated", report.findingsTruncated());
            output.put("findings", report.findings());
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
                            report.findingCount(),
                            "retainedFindingCount",
                            report.findings().size(),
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
}
