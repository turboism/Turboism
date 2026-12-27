package dev.turboism.adapter.cubism.optimization.warpgrid;

import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostHandles.HostField;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Publishes runtime gates and out-of-bounds run handling for warp grid interpolation.
 *
 * <p>The woven host method executes the in-bounds fast path without allocations and invokes the
 * bound {@link MethodHandle} only for contiguous out-of-bounds runs, returning the next in-bounds
 * index so remaining vertices continue inside the compiled loop without fallback overhead.</p>
 */
public final class WarpGridInterpolationBridge implements AutoCloseable {

    /** Startup toggle property for warp grid interpolation fast path. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpGridInterpolation";

    /** System property slot holding the {@link AtomicBoolean} diagnostic gate. */
    public static final String ACTIVE_PROPERTY = "turboism.warp-grid-interpolation.active";

    /** System property slot holding the {@link MethodHandle} out-of-bounds run handler. */
    public static final String OOB_PROPERTY = "turboism.warp-grid-interpolation.oob";

    /** System property slot holding the {@link MethodHandle} border-grid inverse solver. */
    public static final String BORDER_GRID_PROPERTY = "turboism.warp-grid-interpolation.border-grid";

    /** System property slot holding the {@link Supplier} counters snapshot. */
    public static final String STATS_PROPERTY = "turboism.warp-grid-interpolation.stats";

    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final float TWO_F = 2.0f;
    private static final float THREE_F = 3.0f;
    private static final float NEG_TWO_F = -2.0f;
    private static final float HALF_F = 0.5f;
    private static final float QUARTER_F = 0.25f;
    private static final float BARYCENTRIC_EPS = 1.0e-6f;
    private static final float NEG_BARYCENTRIC_EPS = ZERO_F - BARYCENTRIC_EPS;
    private static final float ONE_PLUS_BARYCENTRIC_EPS = ONE_F + BARYCENTRIC_EPS;
    private static final float AABB_PAD_RATIO = 1.0e-4f;
    private static final float AABB_PAD_MIN = 1.0e-5f;

    private static final int ORIGIN_INDEX = 0;
    private static final int CELL_STEP = 1;
    private static final int SHIFT_PAIR = 1;
    private static final int Y_OFFSET = 1;
    private static final int NEXT_X_OFFSET = 2;
    private static final int NEXT_Y_OFFSET = 3;
    private static final int BORDER_QUAD_STRIDE = 16;
    private static final int BORDER_CACHE_SLOTS = 4;
    private static final int UV_SCRATCH_LENGTH = 2;
    private static final int QUAD_P00_X = 0;
    private static final int QUAD_P00_Y = 1;
    private static final int QUAD_P10_X = 2;
    private static final int QUAD_P10_Y = 3;
    private static final int QUAD_P01_X = 4;
    private static final int QUAD_P01_Y = 5;
    private static final int QUAD_P11_X = 6;
    private static final int QUAD_P11_Y = 7;
    private static final int QUAD_U0 = 8;
    private static final int QUAD_V0 = 9;
    private static final int QUAD_U1 = 10;
    private static final int QUAD_V1 = 11;
    private static final int QUAD_MIN_X = 12;
    private static final int QUAD_MAX_X = 13;
    private static final int QUAD_MIN_Y = 14;
    private static final int QUAD_MAX_Y = 15;

    private static final int BASIS_CX = 0;
    private static final int BASIS_CY = 1;
    private static final int BASIS_UX = 2;
    private static final int BASIS_UY = 3;
    private static final int BASIS_VX = 4;
    private static final int BASIS_VY = 5;
    private static final int BASIS_LENGTH = 6;

    private static final long ZERO_COUNT = 0L;
    private static final long BOUND_PRESENT = 1L;
    private static final long BOUND_ABSENT = 0L;

    private static final String OOB_HANDLER_METHOD = "handleOobRun";
    private static final MethodType OOB_HANDLER_TYPE = MethodType.methodType(
            int.class,
            float[].class,
            float[].class,
            int.class,
            int.class,
            int.class,
            float[].class,
            int.class,
            int.class,
            boolean.class);
    private static final String BORDER_HANDLER_METHOD = "handleBorderGrid";
    private static final MethodType BORDER_HANDLER_TYPE =
            MethodType.methodType(float[].class, Object.class, float.class, float.class, Object.class, float[].class);

    private static final String ERROR_CALC_FORMAT = "error calc : %.4f , %.4f\t\t\t\t\t@@BDBoxGrid\n";
    private static final String STAT_OOB_TAIL_CALLS = "oobTailCalls";
    private static final String STAT_OOB_POINTS = "oobPoints";
    private static final String STAT_IN_BOUNDS_FALLBACK_POINTS = "inBoundsFallbackPoints";
    private static final String STAT_FAILURES = "failures";
    private static final String STAT_BOUND = "bound";
    private static final String FAILED_BIND_HOST_ERROR = "failed to bind warp grid interpolation host handles";
    private static final String FAILED_BIND_OOB_ERROR = "failed to bind warp grid OOB method handle";
    private static final String OOB_HANDLER_FAILED_ERROR = "warp grid out-of-bounds handler failed";

    private final Class<?> utilsClass;
    private final HostField singletonField;
    private final MethodHandle transformHandle;
    private final BorderGridHandles borderHandles;
    private final MethodHandle oobHandle;
    private final MethodHandle borderHandle;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final Set<ThreadStats> threadStatsSet = ConcurrentHashMap.newKeySet();
    private final Object statsRetirementLock = new Object();
    private final AtomicLong retiredOobTailCalls = new AtomicLong();
    private final AtomicLong retiredOobPoints = new AtomicLong();
    private final AtomicLong retiredInBoundsFallbackPoints = new AtomicLong();
    private final AtomicLong retiredFailures = new AtomicLong();
    private final ThreadLocal<ThreadState> threadState = ThreadLocal.withInitial(this::registerThreadState);
    private final ThreadLocal<BorderCacheSlot[]> borderCache =
            ThreadLocal.withInitial(() -> new BorderCacheSlot[BORDER_CACHE_SLOTS]);
    private final Supplier<Map<String, Long>> statsSupplier = this::snapshot;

    private WarpGridInterpolationBridge(
            final Class<?> utilsClass,
            final HostField singletonField,
            final MethodHandle transformHandle,
            final BorderGridHandles borderHandles) {
        this.utilsClass = Objects.requireNonNull(utilsClass, "utilsClass");
        this.singletonField = Objects.requireNonNull(singletonField, "singletonField");
        this.transformHandle = Objects.requireNonNull(transformHandle, "transformHandle");
        this.borderHandles = Objects.requireNonNull(borderHandles, "borderHandles");
        try {
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            this.oobHandle = lookup.findVirtual(WarpGridInterpolationBridge.class, OOB_HANDLER_METHOD, OOB_HANDLER_TYPE)
                    .bindTo(this);
            this.borderHandle = lookup.findVirtual(
                            WarpGridInterpolationBridge.class, BORDER_HANDLER_METHOD, BORDER_HANDLER_TYPE)
                    .bindTo(this);
        } catch (final ReflectiveOperationException e) {
            throw new IllegalStateException(FAILED_BIND_OOB_ERROR, e);
        }
    }

    /**
     * Resolves reviewed host warp-grid members and binds the bridge.
     *
     * @param hostLoader admitted host classloader
     * @return verified bridge ready to publish system property slots
     */
    public static WarpGridInterpolationBridge open(final ClassLoader hostLoader) {
        try {
            final Class<?> utilsClass = HostHandles.load(hostLoader, WarpGridInterpolationTarget.OWNER);
            final HostField singletonField = HostHandles.field(utilsClass, WarpGridInterpolationTarget.SINGLETON_FIELD);
            final MethodHandle transformHandle = HostHandles.virtual(
                    utilsClass,
                    WarpGridInterpolationTarget.METHOD,
                    WarpGridInterpolationTarget.DESCRIPTOR,
                    MethodType.methodType(
                            void.class,
                            Object.class,
                            float[].class,
                            float[].class,
                            int.class,
                            int.class,
                            int.class,
                            float[].class,
                            int.class,
                            int.class,
                            boolean.class));
            verifyDeformerContracts(hostLoader);
            final BorderGridHandles borderHandles = BorderGridHandles.bind(hostLoader);
            return new WarpGridInterpolationBridge(utilsClass, singletonField, transformHandle, borderHandles);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            throw new IllegalStateException(FAILED_BIND_HOST_ERROR, t);
        }
    }

    private static void verifyDeformerContracts(final ClassLoader hostLoader) throws ReflectiveOperationException {
        final Class<?> deformerClass = HostHandles.load(hostLoader, WarpGridInterpolationTarget.WARP_DEFORMER_OWNER);
        HostHandles.virtual(
                deformerClass,
                WarpGridInterpolationTarget.GET_CALCULATED_FORM_METHOD,
                WarpGridInterpolationTarget.GET_CALCULATED_FORM_DESCRIPTOR,
                MethodType.methodType(Object.class, Object.class));
        HostHandles.virtual(
                deformerClass,
                WarpGridInterpolationTarget.GET_SOURCE_METHOD,
                WarpGridInterpolationTarget.GET_SOURCE_DESCRIPTOR,
                MethodType.methodType(Object.class, Object.class));

        final Class<?> formClass = HostHandles.load(hostLoader, WarpGridInterpolationTarget.WARP_FORM_OWNER);
        HostHandles.virtual(
                formClass,
                WarpGridInterpolationTarget.GET_POSITIONS_METHOD,
                WarpGridInterpolationTarget.GET_POSITIONS_DESCRIPTOR,
                MethodType.methodType(float[].class, Object.class));

        final Class<?> sourceClass = HostHandles.load(hostLoader, WarpGridInterpolationTarget.WARP_SOURCE_OWNER);
        HostHandles.virtual(
                sourceClass,
                WarpGridInterpolationTarget.GET_COL_METHOD,
                WarpGridInterpolationTarget.GET_COL_DESCRIPTOR,
                MethodType.methodType(int.class, Object.class));
        HostHandles.virtual(
                sourceClass,
                WarpGridInterpolationTarget.GET_ROW_METHOD,
                WarpGridInterpolationTarget.GET_ROW_DESCRIPTOR,
                MethodType.methodType(int.class, Object.class));
        HostHandles.virtual(
                sourceClass,
                WarpGridInterpolationTarget.IS_QUAD_TRANSFORM_METHOD,
                WarpGridInterpolationTarget.IS_QUAD_TRANSFORM_DESCRIPTOR,
                MethodType.methodType(boolean.class, Object.class));
    }

    /** Returns the resolved host helper class bound by this bridge. */
    public Class<?> utilsClass() {
        return utilsClass;
    }

    /** Returns the bound host method handle for verification tests. */
    public MethodHandle transformHandle() {
        return transformHandle;
    }

    /** Publishes the active gate, out-of-bounds handler, and diagnostic counters. */
    public void install() {
        active.set(true);
        final Properties props = HostSlotRegistry.backingProperties();
        HostSlotRegistry.put(props, ACTIVE_PROPERTY, active);
        HostSlotRegistry.put(props, OOB_PROPERTY, oobHandle);
        HostSlotRegistry.put(props, BORDER_GRID_PROPERTY, borderHandle);
        HostSlotRegistry.put(props, STATS_PROPERTY, statsSupplier);
    }

    /** Disables the fast-path gate and removes published slots when unchanged. */
    @Override
    public void close() {
        active.set(false);
        threadState.remove();
        borderCache.remove();
        for (final ThreadStats stats : threadStatsSet) {
            retireStats(stats);
        }
        final Properties props = HostSlotRegistry.backingProperties();
        HostSlotRegistry.remove(props, ACTIVE_PROPERTY, active);
        HostSlotRegistry.remove(props, OOB_PROPERTY, oobHandle);
        HostSlotRegistry.remove(props, BORDER_GRID_PROPERTY, borderHandle);
        HostSlotRegistry.remove(props, STATS_PROPERTY, statsSupplier);
    }

    /** Returns the number of currently tracked per-thread counter records. */
    int trackedThreadStatsCount() {
        return threadStatsSet.size();
    }

    /** Returns an immutable counters snapshot for diagnostics. */
    public Map<String, Long> snapshot() {
        final long calls;
        final long points;
        final long fallbackPoints;
        final long failCount;
        synchronized (statsRetirementLock) {
            pruneDeadThreadStats();
            long totalCalls = retiredOobTailCalls.get();
            long totalPoints = retiredOobPoints.get();
            long totalFallbackPoints = retiredInBoundsFallbackPoints.get();
            long totalFailures = retiredFailures.get();
            for (final ThreadStats stats : threadStatsSet) {
                totalCalls += stats.oobTailCalls;
                totalPoints += stats.oobPoints;
                totalFallbackPoints += stats.inBoundsFallbackPoints;
                totalFailures += stats.failures;
            }
            calls = totalCalls;
            points = totalPoints;
            fallbackPoints = totalFallbackPoints;
            failCount = totalFailures;
        }
        return Map.of(
                STAT_OOB_TAIL_CALLS, calls,
                STAT_OOB_POINTS, points,
                STAT_IN_BOUNDS_FALLBACK_POINTS, fallbackPoints,
                STAT_FAILURES, failCount,
                STAT_BOUND, isSingletonBound() ? BOUND_PRESENT : BOUND_ABSENT);
    }

    private ThreadState registerThreadState() {
        pruneDeadThreadStats();
        final ThreadState state = new ThreadState();
        threadStatsSet.add(state.stats);
        return state;
    }

    private void pruneDeadThreadStats() {
        for (final ThreadStats stats : threadStatsSet) {
            if (stats.isDead()) {
                retireStats(stats);
            }
        }
    }

    private void retireStats(final ThreadStats stats) {
        synchronized (statsRetirementLock) {
            if (threadStatsSet.remove(stats)) {
                retiredOobTailCalls.addAndGet(stats.oobTailCalls);
                retiredOobPoints.addAndGet(stats.oobPoints);
                retiredInBoundsFallbackPoints.addAndGet(stats.inBoundsFallbackPoints);
                retiredFailures.addAndGet(stats.failures);
            }
        }
    }

    private boolean isSingletonBound() {
        try {
            return singletonField.get(null) != null;
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    // Invoked by bytecode-instrumented warp-grid interpolation fast path.
    @SuppressWarnings("unused")
    private int handleOobRun(
            final float[] src,
            final float[] dst,
            final int startIndex,
            final int limit,
            final int srcStep,
            final float[] pt,
            final int col,
            final int row,
            final boolean isQuad) {
        final ThreadState state = threadState.get();
        try {
            return processOobRun(src, dst, startIndex, limit, srcStep, pt, col, row, state);
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            state.stats.failures++;
            if (t instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (t instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(OOB_HANDLER_FAILED_ERROR, t);
        }
    }

    private static int processOobRun(
            final float[] src,
            final float[] dst,
            final int startIndex,
            final int limit,
            final int srcStep,
            final float[] pt,
            final int col,
            final int row,
            final ThreadState state) {
        final int colPlus1 = col + CELL_STEP;
        final float fCol = (float) col;
        final float fRow = (float) row;
        final float[] basis = state.basis;
        computeCornerBasis(pt, col, row, colPlus1, basis);

        long oobCount = ZERO_COUNT;
        int i = startIndex;
        while (i < limit) {
            final float sx = src[i];
            final float sy = src[i + Y_OFFSET];
            final float x = sx * fCol;
            final float y = sy * fRow;

            // Keep exact host NaN comparison routing so NaN and in-bounds points resume ASM.
            if (!(x < ZERO_F) && !(y < ZERO_F) && !(fCol <= x) && !(fRow <= y)) {
                break;
            }
            oobCount++;
            interpolateOobPoint(dst, i, pt, col, row, colPlus1, fCol, fRow, sx, sy, x, y, basis);
            i += srcStep;
        }

        state.stats.oobTailCalls++;
        state.stats.oobPoints += oobCount;
        return i;
    }

    /**
     * Completes transformation from an out-of-bounds index with strict IEEE-754 order.
     */
    void transformTail(
            final float[] src,
            final float[] dst,
            final int startIndex,
            final int limit,
            final int srcStep,
            final float[] pt,
            final int col,
            final int row,
            final boolean isQuad) {
        final ThreadState state = threadState.get();
        if (isQuad) {
            transformTailQuad(src, dst, startIndex, limit, srcStep, pt, col, row, state);
        } else {
            transformTailTriangle(src, dst, startIndex, limit, srcStep, pt, col, row, state);
        }
    }

    private static void transformTailQuad(
            final float[] src,
            final float[] dst,
            final int startIndex,
            final int limit,
            final int srcStep,
            final float[] pt,
            final int col,
            final int row,
            final ThreadState state) {
        final int colPlus1 = col + CELL_STEP;
        final int rowStride = colPlus1 << SHIFT_PAIR;
        final float fCol = (float) col;
        final float fRow = (float) row;
        final float[] basis = state.basis;

        boolean basisReady = false;
        long inBoundsCount = ZERO_COUNT;
        long oobCount = ZERO_COUNT;

        for (int i = startIndex; i < limit; i += srcStep) {
            final float sx = src[i];
            final float sy = src[i + Y_OFFSET];
            final float x = sx * fCol;
            final float y = sy * fRow;

            // Keep exact host NaN comparison routing so NaN falls into in-bounds math.
            if (!(x < ZERO_F) && !(y < ZERO_F) && !(fCol <= x) && !(fRow <= y)) {
                inBoundsCount++;
                final int xi = (int) x;
                final int yi = (int) y;
                final float xRate = x - (float) xi;
                final float yRate = y - (float) yi;
                final int index = (xi + yi * colPlus1) << SHIFT_PAIR;
                final int nextRow = index + rowStride;
                final float invX = ONE_F - xRate;
                final float invY = ONE_F - yRate;
                dst[i] = ((pt[index] * invX) * invY + (pt[index + NEXT_X_OFFSET] * xRate) * invY)
                        + (pt[nextRow] * invX) * yRate
                        + (pt[nextRow + NEXT_X_OFFSET] * xRate) * yRate;
                dst[i + Y_OFFSET] = ((pt[index + Y_OFFSET] * invX) * invY + (pt[index + NEXT_Y_OFFSET] * xRate) * invY)
                        + (pt[nextRow + Y_OFFSET] * invX) * yRate
                        + (pt[nextRow + NEXT_Y_OFFSET] * xRate) * yRate;
                continue;
            }

            oobCount++;
            if (!basisReady) {
                computeCornerBasis(pt, col, row, colPlus1, basis);
                basisReady = true;
            }
            interpolateOobPoint(dst, i, pt, col, row, colPlus1, fCol, fRow, sx, sy, x, y, basis);
        }

        flushTailCounters(state.stats, inBoundsCount, oobCount);
    }

    private static void transformTailTriangle(
            final float[] src,
            final float[] dst,
            final int startIndex,
            final int limit,
            final int srcStep,
            final float[] pt,
            final int col,
            final int row,
            final ThreadState state) {
        final int colPlus1 = col + CELL_STEP;
        final int rowStride = colPlus1 << SHIFT_PAIR;
        final float fCol = (float) col;
        final float fRow = (float) row;
        final float[] basis = state.basis;

        boolean basisReady = false;
        long inBoundsCount = ZERO_COUNT;
        long oobCount = ZERO_COUNT;

        for (int i = startIndex; i < limit; i += srcStep) {
            final float sx = src[i];
            final float sy = src[i + Y_OFFSET];
            final float x = sx * fCol;
            final float y = sy * fRow;

            // Keep exact host NaN comparison routing so NaN falls into in-bounds math.
            if (!(x < ZERO_F) && !(y < ZERO_F) && !(fCol <= x) && !(fRow <= y)) {
                inBoundsCount++;
                final int xi = (int) x;
                final int yi = (int) y;
                final float xRate = x - (float) xi;
                final float yRate = y - (float) yi;
                final int index = (xi + yi * colPlus1) << SHIFT_PAIR;
                final int nextRow = index + rowStride;
                if (xRate + yRate < ONE_F) {
                    final float w00 = (ONE_F - xRate) - yRate;
                    dst[i] = (pt[index] * w00 + pt[index + NEXT_X_OFFSET] * xRate) + pt[nextRow] * yRate;
                    dst[i + Y_OFFSET] = (pt[index + Y_OFFSET] * w00 + pt[index + NEXT_Y_OFFSET] * xRate)
                            + pt[nextRow + Y_OFFSET] * yRate;
                } else {
                    final float w11 = (xRate - ONE_F) + yRate;
                    final float invX = ONE_F - xRate;
                    final float invY = ONE_F - yRate;
                    dst[i] =
                            (pt[nextRow + NEXT_X_OFFSET] * w11 + pt[nextRow] * invX) + pt[index + NEXT_X_OFFSET] * invY;
                    dst[i + Y_OFFSET] = (pt[nextRow + NEXT_Y_OFFSET] * w11 + pt[nextRow + Y_OFFSET] * invX)
                            + pt[index + NEXT_Y_OFFSET] * invY;
                }
                continue;
            }

            oobCount++;
            if (!basisReady) {
                computeCornerBasis(pt, col, row, colPlus1, basis);
                basisReady = true;
            }
            interpolateOobPoint(dst, i, pt, col, row, colPlus1, fCol, fRow, sx, sy, x, y, basis);
        }

        flushTailCounters(state.stats, inBoundsCount, oobCount);
    }

    private static void flushTailCounters(final ThreadStats stats, final long inBoundsCount, final long oobCount) {
        stats.oobTailCalls++;
        if (inBoundsCount != ZERO_COUNT) {
            stats.inBoundsFallbackPoints += inBoundsCount;
        }
        if (oobCount != ZERO_COUNT) {
            stats.oobPoints += oobCount;
        }
    }

    private static void interpolateOobPoint(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int col,
            final int row,
            final int colPlus1,
            final float fCol,
            final float fRow,
            final float sx,
            final float sy,
            final float x,
            final float y,
            final float[] basis) {
        if (sx > NEG_TWO_F && sx < THREE_F && sy > NEG_TWO_F && sy < THREE_F) {
            interpolateBorderBand(dst, outIdx, pt, col, row, colPlus1, fCol, fRow, sx, sy, x, y, basis);
        } else {
            dst[outIdx] = (basis[BASIS_CX] + sx * basis[BASIS_UX]) + sy * basis[BASIS_VX];
            dst[outIdx + Y_OFFSET] = (basis[BASIS_CY] + sx * basis[BASIS_UY]) + sy * basis[BASIS_VY];
        }
    }

    private static void interpolateBorderBand(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int col,
            final int row,
            final int colPlus1,
            final float fCol,
            final float fRow,
            final float sx,
            final float sy,
            final float x,
            final float y,
            final float[] basis) {
        if (sx <= ZERO_F) {
            interpolateLeftBand(dst, outIdx, pt, row, colPlus1, fRow, sx, sy, y, basis);
        } else if (sx >= ONE_F) {
            interpolateRightBand(dst, outIdx, pt, col, row, colPlus1, fRow, sx, sy, y, basis);
        } else if (sy <= ZERO_F) {
            interpolateBottomStrip(dst, outIdx, pt, col, fCol, sx, sy, x, basis);
        } else if (sy >= ONE_F) {
            interpolateTopStrip(dst, outIdx, pt, col, row, colPlus1, fCol, sx, sy, x, basis);
        } else {
            System.err.printf(ERROR_CALC_FORMAT, sx, sy);
        }
    }

    private static void interpolateLeftBand(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int row,
            final int colPlus1,
            final float fRow,
            final float sx,
            final float sy,
            final float y,
            final float[] basis) {
        final float cx = basis[BASIS_CX];
        final float cy = basis[BASIS_CY];
        final float ux = basis[BASIS_UX];
        final float uy = basis[BASIS_UY];
        final float vx = basis[BASIS_VX];
        final float vy = basis[BASIS_VY];
        if (sy <= ZERO_F) {
            final float p11x = pt[ORIGIN_INDEX];
            final float p11y = pt[Y_OFFSET];
            final float p01x = cx - TWO_F * ux;
            final float p01y = cy - TWO_F * uy;
            final float p10x = cx - TWO_F * vx;
            final float p10y = cy - TWO_F * vy;
            final float p00x = p01x - TWO_F * vx;
            final float p00y = p01y - TWO_F * vy;
            final float tx = HALF_F * (sx - NEG_TWO_F);
            final float ty = HALF_F * (sy - NEG_TWO_F);
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        } else if (sy >= ONE_F) {
            final int rowBase = (row * colPlus1) << SHIFT_PAIR;
            final float p10x = pt[rowBase];
            final float p10y = pt[rowBase + Y_OFFSET];
            final float p00x = (cx - TWO_F * ux) + ONE_F * vx;
            final float p00y = (cy - TWO_F * uy) + ONE_F * vy;
            final float p11x = cx + THREE_F * vx;
            final float p11y = cy + THREE_F * vy;
            final float p01x = (cx - TWO_F * ux) + THREE_F * vx;
            final float p01y = (cy - TWO_F * uy) + THREE_F * vy;
            final float tx = HALF_F * (sx - NEG_TWO_F);
            final float ty = HALF_F * (sy - ONE_F);
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        } else {
            int iy = (int) y;
            if (iy == row) {
                iy = row - CELL_STEP;
            }
            final float tx = HALF_F * (sx - NEG_TWO_F);
            final float ty = y - (float) iy;
            final float t0 = (float) iy / fRow;
            final float t1 = (float) (iy + CELL_STEP) / fRow;
            final int idx0 = (iy * colPlus1) << SHIFT_PAIR;
            final int idx1 = ((iy + CELL_STEP) * colPlus1) << SHIFT_PAIR;
            final float p10x = pt[idx0];
            final float p10y = pt[idx0 + Y_OFFSET];
            final float p11x = pt[idx1];
            final float p11y = pt[idx1 + Y_OFFSET];
            final float p00x = (cx - TWO_F * ux) + t0 * vx;
            final float p00y = (cy - TWO_F * uy) + t0 * vy;
            final float p01x = (cx - TWO_F * ux) + t1 * vx;
            final float p01y = (cy - TWO_F * uy) + t1 * vy;
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        }
    }

    private static void interpolateRightBand(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int col,
            final int row,
            final int colPlus1,
            final float fRow,
            final float sx,
            final float sy,
            final float y,
            final float[] basis) {
        final float cx = basis[BASIS_CX];
        final float cy = basis[BASIS_CY];
        final float ux = basis[BASIS_UX];
        final float uy = basis[BASIS_UY];
        final float vx = basis[BASIS_VX];
        final float vy = basis[BASIS_VY];
        if (sy <= ZERO_F) {
            final int cIdx = col << SHIFT_PAIR;
            final float p01x = pt[cIdx];
            final float p01y = pt[cIdx + Y_OFFSET];
            final float p11x = cx + THREE_F * ux;
            final float p11y = cy + THREE_F * uy;
            final float p00x = (cx + ONE_F * ux) - TWO_F * vx;
            final float p00y = (cy + ONE_F * uy) - TWO_F * vy;
            final float p10x = p11x - TWO_F * vx;
            final float p10y = p11y - TWO_F * vy;
            final float tx = HALF_F * (sx - ONE_F);
            final float ty = HALF_F * (sy - NEG_TWO_F);
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        } else if (sy >= ONE_F) {
            final int crIdx = (col + row * colPlus1) << SHIFT_PAIR;
            final float p00x = pt[crIdx];
            final float p00y = pt[crIdx + Y_OFFSET];
            final float p10x = (cx + THREE_F * ux) + ONE_F * vx;
            final float p10y = (cy + THREE_F * uy) + ONE_F * vy;
            final float p01x = (cx + ONE_F * ux) + THREE_F * vx;
            final float p01y = (cy + ONE_F * uy) + THREE_F * vy;
            final float p11x = (cx + THREE_F * ux) + THREE_F * vx;
            final float p11y = (cy + THREE_F * uy) + THREE_F * vy;
            final float tx = HALF_F * (sx - ONE_F);
            final float ty = HALF_F * (sy - ONE_F);
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        } else {
            int iy = (int) y;
            if (iy == row) {
                iy = row - CELL_STEP;
            }
            final float tx = HALF_F * (sx - ONE_F);
            final float ty = y - (float) iy;
            final float t0 = (float) iy / fRow;
            final float t1 = (float) (iy + CELL_STEP) / fRow;
            final int idx0 = (col + iy * colPlus1) << SHIFT_PAIR;
            final int idx1 = (col + (iy + CELL_STEP) * colPlus1) << SHIFT_PAIR;
            final float p00x = pt[idx0];
            final float p00y = pt[idx0 + Y_OFFSET];
            final float p01x = pt[idx1];
            final float p01y = pt[idx1 + Y_OFFSET];
            final float p10x = (cx + THREE_F * ux) + t0 * vx;
            final float p10y = (cy + THREE_F * uy) + t0 * vy;
            final float p11x = (cx + THREE_F * ux) + t1 * vx;
            final float p11y = (cy + THREE_F * uy) + t1 * vy;
            interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
        }
    }

    private static void interpolateBottomStrip(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int col,
            final float fCol,
            final float sx,
            final float sy,
            final float x,
            final float[] basis) {
        final float cx = basis[BASIS_CX];
        final float cy = basis[BASIS_CY];
        final float ux = basis[BASIS_UX];
        final float uy = basis[BASIS_UY];
        final float vx = basis[BASIS_VX];
        final float vy = basis[BASIS_VY];
        int ix = (int) x;
        if (ix == col) {
            ix = col - CELL_STEP;
        }
        final float tx = x - (float) ix;
        final float ty = HALF_F * (sy - NEG_TWO_F);
        final float s0 = (float) ix / fCol;
        final float s1 = (float) (ix + CELL_STEP) / fCol;
        final int idx0 = ix << SHIFT_PAIR;
        final int idx1 = (ix + CELL_STEP) << SHIFT_PAIR;
        final float p01x = pt[idx0];
        final float p01y = pt[idx0 + Y_OFFSET];
        final float p11x = pt[idx1];
        final float p11y = pt[idx1 + Y_OFFSET];
        final float p00x = (cx + s0 * ux) - TWO_F * vx;
        final float p00y = (cy + s0 * uy) - TWO_F * vy;
        final float p10x = (cx + s1 * ux) - TWO_F * vx;
        final float p10y = (cy + s1 * uy) - TWO_F * vy;
        interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
    }

    private static void interpolateTopStrip(
            final float[] dst,
            final int outIdx,
            final float[] pt,
            final int col,
            final int row,
            final int colPlus1,
            final float fCol,
            final float sx,
            final float sy,
            final float x,
            final float[] basis) {
        final float cx = basis[BASIS_CX];
        final float cy = basis[BASIS_CY];
        final float ux = basis[BASIS_UX];
        final float uy = basis[BASIS_UY];
        final float vx = basis[BASIS_VX];
        final float vy = basis[BASIS_VY];
        int ix = (int) x;
        if (ix == col) {
            ix = col - CELL_STEP;
        }
        final float tx = x - (float) ix;
        final float ty = HALF_F * (sy - ONE_F);
        final float s0 = (float) ix / fCol;
        final float s1 = (float) (ix + CELL_STEP) / fCol;
        final int rowBase = row * colPlus1;
        final int idx0 = (ix + rowBase) << SHIFT_PAIR;
        final int idx1 = (ix + CELL_STEP + rowBase) << SHIFT_PAIR;
        final float p00x = pt[idx0];
        final float p00y = pt[idx0 + Y_OFFSET];
        final float p10x = pt[idx1];
        final float p10y = pt[idx1 + Y_OFFSET];
        final float p01x = (cx + s0 * ux) + THREE_F * vx;
        final float p01y = (cy + s0 * uy) + THREE_F * vy;
        final float p11x = (cx + s1 * ux) + THREE_F * vx;
        final float p11y = (cy + s1 * uy) + THREE_F * vy;
        interpolateTriangleCell(dst, outIdx, tx, ty, p00x, p00y, p10x, p10y, p01x, p01y, p11x, p11y);
    }

    private static void interpolateTriangleCell(
            final float[] dst,
            final int outIdx,
            final float tx,
            final float ty,
            final float p00x,
            final float p00y,
            final float p10x,
            final float p10y,
            final float p01x,
            final float p01y,
            final float p11x,
            final float p11y) {
        if (tx + ty <= ONE_F) {
            dst[outIdx] = (p00x + (p10x - p00x) * tx) + (p01x - p00x) * ty;
            dst[outIdx + Y_OFFSET] = (p00y + (p10y - p00y) * tx) + (p01y - p00y) * ty;
        } else {
            final float invTx = ONE_F - tx;
            final float invTy = ONE_F - ty;
            dst[outIdx] = (p11x + (p01x - p11x) * invTx) + (p10x - p11x) * invTy;
            dst[outIdx + Y_OFFSET] = (p11y + (p01y - p11y) * invTx) + (p10y - p11y) * invTy;
        }
    }

    private static void computeCornerBasis(
            final float[] pt, final int col, final int row, final int colPlus1, final float[] basis) {
        final int p00Idx = ORIGIN_INDEX;
        final int pC0Idx = col << SHIFT_PAIR;
        final int p0RIdx = (row * colPlus1) << SHIFT_PAIR;
        final int pCRIdx = (col + row * colPlus1) << SHIFT_PAIR;

        final float cxBase = QUARTER_F * (((pt[p00Idx] + pt[pC0Idx]) + pt[p0RIdx]) + pt[pCRIdx]);
        final float cyBase = QUARTER_F
                * (((pt[p00Idx + Y_OFFSET] + pt[pC0Idx + Y_OFFSET]) + pt[p0RIdx + Y_OFFSET]) + pt[pCRIdx + Y_OFFSET]);
        final float dx1 = pt[pCRIdx] - pt[p00Idx];
        final float dy1 = pt[pCRIdx + Y_OFFSET] - pt[p00Idx + Y_OFFSET];
        final float dx2 = pt[pC0Idx] - pt[p0RIdx];
        final float dy2 = pt[pC0Idx + Y_OFFSET] - pt[p0RIdx + Y_OFFSET];
        final float ux = (dx1 + dx2) * HALF_F;
        final float uy = (dy1 + dy2) * HALF_F;
        final float vx = (dx1 - dx2) * HALF_F;
        final float vy = (dy1 - dy2) * HALF_F;
        basis[BASIS_CX] = cxBase - HALF_F * (ux + vx);
        basis[BASIS_CY] = cyBase - HALF_F * (uy + vy);
        basis[BASIS_UX] = ux;
        basis[BASIS_UY] = uy;
        basis[BASIS_VX] = vx;
        basis[BASIS_VY] = vy;
    }

    // Invoked by bytecode-instrumented warp-grid border fallback path.
    @SuppressWarnings("unused")
    private float[] handleBorderGrid(
            final Object warpGridA, final float px, final float py, final Object targetPt, final float[] out) {
        final ThreadState state = threadState.get();
        try {
            return solveBorderGrid(warpGridA, px, py, targetPt, out, state);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            state.stats.failures++;
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(OOB_HANDLER_FAILED_ERROR, failure);
        }
    }

    private float[] solveBorderGrid(
            final Object warpGridA,
            final float px,
            final float py,
            final Object targetPt,
            final float[] out,
            final ThreadState state)
            throws Throwable {
        final float[] packed = resolveBorderQuads(warpGridA);
        final boolean hasTarget = targetPt != null;
        final float targetX = hasTarget ? (float) borderHandles.vecGetX.invokeExact(targetPt) : ZERO_F;
        final float targetY = hasTarget ? (float) borderHandles.vecGetY.invokeExact(targetPt) : ZERO_F;
        final float[] cellUv = state.uvScratch;
        float bestU = Float.NaN;
        float bestV = ZERO_F;
        float bestDistSq = ZERO_F;

        for (int base = 0; base < packed.length; base += BORDER_QUAD_STRIDE) {
            if (!(px >= packed[base + QUAD_MIN_X]
                    && px <= packed[base + QUAD_MAX_X]
                    && py >= packed[base + QUAD_MIN_Y]
                    && py <= packed[base + QUAD_MAX_Y])) {
                continue;
            }
            if (!solveCellBarycentric(
                    px,
                    py,
                    packed[base + QUAD_P00_X],
                    packed[base + QUAD_P00_Y],
                    packed[base + QUAD_P10_X],
                    packed[base + QUAD_P10_Y],
                    packed[base + QUAD_P01_X],
                    packed[base + QUAD_P01_Y],
                    packed[base + QUAD_P11_X],
                    packed[base + QUAD_P11_Y],
                    cellUv)) {
                continue;
            }
            final float fVal = packed[base + QUAD_U0];
            final float gVal = packed[base + QUAD_V0];
            final float u = fVal + (packed[base + QUAD_U1] - fVal) * cellUv[0];
            final float v = gVal + (packed[base + QUAD_V1] - gVal) * cellUv[1];
            if (!hasTarget) {
                out[0] = u;
                out[1] = v;
                return out;
            }
            final float dx = targetX - u;
            final float dy = targetY - v;
            final float distSq = dx * dx + dy * dy;
            if (Float.isNaN(bestU) || bestDistSq > distSq) {
                bestU = u;
                bestV = v;
                bestDistSq = distSq;
            }
        }
        if (!Float.isNaN(bestU)) {
            out[0] = bestU;
            out[1] = bestV;
            return out;
        }
        return solveAffineFallback(warpGridA, px, py, out);
    }

    private float[] resolveBorderQuads(final Object warpGridA) throws Throwable {
        final List<?> items = (List<?>) (Object) borderHandles.borderListGetter.invokeExact(warpGridA);
        final int count = items.size();
        final long timestamp = (long) borderHandles.borderTimestampGetter.invokeExact(warpGridA);
        final int steps = (int) borderHandles.borderStepsGetter.invokeExact(warpGridA);
        final Object first = count > 0 ? items.get(0) : null;
        final Object last = count > 0 ? items.get(count - 1) : null;

        final BorderCacheSlot[] ring = borderCache.get();
        for (int i = 0; i < ring.length; i++) {
            final BorderCacheSlot slot = ring[i];
            if (slot != null && slot.matches(items, count, timestamp, steps, first, last)) {
                if (i > 0) {
                    System.arraycopy(ring, 0, ring, 1, i);
                    ring[0] = slot;
                }
                return slot.packedQuads;
            }
        }
        final float[] packed = packBorderItems(items, count);
        BorderCacheSlot recycled = ring[ring.length - 1];
        System.arraycopy(ring, 0, ring, 1, ring.length - 1);
        if (recycled == null) {
            recycled = new BorderCacheSlot();
        }
        recycled.reset(items, count, timestamp, steps, first, last, packed);
        ring[0] = recycled;
        return packed;
    }

    private float[] packBorderItems(final List<?> items, final int count) throws Throwable {
        final float[] packed = new float[count * BORDER_QUAD_STRIDE];
        for (int k = 0; k < count; k++) {
            final Object item = items.get(k);
            final Object v0 = (Object) borderHandles.itemBGetter.invokeExact(item);
            final Object v1 = (Object) borderHandles.itemCGetter.invokeExact(item);
            final Object v2 = (Object) borderHandles.itemDGetter.invokeExact(item);
            final Object v3 = (Object) borderHandles.itemEGetter.invokeExact(item);
            final float x0 = (float) borderHandles.vecGetX.invokeExact(v0);
            final float y0 = (float) borderHandles.vecGetY.invokeExact(v0);
            final float x1 = (float) borderHandles.vecGetX.invokeExact(v1);
            final float y1 = (float) borderHandles.vecGetY.invokeExact(v1);
            final float x2 = (float) borderHandles.vecGetX.invokeExact(v2);
            final float y2 = (float) borderHandles.vecGetY.invokeExact(v2);
            final float x3 = (float) borderHandles.vecGetX.invokeExact(v3);
            final float y3 = (float) borderHandles.vecGetY.invokeExact(v3);

            float minX = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            if (x0 < minX) minX = x0;
            if (x0 > maxX) maxX = x0;
            if (x1 < minX) minX = x1;
            if (x1 > maxX) maxX = x1;
            if (x2 < minX) minX = x2;
            if (x2 > maxX) maxX = x2;
            if (x3 < minX) minX = x3;
            if (x3 > maxX) maxX = x3;
            final float padX = (maxX - minX) * AABB_PAD_RATIO + AABB_PAD_MIN;

            float minY = Float.POSITIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            if (y0 < minY) minY = y0;
            if (y0 > maxY) maxY = y0;
            if (y1 < minY) minY = y1;
            if (y1 > maxY) maxY = y1;
            if (y2 < minY) minY = y2;
            if (y2 > maxY) maxY = y2;
            if (y3 < minY) minY = y3;
            if (y3 > maxY) maxY = y3;
            final float padY = (maxY - minY) * AABB_PAD_RATIO + AABB_PAD_MIN;

            final int base = k * BORDER_QUAD_STRIDE;
            packed[base + QUAD_P00_X] = x0;
            packed[base + QUAD_P00_Y] = y0;
            packed[base + QUAD_P10_X] = x1;
            packed[base + QUAD_P10_Y] = y1;
            packed[base + QUAD_P01_X] = x2;
            packed[base + QUAD_P01_Y] = y2;
            packed[base + QUAD_P11_X] = x3;
            packed[base + QUAD_P11_Y] = y3;
            packed[base + QUAD_U0] = (float) borderHandles.itemFGetter.invokeExact(item);
            packed[base + QUAD_V0] = (float) borderHandles.itemGGetter.invokeExact(item);
            packed[base + QUAD_U1] = (float) borderHandles.itemHGetter.invokeExact(item);
            packed[base + QUAD_V1] = (float) borderHandles.itemIGetter.invokeExact(item);
            packed[base + QUAD_MIN_X] = minX - padX;
            packed[base + QUAD_MAX_X] = maxX + padX;
            packed[base + QUAD_MIN_Y] = minY - padY;
            packed[base + QUAD_MAX_Y] = maxY + padY;
        }
        return packed;
    }

    private static boolean solveCellBarycentric(
            final float px,
            final float py,
            final float x0,
            final float y0,
            final float x1,
            final float y1,
            final float x2,
            final float y2,
            final float x3,
            final float y3,
            final float[] outUv) {
        float vx = x1 - x0;
        float vy = y1 - y0;
        float ux = x2 - x0;
        float uy = y2 - y0;
        float det = vx * uy - ux * vy;
        if (det != ZERO_F) {
            final float dx = px - x0;
            final float dy = py - y0;
            final float tx = (dx * uy - dy * ux) / det;
            final float ty = (dy * vx - dx * vy) / det;
            if (tx > NEG_BARYCENTRIC_EPS && ty > NEG_BARYCENTRIC_EPS && tx + ty < ONE_PLUS_BARYCENTRIC_EPS) {
                outUv[0] = clamp01(tx);
                outUv[1] = clamp01(ty);
                return true;
            }
        }
        vx = x2 - x3;
        vy = y2 - y3;
        ux = x1 - x3;
        uy = y1 - y3;
        det = vx * uy - ux * vy;
        if (det != ZERO_F) {
            final float dx = px - x3;
            final float dy = py - y3;
            final float tx = (dx * uy - dy * ux) / det;
            final float ty = (dy * vx - dx * vy) / det;
            if (tx > NEG_BARYCENTRIC_EPS && ty > NEG_BARYCENTRIC_EPS && tx + ty < ONE_PLUS_BARYCENTRIC_EPS) {
                outUv[0] = clamp01(ONE_F - tx);
                outUv[1] = clamp01(ONE_F - ty);
                return true;
            }
        }
        return false;
    }

    private static float clamp01(final float value) {
        if (value < ZERO_F) {
            return ZERO_F;
        }
        return Math.min(value, ONE_F);
    }

    private float[] solveAffineFallback(final Object warpGridA, final float px, final float py, final float[] out)
            throws Throwable {
        final Object dVec = (Object) borderHandles.borderDGetter.invokeExact(warpGridA);
        final Object eVec = (Object) borderHandles.borderEGetter.invokeExact(warpGridA);
        final Object fVec = (Object) borderHandles.borderFGetter.invokeExact(warpGridA);
        final float ex = (float) borderHandles.vecGetX.invokeExact(eVec);
        final float ey = (float) borderHandles.vecGetY.invokeExact(eVec);
        final float fx = (float) borderHandles.vecGetX.invokeExact(fVec);
        final float fy = (float) borderHandles.vecGetY.invokeExact(fVec);
        final float det = (-fx) * ey + fy * ex;
        if (det == ZERO_F) {
            return null;
        }
        final float dx = px - (float) borderHandles.vecGetX.invokeExact(dVec);
        final float dy = py - (float) borderHandles.vecGetY.invokeExact(dVec);
        out[0] = (dx * fy - dy * fx) / det;
        out[1] = (dy * ex - dx * ey) / det;
        return out;
    }

    private static final class BorderCacheSlot {
        private WeakReference<List<?>> listRef;
        private WeakReference<Object> firstRef;
        private WeakReference<Object> lastRef;
        private int count;
        private long timestamp;
        private int steps;
        private float[] packedQuads;

        private boolean matches(
                final List<?> items,
                final int count,
                final long timestamp,
                final int steps,
                final Object first,
                final Object last) {
            return this.count == count
                    && this.timestamp == timestamp
                    && this.steps == steps
                    && listRef != null
                    && listRef.get() == items
                    && (first == null ? firstRef == null : (firstRef != null && firstRef.get() == first))
                    && (last == null ? lastRef == null : (lastRef != null && lastRef.get() == last));
        }

        private void reset(
                final List<?> items,
                final int count,
                final long timestamp,
                final int steps,
                final Object first,
                final Object last,
                final float[] packedQuads) {
            this.listRef = new WeakReference<>(items);
            this.firstRef = first == null ? null : new WeakReference<>(first);
            this.lastRef = last == null ? null : new WeakReference<>(last);
            this.count = count;
            this.timestamp = timestamp;
            this.steps = steps;
            this.packedQuads = packedQuads;
        }
    }

    private record BorderGridHandles(
            MethodHandle vecGetX,
            MethodHandle vecGetY,
            MethodHandle borderListGetter,
            MethodHandle borderTimestampGetter,
            MethodHandle borderStepsGetter,
            MethodHandle borderDGetter,
            MethodHandle borderEGetter,
            MethodHandle borderFGetter,
            MethodHandle itemBGetter,
            MethodHandle itemCGetter,
            MethodHandle itemDGetter,
            MethodHandle itemEGetter,
            MethodHandle itemFGetter,
            MethodHandle itemGGetter,
            MethodHandle itemHGetter,
            MethodHandle itemIGetter) {

        private static final String GVEC_DESC = "L" + WarpGridInterpolationTarget.GVECTOR2_OWNER + ";";
        private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
        private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
        private static final MethodType OBJ_TO_LONG = MethodType.methodType(long.class, Object.class);

        private static BorderGridHandles bind(final ClassLoader loader) throws ReflectiveOperationException {
            final Class<?> vecCls = HostHandles.load(loader, WarpGridInterpolationTarget.GVECTOR2_OWNER);
            final Class<?> borderCls = HostHandles.load(loader, WarpGridInterpolationTarget.BORDER_GRID_OWNER);
            final Class<?> itemCls = HostHandles.load(loader, WarpGridInterpolationTarget.BORDER_GRID_ITEM_OWNER);
            return new BorderGridHandles(
                    HostHandles.virtual(vecCls, "getX", "()F", OBJ_TO_FLOAT),
                    HostHandles.virtual(vecCls, "getY", "()F", OBJ_TO_FLOAT),
                    HostHandles.getter(
                            borderCls, OptimizationDeformHostNames.BORDER_FIELD_I, "Ljava/util/ArrayList;", OBJ_TO_OBJ),
                    HostHandles.getter(borderCls, OptimizationDeformHostNames.BORDER_FIELD_G, "J", OBJ_TO_LONG),
                    HostHandles.getter(borderCls, OptimizationDeformHostNames.BORDER_FIELD_C, "I", OBJ_TO_INT),
                    HostHandles.getter(borderCls, OptimizationDeformHostNames.BORDER_FIELD_D, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(borderCls, OptimizationDeformHostNames.BORDER_FIELD_E, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(borderCls, OptimizationDeformHostNames.BORDER_FIELD_F, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_B, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_C, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_D, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_E, GVEC_DESC, OBJ_TO_OBJ),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_F, "F", OBJ_TO_FLOAT),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_G, "F", OBJ_TO_FLOAT),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_H, "F", OBJ_TO_FLOAT),
                    HostHandles.getter(itemCls, OptimizationDeformHostNames.ITEM_FIELD_I, "F", OBJ_TO_FLOAT));
        }
    }

    private static final class ThreadStats {
        final WeakReference<Thread> owner = new WeakReference<>(Thread.currentThread());
        long oobTailCalls;
        long oobPoints;
        long inBoundsFallbackPoints;
        long failures;

        boolean isDead() {
            final Thread thread = owner.get();
            return thread == null || !thread.isAlive();
        }
    }

    private static final class ThreadState {
        final ThreadStats stats = new ThreadStats();
        final float[] basis = new float[BASIS_LENGTH];
        final float[] uvScratch = new float[UV_SCRATCH_LENGTH];
    }
}
