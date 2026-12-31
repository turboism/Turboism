package dev.turboism.adapter.cubism.mesh;

import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Per-context mesh index scoped to a single dispatch frame on the host thread. Each
 * index is materialized lazily on first use so a dispatch only pays for the views it
 * actually consults; every view preserves the enumeration order and first-match rules
 * of the repeated reflective scans it replaces.
 */
final class MeshFrameIndex {

    private final Object mesh;
    private List<?> points;
    private Set<Object> pointIdentity;
    private Map<Integer, Object> pointsById;
    private float[] pointCoordinates;
    private boolean coordinatesChecked;
    private boolean coordinatesReadable;
    private MeshMirrorVertexResolver.SpatialIndex spatialIndex;
    private List<Object> edgeList;
    private Set<Object> edgeIdentity;
    private Map<Long, Object> edgesByKey;
    private Set<Long> duplicatedEdgeKeys;
    private Map<Long, List<Object>> duplicateEdgeBuckets;
    private Object edgeExclusion;

    MeshFrameIndex(final Object mesh) {
        this.mesh = mesh;
    }

    /** Excludes one edge object (the dispatch's source) from edge-key indexing. */
    MeshFrameIndex excludingEdge(final Object excluded) {
        this.edgeExclusion = excluded;
        return this;
    }

    List<?> points() throws ReflectiveOperationException {
        if (points == null) {
            points = NativeMeshMirrorBridge.points(mesh);
        }
        return points;
    }

    Set<Object> pointIdentity() throws ReflectiveOperationException {
        if (pointIdentity == null) {
            pointIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
            pointIdentity.addAll(points());
        }
        return pointIdentity;
    }

    /** First point in enumeration order for each id, matching the linear scan rule. */
    Map<Integer, Object> pointsById() throws ReflectiveOperationException {
        if (pointsById == null) {
            final Map<Integer, Object> byId = new HashMap<>();
            for (Object candidate : points()) {
                byId.putIfAbsent(NativeMeshMirrorBridge.pointId(candidate), candidate);
            }
            pointsById = byId;
        }
        return pointsById;
    }

    /**
     * Lazily extracts all candidate point coordinates once per frame into a packed {@code float[]}
     * using cached {@link java.lang.invoke.MethodHandle} accessors. Returns {@code false} only when
     * a host vector type does not expose {@code getX}/{@code getY}, signaling callers to fall back.
     */
    boolean supportsSpatialIndex() throws ReflectiveOperationException {
        return ensurePointCoordinates();
    }

    /**
     * Queries the per-frame spatial hash index for the first-in-enumeration-order point strictly
     * within {@code tolerance} of {@code (targetX, targetY)}, or {@code null} when none matches.
     */
    Object nearestPoint(final float targetX, final float targetY, final float tolerance)
            throws ReflectiveOperationException {
        if (!ensurePointCoordinates()) return null;
        if (points.isEmpty() || Float.isNaN(tolerance) || tolerance <= 0.0f) return null;
        if (!Float.isFinite(targetX) || !Float.isFinite(targetY)) return null;
        if (spatialIndex == null || Float.compare(spatialIndex.tolerance(), tolerance) != 0) {
            spatialIndex = MeshMirrorVertexResolver.spatialIndex(pointCoordinates, points.size(), tolerance);
        }
        final int match = spatialIndex.nearestIndex(targetX, targetY);
        return match >= 0 ? points.get(match) : null;
    }

    private boolean ensurePointCoordinates() throws ReflectiveOperationException {
        if (coordinatesChecked) return coordinatesReadable;
        final List<?> livePoints = points();
        final int count = livePoints.size();
        final float[] xy = new float[count * 2];
        for (int i = 0; i < count; i++) {
            final Object pos = NativeMeshMirrorReflectionOps.pointPos(livePoints.get(i));
            if (pos == null) {
                xy[i * 2] = Float.NaN;
                xy[i * 2 + 1] = Float.NaN;
                continue;
            }
            if (!NativeMeshMirrorReflectionOps.hasVectorCoordinates(pos.getClass())) {
                coordinatesChecked = true;
                coordinatesReadable = false;
                pointCoordinates = null;
                return false;
            }
            xy[i * 2] = NativeMeshMirrorReflectionOps.vectorX(pos);
            xy[i * 2 + 1] = NativeMeshMirrorReflectionOps.vectorY(pos);
        }
        pointCoordinates = xy;
        coordinatesChecked = true;
        coordinatesReadable = true;
        return true;
    }

    List<Object> edgeList() throws ReflectiveOperationException {
        if (edgeList == null) {
            final List<Object> collected = new ArrayList<>();
            for (Object edge : NativeMeshMirrorBridge.edges(mesh)) {
                collected.add(edge);
            }
            edgeList = collected;
        }
        return edgeList;
    }

    Set<Object> edgeIdentity() throws ReflectiveOperationException {
        if (edgeIdentity == null) {
            edgeIdentity = Collections.newSetFromMap(new IdentityHashMap<>());
            edgeIdentity.addAll(edgeList());
        }
        return edgeIdentity;
    }

    /**
     * First live edge per unordered endpoint pair. Keys that occur on more than one
     * edge are reported through {@link #duplicatedEdgeKeys()} so callers keep the
     * same ambiguity behaviour as a full scan.
     */
    Map<Long, Object> edgesByKey() throws ReflectiveOperationException {
        buildEdgeIndex();
        return edgesByKey;
    }

    Set<Long> duplicatedEdgeKeys() throws ReflectiveOperationException {
        buildEdgeIndex();
        return duplicatedEdgeKeys;
    }

    /**
     * Finds the first live edge equal to {@code rebuilt} for the given endpoint pair in O(1)
     * amortized time, checking all edges sharing the endpoint key when multiple edge types exist.
     */
    Object findMatchingEdge(final int startId, final int endId, final Object rebuilt)
            throws ReflectiveOperationException {
        if (rebuilt == null) return null;
        buildEdgeIndex();
        final long key = unorderedEdgeKey(startId, endId);
        if (key < 0) {
            for (Object candidate : edgeList()) {
                if (candidate == edgeExclusion) continue;
                if (rebuilt.equals(candidate)) return candidate;
            }
            return null;
        }
        final Object first = edgesByKey.get(key);
        if (first == null) return null;
        if (rebuilt.equals(first)) return first;
        if (duplicateEdgeBuckets != null) {
            final List<Object> bucket = duplicateEdgeBuckets.get(key);
            if (bucket != null) {
                for (int i = 1; i < bucket.size(); i++) {
                    final Object candidate = bucket.get(i);
                    if (rebuilt.equals(candidate)) return candidate;
                }
            }
        }
        return null;
    }

    private void buildEdgeIndex() throws ReflectiveOperationException {
        if (edgesByKey != null) return;
        final Map<Long, Object> byKey = new HashMap<>();
        final Set<Long> duplicated = new HashSet<>();
        Map<Long, List<Object>> duplicateBuckets = null;
        for (Object candidate : edgeList()) {
            if (candidate == edgeExclusion) continue;
            final long key = edgeKey(candidate);
            if (key < 0) continue;
            final Object existing = byKey.putIfAbsent(key, candidate);
            if (existing != null) {
                duplicated.add(key);
                if (duplicateBuckets == null) duplicateBuckets = new HashMap<>();
                List<Object> bucket = duplicateBuckets.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>(2);
                    bucket.add(existing);
                    duplicateBuckets.put(key, bucket);
                }
                bucket.add(candidate);
            }
        }
        edgesByKey = byKey;
        duplicatedEdgeKeys = duplicated;
        duplicateEdgeBuckets = duplicateBuckets;
    }

    /** The unordered endpoint-pair key of a live edge; {@code -1} when unreadable. */
    static long edgeKey(final Object candidate) throws ReflectiveOperationException {
        return NativeMeshMirrorReflectionOps.edgeKey(candidate);
    }

    static long unorderedEdgeKey(final int first, final int second) {
        final long low = Math.min(first, second) & 0xffffffffL;
        final long high = Math.max(first, second) & 0xffffffffL;
        return high << 32 | low;
    }

    /** The ordered endpoint-pair key of a reference; matches only already-normalized refs. */
    static long refEdgeKey(final MeshEdgeRef ref) {
        return (ref.endPointId() & 0xffffffffL) << 32 | (ref.startPointId() & 0xffffffffL);
    }
}
