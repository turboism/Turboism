package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.domain.common.McpAuthoringProjection.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Immutable, session-bound stored authoring pages. Never moves sliders or selection. */
public final class McpStoredAuthoringDomain {
    /** Cross-package constant or field for meshes read. */
    public static final String MESHES_READ = "turboism.authoring.meshes.read";
    /** Cross-package constant or field for art paths read. */
    public static final String ART_PATHS_READ = "turboism.authoring.art_paths.read";
    /** Cross-package constant or field for warps read. */
    public static final String WARPS_READ = "turboism.authoring.warps.read";
    /** Cross-package constant or field for rotations read. */
    public static final String ROTATIONS_READ = "turboism.authoring.rotations.read";
    /** Cross-package constant or field for glues read. */
    public static final String GLUES_READ = "turboism.authoring.glues.read";
    /** Cross-package constant or field for parts read. */
    public static final String PARTS_READ = "turboism.authoring.parts.read";
    /** Cross-package constant or field for aliases read. */
    public static final String ALIASES_READ = "turboism.authoring.aliases.read";

    private static final int MAX_PAGE_ROWS = 512;
    private static final int MAX_PAGE_BYTES = 240 * 1024;
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpAuthoringSnapshotStore snapshots;

    /**
     * Creates a new {@link McpStoredAuthoringDomain} instance.
     *
     * @param cubism cubism
     * @param execution execution
     */
    public McpStoredAuthoringDomain(CubismFacade cubism, McpExecutionBridge execution) {
        this(cubism, execution, new McpAuthoringSnapshotStore());
    }

    /**
     * Creates a new {@code McpStoredAuthoringDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param snapshots the snapshots
     */
    public McpStoredAuthoringDomain(
            CubismFacade cubism, McpExecutionBridge execution, McpAuthoringSnapshotStore snapshots) {
        this.cubism = Objects.requireNonNull(cubism);
        this.execution = Objects.requireNonNull(execution);
        this.snapshots = Objects.requireNonNull(snapshots);
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        var registrations = new ArrayList<McpRegisteredTool>();
        var versions50 = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        var versions53 = ReviewedVersions.since("5.3.00").stream().sorted().toList();
        for (String kind :
                List.of("art_mesh", "art_path", "warp_deformer", "rotation_deformer", "glue", "part", "alias")) {
            String name =
                    switch (kind) {
                        case "art_mesh" -> MESHES_READ;
                        case "art_path" -> ART_PATHS_READ;
                        case "warp_deformer" -> WARPS_READ;
                        case "rotation_deformer" -> ROTATIONS_READ;
                        case "glue" -> GLUES_READ;
                        case "part" -> PARTS_READ;
                        default -> ALIASES_READ;
                    };
            List<String> versions =
                    switch (kind) {
                        case "part", "alias" -> versions53;
                        default -> versions50;
                    };
            registrations.add(McpRegisteredTool.typedUiSnapshot(
                    definition(name, kind),
                    McpOperationEffect.READ,
                    true,
                    McpVersionSupport.exact(
                            "cubism.editor-model.objects.read",
                            versions,
                            List.of(
                                    McpVersionSupport.OperationSupport.available(
                                            "stored_snapshot",
                                            McpOperationEffect.READ,
                                            true,
                                            McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                            versions,
                                            "SDK stored authoring snapshot and per-form ordinary writer grid eligibility. Read admission is observed; host write admission is UNPROVEN. Runtime checks exact selector authorization. No evaluated/source substitution."))),
                    execution,
                    args -> prepareRead(kind, args),
                    this::snapshotRead,
                    this::computeRead));
        }
        return McpToolCatalog.of(registrations);
    }

    private McpRegisteredTool.PrepareResult<PreparedRead> prepareRead(String kind, Map<String, Object> args) {
        try {
            if (!Set.of("documentId", "modelId", "objectId", "snapshotId", "offset", "limit")
                    .containsAll(args.keySet())) throw new IllegalArgumentException("Unknown field");
            String documentId = text(args, "documentId"),
                    modelId = text(args, "modelId"),
                    objectId = text(args, "objectId");
            int offset = index(args, "offset", 0, Integer.MAX_VALUE), limit = index(args, "limit", 128, MAX_PAGE_ROWS);
            if (limit == 0) throw new IllegalArgumentException("Limit must be positive");
            String sessionId = McpRequestRegistry.currentSessionId();
            McpAuthoringSnapshotStore.Entry cached = null;
            if (args.containsKey("snapshotId")) {
                cached = snapshots.get(text(args, "snapshotId"), sessionId);
                if (!cached.kind().equals(kind) || !cached.objectId().equals(objectId))
                    throw new McpDomainSupport.Stale("Snapshot target or history changed");
            } else if (offset != 0) {
                throw new IllegalArgumentException("First page must start at zero");
            }
            return new McpRegisteredTool.PrepareResult.Ready<>(
                    new PreparedRead(kind, documentId, modelId, objectId, sessionId, offset, limit, cached));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failureResponse(failure));
        }
    }

    private SnapshotRead snapshotRead(PreparedRead request) {
        try {
            var current = context();
            if (!request.documentId().equals(current.binding().get("documentId"))
                    || !request.modelId().equals(current.binding().get("modelId")))
                throw new McpDomainSupport.Stale("Requested document/model is not active");
            if (request.cached() != null) {
                if (!request.cached().binding().equals(current.binding()))
                    throw new McpDomainSupport.Stale("Snapshot target or history changed");
                return SnapshotRead.cached(request, request.cached());
            }
            return captureOnEdt(request, current);
        } catch (RuntimeException failure) {
            return SnapshotRead.failed(request, failure);
        }
    }

    private SnapshotRead captureOnEdt(PreparedRead request, Context context) {
        String kind = request.kind();
        String id = request.objectId();
        Object nativeSnapshot;
        OrdinaryKeyformWriteSupport writeSupport;
        String sourceGuid;
        var header = new LinkedHashMap<String, Object>();
        header.put("kind", "parent_space");
        if (kind.equals("art_mesh")) {
            Drawable drawable = context.model().drawables().find(new ArtMeshId(id));
            var snapshot = drawable.authoringSnapshot();
            writeSupport = readWriteSupport(drawable::ordinaryKeyformWriteSupport);
            if (!snapshot.artMeshId().value().equals(id)) throw new McpDomainSupport.Stale("ArtMesh identity changed");
            nativeSnapshot = snapshot;
            sourceGuid = snapshot.sourceGuid();
            final var parentDeformerId = drawable.parentDeformerId();
            header.put(
                    "parentPartId",
                    drawable.parentPartId().map(value -> value.value()).orElse(null));
            header.put(
                    "parentDeformerId",
                    parentDeformerId.map(value -> value.value()).orElse(null));
            putParentCoordinateSpace(header, context.model(), parentDeformerId);
        } else if (kind.equals("art_path")) {
            ArtPath artPath = context.model().artPaths().find(new ArtPathId(id));
            var snapshot = artPath.authoringSnapshot();
            writeSupport = readWriteSupport(artPath::ordinaryKeyformWriteSupport);
            if (!snapshot.artPathId().value().equals(id)) throw new McpDomainSupport.Stale("ArtPath identity changed");
            nativeSnapshot = snapshot;
            sourceGuid = snapshot.sourceGuid();
            final var parentDeformerId = artPath.parentDeformerId();
            header.put(
                    "parentPartId",
                    artPath.parentPartId().map(value -> value.value()).orElse(null));
            header.put(
                    "parentDeformerId",
                    parentDeformerId.map(value -> value.value()).orElse(null));
            putParentCoordinateSpace(header, context.model(), parentDeformerId);
        } else if (kind.equals("glue")) {
            Glue glue = context.model().glues().find(new GlueId(id));
            var snapshot = glue.authoringSnapshot();
            writeSupport = readWriteSupport(glue::ordinaryKeyformWriteSupport);
            if (!snapshot.glueId().value().equals(id)) throw new McpDomainSupport.Stale("Glue identity changed");
            nativeSnapshot = snapshot;
            sourceGuid = snapshot.sourceGuid();
            header.put("parentPartId", null);
            header.put("parentDeformerId", null);
            putParentCoordinateSpace(header, context.model(), Optional.empty());
        } else if (kind.equals("part")) {
            Part part = context.model().parts().find(new PartId(id));
            var snapshot = part.authoringSnapshot();
            writeSupport = readWriteSupport(part::ordinaryKeyformWriteSupport);
            if (!snapshot.partId().value().equals(id)) throw new McpDomainSupport.Stale("Part identity changed");
            nativeSnapshot = snapshot;
            sourceGuid = snapshot.sourceGuid();
            header.put(
                    "parentPartId", part.parentId().map(value -> value.value()).orElse(null));
            header.put("parentDeformerId", null);
            putParentCoordinateSpace(header, context.model(), Optional.empty());
        } else if (kind.equals("alias")) {
            Alias alias = context.model().aliases().find(new AliasId(id));
            var snapshot = alias.authoringSnapshot();
            writeSupport = readWriteSupport(alias::ordinaryKeyformWriteSupport);
            if (!snapshot.aliasId().value().equals(id)) throw new McpDomainSupport.Stale("Alias identity changed");
            nativeSnapshot = snapshot;
            sourceGuid = snapshot.sourceGuid();
            header.put(
                    "parentPartId",
                    alias.parentPartId().map(value -> value.value()).orElse(null));
            header.put("parentDeformerId", null);
            putParentCoordinateSpace(header, context.model(), Optional.empty());
        } else {
            Deformer deformer = context.model().deformers().find(new DeformerId(id));
            writeSupport = readWriteSupport(deformer::ordinaryKeyformWriteSupport);
            if (kind.equals("warp_deformer") && deformer instanceof WarpDeformer warp) {
                var snapshot = warp.authoringSnapshot();
                if (!snapshot.deformerId().value().equals(id))
                    throw new McpDomainSupport.Stale("Warp identity changed");
                nativeSnapshot = snapshot;
                sourceGuid = snapshot.sourceGuid();
            } else if (kind.equals("rotation_deformer") && deformer instanceof RotationDeformer rotation) {
                var snapshot = rotation.authoringSnapshot();
                if (!snapshot.deformerId().value().equals(id))
                    throw new McpDomainSupport.Stale("Rotation identity changed");
                nativeSnapshot = snapshot;
                sourceGuid = snapshot.sourceGuid();
            } else throw new IllegalArgumentException("Object type mismatch");
            final var parentDeformerId = deformer.parentDeformerId();
            header.put(
                    "parentPartId",
                    deformer.parentPartId().map(value -> value.value()).orElse(null));
            header.put(
                    "parentDeformerId",
                    parentDeformerId.map(value -> value.value()).orElse(null));
            putParentCoordinateSpace(header, context.model(), parentDeformerId);
        }
        if (!context.binding().equals(context().binding()))
            throw new McpDomainSupport.Stale("Document changed during snapshot");
        return SnapshotRead.captured(
                request,
                context.binding(),
                sourceGuid,
                nativeSnapshot,
                writeSupport,
                Collections.unmodifiableMap(header));
    }

    private Map<String, Object> computeRead(SnapshotRead captured) {
        if (captured.failure() != null) return failureResponse(captured.failure());
        try {
            var request = captured.request();
            final McpAuthoringSnapshotStore.Entry snapshot;
            if (captured.cached() != null) {
                snapshot = captured.cached();
            } else {
                List<Map<String, Object>> rows = projectRows(request.kind(), captured.nativeSnapshot());
                if (rows.size() > MAX_ROWS - 2)
                    throw new McpDomainSupport.Budget("Snapshot row budget exceeded including parent metadata");
                var completeRows = new ArrayList<Map<String, Object>>(rows.size() + 2);
                completeRows.add(captured.header());
                var writeSupport = captured.writeSupport();
                completeRows.add(Map.of(
                        "kind",
                        "ordinary_write_support",
                        "hostVersion",
                        writeSupport.hostVersion(),
                        "reviewedHost",
                        writeSupport.reviewedHost().name(),
                        "writerSelectors",
                        writeSupport.writerSelectors().name(),
                        "historySelectors",
                        writeSupport.historySelectors().name(),
                        "transactionCoordinator",
                        writeSupport.transactionCoordinator().name(),
                        "writePermission",
                        writeSupport.writePermission().name(),
                        "operationSelectors",
                        operationSelectors(writeSupport)));
                completeRows.addAll(rows);
                int bytes = Json.stringify(completeRows).getBytes(StandardCharsets.UTF_8).length;
                if (bytes > McpAuthoringSnapshotStore.MAX_ENTRY_BYTES)
                    throw new McpDomainSupport.Budget("Snapshot byte budget exceeded");
                snapshot = snapshots.put(
                        request.sessionId(),
                        captured.binding(),
                        request.kind(),
                        request.objectId(),
                        captured.sourceGuid(),
                        captured.nativeSnapshot(),
                        completeRows,
                        bytes);
            }
            int offset = request.offset();
            int limit = request.limit();
            if (offset > snapshot.rows().size())
                throw new IllegalArgumentException("Offset exceeds snapshot row count");
            int end = Math.min(
                    snapshot.rows().size(),
                    offset + Math.min(limit, snapshot.rows().size() - offset));
            Map<String, Object> output;
            while (true) {
                var result = new LinkedHashMap<String, Object>();
                result.put("ok", true);
                result.put("kind", request.kind());
                result.put("objectId", request.objectId());
                result.put("sourceGuid", snapshot.sourceGuid());
                result.put("snapshotId", snapshot.snapshotId());
                result.put("state", snapshot.binding());
                result.put(
                        "coordinateSpace", "native SDK stored coordinates; source/form/evaluated/pixels are distinct");
                result.put("rows", snapshot.rows().subList(offset, end));
                result.put("offset", offset);
                result.put("totalRows", snapshot.rows().size());
                result.put("nextOffset", end < snapshot.rows().size() ? end : null);
                output = Collections.unmodifiableMap(result);
                if (Json.stringify(output).getBytes(StandardCharsets.UTF_8).length <= MAX_PAGE_BYTES) break;
                if (end - offset <= 1) throw new McpDomainSupport.Budget("Single authoring row exceeds page budget");
                end = offset + (end - offset) / 2;
            }
            return envelope(output);
        } catch (RuntimeException failure) {
            return failureResponse(failure);
        }
    }

    private static List<Map<String, Object>> projectRows(String kind, Object nativeSnapshot) {
        return switch (kind) {
            case "art_mesh" -> mesh((ArtMeshAuthoringSnapshot) nativeSnapshot);
            case "art_path" -> artPath((ArtPathAuthoringSnapshot) nativeSnapshot);
            case "glue" -> glue((GlueAuthoringSnapshot) nativeSnapshot);
            case "part" -> part((PartAuthoringSnapshot) nativeSnapshot);
            case "alias" -> alias((AliasAuthoringSnapshot) nativeSnapshot);
            case "warp_deformer" -> warp((WarpAuthoringSnapshot) nativeSnapshot);
            case "rotation_deformer" -> rotation((RotationAuthoringSnapshot) nativeSnapshot);
            default -> throw new IllegalArgumentException("Object type mismatch");
        };
    }

    private static Map<String, Object> failureResponse(RuntimeException failure) {
        String code = failure instanceof McpAuthoringProjection.BudgetExceeded
                ? "BUDGET_EXCEEDED"
                : McpDomainSupport.errorCode(failure, "READ_FAILED");
        return error(
                code,
                switch (code) {
                    case "STALE_STATE" -> "Document/model/history or snapshot target changed; rediscover";
                    case "NO_ACTIVE_MODEL" -> "No active model document";
                    case "NOT_FOUND" -> "Object or session snapshot is absent, expired or evicted";
                    case "BUDGET_EXCEEDED" -> "Authoring data exceeds the configured snapshot/page budget";
                    case "PERMISSION_DENIED" -> "Model read permission is required";
                    case "UNAVAILABLE" -> "Stored authoring read is not admitted for this object or exact host";
                    case "INVALID_ARGUMENT" -> "Invalid authoring read request or unsupported snapshot size";
                    default -> "Stored authoring snapshot could not be read; no substituted geometry returned";
                });
    }

    private record PreparedRead(
            String kind,
            String documentId,
            String modelId,
            String objectId,
            String sessionId,
            int offset,
            int limit,
            McpAuthoringSnapshotStore.Entry cached) {}

    private record SnapshotRead(
            PreparedRead request,
            McpAuthoringSnapshotStore.Entry cached,
            Map<String, Object> binding,
            String sourceGuid,
            Object nativeSnapshot,
            OrdinaryKeyformWriteSupport writeSupport,
            Map<String, Object> header,
            RuntimeException failure) {
        static SnapshotRead cached(PreparedRead request, McpAuthoringSnapshotStore.Entry cached) {
            return new SnapshotRead(request, cached, null, null, null, null, null, null);
        }

        static SnapshotRead captured(
                PreparedRead request,
                Map<String, Object> binding,
                String sourceGuid,
                Object nativeSnapshot,
                OrdinaryKeyformWriteSupport writeSupport,
                Map<String, Object> header) {
            return new SnapshotRead(request, null, binding, sourceGuid, nativeSnapshot, writeSupport, header, null);
        }

        static SnapshotRead failed(PreparedRead request, RuntimeException failure) {
            return new SnapshotRead(request, null, null, null, null, null, null, failure);
        }
    }

    private static Map<String, Object> operationSelectors(OrdinaryKeyformWriteSupport support) {
        var result = new java.util.LinkedHashMap<String, Object>();
        support.operationSelectors().forEach((operation, check) -> result.put(operation.name(), check.name()));
        return java.util.Collections.unmodifiableMap(result);
    }

    private static OrdinaryKeyformWriteSupport readWriteSupport(
            java.util.function.Supplier<OrdinaryKeyformWriteSupport> read) {
        try {
            return Objects.requireNonNull(read.get());
        } catch (UnsupportedOperationException unavailable) {
            return OrdinaryKeyformWriteSupport.unknown();
        }
    }

    /**
     * Handles context.
     *
     * @return the result
     */
    public Context context() {
        var document = cubism.activeModelDocument().orElseThrow(NoModel::new);
        var modelSnapshot = cubism.activeModel().orElseThrow(NoModel::new);
        var model = cubism.model().active();
        // Snapshot IDs belong to the workspace session; typed model IDs are native GUIDs.
        // id() validates that the typed handle still belongs to the active native binding.
        if (model.id().value().isBlank()
                || document.model().isEmpty()
                || !document.model().get().modelId().equals(modelSnapshot.modelId()))
            throw new McpDomainSupport.Stale("Document/model identity mismatch");
        var history = cubism.history().snapshot();
        if (history.availability() != HistorySnapshot.Availability.AVAILABLE)
            throw new UnsupportedOperationException("No history identity");
        return new Context(
                model,
                Map.of(
                        "documentId",
                        document.documentId(),
                        "modelId",
                        modelSnapshot.modelId(),
                        "historyGeneration",
                        history.generation(),
                        "historyRevision",
                        history.revision(),
                        "historyDocumentBinding",
                        history.documentBindingId(),
                        "historyManagerBinding",
                        history.managerBindingId()));
    }

    private static Map<String, Object> definition(String name, String kind) {
        var inputFields = new LinkedHashMap<String, Object>();
        inputFields.put("documentId", id());
        inputFields.put("modelId", id());
        inputFields.put("objectId", id());
        inputFields.put("snapshotId", id());
        inputFields.put("offset", nonNegativeInteger());
        inputFields.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_ROWS));
        var input = Map.of(
                "type",
                "object",
                "properties",
                inputFields,
                "required",
                List.of("documentId", "modelId", "objectId"),
                "additionalProperties",
                false);
        var rowAlternatives = new ArrayList<Object>((List<?>) rowSchema().get("oneOf"));
        rowAlternatives.add(object(Map.of(
                "kind",
                Map.of("const", "parent_space"),
                "parentPartId",
                Map.of("type", List.of("string", "null")),
                "parentDeformerId",
                Map.of("type", List.of("string", "null")),
                "parentDeformerKind",
                Map.of("enum", Arrays.asList("WARP_DEFORMER", "ROTATION_DEFORMER", null)),
                "storedCoordinateSpace",
                Map.of("enum", List.of("WARP_NORMALIZED", "CANVAS_PIXELS")))));
        var output = new LinkedHashMap<String, Object>();
        output.put("ok", Map.of("const", true));
        output.put("kind", Map.of("const", kind));
        output.put("objectId", id());
        output.put("sourceGuid", id());
        output.put("snapshotId", id());
        output.put(
                "state",
                object(Map.of(
                        "documentId",
                        id(),
                        "modelId",
                        id(),
                        "historyGeneration",
                        nonNegativeInteger(),
                        "historyRevision",
                        nonNegativeInteger(),
                        "historyDocumentBinding",
                        Map.of("type", "string"),
                        "historyManagerBinding",
                        Map.of("type", "string"))));
        output.put("coordinateSpace", id());
        output.put(
                "rows", Map.of("type", "array", "maxItems", MAX_PAGE_ROWS, "items", Map.of("oneOf", rowAlternatives)));
        output.put("offset", nonNegativeInteger());
        output.put("totalRows", nonNegativeInteger());
        output.put("nextOffset", Map.of("type", List.of("integer", "null")));
        return Map.of(
                "name",
                name,
                "title",
                "Read stored " + kind + " authoring",
                "description",
                "Read immutable stored authoring rows, complete GUID axes/cells/forms and parent-space identities. Start without snapshotId, then reuse it and nextOffset. Snapshot TTL 5 minutes; 4MiB/snapshot, 16MiB cache, 16 snapshots, 512 rows/240KiB per page. No evaluation, parameter or selection changes. History changes require rediscovery. Source data is not current/evaluated geometry. ordinary_write_eligibility rows classify each stored form using the ordinary writer grid rules only. snapshotEligible does not prove host write admission, permissions, freshness, payload budgets, edit mode or transaction readiness; hostWriteAdmission remains UNPROVEN. Default/shared/Morph/unreferenced and malformed-grid targets report explicit reasons. ordinary_write_support separately observes reviewed host, writer/history selectors, per-operation selector metadata (including ArtMesh opacity independently), coordinator presence and model.write permission as UNKNOWN/PRESENT/ABSENT; these snapshot-time observations do not authorize writes. Legacy unsupported queries return UNKNOWN and empty operationSelectors. Missing operation entries mean UNKNOWN; selector PRESENT does not prove form eligibility, host admission or ready transaction. Snapshot contents and eligibility remain historical until writer live CAS.",
                "inputSchema",
                input,
                "outputSchema",
                Map.of(
                        "oneOf",
                        List.of(
                                object(output),
                                object(Map.of(
                                        "ok",
                                        Map.of("const", false),
                                        "error",
                                        object(Map.of("code", id(), "message", id())))))),
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static void putParentCoordinateSpace(
            final Map<String, Object> header, final CubismModel model, final Optional<DeformerId> parentDeformerId) {
        String parentKind = null;
        if (parentDeformerId.isPresent()) {
            try {
                final Deformer parent = model.deformers().find(parentDeformerId.get());
                if (parent instanceof WarpDeformer) {
                    parentKind = "WARP_DEFORMER";
                } else if (parent instanceof RotationDeformer) {
                    parentKind = "ROTATION_DEFORMER";
                }
            } catch (RuntimeException ignored) {
                // Leave parentKind null when the host does not expose the parent deformer instance.
            }
        }
        header.put("parentDeformerKind", parentKind);
        header.put("storedCoordinateSpace", "WARP_DEFORMER".equals(parentKind) ? "WARP_NORMALIZED" : "CANVAS_PIXELS");
    }

    private static String text(Map<String, Object> args, String key) {
        if (!(args.get(key) instanceof String text) || text.isBlank() || text.length() > 4096)
            throw new IllegalArgumentException("Invalid identity");
        return text;
    }

    private static int index(Map<String, Object> args, String key, int fallback, int maximum) {
        if (!args.containsKey(key)) return fallback;
        if (!(args.get(key) instanceof Number number)) throw new IllegalArgumentException("Invalid page index");
        int result;
        try {
            result = new java.math.BigDecimal(number.toString()).intValueExact();
        } catch (ArithmeticException | NumberFormatException failure) {
            throw new IllegalArgumentException("Invalid page index", failure);
        }
        if (result < 0 || result > maximum) throw new IllegalArgumentException("Page index out of bounds");
        return result;
    }

    private static Map<String, Object> error(String code, String message) {
        return envelope(Map.of("ok", false, "error", Map.of("code", code, "message", message)));
    }

    /** Cross-package type {@code Context}. */
    public record Context(CubismModel model, Map<String, Object> binding) {}

    /** Cross-package type {@code NoModel}. */
    public static final class NoModel extends dev.turboism.plugin.mcp.support.McpNoActiveModelException {}
}
