package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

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
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.geometry.ConstrainedDelaunay;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Stateless MCP tools for reading mesh point/edge snapshots and applying point and edge edits
 * either directly against a target ArtMesh ({@code artMeshId}) or through {@link MeshEditService}.
 */
public final class McpMeshEditDomain {

    /** Cross-package constant or field for edit snapshot. */
    public static final String EDIT_SNAPSHOT = "turboism.authoring.meshes.edit_snapshot";
    /** Cross-package constant or field for edit points edges. */
    public static final String EDIT_POINTS_EDGES = "turboism.authoring.meshes.edit_points_edges";

    private static final int MAX_ID_LENGTH = 4096;
    private static final int MAX_ERROR_LENGTH = 128;
    private static final int MAX_ITEMS = 4096;
    private static final int MIN_VERTICES = 3;
    private static final int TRIANGLE_STRIDE = 3;

    private static final Set<String> SNAPSHOT_ARGS = Set.of("artMeshId");
    private static final Set<String> EDIT_ARGS = Set.of("operation", "artMeshId", "points", "edges");
    private static final List<String> OPERATIONS =
            List.of("add_points", "move_points", "delete_points", "add_edges", "delete_edges");

    private final MeshEditService meshEdit;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> context;

    /**
     * Creates a new {@code McpMeshEditDomain} instance.
     *
     * @param meshEdit the mesh edit
     * @param execution the execution
     * @param context the context
     */
    public McpMeshEditDomain(
            final MeshEditService meshEdit,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> context) {
        this.meshEdit = Objects.requireNonNull(meshEdit, "meshEdit");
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
                                                "Reads point and edge topology for a target ArtMesh or the active MeshEditService session."))),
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
                        this::editPointsEdges)));
    }

    private Map<String, Object> snapshot(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!SNAPSHOT_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            if (args.containsKey("artMeshId") && args.get("artMeshId") != null) {
                final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
                final Drawable drawable = context.get().model().drawables().find(new ArtMeshId(artMeshId));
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
                return envelope(out);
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
                    ? MeshEdgeKind.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT))
                    : MeshEdgeKind.INNER;
            out.add(new MeshEdgeRef(start, end, kind));
        }
        return out;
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
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof SecurityException) return "PERMISSION_DENIED";
        return "INTERNAL_ERROR";
    }

    private static Map<String, Object> snapshotDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("artMeshId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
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
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("available", Map.of("type", "boolean"));
        okFields.put("artMeshId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("points", Map.of("type", "array", "items", pointItem));
        okFields.put("edges", Map.of("type", "array", "items", edgeItem));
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
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                EDIT_SNAPSHOT,
                "title",
                "Read ArtMesh or active mesh-edit points and edges",
                "description",
                "Returns the current point and edge topology for an explicit artMeshId (stateless) or the active MeshEditService session when artMeshId is omitted.",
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
}
