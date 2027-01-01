package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/** Argument parsing and target resolution helpers for {@link McpArtMeshGeometryDomain}. */
public final class McpArtMeshGeometryParsers {
    private McpArtMeshGeometryParsers() {}

    static float parseFiniteFloat(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final float value = n.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
        return value;
    }

    static float parseFiniteNonZeroFloat(final Object raw, final String name) {
        final float value = parseFiniteFloat(raw, name);
        if (value == 0.0f) {
            throw new IllegalArgumentException(name + " must be non-zero");
        }
        return value;
    }

    static int parseExactInt(final Object raw, final String name) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        try {
            return new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
    }

    static List<Drawable> resolveTargets(
            final CubismModel model,
            final Map<String, Object> args,
            final boolean applyToAll,
            final boolean includeDescendants) {
        final List<Drawable> all = model.drawables().all();
        if (applyToAll) {
            return all;
        }
        final var byId = new LinkedHashMap<String, Drawable>(all.size());
        for (Drawable d : all) {
            byId.put(d.id().value(), d);
        }
        final var selected = new LinkedHashMap<String, Drawable>();
        if (args.containsKey("artMeshIds")) {
            for (String id : parseStringList(args.get("artMeshIds"), MAX_EXPLICIT_TARGETS)) {
                final Drawable d = byId.get(id);
                if (d == null) {
                    throw new NoSuchElementException("Unknown ArtMesh: " + id);
                }
                selected.put(id, d);
            }
        }
        if (args.containsKey("partIds")) {
            final List<String> rootPartIds = parseStringList(args.get("partIds"), MAX_EXPLICIT_TARGETS);
            final Set<String> targetParts = collectPartScope(model, rootPartIds, includeDescendants);
            for (Drawable d : all) {
                final String partId = d.parentPartId().map(p -> p.value()).orElse(null);
                if (partId != null && targetParts.contains(partId)) {
                    selected.put(d.id().value(), d);
                }
            }
        }
        if (selected.isEmpty() && !args.containsKey("artMeshIds") && !args.containsKey("partIds")) {
            throw new IllegalArgumentException("Specify artMeshIds, partIds, or applyToAll=true");
        }
        return List.copyOf(selected.values());
    }

    static Set<String> collectPartScope(
            final CubismModel model, final List<String> rootPartIds, final boolean includeDescendants) {
        final var childrenByParent = new HashMap<String, List<String>>();
        final var knownParts = new HashSet<String>();
        for (Part part : model.parts().all()) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parent -> childrenByParent
                            .computeIfAbsent(parent.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        final var scope = new LinkedHashSet<String>();
        final var queue = new ArrayList<String>();
        for (String id : rootPartIds) {
            if (!knownParts.contains(id)) {
                throw new NoSuchElementException("Unknown Part: " + id);
            }
            if (scope.add(id)) {
                queue.add(id);
            }
        }
        if (includeDescendants) {
            for (int i = 0; i < queue.size(); i++) {
                final String current = queue.get(i);
                for (String child : childrenByParent.getOrDefault(current, List.of())) {
                    if (scope.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        return scope;
    }

    /** Fits an affine (x, y) -> (u, v) mapping from three non-collinear source vertices. */
    static List<Point2> projectUvsFromExisting(final ArtMeshGeometry existing, final List<Point2> targetPositions) {
        final McpArtMeshTextureInspector.Affine2x3 canvasToUv = McpArtMeshTextureInspector.fitCanvasToUv(existing);
        final var result = new ArrayList<Point2>(targetPositions.size());
        for (Point2 p : targetPositions) {
            result.add(canvasToUv.map(p.x(), p.y()));
        }
        return Collections.unmodifiableList(result);
    }

    static List<Point2> parsePoints(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() < MIN_VERTICES || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("positions must contain between 3 and 4096 points");
        }
        final var points = new ArrayList<Point2>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Point must be an object with x and y");
            }
            final Object rx = map.get("x");
            final Object ry = map.get("y");
            if (!(rx instanceof Number nx) || !(ry instanceof Number ny)) {
                throw new IllegalArgumentException("Point coordinates must be finite numbers");
            }
            final float x = nx.floatValue();
            final float y = ny.floatValue();
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                throw new IllegalArgumentException("Point coordinates must be finite");
            }
            points.add(new Point2(x, y));
        }
        return points;
    }

    static List<Integer> parseIndices(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list)
                || list.isEmpty()
                || list.size() > MAX_TRIANGLES_INDICES
                || list.size() % TRIANGLE_STRIDE != 0) {
            throw new IllegalArgumentException("triangleIndices must be a non-empty multiple of 3");
        }
        final var indices = new ArrayList<Integer>(list.size());
        for (Object item : list) {
            indices.add(parseVertexIndex(item, vertexCount, "Triangle index"));
        }
        return indices;
    }

    static List<int[]> parseConstrainedEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CONSTRAINED_EDGES) {
            throw new IllegalArgumentException("constrainedEdges must be a list of [u, v] index pairs");
        }
        final var edges = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> pair) || pair.size() != EDGE_ENDPOINT_COUNT) {
                throw new IllegalArgumentException("Each constrained edge must contain exactly 2 vertex indices");
            }
            final int u = parseVertexIndex(pair.get(0), vertexCount, "Constrained edge index");
            final int v = parseVertexIndex(pair.get(1), vertexCount, "Constrained edge index");
            if (u == v) {
                throw new IllegalArgumentException("Constrained edge endpoints must be distinct");
            }
            edges.add(new int[] {u, v});
        }
        return edges;
    }

    static List<int[]> parsePolylinesAsEdges(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_POLYLINES) {
            throw new IllegalArgumentException("polylines must be a list of vertex index chains");
        }
        final var edges = new ArrayList<int[]>();
        for (Object item : list) {
            if (!(item instanceof List<?> chain)
                    || chain.size() < MIN_POLYLINE_VERTICES
                    || chain.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each polyline must contain at least 2 vertex indices");
            }
            int prev = parseVertexIndex(chain.get(0), vertexCount, "Polyline index");
            for (int i = 1; i < chain.size(); i++) {
                final int cur = parseVertexIndex(chain.get(i), vertexCount, "Polyline index");
                if (cur == prev) {
                    throw new IllegalArgumentException("Consecutive polyline indices must be distinct");
                }
                edges.add(new int[] {prev, cur});
                prev = cur;
            }
        }
        return edges;
    }

    static List<int[]> parseDomainRings(final Object raw, final int vertexCount) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_DOMAIN_RINGS) {
            throw new IllegalArgumentException("domainRings must be a list of closed vertex index loops");
        }
        final var rings = new ArrayList<int[]>(list.size());
        for (Object item : list) {
            if (!(item instanceof List<?> loop) || loop.size() < MIN_RING_VERTICES || loop.size() > MAX_VERTICES) {
                throw new IllegalArgumentException("Each domainRing must contain at least 3 vertex indices");
            }
            final int[] ring = new int[loop.size()];
            for (int i = 0; i < loop.size(); i++) {
                ring[i] = parseVertexIndex(loop.get(i), vertexCount, "Domain ring index");
            }
            for (int i = 0; i < ring.length; i++) {
                if (ring[i] == ring[(i + 1) % ring.length]) {
                    throw new IllegalArgumentException("Consecutive domainRing indices must be distinct");
                }
            }
            rings.add(ring);
        }
        return rings;
    }

    static int parseVertexIndex(final Object raw, final int vertexCount, final String label) {
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(label + " must be an integer");
        }
        final int idx;
        try {
            idx = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(label + " must be an exact integer", failure);
        }
        if (idx < 0 || idx >= vertexCount) {
            throw new IllegalArgumentException(label + " out of bounds: " + idx);
        }
        return idx;
    }

    static int parseOptionalInt(
            final Object raw, final int defaultValue, final int min, final int max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        final int value;
        try {
            value = new java.math.BigDecimal(n.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(name + " must be an exact integer", failure);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    static boolean parseOptionalBoolean(final Object raw, final boolean defaultValue, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Boolean b)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return b;
    }

    static double parseOptionalDouble(
            final Object raw, final double defaultValue, final double min, final double max, final String name) {
        if (raw == null) {
            return defaultValue;
        }
        if (!(raw instanceof Number n)) {
            throw new IllegalArgumentException(name + " must be a finite number");
        }
        final double value = n.doubleValue();
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return value;
    }

    static Map<String, Object> imageEnvelope(final Map<String, Object> output, final String pngBase64) {
        return multiImageEnvelope(output, pngBase64 == null ? List.of() : List.of(pngBase64));
    }

    static Map<String, Object> multiImageEnvelope(final Map<String, Object> output, final List<String> pngBase64List) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final var content = new ArrayList<Map<String, Object>>(1 + pngBase64List.size());
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        for (final String png : pngBase64List) {
            if (png != null) {
                content.add(Map.of("type", "image", "mimeType", "image/png", "data", png));
            }
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    static List<String> parseStringList(final Object raw, final int maxItems) {
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > maxItems) {
            throw new IllegalArgumentException("Expected non-empty string list");
        }
        final var result = new ArrayList<String>(list.size());
        for (Object item : list) {
            result.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return result;
    }

    static String errorCode(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) return "NO_ACTIVE_MODEL";
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) return "PERMISSION_DENIED";
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) return "UNAVAILABLE";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        return "WRITE_FAILED";
    }
}
