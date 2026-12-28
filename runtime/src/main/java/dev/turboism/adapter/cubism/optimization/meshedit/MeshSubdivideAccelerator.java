package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Accelerates Cubism Mesh Editor subdivision ("Divide into 4" / N-way triangle subdivision) using
 * primitive buffers and an exact 3x3 spatial-grid deduplicator.
 *
 * <p>Replaces the host's O(N^2) linear vertex scan, per-vertex {@code GVector2} arithmetic
 * allocations, and boxed collection conversions while preserving bit-exact coordinates, insertion
 * order, and epsilon-matching semantics.</p>
 */
public final class MeshSubdivideAccelerator {

    private static final int TRIANGLE_STRIDE = 3;
    private static final int VERTEX_STRIDE = 2;
    private static final int DEFAULT_INDICES_MASK = 3;
    private static final int EMPTY_SLOT = -1;
    private static final int MIN_TABLE_CAPACITY = 16;
    private static final int MAX_TABLE_CAPACITY = 1 << 29;
    private static final int NEIGHBOR_OFFSET_MIN = -1;
    private static final int NEIGHBOR_OFFSET_MAX = 1;
    private static final float MAX_SAFE_COORDINATE = 1.0e8f;
    private static final int MAX_POSITIVE_FLOAT_BITS = 0x7F7FFFFF;
    private static final int MIN_POSITIVE_FLOAT_BITS = 0;

    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String COORD_TYPE_CLASS = "com.live2d.doc.CoordType";
    private static final String COORD_TYPE_COMPANION_FIELD = "Companion";
    private static final String COORD_TYPE_MODEL_METHOD = OptimizationMeshHostNames.COORD_TYPE_MODEL_METHOD;
    private static final String GET_GL_POSITIONS = "getGlPositions";
    private static final String GET_GL_INDICES_DEFAULT = "getGlIndices$default";
    private static final String REMOVE_ALL_POINTS = "removeAllPoints";
    private static final String REMOVE_ALL_EDGES = "removeAllEdges";
    private static final String INIT_BY_INDICES = "initByIndices";
    private static final String SET_POSITION_UPDATED = "setPositionUpdated";
    private static final String SET_EDGE_UPDATED = "setEdgeUpdated";

    private static final ReflectCaches.PerClassCache<HostBindings> BINDINGS = ReflectCaches.perClass(meshClass -> {
        return resolveBindings(meshClass);
    });

    private MeshSubdivideAccelerator() {}

    /**
     * Subdivides every triangle of {@code editableMesh} into {@code divisions * divisions}
     * sub-triangles and writes the deduplicated mesh back into {@code editableMesh}.
     *
     * @param editableMesh host {@code GEditableMesh2} instance
     * @param divisions subdivision count per triangle edge (2 for 4-way subdivision)
     * @return {@code true} when acceleration succeeded, or {@code false} to fall back to host code
     */
    public static boolean trySubdivide(final Object editableMesh, final int divisions) {
        if (editableMesh == null || divisions <= 0) {
            return false;
        }
        final HostBindings bindings = BINDINGS.get(editableMesh.getClass());
        if (bindings == null) {
            return false;
        }
        try {
            final float[] positions = (float[]) bindings.getGlPositions.invoke(editableMesh);
            final int[] indices =
                    (int[]) bindings.getGlIndicesDefault.invoke(editableMesh, null, false, DEFAULT_INDICES_MASK, null);
            if (positions == null || indices == null) {
                return false;
            }
            final SubdividedMesh result = subdivide(positions, indices, divisions, bindings.epsilon);
            if (result == null) {
                return false;
            }
            bindings.removeAllPoints.invoke(editableMesh);
            bindings.removeAllEdges.invoke(editableMesh);
            bindings.initByIndices.invoke(editableMesh, result.positions, result.indices, bindings.coordType);
            bindings.setPositionUpdated.invoke(editableMesh);
            bindings.setEdgeUpdated.invoke(editableMesh);
            EditableMeshTopologyOptimizer.invalidateMesh(editableMesh);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Computes exact subdivided vertex positions and deduplicated triangle indices.
     *
     * <p>Exposed package-privately for differential parity tests and benchmarks.</p>
     *
     * @param positions flat {@code [x0, y0, ...]} source vertex positions
     * @param indices flat {@code [i0, i1, i2, ...]} source triangle indices
     * @param divisions subdivision count per edge
     * @param epsilon L1 merge tolerance matching {@code GVector2.equals}
     * @return subdivided mesh buffers, or {@code null} when inputs require host fallback
     */
    static SubdividedMesh subdivide(
            final float[] positions, final int[] indices, final int divisions, final float epsilon) {
        if (positions == null || indices == null || divisions <= 0 || !(epsilon > 0.0f) || Float.isInfinite(epsilon)) {
            return null;
        }
        final int triCount = indices.length / TRIANGLE_STRIDE;
        if (triCount == 0) {
            return new SubdividedMesh(new float[0], new int[0]);
        }
        final int pointsPerTri = ((divisions + 1) * (divisions + 2)) / 2;
        final long rawVertexCountLong = (long) triCount * pointsPerTri;
        final long outIndexCountLong = (long) triCount * divisions * divisions * TRIANGLE_STRIDE;
        if (rawVertexCountLong > Integer.MAX_VALUE / VERTEX_STRIDE || outIndexCountLong > Integer.MAX_VALUE) {
            return null;
        }
        final int rawVertexCount = (int) rawVertexCountLong;
        final int outIndexCount = (int) outIndexCountLong;
        final int vertexCount = positions.length / VERTEX_STRIDE;

        final float[] weights = new float[divisions + 1];
        final float invDiv = (float) divisions;
        for (int s = 0; s <= divisions; s++) {
            weights[s] = (float) s / invDiv;
        }

        // Precompute local triangle index template once so each triangle only adds its vertex map.
        final int localIndicesPerTri = divisions * divisions * TRIANGLE_STRIDE;
        final int[] localTriPattern = buildLocalTrianglePattern(divisions, localIndicesPerTri);

        final double invCell = 1.0d / (double) epsilon;
        final SpatialVertexIndex spatialIndex = new SpatialVertexIndex(rawVertexCount, epsilon, invCell);
        final int[] localToUnique = new int[pointsPerTri];
        final int[] outIndices = new int[outIndexCount];
        int outCursor = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                return null;
            }
            final float x0 = positions[i0 * VERTEX_STRIDE];
            final float y0 = positions[i0 * VERTEX_STRIDE + 1];
            final float x1 = positions[i1 * VERTEX_STRIDE];
            final float y1 = positions[i1 * VERTEX_STRIDE + 1];
            final float x2 = positions[i2 * VERTEX_STRIDE];
            final float y2 = positions[i2 * VERTEX_STRIDE + 1];

            int localIdx = 0;
            for (int i = 0; i <= divisions; i++) {
                final float u = weights[i];
                final float x0u = x0 * u;
                final float y0u = y0 * u;
                final int maxJ = divisions - i;
                for (int j = 0; j <= maxJ; j++) {
                    final float v = weights[j];
                    final float w = weights[maxJ - j];
                    // Match host GVector2.times/plus left-to-right float rounding order exactly.
                    final float px = (x0u + (x1 * v)) + (x2 * w);
                    final float py = (y0u + (y1 * v)) + (y2 * w);
                    if (!isGridSafe(px) || !isGridSafe(py)) {
                        return null;
                    }
                    localToUnique[localIdx++] = spatialIndex.intern(px, py);
                }
            }

            for (int k = 0; k < localIndicesPerTri; k++) {
                outIndices[outCursor++] = localToUnique[localTriPattern[k]];
            }
        }

        return new SubdividedMesh(spatialIndex.copyUniquePositions(), outIndices);
    }

    private static int[] buildLocalTrianglePattern(final int divisions, final int count) {
        final int[] pattern = new int[count];
        int cursor = 0;
        for (int i = 0; i < divisions; i++) {
            final int maxJ = divisions - i - 1;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j);
                final int p1 = p0 + 1;
                final int p2 = triangleVertexIndex(divisions, i + 1, j);
                pattern[cursor++] = p0;
                pattern[cursor++] = p1;
                pattern[cursor++] = p2;
            }
        }
        for (int i = 0; i <= divisions - 2; i++) {
            final int maxJ = divisions - i - 2;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j + 1);
                final int p1 = triangleVertexIndex(divisions, i + 1, j + 1);
                final int p2 = p1 - 1;
                pattern[cursor++] = p0;
                pattern[cursor++] = p1;
                pattern[cursor++] = p2;
            }
        }
        return pattern;
    }

    static int triangleVertexIndex(final int divisions, final int row, final int col) {
        return row * (divisions + 1) - ((row * (row - 1)) / 2) + col;
    }

    private static boolean isGridSafe(final float value) {
        return Float.isFinite(value) && Math.abs(value) <= MAX_SAFE_COORDINATE;
    }

    private static HostBindings resolveBindings(final Class<?> meshClass) {
        try {
            final ClassLoader loader = meshClass.getClassLoader();
            final Class<?> coordTypeClass = HostClassCache.load(loader, COORD_TYPE_CLASS, false);
            final Object companion = HostHandleBinder.publicField(coordTypeClass, COORD_TYPE_COMPANION_FIELD)
                    .get(null);
            final Method coordMethod = HostHandleBinder.publicMethod(companion.getClass(), COORD_TYPE_MODEL_METHOD);
            final Object coordType = HostHandleBinder.invokeMethod(coordMethod, companion);
            if (coordType == null) {
                return null;
            }
            final float epsilon = probeGVector2Epsilon(loader);
            if (!(epsilon > 0.0f) || Float.isInfinite(epsilon)) {
                return null;
            }

            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle getGlPositions =
                    lookup.findVirtual(meshClass, GET_GL_POSITIONS, MethodType.methodType(float[].class));
            final MethodHandle getGlIndicesDefault = findGetGlIndicesDefault(meshClass, lookup);
            if (getGlIndicesDefault == null) {
                return null;
            }
            final MethodHandle removeAllPoints =
                    lookup.findVirtual(meshClass, REMOVE_ALL_POINTS, MethodType.methodType(void.class));
            final MethodHandle removeAllEdges =
                    lookup.findVirtual(meshClass, REMOVE_ALL_EDGES, MethodType.methodType(void.class));
            final MethodHandle initByIndices = lookup.findVirtual(
                    meshClass,
                    INIT_BY_INDICES,
                    MethodType.methodType(void.class, float[].class, int[].class, coordTypeClass));
            final MethodHandle setPositionUpdated =
                    lookup.findVirtual(meshClass, SET_POSITION_UPDATED, MethodType.methodType(void.class));
            final MethodHandle setEdgeUpdated =
                    lookup.findVirtual(meshClass, SET_EDGE_UPDATED, MethodType.methodType(void.class));

            return new HostBindings(
                    getGlPositions,
                    getGlIndicesDefault,
                    removeAllPoints,
                    removeAllEdges,
                    initByIndices,
                    setPositionUpdated,
                    setEdgeUpdated,
                    coordType,
                    epsilon);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle findGetGlIndicesDefault(final Class<?> meshClass, final MethodHandles.Lookup lookup)
            throws IllegalAccessException {
        for (final Method method : meshClass.getMethods()) {
            if (GET_GL_INDICES_DEFAULT.equals(method.getName())
                    && method.getReturnType() == int[].class
                    && method.getParameterCount() == 5) {
                return lookup.unreflect(method);
            }
        }
        return null;
    }

    /**
     * Recovers the exact L1 epsilon threshold used by host {@code GVector2.equals} without relying
     * on obfuscated utility class names.
     */
    private static float probeGVector2Epsilon(final ClassLoader loader) throws ReflectiveOperationException {
        final Class<?> vecClass = HostClassCache.load(loader, GVECTOR2_CLASS, false);
        final var ctor = HostHandleBinder.publicConstructor(vecClass, float.class, float.class);
        final Object origin = HostHandleBinder.newInstance(ctor, 0.0f, 0.0f);
        if (!origin.equals(HostHandleBinder.newInstance(ctor, 0.0f, 0.0f))) {
            return -1.0f;
        }
        int low = MIN_POSITIVE_FLOAT_BITS;
        int high = MAX_POSITIVE_FLOAT_BITS;
        while (low < high) {
            final int mid = low + ((high - low) >>> 1);
            final float candidate = Float.intBitsToFloat(mid);
            if (origin.equals(HostHandleBinder.newInstance(ctor, candidate, 0.0f))) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return Float.intBitsToFloat(low);
    }

    record SubdividedMesh(float[] positions, int[] indices) {}

    private record HostBindings(
            MethodHandle getGlPositions,
            MethodHandle getGlIndicesDefault,
            MethodHandle removeAllPoints,
            MethodHandle removeAllEdges,
            MethodHandle initByIndices,
            MethodHandle setPositionUpdated,
            MethodHandle setEdgeUpdated,
            Object coordType,
            float epsilon) {}

    /**
     * Open-addressing spatial grid mapping 64-bit cell coordinates to intrusive vertex lists.
     *
     * <p>Selecting the minimum matching vertex index across the 3x3 neighborhood guarantees exact
     * equivalence to linear first-match deduplication.</p>
     */
    private static final class SpatialVertexIndex {
        private final float epsilon;
        private final double invCell;
        private final float[] uniquePos;
        private final int[] vertexNext;
        private final long[] cellKeyX;
        private final long[] cellKeyY;
        private final int[] cellHead;
        private final int mask;
        private int uniqueCount;

        SpatialVertexIndex(final int maxVertices, final float epsilon, final double invCell) {
            this.epsilon = epsilon;
            this.invCell = invCell;
            this.uniquePos = new float[maxVertices * VERTEX_STRIDE];
            this.vertexNext = new int[maxVertices];
            final int capacity = tableCapacity(maxVertices);
            this.cellKeyX = new long[capacity];
            this.cellKeyY = new long[capacity];
            this.cellHead = new int[capacity];
            Arrays.fill(this.cellHead, EMPTY_SLOT);
            this.mask = capacity - 1;
        }

        int intern(final float x, final float y) {
            final long cx = (long) Math.floor((double) x * invCell);
            final long cy = (long) Math.floor((double) y * invCell);

            int bestIndex = Integer.MAX_VALUE;
            for (int dx = NEIGHBOR_OFFSET_MIN; dx <= NEIGHBOR_OFFSET_MAX; dx++) {
                final long nx = cx + dx;
                for (int dy = NEIGHBOR_OFFSET_MIN; dy <= NEIGHBOR_OFFSET_MAX; dy++) {
                    final long ny = cy + dy;
                    int slot = hashSlot(nx, ny);
                    while (true) {
                        final int head = cellHead[slot];
                        if (head == EMPTY_SLOT) {
                            break;
                        }
                        if (cellKeyX[slot] == nx && cellKeyY[slot] == ny) {
                            for (int u = head; u != EMPTY_SLOT; u = vertexNext[u]) {
                                if (u < bestIndex) {
                                    final int posOffset = u * VERTEX_STRIDE;
                                    if (Math.abs(uniquePos[posOffset] - x) + Math.abs(uniquePos[posOffset + 1] - y)
                                            < epsilon) {
                                        bestIndex = u;
                                    }
                                }
                            }
                            break;
                        }
                        slot = (slot + 1) & mask;
                    }
                }
            }
            if (bestIndex != Integer.MAX_VALUE) {
                return bestIndex;
            }

            final int assigned = uniqueCount++;
            final int posOffset = assigned * VERTEX_STRIDE;
            uniquePos[posOffset] = x;
            uniquePos[posOffset + 1] = y;

            int slot = hashSlot(cx, cy);
            while (true) {
                final int head = cellHead[slot];
                if (head == EMPTY_SLOT) {
                    cellKeyX[slot] = cx;
                    cellKeyY[slot] = cy;
                    vertexNext[assigned] = EMPTY_SLOT;
                    cellHead[slot] = assigned;
                    return assigned;
                }
                if (cellKeyX[slot] == cx && cellKeyY[slot] == cy) {
                    vertexNext[assigned] = head;
                    cellHead[slot] = assigned;
                    return assigned;
                }
                slot = (slot + 1) & mask;
            }
        }

        float[] copyUniquePositions() {
            return Arrays.copyOf(uniquePos, uniqueCount * VERTEX_STRIDE);
        }

        private int hashSlot(final long cx, final long cy) {
            return (int) HashMix64.mixGridCoord(cx, cy) & mask;
        }

        private static int tableCapacity(final int maxVertices) {
            final long desired = Math.max(MIN_TABLE_CAPACITY, (long) maxVertices * 2L);
            if (desired >= MAX_TABLE_CAPACITY) {
                return MAX_TABLE_CAPACITY;
            }
            return Integer.highestOneBit((int) desired - 1) << 1;
        }
    }
}
