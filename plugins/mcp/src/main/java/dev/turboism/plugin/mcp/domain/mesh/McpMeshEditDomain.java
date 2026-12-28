package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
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
import dev.turboism.sdk.geometry.VertexProvenance;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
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

    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_ERROR_LENGTH = 128;
    private static final int MAX_ITEMS = 4096;
    private static final int MIN_VERTICES = 3;
    private static final int TRIANGLE_STRIDE = 3;
    private static final int DEFAULT_PAGE_LIMIT = 256;
    private static final int MAX_PAGE_LIMIT = 1024;
    private static final int MAX_VIOLATION_REPORT = 64;

    private static final Set<String> SNAPSHOT_ARGS = Set.of("artMeshId", "section", "offset", "limit");
    private static final List<String> SNAPSHOT_SECTIONS = List.of("vertices", "triangles", "outline");
    private static final Set<String> EDIT_ARGS = Set.of("operation", "artMeshId", "points", "edges");
    private static final List<String> OPERATIONS =
            List.of("add_points", "move_points", "delete_points", "add_edges", "delete_edges");

    private static final List<String> TOPOLOGY_OPERATIONS =
            List.of("knife", "subdivide", "merge", "connect", "delete_with_fill", "local_retriangulate");
    private static final List<String> VALIDATION_MODES = List.of("strict", "warn");
    private static final List<String> GLUE_MIGRATION_POLICIES =
            List.of("remap_and_interpolate", "strict_reject_on_seam_loss");
    private static final List<String> DELETE_FILL_MODES = List.of("retriangulate_hole", "vertex_fan");
    private static final Set<String> TOPOLOGY_EDIT_ARGS = Set.of(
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

    private static Map<String, Object> serializeConvexityReport(
            final RigPreservingTransferEngine.ConvexityReport report) {
        final var violationRows = new ArrayList<Map<String, Object>>();
        final int limit = Math.min(report.violations().size(), MAX_VIOLATION_REPORT);
        for (int i = 0; i < limit; i++) {
            final RigPreservingTransferEngine.ConvexityViolation v =
                    report.violations().get(i);
            final var row = new LinkedHashMap<String, Object>();
            row.put("shapeKind", v.shapeKind());
            if (v.formGuid() != null) {
                row.put("formGuid", v.formGuid());
            }
            if (!v.coordinates().isEmpty()) {
                final var coords =
                        new ArrayList<Map<String, Object>>(v.coordinates().size());
                for (final ArtMeshAuthoringSnapshot.Coordinate c : v.coordinates()) {
                    coords.add(Map.of("parameterGuid", c.parameterGuid(), "value", c.value()));
                }
                row.put("coordinates", Collections.unmodifiableList(coords));
            }
            if (v.morphParameterGuid() != null) {
                row.put("morphParameterGuid", v.morphParameterGuid());
            }
            if (v.morphKeyValue() != null) {
                row.put("morphKeyValue", v.morphKeyValue());
            }
            row.put("triangleIndex", v.triangleIndex());
            row.put("signedArea", v.signedArea());
            row.put("reason", v.reason());
            violationRows.add(Collections.unmodifiableMap(row));
        }
        final var out = new LinkedHashMap<String, Object>();
        out.put("valid", report.valid());
        out.put("checkedShapes", report.checkedShapes());
        out.put("violationCount", report.violations().size());
        out.put("violations", Collections.unmodifiableList(violationRows));
        return Collections.unmodifiableMap(out);
    }

    private static List<Map<String, Object>> serializeGlueMigrations(
            final List<RigPreservingTransferEngine.GlueTransfer> updates) {
        final var rows = new ArrayList<Map<String, Object>>(updates.size());
        for (final RigPreservingTransferEngine.GlueTransfer g : updates) {
            rows.add(Map.of(
                    "glueId", g.glueId().value(),
                    "bindingCount", g.nextBindings().size(),
                    "remappedCount", g.remappedCount(),
                    "interpolatedCount", g.interpolatedCount(),
                    "droppedCount", g.droppedCount(),
                    "lostSeamVertices", g.lostSeamVertices()));
        }
        return Collections.unmodifiableList(rows);
    }

    private static Map<String, Object> serializeProvenanceSummary(final List<VertexProvenance> provenance) {
        int original = 0;
        int edgeLerp = 0;
        int barycentric = 0;
        int mergedCluster = 0;
        for (final VertexProvenance entry : provenance) {
            if (entry instanceof VertexProvenance.Original) {
                original++;
            } else if (entry instanceof VertexProvenance.EdgeLerp) {
                edgeLerp++;
            } else if (entry instanceof VertexProvenance.Barycentric) {
                barycentric++;
            } else if (entry instanceof VertexProvenance.MergedCluster) {
                mergedCluster++;
            }
        }
        return Map.of(
                "original", original,
                "edgeLerp", edgeLerp,
                "barycentric", barycentric,
                "mergedCluster", mergedCluster);
    }

    private static LocalMeshTopologyKernel.Result executeTopologyKernel(
            final String operation, final ArtMeshGeometry source, final Map<String, Object> args) {
        final List<Point2> pos = source.positions();
        final List<Point2> uvs = source.uvs();
        final List<Integer> idx = source.triangleIndices();
        return switch (operation) {
            case "knife" -> LocalMeshTopologyKernel.knife(pos, uvs, idx, parsePolyline(args.get("polyline")));
            case "subdivide" ->
                LocalMeshTopologyKernel.subdivide(
                        pos,
                        uvs,
                        idx,
                        parseEdgePairs(args.get("edges")),
                        parseIntSet(args.get("triangles"), "triangles"));
            case "merge" ->
                LocalMeshTopologyKernel.merge(
                        pos,
                        uvs,
                        idx,
                        parseIntList(args.get("vertices"), "vertices"),
                        parseOptionalPoint(args.get("targetPosition"), "targetPosition"),
                        args.containsKey("targetVertexId") && args.get("targetVertexId") != null
                                ? requireInt(args.get("targetVertexId"), "targetVertexId")
                                : null);
            case "connect" ->
                LocalMeshTopologyKernel.connect(
                        pos,
                        uvs,
                        idx,
                        requireInt(args.get("startVertexId"), "startVertexId"),
                        requireInt(args.get("endVertexId"), "endVertexId"));
            case "delete_with_fill" ->
                LocalMeshTopologyKernel.deleteWithFill(
                        pos,
                        uvs,
                        idx,
                        parseIntSet(args.get("vertices"), "vertices"),
                        parseIntSet(args.get("triangles"), "triangles"),
                        parseDeleteFillMode(args.get("fillMode")));
            case "local_retriangulate" ->
                LocalMeshTopologyKernel.localRetriangulate(
                        pos,
                        uvs,
                        idx,
                        parseIntSet(args.get("triangles"), "triangles"),
                        parseIntSet(args.get("vertices"), "vertices"),
                        parseEdgePairs(args.get("edges")));
            default -> throw new IllegalArgumentException("Unsupported topology operation: " + operation);
        };
    }

    private static ArtMeshGeometry readRestGeometry(final Drawable drawable) {
        try {
            return drawable.authoringSnapshot().sourceGeometry();
        } catch (UnsupportedOperationException fallback) {
            return drawable.geometry();
        }
    }

    private static boolean isLockedSafe(final Supplier<Boolean> check) {
        try {
            return Boolean.TRUE.equals(check.get());
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static Map<String, Object> computeStateToken(
            final McpStoredAuthoringDomain.Context ctx, final String artMeshId, final ArtMeshGeometry geom) {
        final var token = new LinkedHashMap<String, Object>(ctx.binding());
        token.put("artMeshId", artMeshId);
        token.put("geometryHash", geometryDigest(geom));
        return Collections.unmodifiableMap(token);
    }

    private static String geometryDigest(final ArtMeshGeometry geom) {
        final var payload = new LinkedHashMap<String, Object>();
        final var pts = new ArrayList<List<Float>>(geom.positions().size());
        for (final Point2 p : geom.positions()) {
            pts.add(List.of(p.x(), p.y()));
        }
        final var uvs = new ArrayList<List<Float>>(geom.uvs().size());
        for (final Point2 u : geom.uvs()) {
            uvs.add(List.of(u.x(), u.y()));
        }
        payload.put("positions", pts);
        payload.put("uvs", uvs);
        payload.put("indices", geom.triangleIndices());
        return McpDigests.canonicalJsonSha256Hex(payload);
    }

    private static boolean stateTokensEqual(final Map<?, ?> expected, final Map<String, Object> current) {
        if (expected.size() != current.size()) {
            return false;
        }
        for (final Map.Entry<String, Object> entry : current.entrySet()) {
            final Object expVal = expected.get(entry.getKey());
            final Object curVal = entry.getValue();
            if (expVal instanceof Number en && curVal instanceof Number cn) {
                if (en.longValue() != cn.longValue()) {
                    return false;
                }
            } else if (!Objects.equals(expVal, curVal)) {
                return false;
            }
        }
        return true;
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
                final List<Point2> projectedUvs = McpArtMeshGeometryDomain.projectUvsFromExisting(existing, addedPts);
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

    private static Map<String, Object> targetEditResponse(
            final String artMeshId, final String operation, final ArtMeshGeometry geom) {
        final var out = new LinkedHashMap<String, Object>();
        out.put("ok", true);
        out.put("operation", operation);
        out.put("artMeshId", artMeshId);
        out.put("accepted", true);
        out.put("rejected", List.of());
        out.put("vertexCount", geom.positions().size());
        out.put("triangleCount", geom.triangleIndices().size() / TRIANGLE_STRIDE);
        return envelope(out);
    }

    private static void requirePointInBounds(final int id, final int size) {
        if (id < 0 || id >= size) {
            throw new IllegalArgumentException("Point id out of bounds: " + id);
        }
    }

    private static Set<Long> extractUniqueEdges(final List<Integer> indices) {
        final Set<Long> edges = new LinkedHashSet<>();
        for (int i = 0; i + TRIANGLE_STRIDE <= indices.size(); i += TRIANGLE_STRIDE) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            edges.add(edgeKey(a, b));
            edges.add(edgeKey(b, c));
            edges.add(edgeKey(c, a));
        }
        return edges;
    }

    private static long edgeKey(final int u, final int v) {
        final int lo = Math.min(u, v);
        final int hi = Math.max(u, v);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }

    private static List<int[]> edgePairsFromKeys(final Set<Long> keys) {
        final var list = new ArrayList<int[]>(keys.size());
        for (final long key : keys) {
            list.add(new int[] {(int) (key >>> 32), (int) key});
        }
        return list;
    }

    private static List<Point2> parsePolyline(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("polyline must be a list of at least 2 {x, y} points");
        }
        final var out = new ArrayList<Point2>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each polyline point must be an object with x and y");
            }
            out.add(new Point2(requireFloat(map.get("x"), "x"), requireFloat(map.get("y"), "y")));
        }
        return out;
    }

    private static Point2 parseOptionalPoint(final Object raw, final String name) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object with x and y");
        }
        return new Point2(requireFloat(map.get("x"), name + ".x"), requireFloat(map.get("y"), name + ".y"));
    }

    private static List<int[]> parseEdgePairs(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("edges must be a list of {startPointId, endPointId} objects");
        }
        final var out = new ArrayList<int[]>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each edge must be an object with startPointId and endPointId");
            }
            out.add(new int[] {
                requireInt(map.get("startPointId"), "startPointId"), requireInt(map.get("endPointId"), "endPointId")
            });
        }
        return out;
    }

    private static List<Integer> parseIntList(final Object raw, final String name) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException(name + " must be a list of integers");
        }
        final var out = new ArrayList<Integer>(list.size());
        for (final Object item : list) {
            out.add(requireInt(item, name));
        }
        return out;
    }

    private static Set<Integer> parseIntSet(final Object raw, final String name) {
        return new LinkedHashSet<>(parseIntList(raw, name));
    }

    private static boolean parseOptionalBoolean(final Object raw, final boolean fallback, final String name) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    private static RigPreservingTransferEngine.ValidationMode parseValidationMode(final Object raw) {
        if (raw == null) {
            return RigPreservingTransferEngine.ValidationMode.STRICT;
        }
        final String text = McpDomainSupport.text(raw, 32).toLowerCase(Locale.ROOT);
        return switch (text) {
            case "strict" -> RigPreservingTransferEngine.ValidationMode.STRICT;
            case "warn" -> RigPreservingTransferEngine.ValidationMode.WARN;
            default -> throw new IllegalArgumentException("Unsupported validationMode: " + text);
        };
    }

    private static RigPreservingTransferEngine.GlueMigrationPolicy parseGlueMigrationPolicy(final Object raw) {
        if (raw == null) {
            return RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE;
        }
        final String text = McpDomainSupport.text(raw, 64).toLowerCase(Locale.ROOT);
        return switch (text) {
            case "remap_and_interpolate" -> RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE;
            case "strict_reject_on_seam_loss" ->
                RigPreservingTransferEngine.GlueMigrationPolicy.STRICT_REJECT_ON_SEAM_LOSS;
            default -> throw new IllegalArgumentException("Unsupported glueMigrationPolicy: " + text);
        };
    }

    private static LocalMeshTopologyKernel.DeleteFillMode parseDeleteFillMode(final Object raw) {
        if (raw == null) {
            return LocalMeshTopologyKernel.DeleteFillMode.RETRIANGULATE_HOLE;
        }
        final String text = McpDomainSupport.text(raw, 64).toLowerCase(Locale.ROOT);
        return switch (text) {
            case "retriangulate_hole" -> LocalMeshTopologyKernel.DeleteFillMode.RETRIANGULATE_HOLE;
            case "vertex_fan" -> LocalMeshTopologyKernel.DeleteFillMode.VERTEX_FAN;
            default -> throw new IllegalArgumentException("Unsupported fillMode: " + text);
        };
    }

    private static List<MeshPointPosition> parsePointPositions(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("points must be a list of {x, y} objects");
        }
        final var out = new ArrayList<MeshPointPosition>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each point must be an object with x and y");
            }
            out.add(new MeshPointPosition(requireFloat(map.get("x"), "x"), requireFloat(map.get("y"), "y")));
        }
        return out;
    }

    private static List<MeshPointRef> parsePointRefs(final Object raw, final boolean requireCoords) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("points must be a list of point references");
        }
        final var out = new ArrayList<MeshPointRef>(list.size());
        for (final Object item : list) {
            if (item instanceof Number n && !requireCoords) {
                out.add(new MeshPointRef(requireInt(n, "id"), 0.0f, 0.0f));
                continue;
            }
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each point reference must be an object with id");
            }
            final int id = requireInt(map.get("id"), "id");
            final float x = map.containsKey("x") ? requireFloat(map.get("x"), "x") : 0.0f;
            final float y = map.containsKey("y") ? requireFloat(map.get("y"), "y") : 0.0f;
            if (requireCoords && (!map.containsKey("x") || !map.containsKey("y"))) {
                throw new IllegalArgumentException("move_points requires id, x, and y for each point");
            }
            out.add(new MeshPointRef(id, x, y));
        }
        return out;
    }

    private static List<MeshEdgeRef> parseEdgeRefs(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("edges must be a list of edge references");
        }
        final var out = new ArrayList<MeshEdgeRef>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each edge must be an object with startPointId and endPointId");
            }
            final int start = requireInt(map.get("startPointId"), "startPointId");
            final int end = requireInt(map.get("endPointId"), "endPointId");
            final MeshEdgeKind kind = map.get("kind") instanceof String s && !s.isBlank()
                    ? MeshEdgeKind.valueOf(s.trim().toUpperCase(Locale.ROOT))
                    : MeshEdgeKind.INNER;
            out.add(new MeshEdgeRef(start, end, kind));
        }
        return out;
    }

    private static int requireNonNegativeInt(final Object raw, final String name) {
        final int value = requireInt(raw, name);
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative");
        }
        return value;
    }

    private static int requireBoundedInt(final Object raw, final String name, final int min, final int max) {
        final int value = requireInt(raw, name);
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    private static float requireFloat(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpDomainSupport.Stale) return "STALE_STATE";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof SecurityException) return "PERMISSION_DENIED";
        return "INTERNAL_ERROR";
    }

    private static Map<String, Object> stateTokenSchema() {
        final var p = new LinkedHashMap<String, Object>();
        for (final String k : List.of("documentId", "modelId", "historyDocumentBinding", "historyManagerBinding")) {
            p.put(k, Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        }
        for (final String k : List.of("historyGeneration", "historyRevision")) {
            p.put(k, Map.of("type", "integer", "minimum", 0));
        }
        p.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        p.put("geometryHash", Map.of("type", "string", "minLength", 1, "maxLength", 128));
        return Map.of(
                "type",
                "object",
                "properties",
                Collections.unmodifiableMap(p),
                "required",
                List.of("artMeshId", "geometryHash"),
                "additionalProperties",
                false);
    }

    private static Map<String, Object> convexityReportSchema() {
        final var violationProps = new LinkedHashMap<String, Object>();
        violationProps.put("shapeKind", Map.of("type", "string", "minLength", 1, "maxLength", 64));
        violationProps.put("formGuid", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        violationProps.put("morphParameterGuid", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        violationProps.put("morphKeyValue", Map.of("type", "number"));
        violationProps.put("triangleIndex", Map.of("type", "integer", "minimum", 0));
        violationProps.put("signedArea", Map.of("type", "number"));
        violationProps.put("reason", Map.of("type", "string", "minLength", 1, "maxLength", 256));
        final var violationItem = Map.of(
                "type",
                "object",
                "properties",
                Collections.unmodifiableMap(violationProps),
                "required",
                List.of("shapeKind", "triangleIndex", "signedArea", "reason"),
                "additionalProperties",
                false);
        return object(Map.of(
                "valid", Map.of("type", "boolean"),
                "checkedShapes", Map.of("type", "integer", "minimum", 0),
                "violationCount", Map.of("type", "integer", "minimum", 0),
                "violations", Map.of("type", "array", "items", violationItem)));
    }

    private static Map<String, Object> glueMigrationItemSchema() {
        return object(Map.of(
                "glueId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "bindingCount", Map.of("type", "integer", "minimum", 0),
                "remappedCount", Map.of("type", "integer", "minimum", 0),
                "interpolatedCount", Map.of("type", "integer", "minimum", 0),
                "droppedCount", Map.of("type", "integer", "minimum", 0),
                "lostSeamVertices", Map.of("type", "integer", "minimum", 0)));
    }

    private static Map<String, Object> snapshotDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("section", Map.of("enum", SNAPSHOT_SECTIONS));
        props.put("offset", Map.of("type", "integer", "minimum", 0));
        props.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_LIMIT));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var pointItem = object(Map.of(
                "id", Map.of("type", "integer"),
                "x", Map.of("type", "number"),
                "y", Map.of("type", "number")));
        final var edgeItem = object(Map.of(
                "startPointId", Map.of("type", "integer"),
                "endPointId", Map.of("type", "integer"),
                "kind", Map.of("type", "string", "minLength", 1, "maxLength", 32)));
        final var vertexPageItem = object(Map.of(
                "id", Map.of("type", "integer", "minimum", 0),
                "x", Map.of("type", "number"),
                "y", Map.of("type", "number"),
                "u", Map.of("type", "number"),
                "v", Map.of("type", "number")));
        final var trianglePageItem = object(Map.of(
                "index", Map.of("type", "integer", "minimum", 0),
                "a", Map.of("type", "integer", "minimum", 0),
                "b", Map.of("type", "integer", "minimum", 0),
                "c", Map.of("type", "integer", "minimum", 0)));
        final var outlinePageItem = object(Map.of(
                "startPointId", Map.of("type", "integer", "minimum", 0),
                "endPointId", Map.of("type", "integer", "minimum", 0)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("available", Map.of("type", "boolean"));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("points", Map.of("type", "array", "items", pointItem));
        okFields.put("edges", Map.of("type", "array", "items", edgeItem));
        okFields.put("state", stateTokenSchema());

        final var pagedFields = new LinkedHashMap<String, Object>();
        pagedFields.put("ok", Map.of("const", true));
        pagedFields.put("available", Map.of("type", "boolean"));
        pagedFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        pagedFields.put("section", Map.of("enum", SNAPSHOT_SECTIONS));
        pagedFields.put(
                "items",
                Map.of(
                        "type",
                        "array",
                        "items",
                        Map.of("oneOf", List.of(vertexPageItem, trianglePageItem, outlinePageItem))));
        pagedFields.put("offset", Map.of("type", "integer", "minimum", 0));
        pagedFields.put("limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_PAGE_LIMIT));
        pagedFields.put("totalCount", Map.of("type", "integer", "minimum", 0));
        pagedFields.put("nextOffset", Map.of("type", List.of("integer", "null")));
        pagedFields.put("state", stateTokenSchema());

        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of("ok", "available", "points", "edges"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                pagedFields,
                                "required",
                                List.of(
                                        "ok",
                                        "available",
                                        "artMeshId",
                                        "section",
                                        "items",
                                        "offset",
                                        "limit",
                                        "totalCount",
                                        "nextOffset",
                                        "state"),
                                "additionalProperties",
                                false),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                EDIT_SNAPSHOT,
                "title",
                "Read ArtMesh or active mesh-edit topology snapshot",
                "description",
                "Returns point/edge topology or paginated vertices/triangles/outline sections with an optimistic concurrency state token for an explicit artMeshId, or reads the active MeshEditService session when artMeshId is omitted.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> editDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("operation", Map.of("enum", OPERATIONS));
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("points", Map.of("type", "array"));
        props.put("edges", Map.of("type", "array"));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("operation"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", OPERATIONS));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("accepted", Map.of("type", "boolean"));
        okFields.put("rejected", Map.of("type", "array", "items", Map.of("type", "string", "maxLength", 256)));
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("rejected", Map.of("type", "array", "items", Map.of("type", "string", "maxLength", 256)));
        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of("ok", "operation", "accepted", "rejected"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                errFields,
                                "required",
                                List.of("ok", "error"),
                                "additionalProperties",
                                false)));
        return Map.of(
                "name",
                EDIT_POINTS_EDGES,
                "title",
                "Apply point and edge mesh edits",
                "description",
                "Applies add_points, move_points, delete_points, add_edges, or delete_edges to an explicit artMeshId (stateless, undoable) or to the active MeshEditService session when artMeshId is omitted.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }

    private static Map<String, Object> topologyEditDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("operation", Map.of("enum", TOPOLOGY_OPERATIONS));
        props.put("expectedState", stateTokenSchema());
        props.put("dryRun", Map.of("type", "boolean"));
        props.put("validationMode", Map.of("enum", VALIDATION_MODES));
        props.put("glueMigrationPolicy", Map.of("enum", GLUE_MIGRATION_POLICIES));
        props.put("polyline", Map.of("type", "array"));
        props.put("edges", Map.of("type", "array"));
        props.put("triangles", Map.of("type", "array", "items", Map.of("type", "integer", "minimum", 0)));
        props.put("vertices", Map.of("type", "array", "items", Map.of("type", "integer", "minimum", 0)));
        props.put("targetPosition", object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number"))));
        props.put("targetVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("startVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("endVertexId", Map.of("type", "integer", "minimum", 0));
        props.put("fillMode", Map.of("enum", DELETE_FILL_MODES));

        final var input = Map.of(
                "type",
                "object",
                "properties",
                props,
                "required",
                List.of("artMeshId", "operation"),
                "additionalProperties",
                false);

        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("operation", Map.of("enum", TOPOLOGY_OPERATIONS));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("dryRun", Map.of("type", "boolean"));
        okFields.put("applied", Map.of("type", "boolean"));
        okFields.put("state", stateTokenSchema());
        okFields.put("vertexCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("triangleCount", Map.of("type", "integer", "minimum", 0));
        okFields.put("addedVertices", Map.of("type", "integer", "minimum", 0));
        okFields.put("removedVertices", Map.of("type", "integer", "minimum", 0));
        okFields.put("addedTriangles", Map.of("type", "integer", "minimum", 0));
        okFields.put("removedTriangles", Map.of("type", "integer", "minimum", 0));
        okFields.put(
                "provenanceSummary",
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of(
                                "original",
                                Map.of("type", "integer", "minimum", 0),
                                "edgeLerp",
                                Map.of("type", "integer", "minimum", 0),
                                "barycentric",
                                Map.of("type", "integer", "minimum", 0),
                                "mergedCluster",
                                Map.of("type", "integer", "minimum", 0)),
                        "required",
                        List.of("original", "edgeLerp", "barycentric", "mergedCluster"),
                        "additionalProperties",
                        false));
        okFields.put("ordinaryKeyformsUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("morphKeyformsUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("gluesUpdated", Map.of("type", "integer", "minimum", 0));
        okFields.put("convexity", convexityReportSchema());
        okFields.put("glueMigrations", Map.of("type", "array", "items", glueMigrationItemSchema()));
        okFields.put("warnings", Map.of("type", "array", "items", Map.of("type", "string")));
        okFields.put("transactionOutcome", Map.of("type", "string", "minLength", 1, "maxLength", 64));

        final var errFields = new LinkedHashMap<String, Object>();
        errFields.put("ok", Map.of("const", false));
        errFields.put("error", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH));
        errFields.put("message", Map.of("type", "string", "maxLength", 2048));
        errFields.put("convexity", convexityReportSchema());
        errFields.put("warnings", Map.of("type", "array", "items", Map.of("type", "string")));

        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of(
                                        "ok",
                                        "operation",
                                        "artMeshId",
                                        "dryRun",
                                        "applied",
                                        "state",
                                        "vertexCount",
                                        "triangleCount",
                                        "convexity",
                                        "transactionOutcome"),
                                "additionalProperties",
                                false),
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                errFields,
                                "required",
                                List.of("ok", "error", "message"),
                                "additionalProperties",
                                false)));

        return Map.of(
                "name",
                TOPOLOGY_EDIT,
                "title",
                "Apply rig-preserving local mesh topology edit",
                "description",
                "Applies knife, subdivide, merge, connect, delete_with_fill, or local_retriangulate to an ArtMesh while validating triangle convexity across rest pose, ordinary keyforms, and morph keyforms, migrating Glue vertex bindings, and committing atomically in one Undo transaction (or previewing via executeDryRun when dryRun is true).",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        false,
                        "openWorldHint",
                        false));
    }
}
