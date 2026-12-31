package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredSnapshotVerification;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** Immutable, pose-checked observations; intentionally makes no successful-evaluation claim. */
public final class McpEvaluatedMeshDomain {
    public static final String READ = "turboism.authoring.meshes.evaluated.read";
    public static final int MAX_POINTS = 65536, MAX_PARAMETERS = 2048;
    private final McpAuthoringSnapshotStore snapshots;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    McpEvaluatedMeshDomain(
            McpAuthoringSnapshotStore snapshots,
            McpExecutionBridge execution,
            Supplier<McpStoredAuthoringDomain.Context> context) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.execution = Objects.requireNonNull(execution);
        this.context = Objects.requireNonNull(context);
    }

    McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(McpRegisteredTool.typedUiSnapshot(
                McpEvaluatedMeshSchemas.definition(),
                McpOperationEffect.READ,
                true,
                McpVersionSupport.exact(
                        "cubism.editor-model.objects.read",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "calculated_observation",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Native calculated-form observation only; exact-host and rendering-configuration admission remains authoritative. No forced update, Core substitution or freshness/success proof."))),
                execution,
                this::prepareRead,
                this::snapshotRead,
                this::computeRead)));
    }

    private McpRegisteredTool.PrepareResult<PreparedRead> prepareRead(Map<String, Object> args) {
        try {
            if (!Set.of("documentId", "modelId", "objectId", "authoringSnapshotId", "snapshotId", "offset", "limit")
                    .containsAll(args.keySet())) throw new IllegalArgumentException();
            String documentId = text(args.get("documentId")),
                    modelId = text(args.get("modelId")),
                    id = text(args.get("objectId")),
                    session = McpRequestRegistry.currentSessionId(),
                    authoringId = text(args.get("authoringSnapshotId"));
            int offset = index(args.getOrDefault("offset", 0), Integer.MAX_VALUE),
                    limit = index(args.getOrDefault("limit", 128), 512);
            if (limit < 1) throw new IllegalArgumentException();
            var authoring = snapshots.get(authoringId, session);
            if (!authoring.kind().equals("art_mesh")
                    || !authoring.objectId().equals(id)
                    || !(authoring.nativeSnapshot() instanceof ArtMeshAuthoringSnapshot stored))
                throw new McpDomainSupport.Stale();
            McpAuthoringSnapshotStore.Entry sampled = null;
            if (args.containsKey("snapshotId")) {
                sampled = snapshots.get(text(args.get("snapshotId")), session);
                if (!sampled.kind().equals("art_mesh_evaluated")
                        || !sampled.objectId().equals(id)
                        || !sampled.sourceGuid().equals(authoring.sourceGuid())
                        || sampled.rows().isEmpty()
                        || !authoringId.equals(sampled.rows().get(0).get("authoringSnapshotId"))
                        || !(sampled.nativeSnapshot() instanceof ArtMeshEvaluationSnapshot))
                    throw new McpDomainSupport.Stale();
            } else if (offset != 0) {
                throw new IllegalArgumentException();
            }
            return new McpRegisteredTool.PrepareResult.Ready<>(new PreparedRead(
                    documentId, modelId, id, session, authoringId, authoring, stored, sampled, offset, limit));
        } catch (RuntimeException e) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failureResponse(e));
        }
    }

    private SnapshotRead snapshotRead(PreparedRead request) {
        try {
            var initial = context.get();
            if (!request.documentId().equals(initial.binding().get("documentId"))
                    || !request.modelId().equals(initial.binding().get("modelId"))
                    || !request.authoring().binding().equals(initial.binding())) throw new McpDomainSupport.Stale();
            if (request.sampled() != null && !request.sampled().binding().equals(initial.binding()))
                throw new McpDomainSupport.Stale();
            McpStoredSnapshotVerification.verify(request.authoring(), initial, context);
            var liveSample = initial.model()
                    .drawables()
                    .find(new ArtMeshId(request.objectId()))
                    .evaluationSnapshot();
            if (request.sampled() != null) {
                // Each page is from one immutable sample; a changed native sample/pose rejects further pages.
                if (!request.sampled().nativeSnapshot().equals(liveSample)) throw new McpDomainSupport.Stale();
                return SnapshotRead.cached(request, request.sampled());
            }
            return SnapshotRead.captured(request, initial.binding(), liveSample);
        } catch (RuntimeException e) {
            return SnapshotRead.failed(request, e);
        }
    }

    private Map<String, Object> computeRead(SnapshotRead captured) {
        if (captured.failure() != null) return failureResponse(captured.failure());
        try {
            var request = captured.request();
            final McpAuthoringSnapshotStore.Entry sampled;
            if (captured.sampled() != null) {
                sampled = captured.sampled();
                if (!(sampled.nativeSnapshot() instanceof ArtMeshEvaluationSnapshot nativeSample))
                    throw new McpDomainSupport.Stale();
                validate(nativeSample, request.objectId(), request.stored());
            } else {
                var nativeSample = captured.liveSample();
                validate(nativeSample, request.objectId(), request.stored());
                var rows = project(nativeSample, request.authoringId());
                int bytes = Json.stringify(rows).getBytes(StandardCharsets.UTF_8).length;
                if (bytes > McpAuthoringSnapshotStore.MAX_ENTRY_BYTES) throw new McpDomainSupport.Budget();
                sampled = snapshots.put(
                        request.sessionId(),
                        captured.binding(),
                        "art_mesh_evaluated",
                        request.objectId(),
                        nativeSample.sourceGuid(),
                        nativeSample,
                        rows,
                        bytes,
                        request.authoringId());
            }
            int offset = request.offset();
            int limit = request.limit();
            if (offset > sampled.rows().size()) throw new IllegalArgumentException();
            int end = offset + Math.min(limit, sampled.rows().size() - offset);
            Map<String, Object> output;
            while (true) {
                var value = new LinkedHashMap<String, Object>();
                value.put("ok", true);
                value.put("objectId", request.objectId());
                value.put("sourceGuid", sampled.sourceGuid());
                value.put("snapshotId", sampled.snapshotId());
                value.put("authoringSnapshotId", request.authoringId());
                value.put("state", sampled.binding());
                value.put("freshness", "UNPROVEN");
                value.put(
                        "coordinateSpace",
                        "Native calculated-form coordinateType label only; no Core/source/stored/pixel equivalence or conversion is asserted.");
                value.put("rows", sampled.rows().subList(offset, end));
                value.put("offset", offset);
                value.put("totalRows", sampled.rows().size());
                value.put("nextOffset", end < sampled.rows().size() ? end : null);
                output = value;
                if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length <= 240 * 1024) break;
                if (end - offset <= 1) throw new McpDomainSupport.Budget();
                end = offset + (end - offset) / 2;
            }
            return envelope(output);
        } catch (RuntimeException e) {
            return failureResponse(e);
        }
    }

    private static Map<String, Object> failureResponse(RuntimeException e) {
        return envelope(
                Map.of(
                        "ok",
                        false,
                        "error",
                        Map.of(
                                "code",
                                code(e),
                                "message",
                                "Calculated observation unavailable or changed; no geometry substitution or freshness verdict returned")));
    }

    private record PreparedRead(
            String documentId,
            String modelId,
            String objectId,
            String sessionId,
            String authoringId,
            McpAuthoringSnapshotStore.Entry authoring,
            ArtMeshAuthoringSnapshot stored,
            McpAuthoringSnapshotStore.Entry sampled,
            int offset,
            int limit) {}

    private record SnapshotRead(
            PreparedRead request,
            McpAuthoringSnapshotStore.Entry sampled,
            Map<String, Object> binding,
            ArtMeshEvaluationSnapshot liveSample,
            RuntimeException failure) {
        static SnapshotRead cached(PreparedRead request, McpAuthoringSnapshotStore.Entry sampled) {
            return new SnapshotRead(request, sampled, null, null, null);
        }

        static SnapshotRead captured(
                PreparedRead request, Map<String, Object> binding, ArtMeshEvaluationSnapshot liveSample) {
            return new SnapshotRead(request, null, binding, liveSample, null);
        }

        static SnapshotRead failed(PreparedRead request, RuntimeException failure) {
            return new SnapshotRead(request, null, null, null, failure);
        }
    }

    private static void validate(ArtMeshEvaluationSnapshot sample, String id, ArtMeshAuthoringSnapshot authoring) {
        if (!sample.artMeshId().value().equals(id) || !sample.sourceGuid().equals(authoring.sourceGuid()))
            throw new McpDomainSupport.Stale();
        if (sample.liveParameters().parameters().size() > MAX_PARAMETERS
                || sample.consumedParameters().parameters().size() > MAX_PARAMETERS)
            throw new McpDomainSupport.Budget();
        if (sample.calculatedForm().isPresent()) {
            var form = sample.calculatedForm().get();
            if (form.positions().size() > MAX_POINTS) throw new McpDomainSupport.Budget();
            if (form.positions().size()
                    != authoring.sourceGeometry().positions().size()) throw new McpDomainSupport.Stale();
            text(form.coordinateType());
        }
        for (var state : List.of(sample.liveParameters(), sample.consumedParameters()))
            for (var parameter : state.parameters()) {
                text(parameter.parameterGuid());
                text(parameter.parameterId().value());
            }
    }

    private static List<Map<String, Object>> project(ArtMeshEvaluationSnapshot sample, String authoringId) {
        var rows = new ArrayList<Map<String, Object>>();
        var header = new LinkedHashMap<String, Object>();
        header.put("kind", "observation");
        header.put("authoringSnapshotId", authoringId);
        header.put("sampledAt", Instant.now().toString());
        header.put("passEntryTimeMillis", sample.passEntryTimeMillis());
        header.put("calculatedFormPresent", sample.calculatedForm().isPresent());
        header.put(
                "liveConsumedValuesMatch", values(sample.liveParameters()).equals(values(sample.consumedParameters())));
        rows.add(header);
        if (sample.calculatedForm().isPresent()) {
            var form = sample.calculatedForm().get();
            rows.add(Map.of(
                    "kind",
                    "calculated_form",
                    "drawOrder",
                    form.drawOrder(),
                    "coordinateType",
                    form.coordinateType(),
                    "interpolatedIdentity",
                    form.interpolated(),
                    "pointCount",
                    form.positions().size()));
            for (int i = 0; i < form.positions().size(); i++) {
                var p = form.positions().get(i);
                rows.add(Map.of("kind", "calculated_position", "index", i, "x", p.x(), "y", p.y()));
            }
        }
        for (boolean live : List.of(true, false)) {
            String kind = live ? "live" : "consumed";
            var state = live ? sample.liveParameters() : sample.consumedParameters();
            rows.add(Map.of(
                    "kind",
                    kind + "_state",
                    "updateVersion",
                    state.updateVersion(),
                    "parameterCount",
                    state.parameters().size()));
            for (var parameter : state.parameters())
                rows.add(Map.of(
                        "kind",
                        kind + "_parameter",
                        "parameterGuid",
                        parameter.parameterGuid(),
                        "parameterId",
                        parameter.parameterId().value(),
                        "value",
                        parameter.value()));
        }
        return List.copyOf(rows);
    }

    private static Map<String, Float> values(ArtMeshEvaluationSnapshot.ParameterState state) {
        var values = new HashMap<String, Float>();
        state.parameters().forEach(p -> values.put(p.parameterGuid(), p.value()));
        return values;
    }

    private static int index(Object raw, int max) {
        if (!(raw instanceof Number n)) throw new IllegalArgumentException();
        try {
            int value = new java.math.BigDecimal(n.toString()).intValueExact();
            if (value < 0 || value > max) throw new IllegalArgumentException();
            return value;
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static String text(Object raw) {
        if (!(raw instanceof String s)
                || s.isBlank()
                || s.length() > 4096
                || s.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return s;
    }

    private static Map<String, Object> envelope(Map<String, Object> value) {
        var safe = McpJsonSupport.encodable(value);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(value.get("ok")));
    }

    private static String code(RuntimeException e) {
        return McpDomainSupport.errorCode(e, "READ_FAILED");
    }
}
