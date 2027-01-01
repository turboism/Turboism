package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditSchemas.*;
import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditSupport.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshEditResult;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshPointPosition;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.mesh.MeshSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import dev.turboism.sdk.geometry.LocalMeshTopologyKernel;
import dev.turboism.sdk.geometry.RigPreservingTransferEngine;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Stateless MCP tools for reading paginated mesh topology snapshots, applying point/edge edits,
 * and executing rig-preserving advanced local topology edits inside a single native Undo
 * transaction via {@link AuthoringTransactionService}.
 */
public final class McpMeshEditDomain {

    /** Cross-package constant or field for edit snapshot. */
    public static final String EDIT_SNAPSHOT = "turboism.authoring.meshes.edit_snapshot";
    /** Cross-package constant or field for edit points edges. */
    public static final String EDIT_POINTS_EDGES = "turboism.authoring.meshes.edit_points_edges";
    /** Cross-package constant or field for rig-preserving local topology edit. */
    public static final String TOPOLOGY_EDIT = "turboism.authoring.meshes.topology_edit";

    static final int MAX_ID_LENGTH = 4096;
    static final int MAX_ERROR_LENGTH = 128;
    static final int MAX_ITEMS = 4096;
    static final int MIN_VERTICES = 3;
    static final int TRIANGLE_STRIDE = 3;
    static final int DEFAULT_PAGE_LIMIT = 256;
    static final int MAX_PAGE_LIMIT = 1024;
    static final int MAX_VIOLATION_REPORT = 64;

    static final Set<String> SNAPSHOT_ARGS = Set.of("artMeshId", "section", "offset", "limit");
    static final List<String> SNAPSHOT_SECTIONS = List.of("vertices", "triangles", "outline");
    static final Set<String> EDIT_ARGS = Set.of("operation", "artMeshId", "points", "edges");
    static final List<String> OPERATIONS =
            List.of("add_points", "move_points", "delete_points", "add_edges", "delete_edges");

    static final List<String> TOPOLOGY_OPERATIONS =
            List.of("knife", "subdivide", "merge", "connect", "delete_with_fill", "local_retriangulate");
    static final List<String> VALIDATION_MODES = List.of("strict", "warn");
    static final List<String> GLUE_MIGRATION_POLICIES = List.of("remap_and_interpolate", "strict_reject_on_seam_loss");
    static final List<String> DELETE_FILL_MODES = List.of("retriangulate_hole", "vertex_fan");
    static final Set<String> TOPOLOGY_EDIT_ARGS = Set.of(
            "artMeshId",
            "operation",
            "expectedState",
            "dryRun",
            "validationMode",
            "glueMigrationPolicy",
            "polyline",
            "edges",
            "triangles",
            "vertices",
            "targetPosition",
            "targetVertexId",
            "startVertexId",
            "endVertexId",
            "fillMode");

    private final MeshEditService meshEdit;
    private final AuthoringTransactionService authoringTransactions;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpMeshEditDomain} instance without an authoring transaction backend.
     *
     * @param meshEdit the mesh edit
     * @param execution the execution
     * @param context the context
     */
    public McpMeshEditDomain(
            final MeshEditService meshEdit,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this(meshEdit, AuthoringTransactionService.unavailable(), execution, context);
    }

    /**
     * Creates a new {@code McpMeshEditDomain} instance with an authoring transaction backend.
     *
     * @param meshEdit the mesh edit service
     * @param authoringTransactions the authoring transaction service for single-Undo topology edits
     * @param execution the execution bridge
     * @param context the active authoring context supplier
     */
    public McpMeshEditDomain(
            final MeshEditService meshEdit,
            final AuthoringTransactionService authoringTransactions,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.meshEdit = Objects.requireNonNull(meshEdit, "meshEdit");
        this.authoringTransactions = Objects.requireNonNull(authoringTransactions, "authoringTransactions");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        snapshotDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "mesh_edit_snapshot",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads point, edge, triangle, or outline topology (with optional pagination and optimistic state token) for a target ArtMesh or the active MeshEditService session."))),
                        execution,
                        this::snapshot),
                McpRegisteredTool.typed(
                        editDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "mesh_edit_points_edges",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Applies point and edge edits (add/move/delete points, add/delete edges) to a target ArtMesh or active MeshEditService session in one Undo step."))),
                        execution,
                        this::editPointsEdges),
                McpRegisteredTool.typed(
                        topologyEditDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "mesh_topology_edit",
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Applies rig-preserving local mesh topology edits (knife, subdivide, merge, connect, delete_with_fill, local_retriangulate) with multi-shape convexity checks, keyform/morph interpolation, and Glue binding migration in one Undo transaction."))),
                        execution,
                        this::topologyEdit)));
    }

    private Map<String, Object> snapshot(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!SNAPSHOT_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String section = args.containsKey("section") && args.get("section") != null
                    ? McpDomainSupport.text(args.get("section"), 32)
                    : null;
            if (section != null && !SNAPSHOT_SECTIONS.contains(section)) {
                throw new IllegalArgumentException("Unsupported section: " + section);
            }
            final int offset = args.containsKey("offset") && args.get("offset") != null
                    ? requireNonNegativeInt(args.get("offset"), "offset")
                    : 0;
            final int limit = args.containsKey("limit") && args.get("limit") != null
                    ? requireBoundedInt(args.get("limit"), "limit", 1, MAX_PAGE_LIMIT)
                    : DEFAULT_PAGE_LIMIT;

            if (args.containsKey("artMeshId") && args.get("artMeshId") != null) {
                final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
                final McpStoredAuthoringDomain.Context ctx = context.get();
                final Drawable drawable = ctx.model().drawables().find(new ArtMeshId(artMeshId));
                final ArtMeshGeometry restGeom = readRestGeometry(drawable);
                final Map<String, Object> state = computeStateToken(ctx, artMeshId, restGeom);

                if (section != null) {
                    return paginatedSnapshotResponse(artMeshId, section, offset, limit, restGeom, state);
                }

                final MeshSnapshot snap = drawable.meshSnapshot();
                final var points =
                        new ArrayList<Map<String, Object>>(snap.points().size());
                for (final MeshPointRef p : snap.points()) {
                    points.add(Map.of("id", p.id(), "x", p.x(), "y", p.y()));
                }
                final var edgeRows =
                        new ArrayList<Map<String, Object>>(snap.edges().size());
                for (final MeshEdgeRef e : snap.edges()) {
                    edgeRows.add(Map.of(
                            "startPointId", e.startPointId(),
                            "endPointId", e.endPointId(),
                            "kind", e.kind().name()));
                }
                final var out = new LinkedHashMap<String, Object>();
                out.put("ok", true);
                out.put("available", true);
                out.put("artMeshId", artMeshId);
                out.put("points", Collections.unmodifiableList(points));
                out.put("edges", Collections.unmodifiableList(edgeRows));
                out.put("state", state);
                return envelope(out);
            }
            if (section != null) {
                throw new IllegalArgumentException("section pagination requires artMeshId");
            }
            final boolean available = meshEdit.isAvailable();
            final MeshSnapshot snap = available ? meshEdit.snapshot() : MeshSnapshot.empty();
            final var pointRows =
                    new ArrayList<Map<String, Object>>(snap.points().size());
            for (final MeshPointRef p : snap.points()) {
                pointRows.add(Map.of("id", p.id(), "x", p.x(), "y", p.y()));
            }
            final var edgeRows = new ArrayList<Map<String, Object>>(snap.edges().size());
            for (final MeshEdgeRef e : snap.edges()) {
                edgeRows.add(Map.of(
                        "startPointId", e.startPointId(),
                        "endPointId", e.endPointId(),
                        "kind", e.kind().name()));
            }
            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("available", available);
            out.put("points", Collections.unmodifiableList(pointRows));
            out.put("edges", Collections.unmodifiableList(edgeRows));
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private static Map<String, Object> paginatedSnapshotResponse(
            final String artMeshId,
            final String section,
            final int offset,
            final int limit,
            final ArtMeshGeometry restGeom,
            final Map<String, Object> state) {
        final List<Map<String, Object>> allItems;
        switch (section) {
            case "vertices" -> {
                final List<Point2> pos = restGeom.positions();
                final List<Point2> uvs = restGeom.uvs();
                allItems = new ArrayList<>(pos.size());
                for (int i = 0; i < pos.size(); i++) {
                    final Point2 p = pos.get(i);
                    final Point2 uv = uvs.get(i);
                    allItems.add(Map.of("id", i, "x", p.x(), "y", p.y(), "u", uv.x(), "v", uv.y()));
                }
            }
            case "triangles" -> {
                final List<Integer> idx = restGeom.triangleIndices();
                final int count = idx.size() / TRIANGLE_STRIDE;
                allItems = new ArrayList<>(count);
                for (int t = 0; t < count; t++) {
                    allItems.add(Map.of(
                            "index", t,
                            "a", idx.get(t * TRIANGLE_STRIDE),
                            "b", idx.get(t * TRIANGLE_STRIDE + 1),
                            "c", idx.get(t * TRIANGLE_STRIDE + 2)));
                }
            }
            case "outline" -> {
                final List<int[]> outline = LocalMeshTopologyKernel.extractOutlineEdges(restGeom.triangleIndices());
                allItems = new ArrayList<>(outline.size());
                for (final int[] edge : outline) {
                    allItems.add(Map.of("startPointId", edge[0], "endPointId", edge[1]));
                }
            }
            default -> throw new IllegalArgumentException("Unsupported section: " + section);
        }
        final int total = allItems.size();
        final int from = Math.min(offset, total);
        final int to = Math.min(from + limit, total);
        final List<Map<String, Object>> page = Collections.unmodifiableList(allItems.subList(from, to));
        final Integer nextOffset = to < total ? to : null;

        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("available", true);
        out.put("artMeshId", artMeshId);
        out.put("section", section);
        out.put("items", page);
        out.put("offset", from);
        out.put("limit", limit);
        out.put("totalCount", total);
        out.put("nextOffset", nextOffset);
        out.put("state", state);
        return envelope(out);
    }

    private Map<String, Object> topologyEdit(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!TOPOLOGY_EDIT_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            if (!TOPOLOGY_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("Unsupported topology operation: " + operation);
            }
            final boolean dryRun = parseOptionalBoolean(args.get("dryRun"), false, "dryRun");
            final RigPreservingTransferEngine.ValidationMode validationMode =
                    parseValidationMode(args.get("validationMode"));
            final RigPreservingTransferEngine.GlueMigrationPolicy gluePolicy =
                    parseGlueMigrationPolicy(args.get("glueMigrationPolicy"));

            final McpStoredAuthoringDomain.Context ctx = context.get();
            final Drawable drawable = ctx.model().drawables().find(new ArtMeshId(artMeshId));

            // Fail-closed lock checks before any planning or mutation
            if (isLockedSafe(drawable::locked)) {
                return topologyError("OBJECT_LOCKED", "Target ArtMesh object is locked: " + artMeshId, null, List.of());
            }
            if (isLockedSafe(drawable::meshLocked)) {
                return topologyError(
                        "MESH_LOCKED", "Target ArtMesh mesh topology is locked: " + artMeshId, null, List.of());
            }

            final ArtMeshAuthoringSnapshot snapshot = drawable.authoringSnapshot();
            final Map<String, Object> currentState = computeStateToken(ctx, artMeshId, snapshot.sourceGeometry());
            if (args.containsKey("expectedState") && args.get("expectedState") != null) {
                if (!(args.get("expectedState") instanceof Map<?, ?> expectedRaw)) {
                    throw new IllegalArgumentException("expectedState must be an object");
                }
                if (!stateTokensEqual(expectedRaw, currentState)) {
                    throw new McpDomainSupport.Stale(
                            "ArtMesh state token is stale; re-read edit_snapshot before retrying");
                }
            }

            // Collect all Glues referencing this ArtMesh
            final List<RigPreservingTransferEngine.GlueInput> glueInputs = new ArrayList<>();
            final Map<GlueId, Glue> glueById = new LinkedHashMap<>();
            for (final Glue glue : ctx.model().glues().all()) {
                final boolean isA = artMeshId.equals(glue.drawableAId().value());
                final boolean isB = artMeshId.equals(glue.drawableBId().value());
                if (isA || isB) {
                    glueInputs.add(
                            new RigPreservingTransferEngine.GlueInput(glue.id(), isA, isB, glue.vertexBindings()));
                    glueById.put(glue.id(), glue);
                }
            }

            // Pure-functional local topology computation
            final LocalMeshTopologyKernel.Result topoResult =
                    executeTopologyKernel(operation, snapshot.sourceGeometry(), args);

            // Pure-functional rig-preserving transfer & multi-shape convexity planning
            final RigPreservingTransferEngine.TransferPlan plan =
                    RigPreservingTransferEngine.plan(snapshot, topoResult, glueInputs, validationMode, gluePolicy);

            if (!plan.admitted()) {
                return topologyError(
                        plan.blockingErrorCode(),
                        String.join("; ", plan.blockingErrors()),
                        plan.convexityReport(),
                        plan.warnings());
            }

            final AuthoringTransactionOptions txOptions =
                    AuthoringTransactionOptions.of("Topology edit (" + operation + "): " + artMeshId);

            final Runnable applyMutations = () -> authoringTransactions.batchStoredSourceWrites(() -> {
                drawable.replaceGeometry(plan.nextSourceGeometry());
                if (!plan.ordinaryKeyformUpdates().isEmpty()) {
                    final ArtMeshAuthoringSnapshot afterGeom = drawable.authoringSnapshot();
                    drawable.setOrdinaryKeyformPositions(afterGeom, plan.ordinaryKeyformUpdates());
                }
                for (final RigPreservingTransferEngine.MorphKeyformTransfer morph : plan.morphKeyformUpdates()) {
                    drawable.morphKeyform(morph.parameterGuid(), morph.keyValue())
                            .setPositions(morph.positions());
                }
                for (final RigPreservingTransferEngine.GlueTransfer glueUpdate : plan.glueUpdates()) {
                    final Glue glue = glueById.get(glueUpdate.glueId());
                    if (glue != null) {
                        glue.setVertexBindings(glueUpdate.nextBindings());
                    }
                }
            });

            if (dryRun) {
                final AuthoringTransactionResult<Map<String, Object>> txResult =
                        authoringTransactions.executeDryRun(txOptions, () -> {
                            applyMutations.run();
                            return buildTopologySuccessBody(
                                    artMeshId, operation, true, false, currentState, topoResult, plan);
                        });
                return finalizeTransactionResult(txResult, true);
            }

            final AuthoringTransactionResult<Map<String, Object>> txResult =
                    McpTransactionDomain.executeOrJoin(authoringTransactions, txOptions, () -> {
                        applyMutations.run();
                        final Map<String, Object> nextState =
                                computeStateToken(context.get(), artMeshId, plan.nextSourceGeometry());
                        return buildTopologySuccessBody(artMeshId, operation, false, true, nextState, topoResult, plan);
                    });
            return finalizeTransactionResult(txResult, false);
        } catch (RuntimeException failure) {
            final String code = McpDomainSupport.errorCode(failure, "INTERNAL_ERROR");
            final String msg =
                    failure.getMessage() != null && !failure.getMessage().isBlank() ? failure.getMessage() : code;
            return topologyError(code, msg, null, List.of());
        }
    }

    private static Map<String, Object> finalizeTransactionResult(
            final AuthoringTransactionResult<Map<String, Object>> txResult, final boolean dryRun) {
        if (txResult.successful() && txResult.value().isPresent()) {
            final var out = new LinkedHashMap<String, Object>(txResult.value().get());
            out.put("transactionOutcome", txResult.outcome().name());
            return envelope(out);
        }
        final String code =
                txResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE ? "UNAVAILABLE" : "TRANSACTION_FAILED";
        final String diag = txResult.diagnosticId().orElse(txResult.outcome().name());
        final String msg = (dryRun ? "Dry-run" : "Commit") + " transaction failed: " + diag;
        return topologyError(code, msg, null, List.of());
    }

    private static Map<String, Object> buildTopologySuccessBody(
            final String artMeshId,
            final String operation,
            final boolean dryRun,
            final boolean applied,
            final Map<String, Object> state,
            final LocalMeshTopologyKernel.Result topoResult,
            final RigPreservingTransferEngine.TransferPlan plan) {
        final LocalMeshTopologyKernel.TopologySummary summary = topoResult.summary();
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("operation", operation);
        out.put("artMeshId", artMeshId);
        out.put("dryRun", dryRun);
        out.put("applied", applied);
        out.put("state", state);
        out.put("vertexCount", summary.resultVertexCount());
        out.put("triangleCount", summary.resultTriangleCount());
        out.put("addedVertices", summary.addedVertices());
        out.put("removedVertices", summary.removedVertices());
        out.put("addedTriangles", summary.addedTriangles());
        out.put("removedTriangles", summary.removedTriangles());
        out.put("provenanceSummary", serializeProvenanceSummary(topoResult.provenances()));
        out.put("ordinaryKeyformsUpdated", plan.ordinaryKeyformUpdates().size());
        out.put("morphKeyformsUpdated", plan.morphKeyformUpdates().size());
        out.put("gluesUpdated", plan.glueUpdates().size());
        out.put("convexity", serializeConvexityReport(plan.convexityReport()));
        out.put("glueMigrations", serializeGlueMigrations(plan.glueUpdates()));
        out.put("warnings", plan.warnings());
        return out;
    }

    private static Map<String, Object> topologyError(
            final String code,
            final String message,
            final RigPreservingTransferEngine.ConvexityReport convexity,
            final List<String> warnings) {
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", false);
        out.put("error", code);
        out.put("message", message);
        if (convexity != null) {
            out.put("convexity", serializeConvexityReport(convexity));
        }
        if (warnings != null && !warnings.isEmpty()) {
            out.put("warnings", warnings);
        }
        return envelope(out);
    }

    private Map<String, Object> editPointsEdges(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!EDIT_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String operation = McpDomainSupport.text(args.get("operation"), 64);
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("Unsupported operation: " + operation);
            }
            if (args.containsKey("artMeshId") && args.get("artMeshId") != null) {
                final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
                return editTargetArtMesh(artMeshId, operation, args);
            }
            return editActiveMeshService(operation, args);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> editActiveMeshService(final String operation, final Map<String, Object> args) {
        if (!meshEdit.isAvailable()) {
            throw new UnsupportedOperationException("MeshEditService is unavailable");
        }
        final MeshEditResult result =
                switch (operation) {
                    case "add_points" -> meshEdit.addPoints(parsePointPositions(args.get("points")));
                    case "move_points" -> meshEdit.movePoints(parsePointRefs(args.get("points"), true));
                    case "delete_points" -> meshEdit.deletePoints(parsePointRefs(args.get("points"), false));
                    case "add_edges" -> meshEdit.addEdges(parseEdgeRefs(args.get("edges")));
                    case "delete_edges" -> meshEdit.deleteEdges(parseEdgeRefs(args.get("edges")));
                    default -> throw new IllegalArgumentException("Unsupported operation: " + operation);
                };
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", result.accepted());
        out.put("operation", operation);
        out.put("accepted", result.accepted());
        out.put("rejected", result.rejected());
        if (result.failureReason() != null) {
            out.put("error", "REFUSED");
            out.put("failureReason", result.failureReason());
        }
        return envelope(out);
    }

    private Map<String, Object> editTargetArtMesh(
            final String artMeshId, final String operation, final Map<String, Object> args) {
        final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
        final ArtMeshGeometry existing = drawable.geometry();
        final List<Point2> positions = new ArrayList<>(existing.positions());
        final List<Point2> uvs = new ArrayList<>(existing.uvs());
        final List<Integer> indices;

        switch (operation) {
            case "add_points" -> {
                final List<MeshPointPosition> added = parsePointPositions(args.get("points"));
                if (added.isEmpty()) {
                    return targetEditResponse(artMeshId, operation, existing);
                }
                final List<Point2> addedPts = new ArrayList<>(added.size());
                for (final MeshPointPosition p : added) {
                    addedPts.add(new Point2(p.x(), p.y()));
                }
                final List<Point2> projectedUvs = McpArtMeshGeometryParsers.projectUvsFromExisting(existing, addedPts);
                positions.addAll(addedPts);
                uvs.addAll(projectedUvs);
                final List<int[]> existingEdges = edgePairsFromKeys(extractUniqueEdges(existing.triangleIndices()));
                indices = ConstrainedDelaunay.triangulate(positions, existingEdges, null, List.of())
                        .triangleIndices();
            }
            case "move_points" -> {
                final List<MeshPointRef> moved = parsePointRefs(args.get("points"), true);
                for (final MeshPointRef ref : moved) {
                    if (ref.id() < 0 || ref.id() >= positions.size()) {
                        throw new IllegalArgumentException("Point id out of bounds: " + ref.id());
                    }
                    positions.set(ref.id(), new Point2(ref.x(), ref.y()));
                }
                indices = existing.triangleIndices();
            }
            case "delete_points" -> {
                final List<MeshPointRef> deleted = parsePointRefs(args.get("points"), false);
                final Set<Integer> toRemove = new HashSet<>();
                for (final MeshPointRef ref : deleted) {
                    if (ref.id() < 0 || ref.id() >= positions.size()) {
                        throw new IllegalArgumentException("Point id out of bounds: " + ref.id());
                    }
                    toRemove.add(ref.id());
                }
                if (positions.size() - toRemove.size() < MIN_VERTICES) {
                    throw new IllegalArgumentException("Cannot delete points leaving fewer than 3 vertices");
                }
                final List<Point2> keptPos = new ArrayList<>(positions.size() - toRemove.size());
                final List<Point2> keptUvs = new ArrayList<>(positions.size() - toRemove.size());
                final Map<Integer, Integer> remap = new HashMap<>();
                for (int i = 0; i < positions.size(); i++) {
                    if (!toRemove.contains(i)) {
                        remap.put(i, keptPos.size());
                        keptPos.add(positions.get(i));
                        keptUvs.add(uvs.get(i));
                    }
                }
                positions.clear();
                positions.addAll(keptPos);
                uvs.clear();
                uvs.addAll(keptUvs);
                final List<int[]> remappedEdges = new ArrayList<>();
                for (final long key : extractUniqueEdges(existing.triangleIndices())) {
                    final Integer nu = remap.get((int) (key >>> 32));
                    final Integer nv = remap.get((int) key);
                    if (nu != null && nv != null) {
                        remappedEdges.add(new int[] {nu, nv});
                    }
                }
                indices = ConstrainedDelaunay.triangulate(positions, remappedEdges, null, List.of())
                        .triangleIndices();
            }
            case "add_edges" -> {
                final List<MeshEdgeRef> added = parseEdgeRefs(args.get("edges"));
                final Set<Long> edgeKeys = extractUniqueEdges(existing.triangleIndices());
                for (final MeshEdgeRef ref : added) {
                    requirePointInBounds(ref.startPointId(), positions.size());
                    requirePointInBounds(ref.endPointId(), positions.size());
                    edgeKeys.add(edgeKey(ref.startPointId(), ref.endPointId()));
                }
                indices = ConstrainedDelaunay.triangulate(positions, edgePairsFromKeys(edgeKeys), null, List.of())
                        .triangleIndices();
            }
            case "delete_edges" -> {
                final List<MeshEdgeRef> removed = parseEdgeRefs(args.get("edges"));
                final Set<Long> dropKeys = new HashSet<>();
                for (final MeshEdgeRef ref : removed) {
                    requirePointInBounds(ref.startPointId(), positions.size());
                    requirePointInBounds(ref.endPointId(), positions.size());
                    dropKeys.add(edgeKey(ref.startPointId(), ref.endPointId()));
                }
                final List<Integer> keptTriangles = new ArrayList<>();
                final List<Integer> orig = existing.triangleIndices();
                for (int i = 0; i + TRIANGLE_STRIDE <= orig.size(); i += TRIANGLE_STRIDE) {
                    final int a = orig.get(i);
                    final int b = orig.get(i + 1);
                    final int c = orig.get(i + 2);
                    if (dropKeys.contains(edgeKey(a, b))
                            || dropKeys.contains(edgeKey(b, c))
                            || dropKeys.contains(edgeKey(c, a))) {
                        continue;
                    }
                    keptTriangles.add(a);
                    keptTriangles.add(b);
                    keptTriangles.add(c);
                }
                if (keptTriangles.isEmpty()) {
                    throw new IllegalArgumentException("Deleting these edges would leave no triangles");
                }
                indices = keptTriangles;
            }
            default -> throw new IllegalArgumentException("Unsupported operation: " + operation);
        }

        if (indices.isEmpty()) {
            throw new IllegalArgumentException("Mesh edit produced no valid triangles");
        }
        final ArtMeshGeometry next = new ArtMeshGeometry(positions, uvs, indices);
        drawable.replaceGeometry(next);
        return targetEditResponse(artMeshId, operation, next);
    }
}
