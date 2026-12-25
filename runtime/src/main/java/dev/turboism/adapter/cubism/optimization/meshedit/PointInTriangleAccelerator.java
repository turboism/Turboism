package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Zero-allocation point-in-triangle lookup and cached uniform triangle grid matching Cubism float
 * and double containment semantics.
 */
public final class PointInTriangleAccelerator {

    /** Returned to bytecode bridges when no enclosing triangle exists under non-fallback parity. */
    public static final Object NULL_SENTINEL = new Object();

    private static final int TRI_INDICES_STRIDE = 3;
    private static final int MIN_STEP = 2;
    private static final int SENTINEL_INDEX = -1;
    private static final int MIN_TRIS_FOR_GRID = 24;
    private static final int GRID_PROMOTION_THRESHOLD = 3;
    private static final int MAX_CELLS_PER_TRIANGLE = 32;
    private static final int THREAD_CACHE_SLOTS = 4;
    private static final int FALLBACK_STATUS = -1;
    private static final int TRUE_STATUS = 1;
    private static final int FALSE_STATUS = 0;
    private static final double MIN_CELL_SPAN = 1.0e-5;
    private static final double AABB_MARGIN_RATIO = 1.0e-4;
    private static final double AABB_MIN_MARGIN = 1.0e-5;
    private static final double THIRD = 1.0 / 3.0;
    private static final double TWO = 2.0;
    private static final double DOUBLE_PRUNE_SAFETY = 0.999999;
    private static final double DOUBLE_PRUNE_EPS = 1.0e-9;
    private static final double FLOAT_PRUNE_SAFETY = 0.999;
    private static final double FLOAT_PRUNE_EPS = 1.0e-4;
    private static final double PRUNE_SUM_LIMIT_DOUBLE = Double.MAX_VALUE * 0.5;
    private static final float PRUNE_SUM_LIMIT_FLOAT = Float.MAX_VALUE * 0.5f;

    private static final String POINT_IN_TRIANGLE_D_CLASS =
            "com.live2d.cubism.doc.model.drawable.artMesh.PointInTriangleD";
    private static final String POINT_IN_TRIANGLE_CLASS =
            "com.live2d.cubism.doc.model.drawable.artMesh.PointInTriangle";

    private static final WeakIdentityMap<float[], AtomicLong> MANAGED_POSITIONS_EPOCH = new WeakIdentityMap<>();
    private static final WeakIdentityMap<int[], AtomicLong> MANAGED_INDICES_EPOCH = new WeakIdentityMap<>();
    private static final AtomicInteger FINGERPRINT_SCAN_COUNT = new AtomicInteger();

    private static final ClassValue<VectorAccess> VECTOR_ACCESS = new ClassValue<>() {
        @Override
        protected VectorAccess computeValue(final Class<?> type) {
            return VectorAccess.resolve(type);
        }
    };
    private static final ClassValue<MethodHandle> DOUBLE_RESULT_CTOR = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(final Class<?> hostClass) {
            return resolveResultCtor(
                    hostClass.getClassLoader(),
                    POINT_IN_TRIANGLE_D_CLASS,
                    MethodType.methodType(
                            void.class, int.class, double.class, int.class, double.class, int.class, double.class));
        }
    };
    private static final ClassValue<MethodHandle> FLOAT_RESULT_CTOR = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(final Class<?> hostClass) {
            return resolveResultCtor(
                    hostClass.getClassLoader(),
                    POINT_IN_TRIANGLE_CLASS,
                    MethodType.methodType(
                            void.class, int.class, float.class, int.class, float.class, int.class, float.class));
        }
    };

    private static final ThreadLocal<GridCacheEntry[]> GRID_CACHE =
            ThreadLocal.withInitial(() -> new GridCacheEntry[THREAD_CACHE_SLOTS]);
    private static final ThreadLocal<PendingGridSlot[]> PENDING_CACHE =
            ThreadLocal.withInitial(() -> new PendingGridSlot[THREAD_CACHE_SLOTS]);
    private static final ThreadLocal<double[]> DOUBLE_WEIGHTS =
            ThreadLocal.withInitial(() -> new double[TRI_INDICES_STRIDE]);
    private static final ThreadLocal<double[]> DOUBLE_TMP_WEIGHTS =
            ThreadLocal.withInitial(() -> new double[TRI_INDICES_STRIDE]);
    private static final ThreadLocal<float[]> FLOAT_WEIGHTS =
            ThreadLocal.withInitial(() -> new float[TRI_INDICES_STRIDE]);
    private static final ThreadLocal<float[]> FLOAT_TMP_WEIGHTS =
            ThreadLocal.withInitial(() -> new float[TRI_INDICES_STRIDE]);

    private PointInTriangleAccelerator() {}

    /**
     * Registers a host-managed vertex position array for event-driven epoch tracking.
     *
     * @param positions host-managed vertex position array
     */
    public static void registerManagedPositions(final float[] positions) {
        if (positions == null) {
            return;
        }
        if (MANAGED_POSITIONS_EPOCH.get(positions) == null) {
            MANAGED_POSITIONS_EPOCH.computeIfAbsent(positions, ignored -> new AtomicLong());
        }
    }

    /**
     * Registers a host-managed triangle index array for event-driven epoch tracking.
     *
     * @param indices host-managed triangle index array
     */
    public static void registerManagedIndices(final int[] indices) {
        if (indices == null) {
            return;
        }
        if (MANAGED_INDICES_EPOCH.get(indices) == null) {
            MANAGED_INDICES_EPOCH.computeIfAbsent(indices, ignored -> new AtomicLong());
        }
    }

    /**
     * Records an in-place coordinate or replacement mutation on a host-managed position array by
     * monotonically advancing its invalidation epoch.
     *
     * @param positions mutated host vertex position array
     */
    public static void onPositionsMutated(final float[] positions) {
        if (positions == null) {
            return;
        }
        final AtomicLong epoch = MANAGED_POSITIONS_EPOCH.get(positions);
        if (epoch != null) {
            epoch.incrementAndGet();
        } else {
            MANAGED_POSITIONS_EPOCH
                    .computeIfAbsent(positions, ignored -> new AtomicLong())
                    .incrementAndGet();
        }
    }

    /**
     * Records an in-place topology or replacement mutation on a host-managed index array by
     * monotonically advancing its invalidation epoch.
     *
     * @param indices mutated host triangle index array
     */
    public static void onIndicesMutated(final int[] indices) {
        if (indices == null) {
            return;
        }
        final AtomicLong epoch = MANAGED_INDICES_EPOCH.get(indices);
        if (epoch != null) {
            epoch.incrementAndGet();
        } else {
            MANAGED_INDICES_EPOCH
                    .computeIfAbsent(indices, ignored -> new AtomicLong())
                    .incrementAndGet();
        }
    }

    static void resetFingerprintScanCountForTest() {
        FINGERPRINT_SCAN_COUNT.set(0);
    }

    static int fingerprintScanCountForTest() {
        return FINGERPRINT_SCAN_COUNT.get();
    }

    static void clearCurrentThreadCacheForTest() {
        Arrays.fill(GRID_CACHE.get(), null);
        final PendingGridSlot[] pending = PENDING_CACHE.get();
        for (final PendingGridSlot slot : pending) {
            if (slot != null) {
                slot.clear();
            }
        }
    }

    /**
     * Resolves an enclosing triangle and double-precision barycentric coordinates without temporary
     * vector allocations.
     *
     * <p>Returns {@code null} when callers must run the native host bytecode (for degenerate logger
     * side effects or invalid index bounds). Returns {@link #NULL_SENTINEL} when no match exists.
     *
     * @param queryPoint query point ({@code GVector2})
     * @param positions flat vertex coordinates
     * @param indices triangle vertex index triples
     * @param step coordinate stride per vertex
     * @param skipFallback skips minimum-weight nearest triangle search when true
     * @return {@code PointInTriangleD}, {@link #NULL_SENTINEL}, or {@code null} for fallback
     */
    public static Object findDouble(
            final Object queryPoint,
            final float[] positions,
            final int[] indices,
            final int step,
            final boolean skipFallback) {
        if (queryPoint == null || positions == null || indices == null || step < MIN_STEP) {
            return null;
        }
        try {
            final MethodHandle ctor = DOUBLE_RESULT_CTOR.get(queryPoint.getClass());
            if (ctor == null) {
                return null;
            }
            final VectorAccess vec = VECTOR_ACCESS.get(queryPoint.getClass());
            final float px = (float) vec.getX.invokeExact(queryPoint);
            final float py = (float) vec.getY.invokeExact(queryPoint);
            return findDoubleCoords(px, py, positions, indices, step, skipFallback, ctor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Resolves an enclosing triangle and float-precision barycentric coordinates without temporary
     * vector allocations.
     *
     * <p>Returns {@code null} when callers must run the native host bytecode. Returns
     * {@link #NULL_SENTINEL} when no match exists.
     *
     * @param queryPoint query point ({@code GVector2})
     * @param positions flat vertex coordinates
     * @param indices triangle vertex index triples
     * @param step coordinate stride per vertex
     * @param skipFallback skips minimum-weight nearest triangle search when true
     * @return {@code PointInTriangle}, {@link #NULL_SENTINEL}, or {@code null} for fallback
     */
    public static Object findFloat(
            final Object queryPoint,
            final float[] positions,
            final int[] indices,
            final int step,
            final boolean skipFallback) {
        if (queryPoint == null || positions == null || indices == null || step < MIN_STEP) {
            return null;
        }
        try {
            final MethodHandle ctor = FLOAT_RESULT_CTOR.get(queryPoint.getClass());
            if (ctor == null) {
                return null;
            }
            final VectorAccess vec = VECTOR_ACCESS.get(queryPoint.getClass());
            final float px = (float) vec.getX.invokeExact(queryPoint);
            final float py = (float) vec.getY.invokeExact(queryPoint);
            return findFloatCoords(px, py, positions, indices, step, skipFallback, ctor);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Locates the first strictly containing triangle matching {@code MeshUtils.a} float sign rules
     * and writes its vertex indices into {@code outTriangle} when provided.
     *
     * @param positions flat vertex coordinates
     * @param indices triangle index triples
     * @param step coordinate stride per vertex
     * @param queryPoint query point ({@code GVector2})
     * @param outTriangle optional 3-element output array receiving matched vertex indices
     * @return {@code 1} when contained, {@code 0} when outside, or {@code -1} to run host fallback
     */
    public static int findStrictTriangle(
            final float[] positions,
            final int[] indices,
            final int step,
            final Object queryPoint,
            final int[] outTriangle) {
        if (positions == null || indices == null || queryPoint == null || step < MIN_STEP) {
            return FALLBACK_STATUS;
        }
        try {
            final VectorAccess vec = VECTOR_ACCESS.get(queryPoint.getClass());
            final float px = (float) vec.getX.invokeExact(queryPoint);
            final float py = (float) vec.getY.invokeExact(queryPoint);
            final int triCount = indices.length / TRI_INDICES_STRIDE;
            final int hitTri = findSinglePointTriangle(px, py, positions, indices, step, triCount, true);
            if (hitTri == Integer.MIN_VALUE) {
                return FALLBACK_STATUS;
            }
            if (hitTri < 0) {
                return FALSE_STATUS;
            }
            if (outTriangle != null) {
                final int base = hitTri * TRI_INDICES_STRIDE;
                outTriangle[0] = indices[base];
                outTriangle[1] = indices[base + 1];
                outTriangle[2] = indices[base + 2];
            }
            return TRUE_STATUS;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return FALLBACK_STATUS;
        }
    }

    /**
     * Transforms a packed coordinate array across two mesh states using a single shared grid lookup
     * per vertex.
     *
     * @param srcPositions source mesh vertices
     * @param dstPositions target mesh vertices
     * @param indices triangle indices
     * @param step coordinate stride
     * @param inputs input flat {@code x,y} array
     * @param outputs output flat {@code x,y} array
     * @return populated {@code outputs} or {@code null} when caller fallback is needed
     */
    public static float[] tryTransformBatch(
            final float[] srcPositions,
            final float[] dstPositions,
            final int[] indices,
            final int step,
            final float[] inputs,
            final float[] outputs) {
        if (srcPositions == null
                || dstPositions == null
                || indices == null
                || inputs == null
                || outputs == null
                || step < MIN_STEP
                || inputs.length != outputs.length
                || (inputs.length & 1) != 0) {
            return null;
        }
        final int pointCount = srcPositions.length / step;
        if (pointCount < TRI_INDICES_STRIDE) {
            return null;
        }
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        final TriangleGrid grid = triCount >= MIN_TRIS_FOR_GRID ? resolveGrid(srcPositions, indices, step) : null;
        if (triCount >= MIN_TRIS_FOR_GRID && grid == null) {
            return null;
        }
        final int queryCount = inputs.length >>> 1;
        final double[] weights = DOUBLE_WEIGHTS.get();
        final boolean aliased =
                outputs.length > 0 && (outputs == inputs || outputs == srcPositions || outputs == dstPositions);
        final float[] writeTarget = aliased ? new float[outputs.length] : outputs;
        for (int q = 0; q < queryCount; q++) {
            final int qOff = q << 1;
            final float px = inputs[qOff];
            final float py = inputs[qOff + 1];
            final int hit = grid != null
                    ? queryFirstTriangle(px, py, srcPositions, indices, step, grid, false)
                    : scanFirstTriangle(px, py, srcPositions, indices, step, triCount, false);
            if (hit == Integer.MIN_VALUE) {
                return null;
            }
            final int i0;
            final int i1;
            final int i2;
            if (hit >= 0) {
                final int base = hit * TRI_INDICES_STRIDE;
                i0 = indices[base];
                i1 = indices[base + 1];
                i2 = indices[base + 2];
                final int p0 = i0 * step;
                final int p1 = i1 * step;
                final int p2 = i2 * step;
                if (!computeBarycentricDouble(
                        px,
                        py,
                        srcPositions[p0],
                        srcPositions[p0 + 1],
                        srcPositions[p1],
                        srcPositions[p1 + 1],
                        srcPositions[p2],
                        srcPositions[p2 + 1],
                        weights)) {
                    return null;
                }
            } else {
                final int bestTri =
                        findNearestWeightTriangleDouble(px, py, srcPositions, indices, step, triCount, grid, weights);
                if (bestTri == Integer.MIN_VALUE) {
                    return null;
                }
                if (bestTri < 0) {
                    return null;
                }
                final int base = bestTri * TRI_INDICES_STRIDE;
                i0 = indices[base];
                i1 = indices[base + 1];
                i2 = indices[base + 2];
                if (!validateVertexOffset(dstPositions, i0, step)
                        || !validateVertexOffset(dstPositions, i1, step)
                        || !validateVertexOffset(dstPositions, i2, step)) {
                    return null;
                }
            }
            final int d0 = i0 * step;
            final int d1 = i1 * step;
            final int d2 = i2 * step;
            if (d0 + 1 >= dstPositions.length || d1 + 1 >= dstPositions.length || d2 + 1 >= dstPositions.length) {
                return null;
            }
            final float x = (float)
                    (dstPositions[d0] * weights[0] + dstPositions[d1] * weights[1] + dstPositions[d2] * weights[2]);
            final float y = (float) (dstPositions[d0 + 1] * weights[0]
                    + dstPositions[d1 + 1] * weights[1]
                    + dstPositions[d2 + 1] * weights[2]);
            writeTarget[qOff] = x;
            writeTarget[qOff + 1] = y;
        }
        if (aliased) {
            System.arraycopy(writeTarget, 0, outputs, 0, outputs.length);
        }
        return outputs;
    }

    private static Object findDoubleCoords(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final boolean skipFallback,
            final MethodHandle ctor)
            throws Throwable {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        final TriangleGrid grid =
                triCount >= MIN_TRIS_FOR_GRID ? resolveSinglePointGrid(positions, indices, step) : null;
        final int hit = grid != null
                ? queryFirstTriangle(px, py, positions, indices, step, grid, false)
                : scanFirstTriangle(px, py, positions, indices, step, triCount, false);
        if (hit == Integer.MIN_VALUE) {
            return null;
        }
        final double[] weights = DOUBLE_WEIGHTS.get();
        if (hit >= 0) {
            final int base = hit * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            if (!computeBarycentricDouble(
                    px,
                    py,
                    positions[p0],
                    positions[p0 + 1],
                    positions[p1],
                    positions[p1 + 1],
                    positions[p2],
                    positions[p2 + 1],
                    weights)) {
                return null;
            }
            return ctor.invokeExact(i0, weights[0], i1, weights[1], i2, weights[2]);
        }
        if (skipFallback) {
            return NULL_SENTINEL;
        }
        final int best = findNearestWeightTriangleDouble(px, py, positions, indices, step, triCount, grid, weights);
        if (best == Integer.MIN_VALUE) {
            return null;
        }
        if (best < 0) {
            return NULL_SENTINEL;
        }
        final int base = best * TRI_INDICES_STRIDE;
        return ctor.invokeExact(
                indices[base], weights[0], indices[base + 1], weights[1], indices[base + 2], weights[2]);
    }

    private static Object findFloatCoords(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final boolean skipFallback,
            final MethodHandle ctor)
            throws Throwable {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        final TriangleGrid grid =
                triCount >= MIN_TRIS_FOR_GRID ? resolveSinglePointGrid(positions, indices, step) : null;
        final int hit = grid != null
                ? queryFirstTriangle(px, py, positions, indices, step, grid, false)
                : scanFirstTriangle(px, py, positions, indices, step, triCount, false);
        if (hit == Integer.MIN_VALUE) {
            return null;
        }
        final float[] weights = FLOAT_WEIGHTS.get();
        if (hit >= 0) {
            final int base = hit * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            if (!computeBarycentricFloat(
                    px,
                    py,
                    positions[p0],
                    positions[p0 + 1],
                    positions[p1],
                    positions[p1 + 1],
                    positions[p2],
                    positions[p2 + 1],
                    weights)) {
                return null;
            }
            return ctor.invokeExact(i0, weights[0], i1, weights[1], i2, weights[2]);
        }
        if (skipFallback) {
            return NULL_SENTINEL;
        }
        final int best = findNearestWeightTriangleFloat(px, py, positions, indices, step, triCount, grid, weights);
        if (best == Integer.MIN_VALUE) {
            return null;
        }
        if (best < 0) {
            return NULL_SENTINEL;
        }
        final int base = best * TRI_INDICES_STRIDE;
        return ctor.invokeExact(
                indices[base], weights[0], indices[base + 1], weights[1], indices[base + 2], weights[2]);
    }

    private static int findNearestWeightTriangleDouble(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final TriangleGrid grid,
            final double[] bestWeights) {
        final double[] tmp = DOUBLE_TMP_WEIGHTS.get();
        if (grid == null || !Float.isFinite(px) || !Float.isFinite(py)) {
            return findNearestWeightTriangleDoubleLinear(px, py, positions, indices, step, triCount, bestWeights, tmp);
        }
        if (grid.hasSentinelTri) {
            return Integer.MIN_VALUE;
        }
        double minSum = Double.MAX_VALUE;
        int bestTri = -1;
        for (final int t : grid.overflowTris) {
            final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
            if (sum < minSum || (sum == minSum && t < bestTri)) {
                minSum = sum;
                bestTri = t;
                bestWeights[0] = tmp[0];
                bestWeights[1] = tmp[1];
                bestWeights[2] = tmp[2];
            }
        }
        final int startCx = clampCell((int) Math.floor((px - grid.minX) * grid.invCellW), grid.gridW);
        final int startCy = clampCell((int) Math.floor((py - grid.minY) * grid.invCellH), grid.gridH);
        final int maxRadius =
                Math.max(Math.max(startCx, grid.gridW - 1 - startCx), Math.max(startCy, grid.gridH - 1 - startCy));
        for (int r = 0; r <= maxRadius; r++) {
            if (r == 0) {
                final int cellId = startCy * grid.gridW + startCx;
                if (grid.ownerCells[cellId] != null
                        && !(minSum < PRUNE_SUM_LIMIT_DOUBLE && canPruneCellDouble(px, py, grid, cellId, minSum))) {
                    for (final int t : grid.ownerCells[cellId]) {
                        final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
                continue;
            }
            final int minCx = Math.max(0, startCx - r);
            final int maxCx = Math.min(grid.gridW - 1, startCx + r);
            final int topCy = startCy - r;
            if (topCy >= 0) {
                final int row = topCy * grid.gridW;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    final int cellId = row + cx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_DOUBLE && canPruneCellDouble(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int bottomCy = startCy + r;
            if (bottomCy < grid.gridH) {
                final int row = bottomCy * grid.gridW;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    final int cellId = row + cx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_DOUBLE && canPruneCellDouble(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int minCy = Math.max(0, startCy - r + 1);
            final int maxCy = Math.min(grid.gridH - 1, startCy + r - 1);
            final int leftCx = startCx - r;
            if (leftCx >= 0) {
                for (int cy = minCy; cy <= maxCy; cy++) {
                    final int cellId = cy * grid.gridW + leftCx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_DOUBLE && canPruneCellDouble(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int rightCx = startCx + r;
            if (rightCx < grid.gridW) {
                for (int cy = minCy; cy <= maxCy; cy++) {
                    final int cellId = cy * grid.gridW + rightCx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_DOUBLE && canPruneCellDouble(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final double sum = evalTriangleWeightDouble(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
        }
        return bestTri;
    }

    private static double evalTriangleWeightDouble(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int tri,
            final double[] tmp) {
        final int base = tri * TRI_INDICES_STRIDE;
        final int p0 = indices[base] * step;
        final int p1 = indices[base + 1] * step;
        final int p2 = indices[base + 2] * step;
        if (!computeBarycentricDouble(
                px,
                py,
                positions[p0],
                positions[p0 + 1],
                positions[p1],
                positions[p1 + 1],
                positions[p2],
                positions[p2 + 1],
                tmp)) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.abs(tmp[0]) + Math.abs(tmp[1]) + Math.abs(tmp[2]);
    }

    private static boolean canPruneCellDouble(
            final float px, final float py, final TriangleGrid grid, final int cellId, final double minSum) {
        return canPruneCell(px, py, grid, cellId, minSum, DOUBLE_PRUNE_SAFETY, DOUBLE_PRUNE_EPS);
    }

    private static boolean canPruneCellFloat(
            final float px, final float py, final TriangleGrid grid, final int cellId, final float minSum) {
        return canPruneCell(px, py, grid, cellId, minSum, FLOAT_PRUNE_SAFETY, FLOAT_PRUNE_EPS);
    }

    private static boolean canPruneCell(
            final float px,
            final float py,
            final TriangleGrid grid,
            final int cellId,
            final double minSum,
            final double safety,
            final double eps) {
        final double cMinX = grid.ownerMinX[cellId];
        final double cMaxX = grid.ownerMaxX[cellId];
        final double dx;
        if (px < cMinX) {
            dx = cMinX - px;
        } else if (px > cMaxX) {
            dx = px - cMaxX;
        } else {
            dx = 0.0;
        }
        if (dx > 0.0) {
            final double spanX = grid.ownerMaxSpanX[cellId];
            if (spanX > 0.0) {
                final double lb = 1.0 + (TWO * dx / spanX) * safety;
                if (lb > minSum + eps) {
                    return true;
                }
            }
        }
        final double cMinY = grid.ownerMinY[cellId];
        final double cMaxY = grid.ownerMaxY[cellId];
        final double dy;
        if (py < cMinY) {
            dy = cMinY - py;
        } else if (py > cMaxY) {
            dy = py - cMaxY;
        } else {
            dy = 0.0;
        }
        if (dy > 0.0) {
            final double spanY = grid.ownerMaxSpanY[cellId];
            if (spanY > 0.0) {
                final double lb = 1.0 + (TWO * dy / spanY) * safety;
                if (lb > minSum + eps) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int findNearestWeightTriangleDoubleLinear(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final double[] bestWeights,
            final double[] tmp) {
        double minSum = Double.MAX_VALUE;
        int bestTri = -1;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!validateVertexOffset(positions, i0, step)
                    || !validateVertexOffset(positions, i1, step)
                    || !validateVertexOffset(positions, i2, step)) {
                return Integer.MIN_VALUE;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            if (computeBarycentricDouble(
                    px,
                    py,
                    positions[p0],
                    positions[p0 + 1],
                    positions[p1],
                    positions[p1 + 1],
                    positions[p2],
                    positions[p2 + 1],
                    tmp)) {
                final double sum = Math.abs(tmp[0]) + Math.abs(tmp[1]) + Math.abs(tmp[2]);
                if (sum < minSum) {
                    minSum = sum;
                    bestTri = t;
                    bestWeights[0] = tmp[0];
                    bestWeights[1] = tmp[1];
                    bestWeights[2] = tmp[2];
                }
            }
        }
        return bestTri;
    }

    private static int findNearestWeightTriangleFloat(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final TriangleGrid grid,
            final float[] bestWeights) {
        final float[] tmp = FLOAT_TMP_WEIGHTS.get();
        if (grid == null || !Float.isFinite(px) || !Float.isFinite(py)) {
            return findNearestWeightTriangleFloatLinear(px, py, positions, indices, step, triCount, bestWeights, tmp);
        }
        if (grid.hasSentinelTri) {
            return Integer.MIN_VALUE;
        }
        float minSum = Float.MAX_VALUE;
        int bestTri = -1;
        for (final int t : grid.overflowTris) {
            final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
            if (sum < minSum || (sum == minSum && t < bestTri)) {
                minSum = sum;
                bestTri = t;
                bestWeights[0] = tmp[0];
                bestWeights[1] = tmp[1];
                bestWeights[2] = tmp[2];
            }
        }
        final int startCx = clampCell((int) Math.floor((px - grid.minX) * grid.invCellW), grid.gridW);
        final int startCy = clampCell((int) Math.floor((py - grid.minY) * grid.invCellH), grid.gridH);
        final int maxRadius =
                Math.max(Math.max(startCx, grid.gridW - 1 - startCx), Math.max(startCy, grid.gridH - 1 - startCy));
        for (int r = 0; r <= maxRadius; r++) {
            if (r == 0) {
                final int cellId = startCy * grid.gridW + startCx;
                if (grid.ownerCells[cellId] != null
                        && !(minSum < PRUNE_SUM_LIMIT_FLOAT && canPruneCellFloat(px, py, grid, cellId, minSum))) {
                    for (final int t : grid.ownerCells[cellId]) {
                        final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
                continue;
            }
            final int minCx = Math.max(0, startCx - r);
            final int maxCx = Math.min(grid.gridW - 1, startCx + r);
            final int topCy = startCy - r;
            if (topCy >= 0) {
                final int row = topCy * grid.gridW;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    final int cellId = row + cx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_FLOAT && canPruneCellFloat(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int bottomCy = startCy + r;
            if (bottomCy < grid.gridH) {
                final int row = bottomCy * grid.gridW;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    final int cellId = row + cx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_FLOAT && canPruneCellFloat(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int minCy = Math.max(0, startCy - r + 1);
            final int maxCy = Math.min(grid.gridH - 1, startCy + r - 1);
            final int leftCx = startCx - r;
            if (leftCx >= 0) {
                for (int cy = minCy; cy <= maxCy; cy++) {
                    final int cellId = cy * grid.gridW + leftCx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_FLOAT && canPruneCellFloat(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
            final int rightCx = startCx + r;
            if (rightCx < grid.gridW) {
                for (int cy = minCy; cy <= maxCy; cy++) {
                    final int cellId = cy * grid.gridW + rightCx;
                    final int[] cellTris = grid.ownerCells[cellId];
                    if (cellTris == null
                            || (minSum < PRUNE_SUM_LIMIT_FLOAT && canPruneCellFloat(px, py, grid, cellId, minSum))) {
                        continue;
                    }
                    for (final int t : cellTris) {
                        final float sum = evalTriangleWeightFloat(px, py, positions, indices, step, t, tmp);
                        if (sum < minSum || (sum == minSum && t < bestTri)) {
                            minSum = sum;
                            bestTri = t;
                            bestWeights[0] = tmp[0];
                            bestWeights[1] = tmp[1];
                            bestWeights[2] = tmp[2];
                        }
                    }
                }
            }
        }
        return bestTri;
    }

    private static float evalTriangleWeightFloat(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int tri,
            final float[] tmp) {
        final int base = tri * TRI_INDICES_STRIDE;
        final int p0 = indices[base] * step;
        final int p1 = indices[base + 1] * step;
        final int p2 = indices[base + 2] * step;
        if (!computeBarycentricFloat(
                px,
                py,
                positions[p0],
                positions[p0 + 1],
                positions[p1],
                positions[p1 + 1],
                positions[p2],
                positions[p2 + 1],
                tmp)) {
            return Float.POSITIVE_INFINITY;
        }
        return Math.abs(tmp[0]) + Math.abs(tmp[1]) + Math.abs(tmp[2]);
    }

    private static int findNearestWeightTriangleFloatLinear(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final float[] bestWeights,
            final float[] tmp) {
        float minSum = Float.MAX_VALUE;
        int bestTri = -1;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!validateVertexOffset(positions, i0, step)
                    || !validateVertexOffset(positions, i1, step)
                    || !validateVertexOffset(positions, i2, step)) {
                return Integer.MIN_VALUE;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            if (computeBarycentricFloat(
                    px,
                    py,
                    positions[p0],
                    positions[p0 + 1],
                    positions[p1],
                    positions[p1 + 1],
                    positions[p2],
                    positions[p2 + 1],
                    tmp)) {
                final float sum = Math.abs(tmp[0]) + Math.abs(tmp[1]) + Math.abs(tmp[2]);
                if (sum < minSum) {
                    minSum = sum;
                    bestTri = t;
                    bestWeights[0] = tmp[0];
                    bestWeights[1] = tmp[1];
                    bestWeights[2] = tmp[2];
                }
            }
        }
        return bestTri;
    }

    private static int scanFirstTriangle(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final boolean strict) {
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                continue;
            }
            if (!validateVertexOffset(positions, i0, step)
                    || !validateVertexOffset(positions, i1, step)
                    || !validateVertexOffset(positions, i2, step)) {
                return Integer.MIN_VALUE;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            // Skip triangles whose axis-aligned bounds exclude the query point before cross products.
            final float minX = Math.min(ax, Math.min(bx, cx));
            final float maxX = Math.max(ax, Math.max(bx, cx));
            if (!(px >= minX && px <= maxX)) {
                continue;
            }
            final float minY = Math.min(ay, Math.min(by, cy));
            final float maxY = Math.max(ay, Math.max(by, cy));
            if (!(py >= minY && py <= maxY)) {
                continue;
            }
            final boolean inside = strict
                    ? isInTriangleStrict(px, py, ax, ay, bx, by, cx, cy)
                    : isInTriangleInclusive(px, py, ax, ay, bx, by, cx, cy);
            if (inside) {
                return t;
            }
        }
        return -1;
    }

    private static int queryFirstTriangle(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final TriangleGrid grid,
            final boolean strict) {
        if (Float.isNaN(px) || Float.isNaN(py)) {
            return scanOverList(px, py, positions, indices, step, grid.overflowTris, Integer.MAX_VALUE, strict);
        }
        int firstHit = Integer.MAX_VALUE;
        if (px >= grid.minX && px <= grid.maxX && py >= grid.minY && py <= grid.maxY) {
            final int cx = clampCell((int) Math.floor((px - grid.minX) * grid.invCellW), grid.gridW);
            final int cy = clampCell((int) Math.floor((py - grid.minY) * grid.invCellH), grid.gridH);
            final int[] cellTris = grid.cells[cy * grid.gridW + cx];
            if (cellTris != null) {
                final int cellHit = scanOverList(px, py, positions, indices, step, cellTris, Integer.MAX_VALUE, strict);
                if (cellHit == Integer.MIN_VALUE) {
                    return Integer.MIN_VALUE;
                }
                if (cellHit >= 0) {
                    firstHit = cellHit;
                }
            }
        }
        if (grid.overflowTris.length > 0) {
            final int overHit = scanOverList(px, py, positions, indices, step, grid.overflowTris, firstHit, strict);
            if (overHit == Integer.MIN_VALUE) {
                return Integer.MIN_VALUE;
            }
            if (overHit >= 0 && overHit < firstHit) {
                firstHit = overHit;
            }
        }
        return firstHit == Integer.MAX_VALUE ? -1 : firstHit;
    }

    private static int scanOverList(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int[] triIds,
            final int limitTri,
            final boolean strict) {
        for (final int t : triIds) {
            if (t >= limitTri) {
                break;
            }
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            final boolean inside = strict
                    ? isInTriangleStrict(px, py, ax, ay, bx, by, cx, cy)
                    : isInTriangleInclusive(px, py, ax, ay, bx, by, cx, cy);
            if (inside) {
                return t;
            }
        }
        return -1;
    }

    static boolean isInTriangleInclusive(
            final float px,
            final float py,
            final float ax,
            final float ay,
            final float bx,
            final float by,
            final float cx,
            final float cy) {
        final float c0 = (bx - ax) * (py - by) - (by - ay) * (px - bx);
        final float c1 = (cx - bx) * (py - cy) - (cy - by) * (px - cx);
        final float c2 = (ax - cx) * (py - ay) - (ay - cy) * (px - ax);
        return (c0 >= 0.0f && c1 >= 0.0f && c2 >= 0.0f) || (c0 <= 0.0f && c1 <= 0.0f && c2 <= 0.0f);
    }

    static boolean isInTriangleStrict(
            final float px,
            final float py,
            final float ax,
            final float ay,
            final float bx,
            final float by,
            final float cx,
            final float cy) {
        final float c0 = (px - ax) * (by - ay) - (py - ay) * (bx - ax);
        final float c1 = (px - bx) * (cy - by) - (py - by) * (cx - bx);
        if (!((c0 > 0.0f && c1 > 0.0f) || (c0 < 0.0f && c1 < 0.0f))) {
            return false;
        }
        final float c2 = (px - cx) * (ay - cy) - (py - cy) * (ax - cx);
        return (c0 > 0.0f && c2 > 0.0f) || (c0 < 0.0f && c2 < 0.0f);
    }

    static boolean computeBarycentricDouble(
            final float px,
            final float py,
            final float ax,
            final float ay,
            final float bx,
            final float by,
            final float cx,
            final float cy,
            final double[] out) {
        final double bax = (double) bx - (double) ax;
        final double bay = (double) by - (double) ay;
        final double cax = (double) cx - (double) ax;
        final double cay = (double) cy - (double) ay;
        final double det = cax * bay - cay * bax;
        if (det == 0.0) {
            return false;
        }
        final double dx = (double) px - (double) ax;
        final double dy = (double) py - (double) ay;
        final double w2 = (dx * bay - dy * bax) / det;
        final double w1 = bax != 0.0 ? (dx - w2 * cax) / bax : (dy - w2 * cay) / bay;
        out[0] = 1.0 - w1 - w2;
        out[1] = w1;
        out[2] = w2;
        return true;
    }

    static boolean computeBarycentricFloat(
            final float px,
            final float py,
            final float ax,
            final float ay,
            final float bx,
            final float by,
            final float cx,
            final float cy,
            final float[] out) {
        final float bax = bx - ax;
        final float bay = by - ay;
        final float cax = cx - ax;
        final float cay = cy - ay;
        final float det = cax * bay - cay * bax;
        if (det == 0.0f) {
            return false;
        }
        final float dx = px - ax;
        final float dy = py - ay;
        final float w2 = (dx * bay - dy * bax) / det;
        final float w1 = bax != 0.0f ? (dx - w2 * cax) / bax : (dy - w2 * cay) / bay;
        out[0] = 1.0f - w1 - w2;
        out[1] = w1;
        out[2] = w2;
        return true;
    }

    private static int findSinglePointTriangle(
            final float px,
            final float py,
            final float[] positions,
            final int[] indices,
            final int step,
            final int triCount,
            final boolean strict) {
        final TriangleGrid grid =
                triCount >= MIN_TRIS_FOR_GRID ? resolveSinglePointGrid(positions, indices, step) : null;
        return grid != null
                ? queryFirstTriangle(px, py, positions, indices, step, grid, strict)
                : scanFirstTriangle(px, py, positions, indices, step, triCount, strict);
    }

    static boolean hasCachedGridForCurrentThread(final float[] positions, final int[] indices, final int step) {
        return findCachedGrid(positions, indices, step) != null;
    }

    private static TriangleGrid resolveSinglePointGrid(final float[] positions, final int[] indices, final int step) {
        final TriangleGrid cached = findCachedGrid(positions, indices, step);
        if (cached != null) {
            return cached;
        }
        // Single-shot point queries must not pay fingerprint or grid-build cost until repeated hits occur.
        final PendingGridSlot[] pendingRing = PENDING_CACHE.get();
        for (int i = 0; i < pendingRing.length; i++) {
            final PendingGridSlot slot = pendingRing[i];
            if (slot != null
                    && slot.posRef != null
                    && slot.idxRef != null
                    && slot.posRef.get() == positions
                    && slot.idxRef.get() == indices) {
                if (slot.step != step || slot.posLen != positions.length || slot.idxLen != indices.length) {
                    slot.step = step;
                    slot.posLen = positions.length;
                    slot.idxLen = indices.length;
                    slot.queries = 1;
                    movePendingToFront(pendingRing, i, slot);
                    return null;
                }
                final int queries = slot.queries + 1;
                if (queries < GRID_PROMOTION_THRESHOLD) {
                    slot.queries = queries;
                    movePendingToFront(pendingRing, i, slot);
                    return null;
                }
                removePendingSlot(pendingRing, i);
                return buildAndCacheGrid(positions, indices, step);
            }
        }
        PendingGridSlot recycled = pendingRing[pendingRing.length - 1];
        System.arraycopy(pendingRing, 0, pendingRing, 1, pendingRing.length - 1);
        if (recycled == null) {
            recycled = new PendingGridSlot();
        }
        recycled.reset(positions, indices, step);
        pendingRing[0] = recycled;
        return null;
    }

    private static void movePendingToFront(final PendingGridSlot[] ring, final int index, final PendingGridSlot slot) {
        if (index > 0) {
            System.arraycopy(ring, 0, ring, 1, index);
            ring[0] = slot;
        }
    }

    private static void removePendingSlot(final PendingGridSlot[] ring, final int index) {
        final PendingGridSlot evicted = ring[index];
        if (index < ring.length - 1) {
            System.arraycopy(ring, index + 1, ring, index, ring.length - 1 - index);
        }
        if (evicted != null) {
            evicted.clear();
        }
        ring[ring.length - 1] = evicted;
    }

    private static TriangleGrid resolveGrid(final float[] positions, final int[] indices, final int step) {
        final TriangleGrid cached = findCachedGrid(positions, indices, step);
        if (cached != null) {
            return cached;
        }
        return buildAndCacheGrid(positions, indices, step);
    }

    private static TriangleGrid findCachedGrid(final float[] positions, final int[] indices, final int step) {
        final GridCacheEntry[] ring = GRID_CACHE.get();
        final boolean epochHooksActive = MeshEditMutationPatcher.isArtMeshMutationHooksActive();
        for (int i = 0; i < ring.length; i++) {
            final GridCacheEntry entry = ring[i];
            if (entry != null
                    && entry.step == step
                    && entry.posRef.get() == positions
                    && entry.idxRef.get() == indices) {
                if (entry.epochTrusted && epochHooksActive) {
                    if (entry.posEpoch.get() != entry.capturedPosEpoch
                            || entry.idxEpoch.get() != entry.capturedIdxEpoch) {
                        ring[i] = null;
                        return null;
                    }
                } else if (entry.epochTrusted || entry.digest != computeFingerprint(positions, indices, step)) {
                    ring[i] = null;
                    return null;
                }
                if (i > 0) {
                    System.arraycopy(ring, 0, ring, 1, i);
                    ring[0] = entry;
                }
                return entry.grid;
            }
        }
        return null;
    }

    private static TriangleGrid buildAndCacheGrid(final float[] positions, final int[] indices, final int step) {
        final boolean epochHooksActive = MeshEditMutationPatcher.isArtMeshMutationHooksActive();
        final AtomicLong posEpoch = epochHooksActive ? MANAGED_POSITIONS_EPOCH.get(positions) : null;
        final AtomicLong idxEpoch = epochHooksActive && posEpoch != null ? MANAGED_INDICES_EPOCH.get(indices) : null;
        final boolean epochTrusted = posEpoch != null && idxEpoch != null;
        final long capturedPosEpoch = epochTrusted ? posEpoch.get() : 0L;
        final long capturedIdxEpoch = epochTrusted ? idxEpoch.get() : 0L;
        final long digest = epochTrusted ? 0L : computeFingerprint(positions, indices, step);
        final TriangleGrid built = buildGrid(positions, indices, step);
        if (built == null) {
            return null;
        }
        final GridCacheEntry[] ring = GRID_CACHE.get();
        System.arraycopy(ring, 0, ring, 1, ring.length - 1);
        ring[0] = new GridCacheEntry(
                positions,
                indices,
                step,
                digest,
                epochTrusted,
                posEpoch,
                idxEpoch,
                capturedPosEpoch,
                capturedIdxEpoch,
                built);
        return built;
    }

    private static long computeFingerprint(final float[] positions, final int[] indices, final int step) {
        FINGERPRINT_SCAN_COUNT.incrementAndGet();
        return MeshArrayFingerprint.fingerprint(positions, indices, step);
    }

    private static TriangleGrid buildGrid(final float[] positions, final int[] indices, final int step) {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        int validCount = 0;
        boolean hasSentinelTri = false;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                hasSentinelTri = true;
                continue;
            }
            if (!validateVertexOffset(positions, i0, step)
                    || !validateVertexOffset(positions, i1, step)
                    || !validateVertexOffset(positions, i2, step)) {
                return null;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                continue;
            }
            validCount++;
            final float tMinX = Math.min(ax, Math.min(bx, cx));
            final float tMaxX = Math.max(ax, Math.max(bx, cx));
            final float tMinY = Math.min(ay, Math.min(by, cy));
            final float tMaxY = Math.max(ay, Math.max(by, cy));
            if (tMinX < minX) minX = tMinX;
            if (tMaxX > maxX) maxX = tMaxX;
            if (tMinY < minY) minY = tMinY;
            if (tMaxY > maxY) maxY = tMaxY;
        }
        if (validCount == 0) {
            return new TriangleGrid(
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    1,
                    1,
                    1.0,
                    1.0,
                    new int[1][],
                    collectAllIds(indices, step, positions),
                    hasSentinelTri,
                    new int[1][],
                    new float[] {Float.POSITIVE_INFINITY},
                    new float[] {Float.NEGATIVE_INFINITY},
                    new float[] {Float.POSITIVE_INFINITY},
                    new float[] {Float.NEGATIVE_INFINITY},
                    new float[1],
                    new float[1]);
        }

        final double spanX = Math.max(maxX - minX, MIN_CELL_SPAN);
        final double spanY = Math.max(maxY - minY, MIN_CELL_SPAN);
        final double padX = Math.max(AABB_MIN_MARGIN, spanX * AABB_MARGIN_RATIO);
        final double padY = Math.max(AABB_MIN_MARGIN, spanY * AABB_MARGIN_RATIO);
        final double gMinX = minX - padX;
        final double gMaxX = maxX + padX;
        final double gMinY = minY - padY;
        final double gMaxY = maxY + padY;

        final int[] dims = MeshArrayFingerprint.gridDimensions(gMaxX - gMinX, gMaxY - gMinY, validCount);
        final int gridW = dims[0];
        final int gridH = dims[1];
        final double invCellW = gridW / (gMaxX - gMinX);
        final double invCellH = gridH / (gMaxY - gMinY);
        final int totalCells = gridW * gridH;

        final int[] counts = new int[totalCells];
        final int[] ownerCounts = new int[totalCells];
        int overflowCount = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                continue;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                overflowCount++;
                continue;
            }
            final int minCx =
                    clampCell((int) Math.floor((Math.min(ax, Math.min(bx, cx)) - padX - gMinX) * invCellW), gridW);
            final int maxCx =
                    clampCell((int) Math.floor((Math.max(ax, Math.max(bx, cx)) + padX - gMinX) * invCellW), gridW);
            final int minCy =
                    clampCell((int) Math.floor((Math.min(ay, Math.min(by, cy)) - padY - gMinY) * invCellH), gridH);
            final int maxCy =
                    clampCell((int) Math.floor((Math.max(ay, Math.max(by, cy)) + padY - gMinY) * invCellH), gridH);
            final int cellSpan = (maxCx - minCx + 1) * (maxCy - minCy + 1);
            if (cellSpan > MAX_CELLS_PER_TRIANGLE) {
                overflowCount++;
                continue;
            }
            for (int cyIdx = minCy; cyIdx <= maxCy; cyIdx++) {
                final int row = cyIdx * gridW;
                for (int cxIdx = minCx; cxIdx <= maxCx; cxIdx++) {
                    counts[row + cxIdx]++;
                }
            }
            final int ownerCx =
                    clampCell((int) Math.floor((((double) ax + bx + cx) * THIRD - gMinX) * invCellW), gridW);
            final int ownerCy =
                    clampCell((int) Math.floor((((double) ay + by + cy) * THIRD - gMinY) * invCellH), gridH);
            ownerCounts[ownerCy * gridW + ownerCx]++;
        }

        final int[][] cells = new int[totalCells][];
        final int[] writePos = new int[totalCells];
        final int[][] ownerCells = new int[totalCells][];
        final int[] ownerWritePos = new int[totalCells];
        final float[] ownerMinX = new float[totalCells];
        final float[] ownerMaxX = new float[totalCells];
        final float[] ownerMinY = new float[totalCells];
        final float[] ownerMaxY = new float[totalCells];
        final float[] ownerMaxSpanX = new float[totalCells];
        final float[] ownerMaxSpanY = new float[totalCells];
        Arrays.fill(ownerMinX, Float.POSITIVE_INFINITY);
        Arrays.fill(ownerMaxX, Float.NEGATIVE_INFINITY);
        Arrays.fill(ownerMinY, Float.POSITIVE_INFINITY);
        Arrays.fill(ownerMaxY, Float.NEGATIVE_INFINITY);
        for (int c = 0; c < totalCells; c++) {
            if (counts[c] > 0) {
                cells[c] = new int[counts[c]];
            }
            if (ownerCounts[c] > 0) {
                ownerCells[c] = new int[ownerCounts[c]];
            }
        }
        final int[] overflow = new int[overflowCount];
        int overflowPos = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX) {
                continue;
            }
            final int p0 = i0 * step;
            final int p1 = i1 * step;
            final int p2 = i2 * step;
            final float ax = positions[p0];
            final float ay = positions[p0 + 1];
            final float bx = positions[p1];
            final float by = positions[p1 + 1];
            final float cx = positions[p2];
            final float cy = positions[p2 + 1];
            if (!Float.isFinite(ax)
                    || !Float.isFinite(ay)
                    || !Float.isFinite(bx)
                    || !Float.isFinite(by)
                    || !Float.isFinite(cx)
                    || !Float.isFinite(cy)) {
                overflow[overflowPos++] = t;
                continue;
            }
            final float tMinX = Math.min(ax, Math.min(bx, cx));
            final float tMaxX = Math.max(ax, Math.max(bx, cx));
            final float tMinY = Math.min(ay, Math.min(by, cy));
            final float tMaxY = Math.max(ay, Math.max(by, cy));
            final int minCx = clampCell((int) Math.floor((tMinX - padX - gMinX) * invCellW), gridW);
            final int maxCx = clampCell((int) Math.floor((tMaxX + padX - gMinX) * invCellW), gridW);
            final int minCy = clampCell((int) Math.floor((tMinY - padY - gMinY) * invCellH), gridH);
            final int maxCy = clampCell((int) Math.floor((tMaxY + padY - gMinY) * invCellH), gridH);
            final int cellSpan = (maxCx - minCx + 1) * (maxCy - minCy + 1);
            if (cellSpan > MAX_CELLS_PER_TRIANGLE) {
                overflow[overflowPos++] = t;
                continue;
            }
            for (int cyIdx = minCy; cyIdx <= maxCy; cyIdx++) {
                final int row = cyIdx * gridW;
                for (int cxIdx = minCx; cxIdx <= maxCx; cxIdx++) {
                    final int cellId = row + cxIdx;
                    cells[cellId][writePos[cellId]++] = t;
                }
            }
            final int ownerCx =
                    clampCell((int) Math.floor((((double) ax + bx + cx) * THIRD - gMinX) * invCellW), gridW);
            final int ownerCy =
                    clampCell((int) Math.floor((((double) ay + by + cy) * THIRD - gMinY) * invCellH), gridH);
            final int ownerId = ownerCy * gridW + ownerCx;
            ownerCells[ownerId][ownerWritePos[ownerId]++] = t;
            if (tMinX < ownerMinX[ownerId]) ownerMinX[ownerId] = tMinX;
            if (tMaxX > ownerMaxX[ownerId]) ownerMaxX[ownerId] = tMaxX;
            if (tMinY < ownerMinY[ownerId]) ownerMinY[ownerId] = tMinY;
            if (tMaxY > ownerMaxY[ownerId]) ownerMaxY[ownerId] = tMaxY;
            final float triSpanX = tMaxX - tMinX;
            final float triSpanY = tMaxY - tMinY;
            if (triSpanX > ownerMaxSpanX[ownerId]) ownerMaxSpanX[ownerId] = triSpanX;
            if (triSpanY > ownerMaxSpanY[ownerId]) ownerMaxSpanY[ownerId] = triSpanY;
        }
        return new TriangleGrid(
                gMinX,
                gMaxX,
                gMinY,
                gMaxY,
                gridW,
                gridH,
                invCellW,
                invCellH,
                cells,
                overflow,
                hasSentinelTri,
                ownerCells,
                ownerMinX,
                ownerMaxX,
                ownerMinY,
                ownerMaxY,
                ownerMaxSpanX,
                ownerMaxSpanY);
    }

    private static int[] collectAllIds(final int[] indices, final int step, final float[] positions) {
        final int triCount = indices.length / TRI_INDICES_STRIDE;
        int valid = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!(i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX)
                    && validateVertexOffset(positions, i0, step)
                    && validateVertexOffset(positions, i1, step)
                    && validateVertexOffset(positions, i2, step)) {
                valid++;
            }
        }
        final int[] ids = new int[valid];
        int pos = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRI_INDICES_STRIDE;
            final int i0 = indices[base];
            final int i1 = indices[base + 1];
            final int i2 = indices[base + 2];
            if (!(i0 == SENTINEL_INDEX && i1 == SENTINEL_INDEX && i2 == SENTINEL_INDEX)) {
                ids[pos++] = t;
            }
        }
        return ids;
    }

    private static boolean validateVertexOffset(final float[] positions, final int index, final int step) {
        if (index < 0) {
            return false;
        }
        final long offset = (long) index * step;
        return offset + 1L < positions.length;
    }

    private static int clampCell(final int cell, final int limit) {
        if (cell < 0) {
            return 0;
        }
        return cell >= limit ? limit - 1 : cell;
    }

    private static MethodHandle resolveResultCtor(
            final ClassLoader loader, final String className, final MethodType signature) {
        if (loader == null) {
            return null;
        }
        try {
            final Class<?> target = Class.forName(className, false, loader);
            return MethodHandles.publicLookup()
                    .findConstructor(target, signature)
                    .asType(signature.changeReturnType(Object.class));
        } catch (final ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static final class VectorAccess {

        final MethodHandle getX;
        final MethodHandle getY;

        private VectorAccess(final MethodHandle getX, final MethodHandle getY) {
            this.getX = getX;
            this.getY = getY;
        }

        static VectorAccess resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final MethodType exactGetter = MethodType.methodType(float.class, Object.class);
                return new VectorAccess(
                        lookup.findVirtual(type, "getX", MethodType.methodType(float.class))
                                .asType(exactGetter),
                        lookup.findVirtual(type, "getY", MethodType.methodType(float.class))
                                .asType(exactGetter));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind vector coordinate accessors for " + type, failure);
            }
        }
    }

    private static final class PendingGridSlot {
        private WeakReference<float[]> posRef;
        private WeakReference<int[]> idxRef;
        private int posLen;
        private int idxLen;
        private int step;
        private int queries;

        private void reset(final float[] positions, final int[] indices, final int step) {
            this.posRef = new WeakReference<>(positions);
            this.idxRef = new WeakReference<>(indices);
            this.posLen = positions.length;
            this.idxLen = indices.length;
            this.step = step;
            this.queries = 1;
        }

        private void clear() {
            this.posRef = null;
            this.idxRef = null;
            this.posLen = 0;
            this.idxLen = 0;
            this.queries = 0;
        }
    }

    private record GridCacheEntry(
            WeakReference<float[]> posRef,
            WeakReference<int[]> idxRef,
            int step,
            long digest,
            boolean epochTrusted,
            AtomicLong posEpoch,
            AtomicLong idxEpoch,
            long capturedPosEpoch,
            long capturedIdxEpoch,
            TriangleGrid grid) {

        GridCacheEntry(
                final float[] positions,
                final int[] indices,
                final int step,
                final long digest,
                final boolean epochTrusted,
                final AtomicLong posEpoch,
                final AtomicLong idxEpoch,
                final long capturedPosEpoch,
                final long capturedIdxEpoch,
                final TriangleGrid grid) {
            this(
                    new WeakReference<>(positions),
                    new WeakReference<>(indices),
                    step,
                    digest,
                    epochTrusted,
                    posEpoch,
                    idxEpoch,
                    capturedPosEpoch,
                    capturedIdxEpoch,
                    grid);
        }
    }

    private record TriangleGrid(
            double minX,
            double maxX,
            double minY,
            double maxY,
            int gridW,
            int gridH,
            double invCellW,
            double invCellH,
            int[][] cells,
            int[] overflowTris,
            boolean hasSentinelTri,
            int[][] ownerCells,
            float[] ownerMinX,
            float[] ownerMaxX,
            float[] ownerMinY,
            float[] ownerMaxY,
            float[] ownerMaxSpanX,
            float[] ownerMaxSpanY) {}
}
