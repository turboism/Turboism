package dev.turboism.adapter.cubism.optimization.triangulation;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;

/**
 * Package-private spatial edge-set hash/grid and contour Y-slab state for
 * {@link TriangulationSpatialIndex}.
 */
final class TriangulationEdgeAndContourState {

    private TriangulationEdgeAndContourState() {}

    static final class EdgeSetState {
        WeakReference<ArrayList<?>> listRef;
        long[] directedKeys;
        long[] undirectedKeys;
        boolean hasZeroDirected;
        boolean hasZeroUndirected;
        int indexedSize;
        boolean dirty;
        long version;

        long gridVersion = -1L;
        int gridEdgeCount = -1;
        int edgeCount;
        Object[] edgeObjs = TriangulationSpatialIndex.EMPTY_OBJECTS;
        float[] eaX = new float[0], eaY = new float[0], ebX = new float[0], ebY = new float[0];
        float[] minX = new float[0], maxX = new float[0], minY = new float[0], maxY = new float[0];
        int[] eaIdx = new int[0], ebIdx = new int[0];
        boolean edgeGridBuilt;
        float gridOriginX, gridOriginY, gridInvW, gridInvH;
        int gridW, gridH;
        ArrayList<Integer>[] edgeCells;
        final ArrayList<Integer> oversizedEdges = new ArrayList<>();
        int[] edgeStamp = new int[TriangulationSpatialIndex.INITIAL_ENTRIES_CAPACITY];
        int edgeStampGen;
        int[] hitIndices = new int[TriangulationSpatialIndex.INITIAL_HASH_CAPACITY];

        @SuppressWarnings("ReferenceEquality") // Avoids O(N) AbstractList.equals traversal on every edge update.
        void bindList(final ArrayList<?> list) {
            if (list != null && (listRef == null || listRef.get() != list)) {
                listRef = new WeakReference<>(list);
            }
        }

        ArrayList<?> resolveList(final Object edgeSet) throws Throwable {
            final ArrayList<?> cached = listRef != null ? listRef.get() : null;
            if (cached != null) {
                return cached;
            }
            final Object raw = TriangulationSpatialIndex.EDGE_LIST_ACCESS
                    .get(edgeSet.getClass())
                    .invokeExact(edgeSet);
            final ArrayList<?> resolved = (ArrayList<?>) raw;
            bindList(resolved);
            return resolved;
        }

        void rebuildHashFromList(final ArrayList<?> list) throws Throwable {
            final int size = list.size();
            final int cap = tableCapacityFor(size);
            directedKeys = new long[cap];
            undirectedKeys = new long[cap];
            hasZeroDirected = false;
            hasZeroUndirected = false;
            TriangulationSpatialIndex.EdgeAccess edgeAccess = null;
            TriangulationSpatialIndex.PointAccess pointAccess = null;
            for (int i = 0; i < size; i++) {
                final Object edge = list.get(i);
                if (edgeAccess == null) {
                    edgeAccess = TriangulationSpatialIndex.EDGE_ACCESS.get(edge.getClass());
                }
                final Object pa = edgeAccess.a(edge);
                final Object pb = edgeAccess.b(edge);
                if (pointAccess == null) {
                    pointAccess = TriangulationSpatialIndex.POINT_ACCESS.get(pa.getClass());
                }
                insertEdgeKeyNoGrow(pointAccess.getIndex(pa), pointAccess.getIndex(pb));
            }
            indexedSize = size;
            dirty = false;
        }

        void insertEdgeKey(final int ia, final int ib) {
            if (directedKeys == null) {
                directedKeys = new long[TriangulationSpatialIndex.INITIAL_HASH_CAPACITY];
                undirectedKeys = new long[TriangulationSpatialIndex.INITIAL_HASH_CAPACITY];
            } else if ((indexedSize + 1) * TriangulationSpatialIndex.HASH_LOAD_DIVISOR >= directedKeys.length) {
                rehashBoth(directedKeys.length * 2);
            }
            insertEdgeKeyNoGrow(ia, ib);
        }

        private void insertEdgeKeyNoGrow(final int ia, final int ib) {
            final long dirKey = (((long) ia) << TriangulationSpatialIndex.INT_MASK_SHIFT)
                    | (ib & TriangulationSpatialIndex.LOW_INT_MASK);
            if (dirKey == 0L) {
                hasZeroDirected = true;
            } else {
                insertNonZero(directedKeys, dirKey);
            }
            final int lo = Math.min(ia, ib);
            final int hi = Math.max(ia, ib);
            final long undirKey = (((long) lo) << TriangulationSpatialIndex.INT_MASK_SHIFT)
                    | (hi & TriangulationSpatialIndex.LOW_INT_MASK);
            if (undirKey == 0L) {
                hasZeroUndirected = true;
            } else {
                insertNonZero(undirectedKeys, undirKey);
            }
        }

        boolean contains(final int ia, final int ib, final boolean directed) {
            if (directed) {
                final long key = (((long) ia) << TriangulationSpatialIndex.INT_MASK_SHIFT)
                        | (ib & TriangulationSpatialIndex.LOW_INT_MASK);
                return key == 0L ? hasZeroDirected : containsNonZero(directedKeys, key);
            }
            final int lo = Math.min(ia, ib);
            final int hi = Math.max(ia, ib);
            final long key = (((long) lo) << TriangulationSpatialIndex.INT_MASK_SHIFT)
                    | (hi & TriangulationSpatialIndex.LOW_INT_MASK);
            return key == 0L ? hasZeroUndirected : containsNonZero(undirectedKeys, key);
        }

        private void rehashBoth(final int newCap) {
            final long[] nextDir = new long[newCap];
            for (final long key : directedKeys) {
                if (key != 0L) {
                    insertNonZero(nextDir, key);
                }
            }
            final long[] nextUndir = new long[newCap];
            for (final long key : undirectedKeys) {
                if (key != 0L) {
                    insertNonZero(nextUndir, key);
                }
            }
            directedKeys = nextDir;
            undirectedKeys = nextUndir;
        }

        private static int tableCapacityFor(final int size) {
            int cap = TriangulationSpatialIndex.INITIAL_HASH_CAPACITY;
            while (size * TriangulationSpatialIndex.HASH_LOAD_DIVISOR >= cap) {
                cap *= 2;
            }
            return cap;
        }

        private static int mixSlot(final long key, final int mask) {
            final long mixed = key * TriangulationSpatialIndex.HASH_MIX_CONSTANT;
            return ((int) (mixed ^ (mixed >>> TriangulationSpatialIndex.INT_MASK_SHIFT))) & mask;
        }

        private static void insertNonZero(final long[] table, final long key) {
            final int mask = table.length - 1;
            int slot = mixSlot(key, mask);
            while (true) {
                final long existing = table[slot];
                if (existing == 0L || existing == key) {
                    table[slot] = key;
                    return;
                }
                slot = (slot + 1) & mask;
            }
        }

        private static boolean containsNonZero(final long[] table, final long key) {
            if (table == null) {
                return false;
            }
            final int mask = table.length - 1;
            int slot = mixSlot(key, mask);
            while (true) {
                final long existing = table[slot];
                if (existing == 0L) {
                    return false;
                }
                if (existing == key) {
                    return true;
                }
                slot = (slot + 1) & mask;
            }
        }

        // Spatial index operates on verified host edge ArrayList elements.
        @SuppressWarnings("unchecked")
        void ensureEdgeGrid(final ArrayList<?> list) throws Throwable {
            final int size = list.size();
            if (gridVersion == version && gridEdgeCount == size && edgeCount == size) {
                return;
            }
            edgeCount = size;
            if (edgeObjs.length < size) {
                final int nextCap = Math.max(size, TriangulationSpatialIndex.INITIAL_ENTRIES_CAPACITY);
                edgeObjs = new Object[nextCap];
                eaX = new float[nextCap];
                eaY = new float[nextCap];
                ebX = new float[nextCap];
                ebY = new float[nextCap];
                minX = new float[nextCap];
                maxX = new float[nextCap];
                minY = new float[nextCap];
                maxY = new float[nextCap];
                eaIdx = new int[nextCap];
                ebIdx = new int[nextCap];
                edgeStamp = new int[nextCap];
            }
            TriangulationSpatialIndex.EdgeAccess edgeAccess = null;
            TriangulationSpatialIndex.PointAccess pointAccess = null;
            for (int i = 0; i < size; i++) {
                final Object edge = list.get(i);
                if (edgeAccess == null) {
                    edgeAccess = TriangulationSpatialIndex.EDGE_ACCESS.get(edge.getClass());
                }
                final Object pa = edgeAccess.a(edge);
                final Object pb = edgeAccess.b(edge);
                if (pointAccess == null) {
                    pointAccess = TriangulationSpatialIndex.POINT_ACCESS.get(pa.getClass());
                }
                final float ax = pointAccess.getX(pa);
                final float ay = pointAccess.getY(pa);
                final float bx = pointAccess.getX(pb);
                final float by = pointAccess.getY(pb);
                final float absDx = Math.abs(bx - ax);
                final float absDy = Math.abs(by - ay);
                final float pad = TriangulationSpatialIndex.aabbPad(absDx, absDy);
                edgeObjs[i] = edge;
                eaX[i] = ax;
                eaY[i] = ay;
                ebX[i] = bx;
                ebY[i] = by;
                eaIdx[i] = pointAccess.getIndex(pa);
                ebIdx[i] = pointAccess.getIndex(pb);
                // Symmetric bounds cover both forward projections and Cubism's +PI wrapped -180deg sector.
                minX[i] = ax - absDx - pad;
                maxX[i] = ax + absDx + pad;
                minY[i] = ay - absDy - pad;
                maxY[i] = ay + absDy + pad;
            }
            edgeGridBuilt = false;
            oversizedEdges.clear();
            if (edgeCells != null) {
                Arrays.fill(edgeCells, null);
            }
            if (size >= TriangulationSpatialIndex.MIN_EDGES_FOR_GRID) {
                buildEdgeSpatialGrid(size);
            }
            gridVersion = version;
            gridEdgeCount = size;
        }

        @SuppressWarnings({"unchecked", "rawtypes"}) // Generic array creation requires raw ArrayList[]
        private void buildEdgeSpatialGrid(final int size) {
            final int step = Math.max(1, size / TriangulationSpatialIndex.GRID_SAMPLE_LIMIT);
            final int maxSamples = Math.min(TriangulationSpatialIndex.GRID_SAMPLE_LIMIT, size);
            final float[] widths = new float[maxSamples];
            final float[] heights = new float[maxSamples];
            int samples = 0;
            for (int i = 0; i < size && samples < maxSamples; i += step) {
                if (!Float.isFinite(minX[i])
                        || !Float.isFinite(maxX[i])
                        || !Float.isFinite(minY[i])
                        || !Float.isFinite(maxY[i])) {
                    continue;
                }
                widths[samples] = maxX[i] - minX[i];
                heights[samples] = maxY[i] - minY[i];
                samples++;
            }
            if (samples == 0) {
                return;
            }
            Arrays.sort(widths, 0, samples);
            Arrays.sort(heights, 0, samples);
            final float p75W = TriangulationSpatialIndex.quantile(
                    widths,
                    samples,
                    TriangulationSpatialIndex.PERCENTILE_NUMERATOR,
                    TriangulationSpatialIndex.PERCENTILE_DENOMINATOR);
            final float p75H = TriangulationSpatialIndex.quantile(
                    heights,
                    samples,
                    TriangulationSpatialIndex.PERCENTILE_NUMERATOR,
                    TriangulationSpatialIndex.PERCENTILE_DENOMINATOR);
            final float outlierW = Math.max(
                    p75W * TriangulationSpatialIndex.OUTLIER_SPAN_FACTOR,
                    TriangulationSpatialIndex.MIN_CELL_SPAN * TriangulationSpatialIndex.OUTLIER_SPAN_FACTOR);
            final float outlierH = Math.max(
                    p75H * TriangulationSpatialIndex.OUTLIER_SPAN_FACTOR,
                    TriangulationSpatialIndex.MIN_CELL_SPAN * TriangulationSpatialIndex.OUTLIER_SPAN_FACTOR);

            float gMinX = Float.POSITIVE_INFINITY;
            float gMaxX = Float.NEGATIVE_INFINITY;
            float gMinY = Float.POSITIVE_INFINITY;
            float gMaxY = Float.NEGATIVE_INFINITY;
            int coreCount = 0;
            for (int i = 0; i < size; i++) {
                if (!Float.isFinite(minX[i])
                        || !Float.isFinite(maxX[i])
                        || !Float.isFinite(minY[i])
                        || !Float.isFinite(maxY[i])) {
                    continue;
                }
                if (maxX[i] - minX[i] <= outlierW && maxY[i] - minY[i] <= outlierH) {
                    gMinX = Math.min(gMinX, minX[i]);
                    gMaxX = Math.max(gMaxX, maxX[i]);
                    gMinY = Math.min(gMinY, minY[i]);
                    gMaxY = Math.max(gMaxY, maxY[i]);
                    coreCount++;
                }
            }
            if (coreCount * 2 < size) {
                return;
            }
            final float totalW = Math.max(gMaxX - gMinX, TriangulationSpatialIndex.MIN_CELL_SPAN);
            final float totalH = Math.max(gMaxY - gMinY, TriangulationSpatialIndex.MIN_CELL_SPAN);
            float cellW = Math.max(
                    p75W * TriangulationSpatialIndex.CELL_SCALE_PADDING,
                    Math.max(
                            totalW / TriangulationSpatialIndex.MAX_GRID_DIMENSION,
                            TriangulationSpatialIndex.MIN_CELL_SPAN));
            float cellH = Math.max(
                    p75H * TriangulationSpatialIndex.CELL_SCALE_PADDING,
                    Math.max(
                            totalH / TriangulationSpatialIndex.MAX_GRID_DIMENSION,
                            TriangulationSpatialIndex.MIN_CELL_SPAN));
            int gw = TriangulationSpatialIndex.clamp(
                    (int) Math.ceil(totalW / cellW), 1, TriangulationSpatialIndex.MAX_GRID_DIMENSION);
            int gh = TriangulationSpatialIndex.clamp(
                    (int) Math.ceil(totalH / cellH), 1, TriangulationSpatialIndex.MAX_GRID_DIMENSION);
            if (gw * gh > TriangulationSpatialIndex.MAX_TOTAL_CELLS) {
                final double scale = Math.sqrt((double) (gw * gh) / (double) TriangulationSpatialIndex.MAX_TOTAL_CELLS);
                cellW *= (float) scale;
                cellH *= (float) scale;
                gw = TriangulationSpatialIndex.clamp(
                        (int) Math.ceil(totalW / cellW), 1, TriangulationSpatialIndex.MAX_GRID_DIMENSION);
                gh = TriangulationSpatialIndex.clamp(
                        (int) Math.ceil(totalH / cellH), 1, TriangulationSpatialIndex.MAX_GRID_DIMENSION);
            }
            final int totalCells = gw * gh;
            if (edgeCells == null || edgeCells.length < totalCells) {
                edgeCells = new ArrayList[totalCells];
            }
            gridOriginX = gMinX;
            gridOriginY = gMinY;
            gridInvW = 1.0f / cellW;
            gridInvH = 1.0f / cellH;
            gridW = gw;
            gridH = gh;
            edgeGridBuilt = true;

            for (int i = 0; i < size; i++) {
                if (!Float.isFinite(minX[i])
                        || !Float.isFinite(maxX[i])
                        || !Float.isFinite(minY[i])
                        || !Float.isFinite(maxY[i])) {
                    oversizedEdges.add(i);
                    continue;
                }
                final int gx0 = (int) Math.floor((minX[i] - gridOriginX) * gridInvW);
                final int gx1 = (int) Math.floor((maxX[i] - gridOriginX) * gridInvW);
                final int gy0 = (int) Math.floor((minY[i] - gridOriginY) * gridInvH);
                final int gy1 = (int) Math.floor((maxY[i] - gridOriginY) * gridInvH);
                if (gx0 < 0
                        || gx1 >= gw
                        || gy0 < 0
                        || gy1 >= gh
                        || (gx1 - gx0 + 1) * (gy1 - gy0 + 1) > TriangulationSpatialIndex.MAX_CELLS_PER_ITEM) {
                    oversizedEdges.add(i);
                    continue;
                }
                for (int gy = gy0; gy <= gy1; gy++) {
                    final int rowOffset = gy * gw;
                    for (int gx = gx0; gx <= gx1; gx++) {
                        final int cellIdx = rowOffset + gx;
                        ArrayList<Integer> bucket = edgeCells[cellIdx];
                        if (bucket == null) {
                            bucket = new ArrayList<>(4);
                            edgeCells[cellIdx] = bucket;
                        }
                        bucket.add(i);
                    }
                }
            }
        }

        Iterator<Object> queryCollinearCandidates(final float px, final float py, final int pointIndex) {
            if (!edgeGridBuilt) {
                ArrayList<Object> hits = null;
                for (int i = 0; i < edgeCount; i++) {
                    if (passesScalarEdgeFilter(i, px, py, pointIndex)) {
                        if (hits == null) {
                            hits = new ArrayList<>(2);
                        }
                        hits.add(edgeObjs[i]);
                    }
                }
                return hits == null ? null : hits.iterator();
            }

            int hitCount = 0;
            final int stampId = nextEdgeStamp();
            final int gx = (int) Math.floor((px - gridOriginX) * gridInvW);
            final int gy = (int) Math.floor((py - gridOriginY) * gridInvH);
            if (gx >= 0 && gx < gridW && gy >= 0 && gy < gridH) {
                final ArrayList<Integer> bucket = edgeCells[gy * gridW + gx];
                if (bucket != null) {
                    for (int i = bucket.size() - 1; i >= 0; i--) {
                        final int idx = bucket.get(i);
                        if (edgeStamp[idx] == stampId) {
                            continue;
                        }
                        edgeStamp[idx] = stampId;
                        if (passesScalarEdgeFilter(idx, px, py, pointIndex)) {
                            hitCount = recordHit(hitCount, idx);
                        }
                    }
                }
            }
            for (int i = oversizedEdges.size() - 1; i >= 0; i--) {
                final int idx = oversizedEdges.get(i);
                if (edgeStamp[idx] == stampId) {
                    continue;
                }
                edgeStamp[idx] = stampId;
                if (passesScalarEdgeFilter(idx, px, py, pointIndex)) {
                    hitCount = recordHit(hitCount, idx);
                }
            }
            if (hitCount == 0) {
                return null;
            }
            if (hitCount == 1) {
                return Collections.singletonList(edgeObjs[hitIndices[0]]).iterator();
            }
            TriangulationSpatialIndex.sortInts(hitIndices, hitCount);
            final ArrayList<Object> hits = new ArrayList<>(hitCount);
            for (int i = 0; i < hitCount; i++) {
                hits.add(edgeObjs[hitIndices[i]]);
            }
            return hits.iterator();
        }

        private int recordHit(final int hitCount, final int edgeIndex) {
            if (hitCount == hitIndices.length) {
                hitIndices = Arrays.copyOf(hitIndices, hitIndices.length * 2);
            }
            hitIndices[hitCount] = edgeIndex;
            return hitCount + 1;
        }

        private int nextEdgeStamp() {
            if (++edgeStampGen == 0) {
                Arrays.fill(edgeStamp, 0);
                edgeStampGen = 1;
            }
            return edgeStampGen;
        }

        private boolean passesScalarEdgeFilter(final int idx, final float px, final float py, final int pointIndex) {
            if (pointIndex == eaIdx[idx] || pointIndex == ebIdx[idx]) {
                return false;
            }
            if (px < minX[idx] || px > maxX[idx] || py < minY[idx] || py > maxY[idx]) {
                return false;
            }
            final float ax = eaX[idx];
            final float ay = eaY[idx];
            final float dx1 = ebX[idx] - ax;
            final float dy1 = ebY[idx] - ay;
            final float dx2 = px - ax;
            final float dy2 = py - ay;
            final float cross = dx1 * dy2 - dy1 * dx2;
            final float dot = dx1 * dx2 + dy1 * dy2;
            return !TriangulationSpatialIndex.rejectCollinear(cross, dot);
        }
    }

    static final class ContourData {
        final float minX, maxX, minY, maxY;
        final float[] segMinX, segMaxX, segMinY, segMaxY;
        final float[] upX, upY, downX, downY;
        final int[] slabOffsets, slabCounts, slabEdges;
        final float slabOriginY, slabInvH;
        final boolean hasSlabs;

        private ContourData(
                final float minX,
                final float maxX,
                final float minY,
                final float maxY,
                final float[] segMinX,
                final float[] segMaxX,
                final float[] segMinY,
                final float[] segMaxY,
                final float[] upX,
                final float[] upY,
                final float[] downX,
                final float[] downY,
                final int[] slabOffsets,
                final int[] slabCounts,
                final int[] slabEdges,
                final float slabOriginY,
                final float slabInvH) {
            this.minX = minX;
            this.maxX = maxX;
            this.minY = minY;
            this.maxY = maxY;
            this.segMinX = segMinX;
            this.segMaxX = segMaxX;
            this.segMinY = segMinY;
            this.segMaxY = segMaxY;
            this.upX = upX;
            this.upY = upY;
            this.downX = downX;
            this.downY = downY;
            this.slabOffsets = slabOffsets;
            this.slabCounts = slabCounts;
            this.slabEdges = slabEdges;
            this.slabOriginY = slabOriginY;
            this.slabInvH = slabInvH;
            this.hasSlabs = slabEdges != null;
        }

        static ContourData compile(final int[] indices, final float[] px, final float[] py) {
            final int n = indices.length;
            if (n == 0) {
                return new ContourData(
                        Float.POSITIVE_INFINITY,
                        Float.NEGATIVE_INFINITY,
                        Float.POSITIVE_INFINITY,
                        Float.NEGATIVE_INFINITY,
                        new float[0],
                        new float[0],
                        new float[0],
                        new float[0],
                        new float[0],
                        new float[0],
                        new float[0],
                        new float[0],
                        null,
                        null,
                        null,
                        0.0f,
                        0.0f);
            }
            final float[] segMinX = new float[n];
            final float[] segMaxX = new float[n];
            final float[] segMinY = new float[n];
            final float[] segMaxY = new float[n];
            final float[] upX = new float[n];
            final float[] upY = new float[n];
            final float[] downX = new float[n];
            final float[] downY = new float[n];
            float cMinX = Float.POSITIVE_INFINITY;
            float cMaxX = Float.NEGATIVE_INFINITY;
            float cMinY = Float.POSITIVE_INFINITY;
            float cMaxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) {
                final int i1 = indices[i];
                final int i2 = indices[(i + 1) % n];
                final float x1 = px[i1];
                final float y1 = py[i1];
                final float x2 = px[i2];
                final float y2 = py[i2];
                cMinX = Math.min(cMinX, x1);
                cMaxX = Math.max(cMaxX, x1);
                cMinY = Math.min(cMinY, y1);
                cMaxY = Math.max(cMaxY, y1);
                segMinX[i] = Math.min(x1, x2);
                segMaxX[i] = Math.max(x1, x2);
                segMinY[i] = Math.min(y1, y2);
                segMaxY[i] = Math.max(y1, y2);
                if (y1 > y2) {
                    upX[i] = x1;
                    upY[i] = y1;
                    downX[i] = x2;
                    downY[i] = y2;
                } else {
                    upX[i] = x2;
                    upY[i] = y2;
                    downX[i] = x1;
                    downY[i] = y1;
                }
            }
            final float pad = TriangulationSpatialIndex.aabbPad(cMaxX - cMinX, cMaxY - cMinY);
            final float paddedMinX = Float.isFinite(cMinX) ? cMinX - pad : Float.NEGATIVE_INFINITY;
            final float paddedMaxX = Float.isFinite(cMaxX) ? cMaxX + pad : Float.POSITIVE_INFINITY;
            final float paddedMinY = Float.isFinite(cMinY) ? cMinY - pad : Float.NEGATIVE_INFINITY;
            final float paddedMaxY = Float.isFinite(cMaxY) ? cMaxY + pad : Float.POSITIVE_INFINITY;

            int[] slabOffsets = null;
            int[] slabCounts = null;
            int[] slabEdges = null;
            float slabOriginY = 0.0f;
            float slabInvH = 0.0f;
            final float spanY = cMaxY - cMinY;
            if (n >= TriangulationSpatialIndex.CONTOUR_SLAB_MIN_EDGES
                    && Float.isFinite(spanY)
                    && spanY > TriangulationSpatialIndex.MIN_CELL_SPAN) {
                slabOriginY = cMinY;
                slabInvH = (float) TriangulationSpatialIndex.CONTOUR_SLAB_COUNT / spanY;
                slabCounts = new int[TriangulationSpatialIndex.CONTOUR_SLAB_COUNT];
                int totalRefs = 0;
                for (int i = 0; i < n; i++) {
                    final int s0 = TriangulationSpatialIndex.clamp(
                            (int) Math.floor((segMinY[i] - slabOriginY) * slabInvH),
                            0,
                            TriangulationSpatialIndex.CONTOUR_SLAB_COUNT - 1);
                    final int s1 = TriangulationSpatialIndex.clamp(
                            (int) Math.floor((segMaxY[i] - slabOriginY) * slabInvH),
                            0,
                            TriangulationSpatialIndex.CONTOUR_SLAB_COUNT - 1);
                    for (int s = s0; s <= s1; s++) {
                        slabCounts[s]++;
                        totalRefs++;
                    }
                }
                slabOffsets = new int[TriangulationSpatialIndex.CONTOUR_SLAB_COUNT];
                final int[] cursors = new int[TriangulationSpatialIndex.CONTOUR_SLAB_COUNT];
                int offset = 0;
                for (int s = 0; s < TriangulationSpatialIndex.CONTOUR_SLAB_COUNT; s++) {
                    slabOffsets[s] = offset;
                    cursors[s] = offset;
                    offset += slabCounts[s];
                }
                slabEdges = new int[totalRefs];
                for (int i = 0; i < n; i++) {
                    final int s0 = TriangulationSpatialIndex.clamp(
                            (int) Math.floor((segMinY[i] - slabOriginY) * slabInvH),
                            0,
                            TriangulationSpatialIndex.CONTOUR_SLAB_COUNT - 1);
                    final int s1 = TriangulationSpatialIndex.clamp(
                            (int) Math.floor((segMaxY[i] - slabOriginY) * slabInvH),
                            0,
                            TriangulationSpatialIndex.CONTOUR_SLAB_COUNT - 1);
                    for (int s = s0; s <= s1; s++) {
                        slabEdges[cursors[s]++] = i;
                    }
                }
            }
            return new ContourData(
                    paddedMinX,
                    paddedMaxX,
                    paddedMinY,
                    paddedMaxY,
                    segMinX,
                    segMaxX,
                    segMinY,
                    segMaxY,
                    upX,
                    upY,
                    downX,
                    downY,
                    slabOffsets,
                    slabCounts,
                    slabEdges,
                    slabOriginY,
                    slabInvH);
        }

        boolean contains(final float cx, final float cy) {
            if (cx < minX || cx > maxX || cy < minY || cy > maxY) {
                return false;
            }
            int crossings = 0;
            if (hasSlabs) {
                final int slab = TriangulationSpatialIndex.clamp(
                        (int) Math.floor((cy - slabOriginY) * slabInvH),
                        0,
                        TriangulationSpatialIndex.CONTOUR_SLAB_COUNT - 1);
                final int start = slabOffsets[slab];
                final int end = start + slabCounts[slab];
                for (int k = start; k < end; k++) {
                    crossings += edgeCrossing(slabEdges[k], cx, cy);
                }
            } else {
                final int n = segMaxX.length;
                for (int i = 0; i < n; i++) {
                    crossings += edgeCrossing(i, cx, cy);
                }
            }
            return (crossings & 1) != 0;
        }

        private int edgeCrossing(final int i, final float cx, final float cy) {
            if (cx > segMaxX[i]) {
                return 0;
            }
            if (cy < segMinY[i] || cy >= segMaxY[i]) {
                return 0;
            }
            final float ux = upX[i];
            final float uy = upY[i];
            final float cross = (downX[i] - ux) * (cy - uy) - (downY[i] - uy) * (cx - ux);
            return cross < 0.0f ? 1 : 0;
        }
    }
}
