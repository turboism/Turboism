package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Invocation-scoped uniform grid spatial hash for accelerating {@link LocalMeshTopologyKernel#knife}.
 *
 * <p>Indexes original mesh vertices, newly created split/anchor vertices, unique mesh edges (in
 * deterministic {@code extractUniqueEdges} ordinal order), and source triangles using primitive
 * arrays to avoid per-query boxing. All query methods return deduplicated candidate IDs sorted in
 * ascending deterministic order.</p>
 */
final class MeshSpatialGrid {

    /** Minimum vertex count below which brute-force scan avoids grid build overhead. */
    static final int MIN_VERTICES_FOR_GRID = 64;

    private static final int SMALL_MESH_VERTEX_CUTOFF = 400;
    private static final int SMALL_MESH_MIN_SEGMENTS = 3;
    private static final int MIN_GRID_DIM = 1;
    private static final int MAX_GRID_DIM = 128;
    private static final int MAX_CELLS = 4096;
    private static final int DIRECT_AABB_CELL_LIMIT = 16;
    private static final double EPS = 1.0e-6;
    private static final double SNAP_EPS = 1.0e-4;
    private static final double VERTICAL_EPS = 1.0e-12;

    private final double minX;
    private final double minY;
    private final double maxX;
    private final double maxY;
    private final double cellW;
    private final double cellH;
    private final double invCellW;
    private final double invCellH;
    private final int cols;
    private final int rows;

    private final int[] edgeCellStart;
    private final int[] edgeCellItems;
    private final int[] edgeStamp;
    private int currentEdgeStamp;

    private final int[] triCellStart;
    private final int[] triCellItems;
    private final int[] triStamp;
    private int currentTriStamp;

    private final int[] vertCellHead;
    private int[] vertNext;
    private final IntBuffer candidates = new IntBuffer();

    /**
     * Reusable primitive int buffer to avoid allocating candidate lists on every query.
     */
    static final class IntBuffer {
        int[] data = new int[64];
        int size;

        void clear() {
            size = 0;
        }

        void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = value;
        }

        void sort() {
            if (size > 1) {
                Arrays.sort(data, 0, size);
            }
        }
    }

    static boolean shouldUse(final int vertexCount, final int segmentCount) {
        if (vertexCount < MIN_VERTICES_FOR_GRID) {
            return false;
        }
        return vertexCount >= SMALL_MESH_VERTEX_CUTOFF || segmentCount >= SMALL_MESH_MIN_SEGMENTS;
    }

    static long[] toEdgeKeys(final Set<Long> meshEdges) {
        final long[] edgeKeys = new long[meshEdges.size()];
        int idx = 0;
        for (final long ek : meshEdges) {
            edgeKeys[idx++] = ek;
        }
        return edgeKeys;
    }

    MeshSpatialGrid(final List<Point2> positions, final List<Integer> triangleIndices, final long[] edgeKeys) {
        final int origVerts = positions.size();
        final int origTris = triangleIndices.size() / LocalMeshTopologyKernel.TRIANGLE_STRIDE;

        double loX = Double.POSITIVE_INFINITY;
        double loY = Double.POSITIVE_INFINITY;
        double hiX = Double.NEGATIVE_INFINITY;
        double hiY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < origVerts; i++) {
            final Point2 p = positions.get(i);
            if (p.x() < loX) loX = p.x();
            if (p.x() > hiX) hiX = p.x();
            if (p.y() < loY) loY = p.y();
            if (p.y() > hiY) hiY = p.y();
        }
        this.minX = loX;
        this.minY = loY;
        this.maxX = hiX;
        this.maxY = hiY;

        final double spanX = hiX - loX;
        final double spanY = hiY - loY;
        final int targetCells = Math.max(16, Math.min(Math.max(origTris, origVerts), MAX_CELLS));
        final int computedCols;
        final int computedRows;
        if (spanX <= EPS && spanY <= EPS) {
            computedCols = MIN_GRID_DIM;
            computedRows = MIN_GRID_DIM;
        } else if (spanX <= EPS) {
            computedCols = MIN_GRID_DIM;
            computedRows = clampDim((int) Math.ceil(Math.sqrt(targetCells)));
        } else if (spanY <= EPS) {
            computedCols = clampDim((int) Math.ceil(Math.sqrt(targetCells)));
            computedRows = MIN_GRID_DIM;
        } else {
            final double aspect = spanX / spanY;
            computedCols = clampDim((int) Math.round(Math.sqrt(targetCells * aspect)));
            computedRows = clampDim((int) Math.round(Math.sqrt(targetCells / aspect)));
        }
        this.cols = computedCols;
        this.rows = computedRows;
        this.cellW = (cols > 1 && spanX > EPS) ? (spanX / cols) : 0.0;
        this.cellH = (rows > 1 && spanY > EPS) ? (spanY / rows) : 0.0;
        this.invCellW = this.cellW > 0.0 ? (1.0 / this.cellW) : 0.0;
        this.invCellH = this.cellH > 0.0 ? (1.0 / this.cellH) : 0.0;

        final int numCells = cols * rows;

        // 1. Build dynamic vertex linked lists
        this.vertCellHead = new int[numCells];
        Arrays.fill(this.vertCellHead, -1);
        this.vertNext = new int[Math.max(origVerts * 2, 64)];
        for (int v = 0; v < origVerts; v++) {
            addVertex(v, positions.get(v));
        }

        // 2. Build CSR index for static unique edges
        final int numEdges = edgeKeys.length;
        this.edgeStamp = new int[numEdges];
        final int[] edgeCounts = new int[numCells];
        for (int e = 0; e < numEdges; e++) {
            final long ek = edgeKeys[e];
            final Point2 pa = positions.get(LocalMeshTopologyKernel.edgeLo(ek));
            final Point2 pb = positions.get(LocalMeshTopologyKernel.edgeHi(ek));
            final double padX = SNAP_EPS * Math.abs((double) pb.x() - pa.x()) + SNAP_EPS;
            final double padY = SNAP_EPS * Math.abs((double) pb.y() - pa.y()) + SNAP_EPS;
            final int cx0 = cellX(Math.min(pa.x(), pb.x()) - padX);
            final int cx1 = cellX(Math.max(pa.x(), pb.x()) + padX);
            final int cy0 = cellY(Math.min(pa.y(), pb.y()) - padY);
            final int cy1 = cellY(Math.max(pa.y(), pb.y()) + padY);
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    edgeCounts[rowBase + cx]++;
                }
            }
        }
        this.edgeCellStart = prefixSums(edgeCounts);
        this.edgeCellItems = new int[this.edgeCellStart[numCells]];
        final int[] edgeCursor = Arrays.copyOf(this.edgeCellStart, numCells);
        for (int e = 0; e < numEdges; e++) {
            final long ek = edgeKeys[e];
            final Point2 pa = positions.get(LocalMeshTopologyKernel.edgeLo(ek));
            final Point2 pb = positions.get(LocalMeshTopologyKernel.edgeHi(ek));
            final double padX = SNAP_EPS * Math.abs((double) pb.x() - pa.x()) + SNAP_EPS;
            final double padY = SNAP_EPS * Math.abs((double) pb.y() - pa.y()) + SNAP_EPS;
            final int cx0 = cellX(Math.min(pa.x(), pb.x()) - padX);
            final int cx1 = cellX(Math.max(pa.x(), pb.x()) + padX);
            final int cy0 = cellY(Math.min(pa.y(), pb.y()) - padY);
            final int cy1 = cellY(Math.max(pa.y(), pb.y()) + padY);
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    final int cell = rowBase + cx;
                    this.edgeCellItems[edgeCursor[cell]++] = e;
                }
            }
        }

        // 3. Build CSR index for static source triangles
        this.triStamp = new int[origTris];
        final int[] triCounts = new int[numCells];
        for (int t = 0; t < origTris; t++) {
            final int base = t * LocalMeshTopologyKernel.TRIANGLE_STRIDE;
            final Point2 pa = positions.get(triangleIndices.get(base));
            final Point2 pb = positions.get(triangleIndices.get(base + 1));
            final Point2 pc = positions.get(triangleIndices.get(base + 2));
            final int cx0 = cellX(Math.min(pa.x(), Math.min(pb.x(), pc.x())) - EPS);
            final int cx1 = cellX(Math.max(pa.x(), Math.max(pb.x(), pc.x())) + EPS);
            final int cy0 = cellY(Math.min(pa.y(), Math.min(pb.y(), pc.y())) - EPS);
            final int cy1 = cellY(Math.max(pa.y(), Math.max(pb.y(), pc.y())) + EPS);
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    triCounts[rowBase + cx]++;
                }
            }
        }
        this.triCellStart = prefixSums(triCounts);
        this.triCellItems = new int[this.triCellStart[numCells]];
        final int[] triCursor = Arrays.copyOf(this.triCellStart, numCells);
        for (int t = 0; t < origTris; t++) {
            final int base = t * LocalMeshTopologyKernel.TRIANGLE_STRIDE;
            final Point2 pa = positions.get(triangleIndices.get(base));
            final Point2 pb = positions.get(triangleIndices.get(base + 1));
            final Point2 pc = positions.get(triangleIndices.get(base + 2));
            final int cx0 = cellX(Math.min(pa.x(), Math.min(pb.x(), pc.x())) - EPS);
            final int cx1 = cellX(Math.max(pa.x(), Math.max(pb.x(), pc.x())) + EPS);
            final int cy0 = cellY(Math.min(pa.y(), Math.min(pb.y(), pc.y())) - EPS);
            final int cy1 = cellY(Math.max(pa.y(), Math.max(pb.y(), pc.y())) + EPS);
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    final int cell = rowBase + cx;
                    this.triCellItems[triCursor[cell]++] = t;
                }
            }
        }
    }

    int candidate(final int index) {
        return candidates.data[index];
    }

    void addVertex(final int vertexId, final Point2 pos) {
        if (vertexId >= vertNext.length) {
            vertNext = Arrays.copyOf(vertNext, Math.max(vertNext.length * 2, vertexId + 1));
        }
        final int cell = cellY(pos.y()) * cols + cellX(pos.x());
        vertNext[vertexId] = vertCellHead[cell];
        vertCellHead[cell] = vertexId;
    }

    int queryOriginalVerticesAlongSegment(final Point2 p0, final Point2 p1, final int origVerts, final double pad) {
        final IntBuffer out = this.candidates;
        out.clear();
        final double segMinX = Math.min(p0.x(), p1.x()) - pad;
        final double segMaxX = Math.max(p0.x(), p1.x()) + pad;
        final double segMinY = Math.min(p0.y(), p1.y()) - pad;
        final double segMaxY = Math.max(p0.y(), p1.y()) + pad;
        if (segMaxX < minX - pad || segMinX > maxX + pad || segMaxY < minY - pad || segMinY > maxY + pad) {
            return 0;
        }
        final int cx0 = cellX(segMinX);
        final int cx1 = cellX(segMaxX);
        final int cy0 = cellY(segMinY);
        final int cy1 = cellY(segMaxY);

        if ((long) (cx1 - cx0 + 1) * (cy1 - cy0 + 1) <= DIRECT_AABB_CELL_LIMIT) {
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    collectOrigVertsInCell(rowBase + cx, origVerts, out);
                }
            }
        } else {
            traverseSegmentCells(p0.x(), p0.y(), p1.x(), p1.y(), pad, pad, cx0, cx1, cy0, cy1, cell -> {
                collectOrigVertsInCell(cell, origVerts, out);
            });
        }
        out.sort();
        return out.size;
    }

    int queryEdgesAlongSegment(final Point2 p0, final Point2 p1) {
        final IntBuffer out = this.candidates;
        out.clear();
        final double dx = (double) p1.x() - p0.x();
        final double dy = (double) p1.y() - p0.y();
        // Extend segment parametrically by SNAP_EPS on both ends to match s in [-SNAP_EPS, 1 + SNAP_EPS]
        final double q0x = p0.x() - SNAP_EPS * dx;
        final double q0y = p0.y() - SNAP_EPS * dy;
        final double q1x = p1.x() + SNAP_EPS * dx;
        final double q1y = p1.y() + SNAP_EPS * dy;
        final double pad = SNAP_EPS + EPS;
        final double segMinX = Math.min(q0x, q1x) - pad;
        final double segMaxX = Math.max(q0x, q1x) + pad;
        final double segMinY = Math.min(q0y, q1y) - pad;
        final double segMaxY = Math.max(q0y, q1y) + pad;
        if (segMaxX < minX - pad || segMinX > maxX + pad || segMaxY < minY - pad || segMinY > maxY + pad) {
            return 0;
        }
        final int stamp = nextEdgeStamp();
        final int cx0 = cellX(segMinX);
        final int cx1 = cellX(segMaxX);
        final int cy0 = cellY(segMinY);
        final int cy1 = cellY(segMaxY);

        if ((long) (cx1 - cx0 + 1) * (cy1 - cy0 + 1) <= DIRECT_AABB_CELL_LIMIT) {
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    collectEdgesInCell(rowBase + cx, stamp, out);
                }
            }
        } else {
            traverseSegmentCells(q0x, q0y, q1x, q1y, pad, pad, cx0, cx1, cy0, cy1, cell -> {
                collectEdgesInCell(cell, stamp, out);
            });
        }
        out.sort();
        return out.size;
    }

    int queryVerticesNearPoint(final Point2 p, final double radius) {
        final IntBuffer out = this.candidates;
        out.clear();
        final double pad = radius + EPS;
        if (p.x() < minX - pad || p.x() > maxX + pad || p.y() < minY - pad || p.y() > maxY + pad) {
            return 0;
        }
        final int cx0 = cellX(p.x() - pad);
        final int cx1 = cellX(p.x() + pad);
        final int cy0 = cellY(p.y() - pad);
        final int cy1 = cellY(p.y() + pad);
        for (int cy = cy0; cy <= cy1; cy++) {
            final int rowBase = cy * cols;
            for (int cx = cx0; cx <= cx1; cx++) {
                for (int v = vertCellHead[rowBase + cx]; v != -1; v = vertNext[v]) {
                    out.add(v);
                }
            }
        }
        out.sort();
        return out.size;
    }

    int queryTrianglesAtPoint(final Point2 p) {
        final IntBuffer out = this.candidates;
        out.clear();
        if (p.x() < minX - EPS || p.x() > maxX + EPS || p.y() < minY - EPS || p.y() > maxY + EPS) {
            return 0;
        }
        final int stamp = nextTriStamp();
        final int cx0 = cellX(p.x() - EPS);
        final int cx1 = cellX(p.x() + EPS);
        final int cy0 = cellY(p.y() - EPS);
        final int cy1 = cellY(p.y() + EPS);
        for (int cy = cy0; cy <= cy1; cy++) {
            final int rowBase = cy * cols;
            for (int cx = cx0; cx <= cx1; cx++) {
                final int cell = rowBase + cx;
                final int start = triCellStart[cell];
                final int end = triCellStart[cell + 1];
                for (int i = start; i < end; i++) {
                    final int tri = triCellItems[i];
                    if (triStamp[tri] != stamp) {
                        triStamp[tri] = stamp;
                        out.add(tri);
                    }
                }
            }
        }
        out.sort();
        return out.size;
    }

    @FunctionalInterface
    private interface CellVisitor {
        void visit(int cellIndex);
    }

    private void traverseSegmentCells(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double padX,
            final double padY,
            final int cx0,
            final int cx1,
            final int cy0,
            final int cy1,
            final CellVisitor visitor) {
        final double dx = x1 - x0;
        final double dy = y1 - y0;
        final double segMinX = Math.min(x0, x1);
        final double segMaxX = Math.max(x0, x1);
        final double segMinY = Math.min(y0, y1);
        final double segMaxY = Math.max(y0, y1);

        if ((cx1 - cx0) >= (cy1 - cy0) && Math.abs(dx) > VERTICAL_EPS && cellW > 0.0) {
            for (int cx = cx0; cx <= cx1; cx++) {
                final double colMinX = cx == 0 ? Math.min(minX, segMinX) : (minX + cx * cellW);
                final double colMaxX = cx == cols - 1 ? Math.max(maxX, segMaxX) : (minX + (cx + 1) * cellW);
                final double xL = Math.max(segMinX, colMinX - padX);
                final double xR = Math.min(segMaxX, colMaxX + padX);
                if (xL > xR) {
                    continue;
                }
                final double tL = clamp01((xL - x0) / dx);
                final double tR = clamp01((xR - x0) / dx);
                final double yL = y0 + tL * dy;
                final double yR = y0 + tR * dy;
                final int rowMin = Math.max(cy0, cellY(Math.min(yL, yR) - padY));
                final int rowMax = Math.min(cy1, cellY(Math.max(yL, yR) + padY));
                for (int cy = rowMin; cy <= rowMax; cy++) {
                    visitor.visit(cy * cols + cx);
                }
            }
        } else if (Math.abs(dy) > VERTICAL_EPS && cellH > 0.0) {
            for (int cy = cy0; cy <= cy1; cy++) {
                final double rowMinY = cy == 0 ? Math.min(minY, segMinY) : (minY + cy * cellH);
                final double rowMaxY = cy == rows - 1 ? Math.max(maxY, segMaxY) : (minY + (cy + 1) * cellH);
                final double yL = Math.max(segMinY, rowMinY - padY);
                final double yR = Math.min(segMaxY, rowMaxY + padY);
                if (yL > yR) {
                    continue;
                }
                final double tL = clamp01((yL - y0) / dy);
                final double tR = clamp01((yR - y0) / dy);
                final double xL = x0 + tL * dx;
                final double xR = x0 + tR * dx;
                final int colMin = Math.max(cx0, cellX(Math.min(xL, xR) - padX));
                final int colMax = Math.min(cx1, cellX(Math.max(xL, xR) + padX));
                final int rowBase = cy * cols;
                for (int cx = colMin; cx <= colMax; cx++) {
                    visitor.visit(rowBase + cx);
                }
            }
        } else {
            for (int cy = cy0; cy <= cy1; cy++) {
                final int rowBase = cy * cols;
                for (int cx = cx0; cx <= cx1; cx++) {
                    visitor.visit(rowBase + cx);
                }
            }
        }
    }

    private void collectOrigVertsInCell(final int cell, final int origVerts, final IntBuffer out) {
        for (int v = vertCellHead[cell]; v != -1; v = vertNext[v]) {
            if (v < origVerts) {
                out.add(v);
            }
        }
    }

    private void collectEdgesInCell(final int cell, final int stamp, final IntBuffer out) {
        final int start = edgeCellStart[cell];
        final int end = edgeCellStart[cell + 1];
        for (int i = start; i < end; i++) {
            final int edgeOrd = edgeCellItems[i];
            if (edgeStamp[edgeOrd] != stamp) {
                edgeStamp[edgeOrd] = stamp;
                out.add(edgeOrd);
            }
        }
    }

    private int nextEdgeStamp() {
        currentEdgeStamp++;
        if (currentEdgeStamp == Integer.MAX_VALUE) {
            Arrays.fill(edgeStamp, 0);
            currentEdgeStamp = 1;
        }
        return currentEdgeStamp;
    }

    private int nextTriStamp() {
        currentTriStamp++;
        if (currentTriStamp == Integer.MAX_VALUE) {
            Arrays.fill(triStamp, 0);
            currentTriStamp = 1;
        }
        return currentTriStamp;
    }

    private int cellX(final double x) {
        if (invCellW == 0.0) {
            return 0;
        }
        final int c = (int) Math.floor((x - minX) * invCellW);
        if (c < 0) {
            return 0;
        }
        return c >= cols ? cols - 1 : c;
    }

    private int cellY(final double y) {
        if (invCellH == 0.0) {
            return 0;
        }
        final int c = (int) Math.floor((y - minY) * invCellH);
        if (c < 0) {
            return 0;
        }
        return c >= rows ? rows - 1 : c;
    }

    private static int clampDim(final int value) {
        if (value < MIN_GRID_DIM) {
            return MIN_GRID_DIM;
        }
        return Math.min(value, MAX_GRID_DIM);
    }

    private static double clamp01(final double value) {
        if (value < 0.0) {
            return 0.0;
        }
        return Math.min(value, 1.0);
    }

    private static int[] prefixSums(final int[] counts) {
        final int[] starts = new int[counts.length + 1];
        int sum = 0;
        for (int i = 0; i < counts.length; i++) {
            starts[i] = sum;
            sum += counts[i];
        }
        starts[counts.length] = sum;
        return starts;
    }
}
