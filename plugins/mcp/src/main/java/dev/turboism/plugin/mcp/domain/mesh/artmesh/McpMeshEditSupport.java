package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshPointPosition;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.geometry.LocalMeshTopologyKernel;
import dev.turboism.sdk.geometry.RigPreservingTransferEngine;
import dev.turboism.sdk.geometry.VertexProvenance;
import java.util.ArrayList;
import java.util.Collections;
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

/** Geometry serialization, state-token, and argument parsing helpers backing {@link McpMeshEditDomain}. */
public final class McpMeshEditSupport {

    private McpMeshEditSupport() {}

    static Map<String, Object> serializeConvexityReport(final RigPreservingTransferEngine.ConvexityReport report) {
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

    static List<Map<String, Object>> serializeGlueMigrations(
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

    static Map<String, Object> serializeProvenanceSummary(final List<VertexProvenance> provenance) {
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

    static LocalMeshTopologyKernel.Result executeTopologyKernel(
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

    static ArtMeshGeometry readRestGeometry(final Drawable drawable) {
        try {
            return drawable.authoringSnapshot().sourceGeometry();
        } catch (UnsupportedOperationException fallback) {
            return drawable.geometry();
        }
    }

    static boolean isLockedSafe(final Supplier<Boolean> check) {
        try {
            return Boolean.TRUE.equals(check.get());
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    static Map<String, Object> computeStateToken(
            final McpStoredAuthoringDomain.Context ctx, final String artMeshId, final ArtMeshGeometry geom) {
        final var token = new LinkedHashMap<String, Object>(ctx.binding());
        token.put("artMeshId", artMeshId);
        token.put("geometryHash", geometryDigest(geom));
        return Collections.unmodifiableMap(token);
    }

    static String geometryDigest(final ArtMeshGeometry geom) {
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

    static boolean stateTokensEqual(final Map<?, ?> expected, final Map<String, Object> current) {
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

    static Map<String, Object> targetEditResponse(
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

    static void requirePointInBounds(final int id, final int size) {
        if (id < 0 || id >= size) {
            throw new IllegalArgumentException("Point id out of bounds: " + id);
        }
    }

    static Set<Long> extractUniqueEdges(final List<Integer> indices) {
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

    static long edgeKey(final int u, final int v) {
        final int lo = Math.min(u, v);
        final int hi = Math.max(u, v);
        return (((long) lo) << 32) | (hi & 0xffffffffL);
    }

    static List<int[]> edgePairsFromKeys(final Set<Long> keys) {
        final var list = new ArrayList<int[]>(keys.size());
        for (final long key : keys) {
            list.add(new int[] {(int) (key >>> 32), (int) key});
        }
        return list;
    }

    static List<Point2> parsePolyline(final Object raw) {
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

    static Point2 parseOptionalPoint(final Object raw, final String name) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object with x and y");
        }
        return new Point2(requireFloat(map.get("x"), name + ".x"), requireFloat(map.get("y"), name + ".y"));
    }

    static List<int[]> parseEdgePairs(final Object raw) {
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

    static List<Integer> parseIntList(final Object raw, final String name) {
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

    static Set<Integer> parseIntSet(final Object raw, final String name) {
        return new LinkedHashSet<>(parseIntList(raw, name));
    }

    static boolean parseOptionalBoolean(final Object raw, final boolean fallback, final String name) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    static RigPreservingTransferEngine.ValidationMode parseValidationMode(final Object raw) {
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

    static RigPreservingTransferEngine.GlueMigrationPolicy parseGlueMigrationPolicy(final Object raw) {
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

    static LocalMeshTopologyKernel.DeleteFillMode parseDeleteFillMode(final Object raw) {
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

    static List<MeshPointPosition> parsePointPositions(final Object raw) {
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

    static List<MeshPointRef> parsePointRefs(final Object raw, final boolean requireCoords) {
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

    static List<MeshEdgeRef> parseEdgeRefs(final Object raw) {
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

    static int requireNonNegativeInt(final Object raw, final String name) {
        final int value = requireInt(raw, name);
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative");
        }
        return value;
    }

    static int requireBoundedInt(final Object raw, final String name, final int min, final int max) {
        final int value = requireInt(raw, name);
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    static int requireInt(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    static float requireFloat(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpDomainSupport.Stale) return "STALE_STATE";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof SecurityException) return "PERMISSION_DENIED";
        return "INTERNAL_ERROR";
    }
}
