package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;

/**
 * Accelerates {@code com.live2d.cubism.doc.model.drawable.artMesh.subdivision.SubdivisionUtils}
 * by replacing O(div) index loops, polymorphic {@code MethodHandle.invoke} calls, and per-vertex
 * host {@code deformer.transform} lookups with signature-erased {@code invokeExact} bindings and
 * direct primitive-array interpolation.
 */
public final class SubdivisionUtilsAccelerator {

    private static final int TRIANGLE_STRIDE = 3;
    private static final int VERTEX_STRIDE = 2;
    private static final int DEFAULT_TRANSFORM_FLAGS = 0;
    private static final int MAX_HANDLE_VERTEX_INDEX = 268_435_455;
    private static final int MAX_CELLS_PER_TRIANGLE = 32;
    private static final int MAX_TRIS_PER_CELL = 32;
    private static final float BEZIER_THREE = 3.0f;
    private static final float INV_BEZIER_THREE = 1.0f / 3.0f;
    private static final float BARYCENTRIC_SUM_EPS = 1.0e-5f;
    private static final double DEGENERATE_AREA_EPS = 1.0e-10;
    private static final double DEGENERATE_REL_EPS = 1.0e-6;
    private static final double MIN_DOMAIN_SPAN = 1.0e-5;
    private static final int HANDLE_BUF_LEN = 2;

    private static final String SUBDIV_DEFORMER_CLASS = OptimizationHostNames.SUBDIV_DEFORMER_CLASS;
    private static final String SUBDIV_HANDLE_MAP_FIELD = OptimizationHostNames.SUBDIV_DEFORMER_HANDLE_MAP_FIELD;
    private static final String SUBDIV_HANDLE_ENTRY_CLASS = OptimizationHostNames.SUBDIV_HANDLE_ENTRY_CLASS;
    private static final String SUBDIV_HANDLE_GET_VECTOR = OptimizationHostNames.SUBDIV_HANDLE_GET_VECTOR;
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String GET_POSITIONS = "getPositions";
    private static final String GET_INDICES = "getIndices";
    private static final String GET_UVS = "getUvs";
    private static final String SET_UVS = "setUvs";
    private static final String SET_POSITIONS = "setPositions";
    private static final String SET_INDICES = "setIndices";
    private static final String GET_POSITIONS_BUFFER = "getPositionsBuffer";
    private static final String GET_UVS_BUFFER = "getUvsBuffer";
    private static final String GET_INDICES_BUFFER = "getIndicesBuffer";
    private static final String MARK_BUFFER_UPDATED = OptimizationHostNames.MARK_BUFFER_UPDATED;
    private static final String DEFORMER_APPLY_FORM = OptimizationHostNames.DEFORMER_APPLY_FORM;
    private static final String DEFORMER_TRANSFORM = "transform";
    private static final String SET_X = "setX";
    private static final String SET_Y = "setY";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";

    private static final ClassValue<HostBindings> BINDINGS = new ClassValue<>() {
        @Override
        protected HostBindings computeValue(final Class<?> sourceClass) {
            return resolveBindings(sourceClass);
        }
    };

    private SubdivisionUtilsAccelerator() {}

    /**
     * Computes the triangular grid vertex offset in O(1) time.
     *
     * @param divisions subdivision count per edge
     * @param row row index
     * @param col column index
     * @return flat local vertex index matching {@code SubdivisionUtils.a(int, int, int)}
     */
    public static int triangleVertexIndex(final int divisions, final int row, final int col) {
        if (row <= 0) {
            return col;
        }
        return row * (divisions + 1) - ((row * (row - 1)) / 2) + col;
    }

    /**
     * Populates a subdivided GL mesh directly from primitive arrays without intermediate boxing.
     *
     * <p>For non-degenerate, non-overlapping source meshes with valid {@code formPositions},
     * evaluates deformed vertex coordinates directly in primitive {@code float} math (linear
     * barycentric interpolation when undeformed, or exact Cubism cubic Bezier subdivision from the
     * deformer's precomputed edge-tangent map when deformed), completely bypassing per-vertex
     * {@code deformer.transform} and {@code PointInTriangle} lookups. Degenerate, self-overlapping,
     * or malformed topologies fall back to the signature-erased {@code invokeExact} host
     * {@code deformer.transform} path.
     *
     * @param source host {@code CArtMeshSource}
     * @param artMesh host {@code CArtMesh}
     * @param form host {@code CArtMeshForm}
     * @param glMesh host {@code com.live2d.graphics3d.mesh.a}
     * @param divisions subdivision count per edge
     * @return {@code true} when acceleration succeeded, or {@code false} to fall back
     */
    public static boolean tryBuildSubdividedMesh(
            final Object source, final Object artMesh, final Object form, final Object glMesh, final int divisions) {
        if (source == null || artMesh == null || form == null || glMesh == null || divisions <= 0) {
            return false;
        }
        final HostBindings bindings = BINDINGS.get(source.getClass());
        if (bindings == null) {
            return false;
        }
        try {
            final float[] srcPositions = (float[]) bindings.sourceGetPositions.invokeExact(source);
            final int[] srcIndices = (int[]) bindings.sourceGetIndices.invokeExact(source);
            final float[] srcUvs = (float[]) bindings.sourceGetUvs.invokeExact(source);
            final float[] formPositions = (float[]) bindings.formGetPositions.invokeExact(form);
            if (srcPositions == null || srcIndices == null || srcUvs == null || formPositions == null) {
                return false;
            }
            final int triCount = srcIndices.length / TRIANGLE_STRIDE;
            final int pointsPerTri = ((divisions + 1) * (divisions + 2)) / 2;
            final long totalPointsLong = (long) triCount * pointsPerTri;
            final long totalIndicesLong = (long) triCount * divisions * divisions * TRIANGLE_STRIDE;
            if (totalPointsLong > Integer.MAX_VALUE / VERTEX_STRIDE || totalIndicesLong > Integer.MAX_VALUE) {
                return false;
            }
            final int totalPoints = (int) totalPointsLong;
            final int totalIndices = (int) totalIndicesLong;
            final int vertexCount = Math.min(srcPositions.length, srcUvs.length) / VERTEX_STRIDE;

            final float[] outUvs = new float[totalPoints * VERTEX_STRIDE];
            final float[] outPositions = new float[totalPoints * VERTEX_STRIDE];
            final int[] outIndices = new int[totalIndices];

            if (triCount > 0) {
                if (!validateSourceIndices(srcIndices, triCount, vertexCount)) {
                    return false;
                }
                final float[] weights = new float[divisions + 1];
                final float invDiv = (float) divisions;
                for (int s = 0; s <= divisions; s++) {
                    weights[s] = (float) s / invDiv;
                }
                final int localIndicesPerTri = divisions * divisions * TRIANGLE_STRIDE;
                final int[] localPattern = buildLocalTrianglePattern(divisions, localIndicesPerTri);

                final boolean safeGeometry =
                        canUseDirectInterpolation(srcPositions, formPositions, srcIndices, triCount, vertexCount);
                if (safeGeometry && Arrays.equals(srcPositions, formPositions)) {
                    subdivideLinearDirect(
                            srcUvs,
                            formPositions,
                            srcIndices,
                            triCount,
                            divisions,
                            weights,
                            localPattern,
                            localIndicesPerTri,
                            outUvs,
                            outPositions,
                            outIndices);
                } else if (safeGeometry && bindings.canReadHandleMap()) {
                    final Object deformer = bindings.deformerCtor.invokeExact(srcPositions, srcIndices, VERTEX_STRIDE);
                    bindings.deformerApplyForm.invokeExact(deformer, formPositions);
                    final Map<?, ?> handleMap = (Map<?, ?>) bindings.deformerGetHandleMap.invokeExact(deformer);
                    if (handleMap != null) {
                        if (handleMap.isEmpty()) {
                            subdivideLinearDirect(
                                    srcUvs,
                                    formPositions,
                                    srcIndices,
                                    triCount,
                                    divisions,
                                    weights,
                                    localPattern,
                                    localIndicesPerTri,
                                    outUvs,
                                    outPositions,
                                    outIndices);
                        } else {
                            subdivideBezierDirect(
                                    bindings,
                                    handleMap,
                                    srcUvs,
                                    formPositions,
                                    srcIndices,
                                    triCount,
                                    divisions,
                                    weights,
                                    localPattern,
                                    localIndicesPerTri,
                                    outUvs,
                                    outPositions,
                                    outIndices);
                        }
                    } else {
                        subdivideWithHostDeformer(
                                bindings,
                                deformer,
                                srcPositions,
                                srcUvs,
                                srcIndices,
                                triCount,
                                divisions,
                                weights,
                                localPattern,
                                localIndicesPerTri,
                                outUvs,
                                outPositions,
                                outIndices);
                    }
                } else {
                    final Object deformer = bindings.deformerCtor.invokeExact(srcPositions, srcIndices, VERTEX_STRIDE);
                    bindings.deformerApplyForm.invokeExact(deformer, formPositions);
                    subdivideWithHostDeformer(
                            bindings,
                            deformer,
                            srcPositions,
                            srcUvs,
                            srcIndices,
                            triCount,
                            divisions,
                            weights,
                            localPattern,
                            localIndicesPerTri,
                            outUvs,
                            outPositions,
                            outIndices);
                }
            }

            bindings.glMeshSetUvs.invokeExact(glMesh, outUvs);
            bindings.glMeshSetPositions.invokeExact(glMesh, outPositions);
            bindings.glMeshSetIndices.invokeExact(glMesh, outIndices);
            final Object posBuf = bindings.glMeshGetPosBuffer.invokeExact(glMesh);
            final Object uvsBuf = bindings.glMeshGetUvsBuffer.invokeExact(glMesh);
            final Object idxBuf = bindings.glMeshGetIdxBuffer.invokeExact(glMesh);
            bindings.floatBufMarkUpdated.invokeExact(posBuf);
            bindings.floatBufMarkUpdated.invokeExact(uvsBuf);
            bindings.intBufMarkUpdated.invokeExact(idxBuf);
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static boolean validateSourceIndices(final int[] srcIndices, final int triCount, final int vertexCount) {
        final int limit = triCount * TRIANGLE_STRIDE;
        for (int idx = 0; idx < limit; idx++) {
            final int v = srcIndices[idx];
            if (v < 0 || v >= vertexCount) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks in near-linear O(T) time whether every source triangle is non-degenerate, finite,
     * has valid {@code formPositions} bounds, and has no open-interior overlap with any other
     * source triangle.
     */
    static boolean canUseDirectInterpolation(
            final float[] srcPositions,
            final float[] formPositions,
            final int[] srcIndices,
            final int triCount,
            final int vertexCount) {
        if (formPositions.length != srcPositions.length || formPositions.length < vertexCount * VERTEX_STRIDE) {
            return false;
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            if (i0 == i1
                    || i1 == i2
                    || i0 == i2
                    || i0 >= MAX_HANDLE_VERTEX_INDEX
                    || i1 >= MAX_HANDLE_VERTEX_INDEX
                    || i2 >= MAX_HANDLE_VERTEX_INDEX) {
                return false;
            }
            final int o0 = i0 * VERTEX_STRIDE;
            final int o1 = i1 * VERTEX_STRIDE;
            final int o2 = i2 * VERTEX_STRIDE;
            final float x0 = srcPositions[o0];
            final float y0 = srcPositions[o0 + 1];
            final float x1 = srcPositions[o1];
            final float y1 = srcPositions[o1 + 1];
            final float x2 = srcPositions[o2];
            final float y2 = srcPositions[o2 + 1];
            if (!Float.isFinite(x0)
                    || !Float.isFinite(y0)
                    || !Float.isFinite(x1)
                    || !Float.isFinite(y1)
                    || !Float.isFinite(x2)
                    || !Float.isFinite(y2)
                    || !Float.isFinite(formPositions[o0])
                    || !Float.isFinite(formPositions[o0 + 1])
                    || !Float.isFinite(formPositions[o1])
                    || !Float.isFinite(formPositions[o1 + 1])
                    || !Float.isFinite(formPositions[o2])
                    || !Float.isFinite(formPositions[o2 + 1])) {
                return false;
            }
            final double dx1 = (double) x1 - x0;
            final double dy1 = (double) y1 - y0;
            final double dx2 = (double) x2 - x0;
            final double dy2 = (double) y2 - y0;
            final double dx3 = (double) x2 - x1;
            final double dy3 = (double) y2 - y1;
            final double absCross = Math.abs(dx1 * dy2 - dy1 * dx2);
            final double maxEdgeSq =
                    Math.max(dx1 * dx1 + dy1 * dy1, Math.max(dx2 * dx2 + dy2 * dy2, dx3 * dx3 + dy3 * dy3));
            if (absCross <= DEGENERATE_AREA_EPS || absCross <= maxEdgeSq * DEGENERATE_REL_EPS) {
                return false;
            }
            final double tMinX = Math.min(x0, Math.min(x1, x2));
            final double tMaxX = Math.max(x0, Math.max(x1, x2));
            final double tMinY = Math.min(y0, Math.min(y1, y2));
            final double tMaxY = Math.max(y0, Math.max(y1, y2));
            if (tMinX < minX) {
                minX = tMinX;
            }
            if (tMaxX > maxX) {
                maxX = tMaxX;
            }
            if (tMinY < minY) {
                minY = tMinY;
            }
            if (tMaxY > maxY) {
                maxY = tMaxY;
            }
        }
        if (triCount <= 1) {
            return true;
        }
        return !hasSelfOverlappingTriangles(srcPositions, srcIndices, triCount, minX, minY, maxX, maxY);
    }

    private static boolean hasSelfOverlappingTriangles(
            final float[] srcPositions,
            final int[] srcIndices,
            final int triCount,
            final double minX,
            final double minY,
            final double maxX,
            final double maxY) {
        final double spanX = Math.max(maxX - minX, MIN_DOMAIN_SPAN);
        final double spanY = Math.max(maxY - minY, MIN_DOMAIN_SPAN);
        final int[] dims = MeshArrayFingerprint.gridDimensions(spanX, spanY, triCount);
        final int gridW = dims[0];
        final int gridH = dims[1];
        final int cellCount = gridW * gridH;
        final double invCellX = gridW / spanX;
        final double invCellY = gridH / spanY;

        final int[] cellCounts = new int[cellCount];
        final int[] triBounds = new int[triCount * 4];
        int totalRefs = 0;

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int o0 = srcIndices[base] * VERTEX_STRIDE;
            final int o1 = srcIndices[base + 1] * VERTEX_STRIDE;
            final int o2 = srcIndices[base + 2] * VERTEX_STRIDE;
            final float x0 = srcPositions[o0];
            final float y0 = srcPositions[o0 + 1];
            final float x1 = srcPositions[o1];
            final float y1 = srcPositions[o1 + 1];
            final float x2 = srcPositions[o2];
            final float y2 = srcPositions[o2 + 1];

            final int cx0 = clampCell((int) Math.floor((Math.min(x0, Math.min(x1, x2)) - minX) * invCellX), gridW - 1);
            final int cx1 = clampCell((int) Math.floor((Math.max(x0, Math.max(x1, x2)) - minX) * invCellX), gridW - 1);
            final int cy0 = clampCell((int) Math.floor((Math.min(y0, Math.min(y1, y2)) - minY) * invCellY), gridH - 1);
            final int cy1 = clampCell((int) Math.floor((Math.max(y0, Math.max(y1, y2)) - minY) * invCellY), gridH - 1);

            final int spannedCells = (cx1 - cx0 + 1) * (cy1 - cy0 + 1);
            if (spannedCells > MAX_CELLS_PER_TRIANGLE) {
                return true;
            }
            final int tb = t * 4;
            triBounds[tb] = cx0;
            triBounds[tb + 1] = cx1;
            triBounds[tb + 2] = cy0;
            triBounds[tb + 3] = cy1;
            for (int cy = cy0; cy <= cy1; cy++) {
                final int row = cy * gridW;
                for (int cx = cx0; cx <= cx1; cx++) {
                    final int next = ++cellCounts[row + cx];
                    if (next > MAX_TRIS_PER_CELL) {
                        return true;
                    }
                    totalRefs++;
                }
            }
        }

        final int[] cellOffsets = new int[cellCount + 1];
        for (int c = 0; c < cellCount; c++) {
            cellOffsets[c + 1] = cellOffsets[c] + cellCounts[c];
        }
        final int[] cellWrite = Arrays.copyOf(cellOffsets, cellCount);
        final int[] cellTris = new int[totalRefs];
        for (int t = 0; t < triCount; t++) {
            final int tb = t * 4;
            final int cx0 = triBounds[tb];
            final int cx1 = triBounds[tb + 1];
            final int cy0 = triBounds[tb + 2];
            final int cy1 = triBounds[tb + 3];
            for (int cy = cy0; cy <= cy1; cy++) {
                final int row = cy * gridW;
                for (int cx = cx0; cx <= cx1; cx++) {
                    final int cell = row + cx;
                    cellTris[cellWrite[cell]++] = t;
                }
            }
        }

        for (int c = 0; c < cellCount; c++) {
            final int start = cellOffsets[c];
            final int end = cellOffsets[c + 1];
            for (int a = start; a < end; a++) {
                final int triA = cellTris[a];
                for (int b = a + 1; b < end; b++) {
                    final int triB = cellTris[b];
                    if (trianglesInteriorOverlap(srcPositions, srcIndices, triA, triB)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int clampCell(final int cell, final int maxCell) {
        if (cell < 0) {
            return 0;
        }
        return Math.min(cell, maxCell);
    }

    /**
     * Tests whether two non-degenerate 2D triangles have intersecting open interiors via exact
     * double-precision Separating Axis Theorem (SAT). Adjacent triangles sharing a vertex or edge
     * return {@code false}.
     */
    private static boolean trianglesInteriorOverlap(
            final float[] pos, final int[] indices, final int triA, final int triB) {
        final int aBase = triA * TRIANGLE_STRIDE;
        final int bBase = triB * TRIANGLE_STRIDE;
        final int a0 = indices[aBase] * VERTEX_STRIDE;
        final int a1 = indices[aBase + 1] * VERTEX_STRIDE;
        final int a2 = indices[aBase + 2] * VERTEX_STRIDE;
        final int b0 = indices[bBase] * VERTEX_STRIDE;
        final int b1 = indices[bBase + 1] * VERTEX_STRIDE;
        final int b2 = indices[bBase + 2] * VERTEX_STRIDE;

        final double ax0 = pos[a0];
        final double ay0 = pos[a0 + 1];
        double ax1 = pos[a1];
        double ay1 = pos[a1 + 1];
        double ax2 = pos[a2];
        double ay2 = pos[a2 + 1];

        final double bx0 = pos[b0];
        final double by0 = pos[b0 + 1];
        double bx1 = pos[b1];
        double by1 = pos[b1 + 1];
        double bx2 = pos[b2];
        double by2 = pos[b2 + 1];

        // Quick AABB open-interior reject.
        if (Math.max(ax0, Math.max(ax1, ax2)) <= Math.min(bx0, Math.min(bx1, bx2))
                || Math.max(bx0, Math.max(bx1, bx2)) <= Math.min(ax0, Math.min(ax1, ax2))
                || Math.max(ay0, Math.max(ay1, ay2)) <= Math.min(by0, Math.min(by1, by2))
                || Math.max(by0, Math.max(by1, by2)) <= Math.min(ay0, Math.min(ay1, ay2))) {
            return false;
        }

        // Normalize both triangles to CCW orientation so interior lies strictly left of each edge.
        if (orient2d(ax0, ay0, ax1, ay1, ax2, ay2) < 0.0) {
            final double tx = ax1;
            final double ty = ay1;
            ax1 = ax2;
            ay1 = ay2;
            ax2 = tx;
            ay2 = ty;
        }
        if (orient2d(bx0, by0, bx1, by1, bx2, by2) < 0.0) {
            final double tx = bx1;
            final double ty = by1;
            bx1 = bx2;
            by1 = by2;
            bx2 = tx;
            by2 = ty;
        }

        if (isSeparatingEdge(ax0, ay0, ax1, ay1, bx0, by0, bx1, by1, bx2, by2)
                || isSeparatingEdge(ax1, ay1, ax2, ay2, bx0, by0, bx1, by1, bx2, by2)
                || isSeparatingEdge(ax2, ay2, ax0, ay0, bx0, by0, bx1, by1, bx2, by2)
                || isSeparatingEdge(bx0, by0, bx1, by1, ax0, ay0, ax1, ay1, ax2, ay2)
                || isSeparatingEdge(bx1, by1, bx2, by2, ax0, ay0, ax1, ay1, ax2, ay2)
                || isSeparatingEdge(bx2, by2, bx0, by0, ax0, ay0, ax1, ay1, ax2, ay2)) {
            return false;
        }
        return true;
    }

    private static boolean isSeparatingEdge(
            final double px,
            final double py,
            final double qx,
            final double qy,
            final double vx0,
            final double vy0,
            final double vx1,
            final double vy1,
            final double vx2,
            final double vy2) {
        return orient2d(px, py, qx, qy, vx0, vy0) <= 0.0
                && orient2d(px, py, qx, qy, vx1, vy1) <= 0.0
                && orient2d(px, py, qx, qy, vx2, vy2) <= 0.0;
    }

    private static double orient2d(
            final double ax, final double ay, final double bx, final double by, final double cx, final double cy) {
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    }

    private static void subdivideLinearDirect(
            final float[] srcUvs,
            final float[] formPositions,
            final int[] srcIndices,
            final int triCount,
            final int divisions,
            final float[] weights,
            final int[] localPattern,
            final int localIndicesPerTri,
            final float[] outUvs,
            final float[] outPositions,
            final int[] outIndices) {
        int vertCursor = 0;
        int idxCursor = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int o0 = srcIndices[base] * VERTEX_STRIDE;
            final int o1 = srcIndices[base + 1] * VERTEX_STRIDE;
            final int o2 = srcIndices[base + 2] * VERTEX_STRIDE;
            final int baseVertex = vertCursor;

            final float u0 = srcUvs[o0];
            final float v0 = srcUvs[o0 + 1];
            final float u1 = srcUvs[o1];
            final float v1 = srcUvs[o1 + 1];
            final float u2 = srcUvs[o2];
            final float v2 = srcUvs[o2 + 1];

            final float fx0 = formPositions[o0];
            final float fy0 = formPositions[o0 + 1];
            final float fx1 = formPositions[o1];
            final float fy1 = formPositions[o1 + 1];
            final float fx2 = formPositions[o2];
            final float fy2 = formPositions[o2 + 1];

            for (int i = 0; i <= divisions; i++) {
                final float wu = weights[i];
                final float u0w = u0 * wu;
                final float v0w = v0 * wu;
                final float fx0w = fx0 * wu;
                final float fy0w = fy0 * wu;
                final int maxJ = divisions - i;
                for (int j = 0; j <= maxJ; j++) {
                    final float wv = weights[j];
                    final float ww = weights[maxJ - j];
                    final int outOff = vertCursor * VERTEX_STRIDE;
                    outUvs[outOff] = (u0w + (u1 * wv)) + (u2 * ww);
                    outUvs[outOff + 1] = (v0w + (v1 * wv)) + (v2 * ww);
                    outPositions[outOff] = (fx0w + (fx1 * wv)) + (fx2 * ww);
                    outPositions[outOff + 1] = (fy0w + (fy1 * wv)) + (fy2 * ww);
                    vertCursor++;
                }
            }
            for (int k = 0; k < localIndicesPerTri; k++) {
                outIndices[idxCursor++] = baseVertex + localPattern[k];
            }
        }
    }

    private static void subdivideBezierDirect(
            final HostBindings bindings,
            final Map<?, ?> handleMap,
            final float[] srcUvs,
            final float[] formPositions,
            final int[] srcIndices,
            final int triCount,
            final int divisions,
            final float[] weights,
            final int[] localPattern,
            final int localIndicesPerTri,
            final float[] outUvs,
            final float[] outPositions,
            final int[] outIndices)
            throws Throwable {
        final float[] handleBuf = new float[HANDLE_BUF_LEN];
        int vertCursor = 0;
        int idxCursor = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            final int o0 = i0 * VERTEX_STRIDE;
            final int o1 = i1 * VERTEX_STRIDE;
            final int o2 = i2 * VERTEX_STRIDE;
            final int baseVertex = vertCursor;

            final float u0 = srcUvs[o0];
            final float v0 = srcUvs[o0 + 1];
            final float u1 = srcUvs[o1];
            final float v1 = srcUvs[o1 + 1];
            final float u2 = srcUvs[o2];
            final float v2 = srcUvs[o2 + 1];

            final float fx0 = formPositions[o0];
            final float fy0 = formPositions[o0 + 1];
            final float fx1 = formPositions[o1];
            final float fy1 = formPositions[o1 + 1];
            final float fx2 = formPositions[o2];
            final float fy2 = formPositions[o2 + 1];

            readEdgeHandle(bindings, handleMap, i0, i1, fx0, fy0, fx1, fy1, handleBuf);
            final float h01x = handleBuf[0];
            final float h01y = handleBuf[1];
            readEdgeHandle(bindings, handleMap, i1, i0, fx1, fy1, fx0, fy0, handleBuf);
            final float h10x = handleBuf[0];
            final float h10y = handleBuf[1];
            readEdgeHandle(bindings, handleMap, i0, i2, fx0, fy0, fx2, fy2, handleBuf);
            final float h02x = handleBuf[0];
            final float h02y = handleBuf[1];
            readEdgeHandle(bindings, handleMap, i2, i0, fx2, fy2, fx0, fy0, handleBuf);
            final float h20x = handleBuf[0];
            final float h20y = handleBuf[1];
            readEdgeHandle(bindings, handleMap, i1, i2, fx1, fy1, fx2, fy2, handleBuf);
            final float h12x = handleBuf[0];
            final float h12y = handleBuf[1];
            readEdgeHandle(bindings, handleMap, i2, i1, fx2, fy2, fx1, fy1, handleBuf);
            final float h21x = handleBuf[0];
            final float h21y = handleBuf[1];

            final float p01x = fx0 + h01x;
            final float p01y = fy0 + h01y;
            final float p10x = fx1 + h10x;
            final float p10y = fy1 + h10y;
            final float p02x = fx0 + h02x;
            final float p02y = fy0 + h02y;
            final float p20x = fx2 + h20x;
            final float p20y = fy2 + h20y;

            for (int i = 0; i <= divisions; i++) {
                final float wu = weights[i];
                final float u0w = u0 * wu;
                final float v0w = v0 * wu;
                final float t1 = 1.0f - wu;
                final float q1x = cubicBezier1D(fx0, p01x, p10x, fx1, t1);
                final float q1y = cubicBezier1D(fy0, p01y, p10y, fy1, t1);
                final float q2x = cubicBezier1D(fx0, p02x, p20x, fx2, t1);
                final float q2y = cubicBezier1D(fy0, p02y, p20y, fy2, t1);
                final float c1x = q1x + (h12x * t1);
                final float c1y = q1y + (h12y * t1);
                final float c2x = q2x + (h21x * t1);
                final float c2y = q2y + (h21y * t1);

                final int maxJ = divisions - i;
                for (int j = 0; j <= maxJ; j++) {
                    final float wv = weights[j];
                    final float ww = weights[maxJ - j];
                    final int outOff = vertCursor * VERTEX_STRIDE;
                    outUvs[outOff] = (u0w + (u1 * wv)) + (u2 * ww);
                    outUvs[outOff + 1] = (v0w + (v1 * wv)) + (v2 * ww);

                    final float wSum = wv + ww;
                    if (Math.abs(wSum) < BARYCENTRIC_SUM_EPS) {
                        outPositions[outOff] = fx0;
                        outPositions[outOff + 1] = fy0;
                    } else {
                        final float t2 = 1.0f - (wv / wSum);
                        outPositions[outOff] = cubicBezier1D(q1x, c1x, c2x, q2x, t2);
                        outPositions[outOff + 1] = cubicBezier1D(q1y, c1y, c2y, q2y, t2);
                    }
                    vertCursor++;
                }
            }
            for (int k = 0; k < localIndicesPerTri; k++) {
                outIndices[idxCursor++] = baseVertex + localPattern[k];
            }
        }
    }

    private static void readEdgeHandle(
            final HostBindings bindings,
            final Map<?, ?> handleMap,
            final int fromIdx,
            final int toIdx,
            final float fromX,
            final float fromY,
            final float toX,
            final float toY,
            final float[] out)
            throws Throwable {
        final long key = (((long) fromIdx) << Integer.SIZE) | ((long) toIdx);
        final Object entry = handleMap.get(key);
        if (entry == null) {
            out[0] = (toX - fromX) * INV_BEZIER_THREE;
            out[1] = (toY - fromY) * INV_BEZIER_THREE;
            return;
        }
        final Object vec = bindings.handleEntryGetVector.invokeExact(entry);
        out[0] = (float) bindings.vecGetX.invokeExact(vec);
        out[1] = (float) bindings.vecGetY.invokeExact(vec);
    }

    private static float cubicBezier1D(final float p0, final float p1, final float p2, final float p3, final float t) {
        final float t2 = t * t;
        final float t3 = t2 * t;
        final float u = 1.0f - t;
        final float u2 = u * u;
        final float u3 = u2 * u;
        return (((u3 * p0) + (((BEZIER_THREE * u2) * t) * p1)) + (((BEZIER_THREE * u) * t2) * p2)) + (t3 * p3);
    }

    private static void subdivideWithHostDeformer(
            final HostBindings bindings,
            final Object deformer,
            final float[] srcPositions,
            final float[] srcUvs,
            final int[] srcIndices,
            final int triCount,
            final int divisions,
            final float[] weights,
            final int[] localPattern,
            final int localIndicesPerTri,
            final float[] outUvs,
            final float[] outPositions,
            final int[] outIndices)
            throws Throwable {
        final Object inVec = bindings.vecCtor.invokeExact();
        final Object outVec = bindings.vecCtor.invokeExact();

        int vertCursor = 0;
        int idxCursor = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int o0 = srcIndices[base] * VERTEX_STRIDE;
            final int o1 = srcIndices[base + 1] * VERTEX_STRIDE;
            final int o2 = srcIndices[base + 2] * VERTEX_STRIDE;
            final int baseVertex = vertCursor;

            final float u0 = srcUvs[o0];
            final float v0 = srcUvs[o0 + 1];
            final float u1 = srcUvs[o1];
            final float v1 = srcUvs[o1 + 1];
            final float u2 = srcUvs[o2];
            final float v2 = srcUvs[o2 + 1];

            final float x0 = srcPositions[o0];
            final float y0 = srcPositions[o0 + 1];
            final float x1 = srcPositions[o1];
            final float y1 = srcPositions[o1 + 1];
            final float x2 = srcPositions[o2];
            final float y2 = srcPositions[o2 + 1];

            for (int i = 0; i <= divisions; i++) {
                final float wu = weights[i];
                final float u0w = u0 * wu;
                final float v0w = v0 * wu;
                final float x0w = x0 * wu;
                final float y0w = y0 * wu;
                final int maxJ = divisions - i;
                for (int j = 0; j <= maxJ; j++) {
                    final float wv = weights[j];
                    final float ww = weights[maxJ - j];
                    final float uvX = (u0w + (u1 * wv)) + (u2 * ww);
                    final float uvY = (v0w + (v1 * wv)) + (v2 * ww);
                    final float posX = (x0w + (x1 * wv)) + (x2 * ww);
                    final float posY = (y0w + (y1 * wv)) + (y2 * ww);

                    bindings.vecSetX.invokeExact(inVec, posX);
                    bindings.vecSetY.invokeExact(inVec, posY);
                    bindings.deformerTransform.invokeExact(deformer, inVec, outVec, DEFAULT_TRANSFORM_FLAGS);

                    final int outOff = vertCursor * VERTEX_STRIDE;
                    outUvs[outOff] = uvX;
                    outUvs[outOff + 1] = uvY;
                    outPositions[outOff] = (float) bindings.vecGetX.invokeExact(outVec);
                    outPositions[outOff + 1] = (float) bindings.vecGetY.invokeExact(outVec);
                    vertCursor++;
                }
            }

            for (int k = 0; k < localIndicesPerTri; k++) {
                outIndices[idxCursor++] = baseVertex + localPattern[k];
            }
        }
    }

    private static int[] buildLocalTrianglePattern(final int divisions, final int count) {
        final int[] pattern = new int[count];
        int cursor = 0;
        for (int i = 0; i < divisions; i++) {
            final int maxJ = divisions - i - 1;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j);
                pattern[cursor++] = p0;
                pattern[cursor++] = p0 + 1;
                pattern[cursor++] = triangleVertexIndex(divisions, i + 1, j);
            }
        }
        for (int i = 0; i <= divisions - 2; i++) {
            final int maxJ = divisions - i - 2;
            for (int j = 0; j <= maxJ; j++) {
                final int p0 = triangleVertexIndex(divisions, i, j + 1);
                final int p1 = triangleVertexIndex(divisions, i + 1, j + 1);
                pattern[cursor++] = p0;
                pattern[cursor++] = p1;
                pattern[cursor++] = p1 - 1;
            }
        }
        return pattern;
    }

    private static HostBindings resolveBindings(final Class<?> sourceClass) {
        try {
            final ClassLoader loader = sourceClass.getClassLoader();
            final Class<?> formClass =
                    Class.forName("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm", false, loader);
            final Class<?> glMeshClass = Class.forName(OptimizationHostNames.GL_MESH_CLASS, false, loader);
            final Class<?> floatBufClass = Class.forName(OptimizationHostNames.FLOAT_BUF_CLASS, false, loader);
            final Class<?> intBufClass = Class.forName(OptimizationHostNames.INT_BUF_CLASS, false, loader);
            final Class<?> deformerClass = Class.forName(SUBDIV_DEFORMER_CLASS, false, loader);
            final Class<?> vecClass = Class.forName(GVECTOR2_CLASS, false, loader);

            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle deformerGetHandleMap = resolveDeformerHandleMapGetter(deformerClass);
            final MethodHandle handleEntryGetVector =
                    resolveHandleEntryVectorGetter(loader, vecClass, lookup, deformerGetHandleMap != null);

            return new HostBindings(
                    lookup.findVirtual(sourceClass, GET_POSITIONS, MethodType.methodType(float[].class))
                            .asType(MethodType.methodType(float[].class, Object.class)),
                    lookup.findVirtual(sourceClass, GET_INDICES, MethodType.methodType(int[].class))
                            .asType(MethodType.methodType(int[].class, Object.class)),
                    lookup.findVirtual(sourceClass, GET_UVS, MethodType.methodType(float[].class))
                            .asType(MethodType.methodType(float[].class, Object.class)),
                    lookup.findVirtual(formClass, GET_POSITIONS, MethodType.methodType(float[].class))
                            .asType(MethodType.methodType(float[].class, Object.class)),
                    lookup.findConstructor(
                                    deformerClass,
                                    MethodType.methodType(void.class, float[].class, int[].class, int.class))
                            .asType(MethodType.methodType(Object.class, float[].class, int[].class, int.class)),
                    lookup.findVirtual(
                                    deformerClass,
                                    DEFORMER_APPLY_FORM,
                                    MethodType.methodType(void.class, float[].class))
                            .asType(MethodType.methodType(void.class, Object.class, float[].class)),
                    lookup.findVirtual(
                                    deformerClass,
                                    DEFORMER_TRANSFORM,
                                    MethodType.methodType(vecClass, vecClass, vecClass, int.class))
                            .asType(MethodType.methodType(
                                    void.class, Object.class, Object.class, Object.class, int.class)),
                    lookup.findConstructor(vecClass, MethodType.methodType(void.class))
                            .asType(MethodType.methodType(Object.class)),
                    lookup.findVirtual(vecClass, SET_X, MethodType.methodType(void.class, float.class))
                            .asType(MethodType.methodType(void.class, Object.class, float.class)),
                    lookup.findVirtual(vecClass, SET_Y, MethodType.methodType(void.class, float.class))
                            .asType(MethodType.methodType(void.class, Object.class, float.class)),
                    lookup.findVirtual(vecClass, GET_X, MethodType.methodType(float.class))
                            .asType(MethodType.methodType(float.class, Object.class)),
                    lookup.findVirtual(vecClass, GET_Y, MethodType.methodType(float.class))
                            .asType(MethodType.methodType(float.class, Object.class)),
                    lookup.findVirtual(glMeshClass, SET_UVS, MethodType.methodType(void.class, float[].class))
                            .asType(MethodType.methodType(void.class, Object.class, float[].class)),
                    lookup.findVirtual(glMeshClass, SET_POSITIONS, MethodType.methodType(void.class, float[].class))
                            .asType(MethodType.methodType(void.class, Object.class, float[].class)),
                    lookup.findVirtual(glMeshClass, SET_INDICES, MethodType.methodType(void.class, int[].class))
                            .asType(MethodType.methodType(void.class, Object.class, int[].class)),
                    lookup.findVirtual(glMeshClass, GET_POSITIONS_BUFFER, MethodType.methodType(floatBufClass))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.findVirtual(glMeshClass, GET_UVS_BUFFER, MethodType.methodType(floatBufClass))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.findVirtual(glMeshClass, GET_INDICES_BUFFER, MethodType.methodType(intBufClass))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.findVirtual(floatBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class))
                            .asType(MethodType.methodType(void.class, Object.class)),
                    lookup.findVirtual(intBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class))
                            .asType(MethodType.methodType(void.class, Object.class)),
                    deformerGetHandleMap,
                    handleEntryGetVector);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle resolveDeformerHandleMapGetter(final Class<?> deformerClass) {
        try {
            final Field field = deformerClass.getDeclaredField(SUBDIV_HANDLE_MAP_FIELD);
            if (!Map.class.isAssignableFrom(field.getType())) {
                return null;
            }
            field.setAccessible(true);
            return MethodHandles.lookup().unreflectGetter(field).asType(MethodType.methodType(Map.class, Object.class));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static MethodHandle resolveHandleEntryVectorGetter(
            final ClassLoader loader,
            final Class<?> vecClass,
            final MethodHandles.Lookup lookup,
            final boolean mapAvailable) {
        if (!mapAvailable) {
            return null;
        }
        try {
            final Class<?> entryClass = Class.forName(SUBDIV_HANDLE_ENTRY_CLASS, false, loader);
            return lookup.findVirtual(entryClass, SUBDIV_HANDLE_GET_VECTOR, MethodType.methodType(vecClass))
                    .asType(MethodType.methodType(Object.class, Object.class));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private record HostBindings(
            MethodHandle sourceGetPositions,
            MethodHandle sourceGetIndices,
            MethodHandle sourceGetUvs,
            MethodHandle formGetPositions,
            MethodHandle deformerCtor,
            MethodHandle deformerApplyForm,
            MethodHandle deformerTransform,
            MethodHandle vecCtor,
            MethodHandle vecSetX,
            MethodHandle vecSetY,
            MethodHandle vecGetX,
            MethodHandle vecGetY,
            MethodHandle glMeshSetUvs,
            MethodHandle glMeshSetPositions,
            MethodHandle glMeshSetIndices,
            MethodHandle glMeshGetPosBuffer,
            MethodHandle glMeshGetUvsBuffer,
            MethodHandle glMeshGetIdxBuffer,
            MethodHandle floatBufMarkUpdated,
            MethodHandle intBufMarkUpdated,
            MethodHandle deformerGetHandleMap,
            MethodHandle handleEntryGetVector) {

        boolean canReadHandleMap() {
            return deformerGetHandleMap != null && handleEntryGetVector != null;
        }
    }
}
