package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.MeshEditBindings;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;

/**
 * Accelerates {@code com.live2d.cubism.doc.model.drawable.artMesh.subdivision.SubdivisionUtils}
 * by replacing O(div) index loops and boxed {@code GVector2}/{@code Float}/{@code Integer}
 * collections with closed-form indexing and direct primitive arrays.
 */
public final class SubdivisionUtilsAccelerator {

    private static final int TRIANGLE_STRIDE = 3;
    private static final int VERTEX_STRIDE = 2;
    private static final int DEFAULT_TRANSFORM_FLAGS = 0;
    private static final int MAX_HOST_VERTEX_INDEX = 268_435_455;
    private static final int MAX_DIRECT_TRIANGLES = 1 << 24;
    private static final double DEGENERATE_AREA_EPS = 1.0e-6;
    private static final double DEGENERATE_REL_EPS = 1.0e-5;
    private static final double TOUCH_EPS = 1.0e-6;
    private static final double COINCIDENT_VERTEX_EPS_SQ = 1.0e-10;
    private static final int MAX_GRID_DIM = 256;
    private static final int MAX_CELLS_PER_TRIANGLE = 64;
    private static final int MAX_CELL_ENTRIES_PER_TRIANGLE = 16;
    private static final int MAX_CELL_ENTRIES_SLACK = 1024;
    private static final int MAX_PAIR_CHECKS_PER_TRIANGLE = 64;
    private static final int MAX_PAIR_CHECKS_SLACK = 1024;
    private static final float OPPOSITE_EDGE_T_EPS = 0.01f;
    private static final float THIRD = 1.0f / 3.0f;
    private static final float BARYCENTRIC_APEX_EPS = 1.0e-5f;
    private static final float THREE = 3.0f;
    private static final long EMPTY_EDGE_KEY = -1L;
    private static final long KEY_MIX_MULT = 0x9E3779B97F4A7C15L;

    private static final String SUBDIV_DEFORMER_CLASS = MeshEditBindings.CLASS_SUBDIVISION_DEFORMER.replace('/', '.');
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
    private static final String MARK_BUFFER_UPDATED = MeshEditBindings.BUFFER_MARK_UPDATED.member();
    private static final String DEFORMER_APPLY_FORM = MeshEditBindings.SUBDIVISION_DEFORMER_APPLY_FORM.member();
    private static final String DEFORMER_TRANSFORM = "transform";
    private static final String SET_X = "setX";
    private static final String SET_Y = "setY";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";

    private static final ReflectCaches.PerClassCache<HostBindings> BINDINGS = ReflectCaches.perClass(sourceClass -> {
        return resolveBindings(sourceClass);
    });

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
            if (!validateTriangleIndices(srcIndices, triCount, vertexCount)) {
                return false;
            }

            final float[] outUvs = new float[totalPoints * VERTEX_STRIDE];
            final float[] outPositions = new float[totalPoints * VERTEX_STRIDE];
            final int[] outIndices = new int[totalIndices];

            if (triCount > 0) {
                final float[] weights = new float[divisions + 1];
                final float invDiv = (float) divisions;
                for (int s = 0; s <= divisions; s++) {
                    weights[s] = (float) s / invDiv;
                }
                final int localIndicesPerTri = divisions * divisions * TRIANGLE_STRIDE;
                final int[] localPattern = buildLocalTrianglePattern(divisions, localIndicesPerTri);

                if (canUseDirectSubdivision(srcPositions, srcIndices, formPositions, triCount, vertexCount)) {
                    populateDirectSubdivision(
                            srcPositions,
                            srcIndices,
                            srcUvs,
                            formPositions,
                            triCount,
                            vertexCount,
                            divisions,
                            weights,
                            localPattern,
                            localIndicesPerTri,
                            outUvs,
                            outPositions,
                            outIndices);
                } else {
                    populateHostDeformerFallback(
                            bindings,
                            srcPositions,
                            srcIndices,
                            srcUvs,
                            formPositions,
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

    private static boolean validateTriangleIndices(final int[] srcIndices, final int triCount, final int vertexCount) {
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                return false;
            }
        }
        return true;
    }

    private static boolean canUseDirectSubdivision(
            final float[] srcPositions,
            final int[] srcIndices,
            final float[] formPositions,
            final int triCount,
            final int vertexCount) {
        if (srcPositions.length == 0
                || formPositions.length != srcPositions.length
                || vertexCount <= 0
                || vertexCount >= MAX_HOST_VERTEX_INDEX
                || triCount > MAX_DIRECT_TRIANGLES) {
            return false;
        }

        double meshMinX = Double.POSITIVE_INFINITY;
        double meshMinY = Double.POSITIVE_INFINITY;
        double meshMaxX = Double.NEGATIVE_INFINITY;
        double meshMaxY = Double.NEGATIVE_INFINITY;

        final float[] triMinX = new float[triCount];
        final float[] triMinY = new float[triCount];
        final float[] triMaxX = new float[triCount];
        final float[] triMaxY = new float[triCount];

        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            if (i0 == i1 || i1 == i2 || i2 == i0) {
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

            final double ax = (double) x1 - x0;
            final double ay = (double) y1 - y0;
            final double bx = (double) x2 - x0;
            final double by = (double) y2 - y0;
            final double cx = (double) x2 - x1;
            final double cy = (double) y2 - y1;
            final double maxEdgeSq = Math.max(ax * ax + ay * ay, Math.max(bx * bx + by * by, cx * cx + cy * cy));
            final double absCross = Math.abs(ax * by - ay * bx);
            if (absCross <= DEGENERATE_AREA_EPS || absCross <= DEGENERATE_REL_EPS * maxEdgeSq) {
                return false;
            }

            final float minX = Math.min(x0, Math.min(x1, x2));
            final float minY = Math.min(y0, Math.min(y1, y2));
            final float maxX = Math.max(x0, Math.max(x1, x2));
            final float maxY = Math.max(y0, Math.max(y1, y2));
            triMinX[t] = minX;
            triMinY[t] = minY;
            triMaxX[t] = maxX;
            triMaxY[t] = maxY;
            if (minX < meshMinX) {
                meshMinX = minX;
            }
            if (minY < meshMinY) {
                meshMinY = minY;
            }
            if (maxX > meshMaxX) {
                meshMaxX = maxX;
            }
            if (maxY > meshMaxY) {
                meshMaxY = maxY;
            }
        }

        if (triCount <= 1) {
            return true;
        }

        final double spanX = meshMaxX - meshMinX;
        final double spanY = meshMaxY - meshMinY;
        if (spanX <= DEGENERATE_AREA_EPS || spanY <= DEGENERATE_AREA_EPS) {
            return false;
        }

        final double aspect = spanX / spanY;
        final int gridW = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.round(Math.sqrt(triCount * aspect))));
        final int gridH = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.round(Math.sqrt(triCount / aspect))));
        final int cellCount = gridW * gridH;
        final double invCellW = gridW / spanX;
        final double invCellH = gridH / spanY;

        final int[] cellCounts = new int[cellCount];
        final int[] tMinCx = new int[triCount];
        final int[] tMaxCx = new int[triCount];
        final int[] tMinCy = new int[triCount];
        final int[] tMaxCy = new int[triCount];
        final long maxTotalEntries = (long) triCount * MAX_CELL_ENTRIES_PER_TRIANGLE + MAX_CELL_ENTRIES_SLACK;
        long totalEntries = 0L;

        for (int t = 0; t < triCount; t++) {
            final int cx0 = clampCell((int) ((triMinX[t] - meshMinX) * invCellW), gridW);
            final int cx1 = clampCell((int) ((triMaxX[t] - meshMinX) * invCellW), gridW);
            final int cy0 = clampCell((int) ((triMinY[t] - meshMinY) * invCellH), gridH);
            final int cy1 = clampCell((int) ((triMaxY[t] - meshMinY) * invCellH), gridH);
            final long spanned = (long) (cx1 - cx0 + 1) * (cy1 - cy0 + 1);
            if (spanned > MAX_CELLS_PER_TRIANGLE) {
                return false;
            }
            totalEntries += spanned;
            if (totalEntries > maxTotalEntries) {
                return false;
            }
            tMinCx[t] = cx0;
            tMaxCx[t] = cx1;
            tMinCy[t] = cy0;
            tMaxCy[t] = cy1;
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowOff = cy * gridW;
                for (int cx = cx0; cx <= cx1; cx++) {
                    cellCounts[rowOff + cx]++;
                }
            }
        }

        final int[] cellHead = new int[cellCount + 1];
        for (int c = 0; c < cellCount; c++) {
            cellHead[c + 1] = cellHead[c] + cellCounts[c];
        }
        final int[] cellWrite = cellHead.clone();
        final int[] cellTris = new int[(int) totalEntries];
        for (int t = 0; t < triCount; t++) {
            for (int cy = tMinCy[t]; cy <= tMaxCy[t]; cy++) {
                final int rowOff = cy * gridW;
                for (int cx = tMinCx[t]; cx <= tMaxCx[t]; cx++) {
                    cellTris[cellWrite[rowOff + cx]++] = t;
                }
            }
        }

        final int[] seenStamp = new int[triCount];
        final long maxPairChecks = (long) triCount * MAX_PAIR_CHECKS_PER_TRIANGLE + MAX_PAIR_CHECKS_SLACK;
        long pairChecks = 0L;
        for (int t = 0; t < triCount; t++) {
            final int stamp = t + 1;
            for (int cy = tMinCy[t]; cy <= tMaxCy[t]; cy++) {
                final int rowOff = cy * gridW;
                for (int cx = tMinCx[t]; cx <= tMaxCx[t]; cx++) {
                    final int cell = rowOff + cx;
                    final int start = cellHead[cell];
                    final int end = cellHead[cell + 1];
                    for (int k = start; k < end; k++) {
                        final int other = cellTris[k];
                        if (other >= t || seenStamp[other] == stamp) {
                            continue;
                        }
                        seenStamp[other] = stamp;
                        pairChecks++;
                        if (pairChecks > maxPairChecks) {
                            return false;
                        }
                        if (triMaxX[t] < triMinX[other] - TOUCH_EPS
                                || triMaxX[other] < triMinX[t] - TOUCH_EPS
                                || triMaxY[t] < triMinY[other] - TOUCH_EPS
                                || triMaxY[other] < triMinY[t] - TOUCH_EPS) {
                            continue;
                        }
                        if (trianglesOverlapOrCollide(srcPositions, srcIndices, t, other)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static int clampCell(final int value, final int dim) {
        if (value < 0) {
            return 0;
        }
        return value >= dim ? dim - 1 : value;
    }

    private static boolean trianglesOverlapOrCollide(
            final float[] srcPositions, final int[] srcIndices, final int tA, final int tB) {
        final int baseA = tA * TRIANGLE_STRIDE;
        final int a0 = srcIndices[baseA];
        final int a1 = srcIndices[baseA + 1];
        final int a2 = srcIndices[baseA + 2];

        final int baseB = tB * TRIANGLE_STRIDE;
        final int b0 = srcIndices[baseB];
        final int b1 = srcIndices[baseB + 1];
        final int b2 = srcIndices[baseB + 2];

        int sharedCount = 0;
        int s0 = -1;
        int s1 = -1;
        if (a0 == b0 || a0 == b1 || a0 == b2) {
            s0 = a0;
            sharedCount++;
        }
        if (a1 == b0 || a1 == b1 || a1 == b2) {
            if (sharedCount == 0) {
                s0 = a1;
            } else {
                s1 = a1;
            }
            sharedCount++;
        }
        if (a2 == b0 || a2 == b1 || a2 == b2) {
            if (sharedCount == 0) {
                s0 = a2;
            } else if (sharedCount == 1) {
                s1 = a2;
            }
            sharedCount++;
        }

        if (sharedCount >= 3) {
            return true;
        }
        if (sharedCount == 2) {
            final int freeA = (a0 != s0 && a0 != s1) ? a0 : ((a1 != s0 && a1 != s1) ? a1 : a2);
            final int freeB = (b0 != s0 && b0 != s1) ? b0 : ((b1 != s0 && b1 != s1) ? b1 : b2);
            final double sx0 = srcPositions[s0 * VERTEX_STRIDE];
            final double sy0 = srcPositions[s0 * VERTEX_STRIDE + 1];
            final double edx = srcPositions[s1 * VERTEX_STRIDE] - sx0;
            final double edy = srcPositions[s1 * VERTEX_STRIDE + 1] - sy0;
            final double sideA = edx * (srcPositions[freeA * VERTEX_STRIDE + 1] - sy0)
                    - edy * (srcPositions[freeA * VERTEX_STRIDE] - sx0);
            final double sideB = edx * (srcPositions[freeB * VERTEX_STRIDE + 1] - sy0)
                    - edy * (srcPositions[freeB * VERTEX_STRIDE] - sx0);
            // Shared-edge triangles overlap iff their opposite vertices lie on the same side (or on the edge line).
            return sideA * sideB >= 0.0;
        }

        final double ax0 = srcPositions[a0 * VERTEX_STRIDE];
        final double ay0 = srcPositions[a0 * VERTEX_STRIDE + 1];
        final double ax1 = srcPositions[a1 * VERTEX_STRIDE];
        final double ay1 = srcPositions[a1 * VERTEX_STRIDE + 1];
        final double ax2 = srcPositions[a2 * VERTEX_STRIDE];
        final double ay2 = srcPositions[a2 * VERTEX_STRIDE + 1];

        final double bx0 = srcPositions[b0 * VERTEX_STRIDE];
        final double by0 = srcPositions[b0 * VERTEX_STRIDE + 1];
        final double bx1 = srcPositions[b1 * VERTEX_STRIDE];
        final double by1 = srcPositions[b1 * VERTEX_STRIDE + 1];
        final double bx2 = srcPositions[b2 * VERTEX_STRIDE];
        final double by2 = srcPositions[b2 * VERTEX_STRIDE + 1];

        // Distinct vertex indices at coincident coordinates can cause split-seam ambiguity in PointInTriangle.
        if (hasCoincidentDistinctVertex(a0, ax0, ay0, b0, bx0, by0, b1, bx1, by1, b2, bx2, by2)
                || hasCoincidentDistinctVertex(a1, ax1, ay1, b0, bx0, by0, b1, bx1, by1, b2, bx2, by2)
                || hasCoincidentDistinctVertex(a2, ax2, ay2, b0, bx0, by0, b1, bx1, by1, b2, bx2, by2)) {
            return true;
        }

        final double sepEps = sharedCount == 0 ? -TOUCH_EPS : TOUCH_EPS;
        if (isSeparatedByEdge(ax0, ay0, ax1, ay1, ax2, ay2, bx0, by0, bx1, by1, bx2, by2, sepEps)
                || isSeparatedByEdge(ax1, ay1, ax2, ay2, ax0, ay0, bx0, by0, bx1, by1, bx2, by2, sepEps)
                || isSeparatedByEdge(ax2, ay2, ax0, ay0, ax1, ay1, bx0, by0, bx1, by1, bx2, by2, sepEps)
                || isSeparatedByEdge(bx0, by0, bx1, by1, bx2, by2, ax0, ay0, ax1, ay1, ax2, ay2, sepEps)
                || isSeparatedByEdge(bx1, by1, bx2, by2, bx0, by0, ax0, ay0, ax1, ay1, ax2, ay2, sepEps)
                || isSeparatedByEdge(bx2, by2, bx0, by0, bx1, by1, ax0, ay0, ax1, ay1, ax2, ay2, sepEps)) {
            return false;
        }
        return true;
    }

    private static boolean hasCoincidentDistinctVertex(
            final int aIdx,
            final double ax,
            final double ay,
            final int b0,
            final double bx0,
            final double by0,
            final int b1,
            final double bx1,
            final double by1,
            final int b2,
            final double bx2,
            final double by2) {
        if (aIdx != b0 && distSq(ax, ay, bx0, by0) <= COINCIDENT_VERTEX_EPS_SQ) {
            return true;
        }
        if (aIdx != b1 && distSq(ax, ay, bx1, by1) <= COINCIDENT_VERTEX_EPS_SQ) {
            return true;
        }
        return aIdx != b2 && distSq(ax, ay, bx2, by2) <= COINCIDENT_VERTEX_EPS_SQ;
    }

    private static double distSq(final double ax, final double ay, final double bx, final double by) {
        final double dx = ax - bx;
        final double dy = ay - by;
        return dx * dx + dy * dy;
    }

    private static boolean isSeparatedByEdge(
            final double ex0,
            final double ey0,
            final double ex1,
            final double ey1,
            final double eOppX,
            final double eOppY,
            final double ox0,
            final double oy0,
            final double ox1,
            final double oy1,
            final double ox2,
            final double oy2,
            final double sepEps) {
        double nx = -(ey1 - ey0);
        double ny = ex1 - ex0;
        final double oppProj = nx * (eOppX - ex0) + ny * (eOppY - ey0);
        if (oppProj > 0.0) {
            nx = -nx;
            ny = -ny;
        }
        final double p0 = nx * (ox0 - ex0) + ny * (oy0 - ey0);
        final double p1 = nx * (ox1 - ex0) + ny * (oy1 - ey0);
        final double p2 = nx * (ox2 - ex0) + ny * (oy2 - ey0);
        return p0 >= -sepEps && p1 >= -sepEps && p2 >= -sepEps;
    }

    private static void populateDirectSubdivision(
            final float[] srcPositions,
            final int[] srcIndices,
            final float[] srcUvs,
            final float[] formPositions,
            final int triCount,
            final int vertexCount,
            final int divisions,
            final float[] weights,
            final int[] localPattern,
            final int localIndicesPerTri,
            final float[] outUvs,
            final float[] outPositions,
            final int[] outIndices) {
        final EdgeTangentTable tangents = triCount > 1
                ? buildEdgeTangentTable(srcPositions, srcIndices, formPositions, triCount, vertexCount)
                : null;

        int vertCursor = 0;
        int idxCursor = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            final int baseVertex = vertCursor;

            final int o0 = i0 * VERTEX_STRIDE;
            final int o1 = i1 * VERTEX_STRIDE;
            final int o2 = i2 * VERTEX_STRIDE;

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

            final int slot01 = tangents == null ? -1 : tangents.findSlot(i0, i1);
            final int slot10 = tangents == null ? -1 : tangents.findSlot(i1, i0);
            final int slot02 = tangents == null ? -1 : tangents.findSlot(i0, i2);
            final int slot20 = tangents == null ? -1 : tangents.findSlot(i2, i0);
            final int slot12 = tangents == null ? -1 : tangents.findSlot(i1, i2);
            final int slot21 = tangents == null ? -1 : tangents.findSlot(i2, i1);

            if ((slot01 & slot10 & slot02 & slot20 & slot12 & slot21) < 0) {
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
            } else {
                final float t01x = slot01 >= 0 ? tangents.tanX[slot01] : (fx1 - fx0) / THREE;
                final float t01y = slot01 >= 0 ? tangents.tanY[slot01] : (fy1 - fy0) / THREE;
                final float t10x = slot10 >= 0 ? tangents.tanX[slot10] : (fx0 - fx1) / THREE;
                final float t10y = slot10 >= 0 ? tangents.tanY[slot10] : (fy0 - fy1) / THREE;
                final float t02x = slot02 >= 0 ? tangents.tanX[slot02] : (fx2 - fx0) / THREE;
                final float t02y = slot02 >= 0 ? tangents.tanY[slot02] : (fy2 - fy0) / THREE;
                final float t20x = slot20 >= 0 ? tangents.tanX[slot20] : (fx0 - fx2) / THREE;
                final float t20y = slot20 >= 0 ? tangents.tanY[slot20] : (fy0 - fy2) / THREE;
                final float t12x = slot12 >= 0 ? tangents.tanX[slot12] : (fx2 - fx1) / THREE;
                final float t12y = slot12 >= 0 ? tangents.tanY[slot12] : (fy2 - fy1) / THREE;
                final float t21x = slot21 >= 0 ? tangents.tanX[slot21] : (fx1 - fx2) / THREE;
                final float t21y = slot21 >= 0 ? tangents.tanY[slot21] : (fy1 - fy2) / THREE;

                final float e01c1x = fx0 + t01x;
                final float e01c1y = fy0 + t01y;
                final float e01c2x = fx1 + t10x;
                final float e01c2y = fy1 + t10y;
                final float e02c1x = fx0 + t02x;
                final float e02c1y = fy0 + t02y;
                final float e02c2x = fx2 + t20x;
                final float e02c2y = fy2 + t20y;

                for (int i = 0; i <= divisions; i++) {
                    final float wu = weights[i];
                    final float u0w = u0 * wu;
                    final float v0w = v0 * wu;
                    final float oneMinusWu = 1.0f - wu;
                    final float q1x = cubicBezier(fx0, e01c1x, e01c2x, fx1, oneMinusWu);
                    final float q1y = cubicBezier(fy0, e01c1y, e01c2y, fy1, oneMinusWu);
                    final float q2x = cubicBezier(fx0, e02c1x, e02c2x, fx2, oneMinusWu);
                    final float q2y = cubicBezier(fy0, e02c1y, e02c2y, fy2, oneMinusWu);
                    final float c1x = q1x + t12x * oneMinusWu;
                    final float c1y = q1y + t12y * oneMinusWu;
                    final float c2x = q2x + t21x * oneMinusWu;
                    final float c2y = q2y + t21y * oneMinusWu;

                    final int maxJ = divisions - i;
                    for (int j = 0; j <= maxJ; j++) {
                        final float wv = weights[j];
                        final float ww = weights[maxJ - j];
                        final int outOff = vertCursor * VERTEX_STRIDE;
                        outUvs[outOff] = (u0w + (u1 * wv)) + (u2 * ww);
                        outUvs[outOff + 1] = (v0w + (v1 * wv)) + (v2 * ww);

                        final float sumVW = wv + ww;
                        if (Math.abs(sumVW) < BARYCENTRIC_APEX_EPS) {
                            outPositions[outOff] = fx0;
                            outPositions[outOff + 1] = fy0;
                        } else {
                            final float param = 1.0f - (wv / sumVW);
                            outPositions[outOff] = cubicBezier(q1x, c1x, c2x, q2x, param);
                            outPositions[outOff + 1] = cubicBezier(q1y, c1y, c2y, q2y, param);
                        }
                        vertCursor++;
                    }
                }
            }

            for (int k = 0; k < localIndicesPerTri; k++) {
                outIndices[idxCursor++] = baseVertex + localPattern[k];
            }
        }
    }

    private static float cubicBezier(final float p0, final float p1, final float p2, final float p3, final float t) {
        final float t2 = t * t;
        final float t3 = t2 * t;
        final float u = 1.0f - t;
        final float u2 = u * u;
        final float u3 = u2 * u;
        return u3 * p0 + THREE * u2 * t * p1 + THREE * u * t2 * p2 + t3 * p3;
    }

    private static EdgeTangentTable buildEdgeTangentTable(
            final float[] srcPositions,
            final int[] srcIndices,
            final float[] formPositions,
            final int triCount,
            final int vertexCount) {
        final int[] degree = new int[vertexCount];
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            degree[srcIndices[base]]++;
            degree[srcIndices[base + 1]]++;
            degree[srcIndices[base + 2]]++;
        }
        final int[] triHead = new int[vertexCount + 1];
        for (int v = 0; v < vertexCount; v++) {
            triHead[v + 1] = triHead[v] + degree[v];
        }
        final int[] triWrite = triHead.clone();
        final int[] incidentTris = new int[triCount * TRIANGLE_STRIDE];
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            incidentTris[triWrite[srcIndices[base]]++] = base;
            incidentTris[triWrite[srcIndices[base + 1]]++] = base;
            incidentTris[triWrite[srcIndices[base + 2]]++] = base;
        }

        final EdgeTangentTable table = new EdgeTangentTable(triCount * 6);
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i0, i1, table);
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i1, i0, table);
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i1, i2, table);
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i2, i1, table);
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i2, i0, table);
            registerDirectedEdgeTangent(
                    srcPositions, srcIndices, formPositions, triHead, incidentTris, base, i0, i2, table);
        }
        return table;
    }

    private static void registerDirectedEdgeTangent(
            final float[] srcPositions,
            final int[] srcIndices,
            final float[] formPositions,
            final int[] triHead,
            final int[] incidentTris,
            final int currentTriBase,
            final int v0,
            final int v1,
            final EdgeTangentTable table) {
        if (table.findSlot(v0, v1) >= 0) {
            return;
        }
        final float x0 = srcPositions[v0 * VERTEX_STRIDE];
        final float y0 = srcPositions[v0 * VERTEX_STRIDE + 1];
        final float x1 = srcPositions[v1 * VERTEX_STRIDE];
        final float y1 = srcPositions[v1 * VERTEX_STRIDE + 1];
        final float dx1 = x1 - x0;
        final float dy1 = y1 - y0;

        int matchedA = -1;
        int matchedB = -1;
        float matchedT = 0.0f;

        final int start = triHead[v0];
        final int end = triHead[v0 + 1];
        for (int k = start; k < end; k++) {
            final int otherBase = incidentTris[k];
            if (otherBase == currentTriBase) {
                continue;
            }
            final int a = srcIndices[otherBase];
            final int b = srcIndices[otherBase + 1];
            final int c = srcIndices[otherBase + 2];
            final int uA = (a == v0) ? b : a;
            final int uB = (c == v0) ? b : c;

            final float ax = srcPositions[uA * VERTEX_STRIDE];
            final float ay = srcPositions[uA * VERTEX_STRIDE + 1];
            final float bx = srcPositions[uB * VERTEX_STRIDE];
            final float by = srcPositions[uB * VERTEX_STRIDE + 1];
            final float dx2 = bx - ax;
            final float dy2 = by - ay;
            final float invDet = 1.0f / (dy1 * dx2 - dx1 * dy2);
            final float s = ((-ax * dy2 + x0 * dy2) + (ay - y0) * dx2) * invDet;
            final float t = ((-ax * dy1 + x0 * dy1) + (ay - y0) * dx1) * invDet;
            if (s < 0.0f && t > -OPPOSITE_EDGE_T_EPS && t < 1.0f + OPPOSITE_EDGE_T_EPS) {
                matchedA = uA;
                matchedB = uB;
                matchedT = t;
            }
        }

        if (matchedA < 0) {
            return;
        }

        final float p0x = formPositions[v0 * VERTEX_STRIDE];
        final float p0y = formPositions[v0 * VERTEX_STRIDE + 1];
        final float p1x = formPositions[v1 * VERTEX_STRIDE];
        final float p1y = formPositions[v1 * VERTEX_STRIDE + 1];
        final float oneMinusT = 1.0f - matchedT;
        final float oppX = formPositions[matchedA * VERTEX_STRIDE] * oneMinusT
                + formPositions[matchedB * VERTEX_STRIDE] * matchedT;
        final float oppY = formPositions[matchedA * VERTEX_STRIDE + 1] * oneMinusT
                + formPositions[matchedB * VERTEX_STRIDE + 1] * matchedT;

        final float e1x = p1x - p0x;
        final float e1y = p1y - p0y;
        final float e1Sq = e1x * e1x + e1y * e1y;
        final float len = (float) Math.sqrt((double) e1Sq);

        float d1x = e1x;
        float d1y = e1y;
        if ((double) e1Sq > 0.0) {
            final float inv = 1.0f / len;
            d1x *= inv;
            d1y *= inv;
        }

        float d2x = p0x - oppX;
        float d2y = p0y - oppY;
        final float d2Sq = d2x * d2x + d2y * d2y;
        if ((double) d2Sq > 0.0) {
            final float inv = 1.0f / (float) Math.sqrt((double) d2Sq);
            d2x *= inv;
            d2y *= inv;
        }

        float tx = d1x + d2x;
        float ty = d1y + d2y;
        final float tSq = tx * tx + ty * ty;
        if ((double) tSq > 0.0) {
            final float inv = 1.0f / (float) Math.sqrt((double) tSq);
            tx *= inv;
            ty *= inv;
        }
        final float scale = len * THIRD;
        table.put(v0, v1, tx * scale, ty * scale);
    }

    private static void populateHostDeformerFallback(
            final HostBindings bindings,
            final float[] srcPositions,
            final int[] srcIndices,
            final float[] srcUvs,
            final float[] formPositions,
            final int triCount,
            final int divisions,
            final float[] weights,
            final int[] localPattern,
            final int localIndicesPerTri,
            final float[] outUvs,
            final float[] outPositions,
            final int[] outIndices)
            throws Throwable {
        final Object deformer = bindings.deformerCtor.invokeExact(srcPositions, srcIndices, VERTEX_STRIDE);
        bindings.deformerApplyForm.invokeExact(deformer, formPositions);
        final Object inVec = bindings.vecCtor.invokeExact();
        final Object outVec = bindings.vecCtor.invokeExact();

        int vertCursor = 0;
        int idxCursor = 0;
        for (int t = 0; t < triCount; t++) {
            final int base = t * TRIANGLE_STRIDE;
            final int i0 = srcIndices[base];
            final int i1 = srcIndices[base + 1];
            final int i2 = srcIndices[base + 2];
            final int baseVertex = vertCursor;

            final float u0 = srcUvs[i0 * VERTEX_STRIDE];
            final float v0 = srcUvs[i0 * VERTEX_STRIDE + 1];
            final float u1 = srcUvs[i1 * VERTEX_STRIDE];
            final float v1 = srcUvs[i1 * VERTEX_STRIDE + 1];
            final float u2 = srcUvs[i2 * VERTEX_STRIDE];
            final float v2 = srcUvs[i2 * VERTEX_STRIDE + 1];

            final float x0 = srcPositions[i0 * VERTEX_STRIDE];
            final float y0 = srcPositions[i0 * VERTEX_STRIDE + 1];
            final float x1 = srcPositions[i1 * VERTEX_STRIDE];
            final float y1 = srcPositions[i1 * VERTEX_STRIDE + 1];
            final float x2 = srcPositions[i2 * VERTEX_STRIDE];
            final float y2 = srcPositions[i2 * VERTEX_STRIDE + 1];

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

    private static final class EdgeTangentTable {

        private final long[] keys;
        private final float[] tanX;
        private final float[] tanY;
        private final int mask;

        EdgeTangentTable(final int expectedEntries) {
            int cap = 16;
            final long minCap = Math.max(16L, (long) expectedEntries * 2L);
            while (cap < minCap && cap < (1 << 28)) {
                cap <<= 1;
            }
            this.keys = new long[cap];
            Arrays.fill(this.keys, EMPTY_EDGE_KEY);
            this.tanX = new float[cap];
            this.tanY = new float[cap];
            this.mask = cap - 1;
        }

        int findSlot(final int v0, final int v1) {
            final long key = packEdgeKey(v0, v1);
            int slot = mix(key) & mask;
            while (true) {
                final long existing = keys[slot];
                if (existing == key) {
                    return slot;
                }
                if (existing == EMPTY_EDGE_KEY) {
                    return -1;
                }
                slot = (slot + 1) & mask;
            }
        }

        void put(final int v0, final int v1, final float x, final float y) {
            final long key = packEdgeKey(v0, v1);
            int slot = mix(key) & mask;
            while (true) {
                final long existing = keys[slot];
                if (existing == EMPTY_EDGE_KEY || existing == key) {
                    keys[slot] = key;
                    tanX[slot] = x;
                    tanY[slot] = y;
                    return;
                }
                slot = (slot + 1) & mask;
            }
        }

        private static long packEdgeKey(final int v0, final int v1) {
            return (((long) v0) << 32) | (v1 & 0xFFFF_FFFFL);
        }

        private static int mix(final long key) {
            final long h = key * KEY_MIX_MULT;
            return (int) (h ^ (h >>> 32));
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
            final Class<?> glMeshClass =
                    Class.forName(MeshEditBindings.CLASS_GRAPHICS_MESH.replace('/', '.'), false, loader);
            final Class<?> floatBufClass =
                    Class.forName(MeshEditBindings.CLASS_FLOAT_BUFFER.replace('/', '.'), false, loader);
            final Class<?> intBufClass =
                    Class.forName(MeshEditBindings.CLASS_INDEX_BUFFER.replace('/', '.'), false, loader);
            final Class<?> deformerClass = Class.forName(SUBDIV_DEFORMER_CLASS, false, loader);
            final Class<?> vecClass = Class.forName(GVECTOR2_CLASS, false, loader);

            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodType objToFloatArray = MethodType.methodType(float[].class, Object.class);
            final MethodType objToIntArray = MethodType.methodType(int[].class, Object.class);
            final MethodType objFloatArrayToVoid = MethodType.methodType(void.class, Object.class, float[].class);
            final MethodType objIntArrayToVoid = MethodType.methodType(void.class, Object.class, int[].class);
            final MethodType objToObj = MethodType.methodType(Object.class, Object.class);
            final MethodType objToVoid = MethodType.methodType(void.class, Object.class);
            final MethodType objFloatToVoid = MethodType.methodType(void.class, Object.class, float.class);
            final MethodType objToFloat = MethodType.methodType(float.class, Object.class);

            return new HostBindings(
                    lookup.findVirtual(sourceClass, GET_POSITIONS, MethodType.methodType(float[].class))
                            .asType(objToFloatArray),
                    lookup.findVirtual(sourceClass, GET_INDICES, MethodType.methodType(int[].class))
                            .asType(objToIntArray),
                    lookup.findVirtual(sourceClass, GET_UVS, MethodType.methodType(float[].class))
                            .asType(objToFloatArray),
                    lookup.findVirtual(formClass, GET_POSITIONS, MethodType.methodType(float[].class))
                            .asType(objToFloatArray),
                    lookup.findConstructor(
                                    deformerClass,
                                    MethodType.methodType(void.class, float[].class, int[].class, int.class))
                            .asType(MethodType.methodType(Object.class, float[].class, int[].class, int.class)),
                    lookup.findVirtual(
                                    deformerClass,
                                    DEFORMER_APPLY_FORM,
                                    MethodType.methodType(void.class, float[].class))
                            .asType(objFloatArrayToVoid),
                    lookup.findVirtual(
                                    deformerClass,
                                    DEFORMER_TRANSFORM,
                                    MethodType.methodType(vecClass, vecClass, vecClass, int.class))
                            .asType(MethodType.methodType(
                                    void.class, Object.class, Object.class, Object.class, int.class)),
                    lookup.findConstructor(vecClass, MethodType.methodType(void.class))
                            .asType(MethodType.methodType(Object.class)),
                    lookup.findVirtual(vecClass, SET_X, MethodType.methodType(void.class, float.class))
                            .asType(objFloatToVoid),
                    lookup.findVirtual(vecClass, SET_Y, MethodType.methodType(void.class, float.class))
                            .asType(objFloatToVoid),
                    lookup.findVirtual(vecClass, GET_X, MethodType.methodType(float.class))
                            .asType(objToFloat),
                    lookup.findVirtual(vecClass, GET_Y, MethodType.methodType(float.class))
                            .asType(objToFloat),
                    lookup.findVirtual(glMeshClass, SET_UVS, MethodType.methodType(void.class, float[].class))
                            .asType(objFloatArrayToVoid),
                    lookup.findVirtual(glMeshClass, SET_POSITIONS, MethodType.methodType(void.class, float[].class))
                            .asType(objFloatArrayToVoid),
                    lookup.findVirtual(glMeshClass, SET_INDICES, MethodType.methodType(void.class, int[].class))
                            .asType(objIntArrayToVoid),
                    lookup.findVirtual(glMeshClass, GET_POSITIONS_BUFFER, MethodType.methodType(floatBufClass))
                            .asType(objToObj),
                    lookup.findVirtual(glMeshClass, GET_UVS_BUFFER, MethodType.methodType(floatBufClass))
                            .asType(objToObj),
                    lookup.findVirtual(glMeshClass, GET_INDICES_BUFFER, MethodType.methodType(intBufClass))
                            .asType(objToObj),
                    lookup.findVirtual(floatBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class))
                            .asType(objToVoid),
                    lookup.findVirtual(intBufClass, MARK_BUFFER_UPDATED, MethodType.methodType(void.class))
                            .asType(objToVoid));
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
            MethodHandle intBufMarkUpdated) {}
}
