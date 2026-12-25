package dev.turboism.plugin.turbomesh.domain.regions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Averages nearby sites after every point exists.
 *
 * <p>Two sites closer than the merge radius become one vertex at the mass-weighted mean of their
 * original positions, so repeated merges stay anchored to the sampled geometry. A merge is only
 * accepted while the plane graph keeps its face count, every ring keeps at least three distinct
 * vertices and stays a simple loop, and no edge starts to cross or overlap another one.</p>
 */
final class SiteMerger {

    /** Number of priority-queue iterations between cooperative cancellation checks. */
    private static final int CANCELLATION_CHECK_STRIDE = 64;

    /** Maximum cells a single edge may occupy before being routed to the overflow list. */
    private static final int MAX_CELLS_PER_EDGE = 16;

    /** Maximum cell span in one axis for a regular grid-indexed edge. */
    private static final int MAX_EDGE_CELL_SPAN = 4;

    /** Maximum cells probed for a query edge before falling back to scanning alive edges. */
    private static final int MAX_QUERY_CELLS = 256;

    private SiteMerger() {}

    /**
     * @param radius candidate merge distance in pixels; not a guaranteed final separation
     */
    static SiteGraph.Snapshot merge(final SiteGraph.Snapshot in, final double radius) {
        return merge(in, radius, null);
    }

    /**
     * Merges sites closer than {@code radius} while checking {@code cancelled} cooperatively.
     *
     * @param radius candidate merge distance in pixels; not a guaranteed final separation
     * @param cancelled optional cancellation predicate; when true, throws {@link CancellationException}
     */
    static SiteGraph.Snapshot merge(final SiteGraph.Snapshot in, final double radius, final BooleanSupplier cancelled) {
        checkCancelled(cancelled);
        final int siteCount = in.siteCount();
        if (siteCount < 2 || !(radius > 0.0)) {
            return in;
        }

        final boolean[] active = new boolean[siteCount];
        Arrays.fill(active, true);
        final boolean[] boundary = new boolean[siteCount];
        for (int i = 0; i < Math.min(in.boundaryCount(), siteCount); i++) {
            boundary[i] = true;
        }
        final double[] mass = new double[siteCount];
        Arrays.fill(mass, 1.0);
        final double[] xs = in.xs().clone();
        final double[] ys = in.ys().clone();
        final int[] version = new int[siteCount];

        // Fixed-size edge arrays preserving original insertion indices (lower index = higher role priority).
        final int edgeCount = in.edgeCount();
        final int[] edgeA = new int[edgeCount];
        final int[] edgeB = new int[edgeCount];
        final ConstraintRole[] edgeRoles = in.edgeRoles().clone();
        final boolean[] edgeAlive = new boolean[edgeCount];
        final Map<Long, Integer> edgeLookup = new HashMap<>(Math.max(16, edgeCount * 2));
        final IntList[] adj = new IntList[siteCount];
        for (int i = 0; i < siteCount; i++) {
            adj[i] = new IntList(4);
        }
        final int[] parent = new int[siteCount];
        for (int i = 0; i < siteCount; i++) {
            parent[i] = i;
        }

        for (int e = 0; e < edgeCount; e++) {
            final int u = in.edgeA()[e];
            final int v = in.edgeB()[e];
            if (u == v || u < 0 || v < 0 || u >= siteCount || v >= siteCount) {
                continue;
            }
            final int low = Math.min(u, v);
            final int high = Math.max(u, v);
            final long key = edgeKey(low, high);
            if (edgeLookup.putIfAbsent(key, e) != null) {
                continue;
            }
            edgeA[e] = low;
            edgeB[e] = high;
            edgeAlive[e] = true;
            adj[low].add(high);
            adj[high].add(low);
            DisjointSets.union(parent, low, high);
        }

        // Rings and vertex-to-ring inverted index.
        final List<int[]> rings = new ArrayList<>(in.rings().size());
        final IntList[] vertexToRings = new IntList[siteCount];
        final int[] seenStamp = new int[siteCount];
        int ringStamp = 0;
        boolean hasInvalidRing = false;
        for (int r = 0; r < in.rings().size(); r++) {
            final int[] ring = in.rings().get(r).clone();
            rings.add(ring);
            ringStamp = nextStamp(seenStamp, ringStamp);
            int distinct = 0;
            for (final int v : ring) {
                if (v >= 0 && v < siteCount && seenStamp[v] != ringStamp) {
                    seenStamp[v] = ringStamp;
                    distinct++;
                    if (vertexToRings[v] == null) {
                        vertexToRings[v] = new IntList(2);
                    }
                    vertexToRings[v].add(r);
                }
            }
            if (ring.length < 3 || distinct < 3) {
                hasInvalidRing = true;
            }
        }
        if (hasInvalidRing) {
            return compact(xs, ys, active, boundary, edgeA, edgeB, edgeRoles, edgeAlive, rings);
        }

        // Edge AABB spatial index.
        final EdgeSpatialIndex edgeIndex =
                new EdgeSpatialIndex(edgeCount, computeEdgeCellSize(xs, ys, edgeA, edgeB, edgeAlive, radius));
        for (int e = 0; e < edgeCount; e++) {
            if (edgeAlive[e]) {
                edgeIndex.insert(e, xs[edgeA[e]], ys[edgeA[e]], xs[edgeB[e]], ys[edgeB[e]]);
            }
        }

        // Persistent vertex spatial grid (cell size = radius) and deterministic min-heap.
        final double radiusSq = radius * radius;
        final VertexSpatialGrid vertexGrid = new VertexSpatialGrid(siteCount, radius);
        for (int i = 0; i < siteCount; i++) {
            vertexGrid.insert(i, xs[i], ys[i]);
        }
        final PriorityQueue<CandidatePair> queue = new PriorityQueue<>();
        for (int i = 0; i < siteCount; i++) {
            vertexGrid.enqueueNeighbors(i, xs, ys, active, version, radiusSq, true, queue);
        }

        final RejectedStore rejected = new RejectedStore(siteCount);
        final int[] neighborStamp = new int[siteCount];
        int currentNeighborStamp = 0;
        final IntList candidateNeighbors = new IntList(16);
        final IntList wakeVertices = new IntList(16);
        final IntList removedEdges = new IntList(16);

        int iterations = 0;
        while (!queue.isEmpty()) {
            if ((++iterations & (CANCELLATION_CHECK_STRIDE - 1)) == 0) {
                checkCancelled(cancelled);
            }
            final CandidatePair pair = queue.poll();
            final int a = pair.a();
            final int b = pair.b();
            if (!active[a] || !active[b] || version[a] != pair.versionA() || version[b] != pair.versionB()) {
                continue;
            }

            // 1. O(min(deg(a), deg(b))) local Euler face-count check.
            final int degA = adj[a].size();
            final int degB = adj[b].size();
            final boolean hasEdgeAB = degA > 0 && degB > 0 && edgeLookup.containsKey(edgeKey(a, b));
            final boolean isolatedPairEdge = degA == 1 && degB == 1 && hasEdgeAB;
            if (degA > 0 && degB > 0 && !isolatedPairEdge) {
                if (DisjointSets.find(parent, a) == DisjointSets.find(parent, b)) {
                    final int common = countCommonNeighbors(a, b, adj, edgeLookup);
                    final int deltaF = 1 - (hasEdgeAB ? 1 : 0) - common;
                    if (deltaF != 0) {
                        rejected.register(a, b, version[a], version[b], adj, -1, -1);
                        continue;
                    }
                }
            }

            // 2. Local ring rewrite check for rings containing b only.
            final IntList touchedRingIds = vertexToRings[b];
            List<int[]> touchedBefore = null;
            List<int[]> touchedCandidate = null;
            if (touchedRingIds != null && touchedRingIds.size() > 0) {
                final int count = touchedRingIds.size();
                touchedBefore = new ArrayList<>(count);
                touchedCandidate = new ArrayList<>(count);
                boolean ringsValid = true;
                for (int i = 0; i < count; i++) {
                    final int ringIdx = touchedRingIds.get(i);
                    final int[] oldRing = rings.get(ringIdx);
                    ringStamp = nextStamp(seenStamp, ringStamp);
                    final int[] rewritten = rewriteRing(oldRing, a, b, seenStamp, ringStamp);
                    if (rewritten == null) {
                        ringsValid = false;
                        break;
                    }
                    touchedBefore.add(oldRing);
                    touchedCandidate.add(rewritten);
                }
                if (!ringsValid) {
                    rejected.register(a, b, version[a], version[b], adj, -1, -1);
                    continue;
                }
            }

            // 3. Compute candidate coordinates and apply in-place (with rollback on rejection).
            final double oldX = xs[a];
            final double oldY = ys[a];
            final double newX;
            final double newY;
            if (boundary[a] && !boundary[b]) {
                newX = xs[a];
                newY = ys[a];
            } else if (!boundary[a] && boundary[b]) {
                newX = xs[b];
                newY = ys[b];
            } else {
                newX = (xs[a] * mass[a] + xs[b] * mass[b]) / (mass[a] + mass[b]);
                newY = (ys[a] * mass[a] + ys[b] * mass[b]) / (mass[a] + mass[b]);
            }

            // Fast path: two isolated vertices with no edges and no rings cannot break embedding or rings.
            final boolean hasPostMergeEdges = (degA > 0 || degB > 0) && !isolatedPairEdge;
            if (hasPostMergeEdges || touchedCandidate != null) {
                xs[a] = newX;
                ys[a] = newY;

                // 4. Spatial-indexed embedding check for all post-merge edges incident to a.
                if (hasPostMergeEdges) {
                    candidateNeighbors.clear();
                    currentNeighborStamp = nextStamp(neighborStamp, currentNeighborStamp);
                    neighborStamp[a] = currentNeighborStamp;
                    neighborStamp[b] = currentNeighborStamp;
                    for (int i = 0; i < degA; i++) {
                        final int w = adj[a].get(i);
                        if (neighborStamp[w] != currentNeighborStamp) {
                            neighborStamp[w] = currentNeighborStamp;
                            candidateNeighbors.add(w);
                        }
                    }
                    for (int i = 0; i < degB; i++) {
                        final int w = adj[b].get(i);
                        if (neighborStamp[w] != currentNeighborStamp) {
                            neighborStamp[w] = currentNeighborStamp;
                            candidateNeighbors.add(w);
                        }
                    }

                    int blockerEdge = -1;
                    for (int i = 0; i < candidateNeighbors.size(); i++) {
                        final int w = candidateNeighbors.get(i);
                        blockerEdge = edgeIndex.findBlocker(
                                newX, newY, xs[w], ys[w], a, b, w, xs, ys, edgeA, edgeB, edgeAlive);
                        if (blockerEdge >= 0) {
                            break;
                        }
                    }
                    if (blockerEdge >= 0) {
                        xs[a] = oldX;
                        ys[a] = oldY;
                        rejected.register(a, b, version[a], version[b], adj, edgeA[blockerEdge], edgeB[blockerEdge]);
                        continue;
                    }
                }

                // 5. Ring simplicity audit on touched rings only.
                if (touchedCandidate != null
                        && !DomainRingAudit.acceptsRingRewrite(xs, ys, touchedBefore, touchedCandidate, b, a)) {
                    xs[a] = oldX;
                    ys[a] = oldY;
                    rejected.register(a, b, version[a], version[b], adj, -1, -1);
                    continue;
                }
            } else {
                xs[a] = newX;
                ys[a] = newY;
            }

            // 6. Accept merge: collect wake-up neighborhood before mutating adjacency lists.
            wakeVertices.clear();
            currentNeighborStamp = nextStamp(neighborStamp, currentNeighborStamp);
            addUnique(wakeVertices, a, neighborStamp, currentNeighborStamp);
            addUnique(wakeVertices, b, neighborStamp, currentNeighborStamp);
            for (int i = 0; i < degA; i++) {
                addUnique(wakeVertices, adj[a].get(i), neighborStamp, currentNeighborStamp);
            }
            for (int i = 0; i < degB; i++) {
                addUnique(wakeVertices, adj[b].get(i), neighborStamp, currentNeighborStamp);
            }

            // Remove all currently alive edges incident to a or b from edgeIndex before updating topology.
            removedEdges.clear();
            for (int i = 0; i < degA; i++) {
                final Integer eId = edgeLookup.get(edgeKey(a, adj[a].get(i)));
                if (eId != null) {
                    removedEdges.add(eId);
                }
            }
            for (int i = 0; i < degB; i++) {
                final int w = adj[b].get(i);
                if (w == a) {
                    continue;
                }
                final Integer eId = edgeLookup.get(edgeKey(b, w));
                if (eId != null) {
                    removedEdges.add(eId);
                }
            }
            for (int i = 0; i < removedEdges.size(); i++) {
                edgeIndex.remove(removedEdges.get(i));
            }

            // Update vertex state.
            mass[a] += mass[b];
            active[b] = false;
            if (boundary[b]) {
                boundary[a] = true;
            }
            boundary[b] = false;
            version[a]++;

            // Update edge table, adjacency lists, and persistent DSU.
            if (hasEdgeAB) {
                final Integer eAB = edgeLookup.remove(edgeKey(a, b));
                if (eAB != null) {
                    edgeAlive[eAB] = false;
                }
                adj[a].removeSwap(b);
                adj[b].removeSwap(a);
            }
            for (int i = 0; i < adj[b].size(); i++) {
                final int w = adj[b].get(i);
                final Integer eB = edgeLookup.remove(edgeKey(b, w));
                if (eB == null) {
                    continue;
                }
                final long keyAW = edgeKey(a, w);
                final Integer existingEA = edgeLookup.get(keyAW);
                if (existingEA != null) {
                    // Parallel edge collapse: preserve the lower original edge index and its ConstraintRole.
                    if (eB < existingEA) {
                        edgeAlive[existingEA] = false;
                        edgeA[eB] = Math.min(a, w);
                        edgeB[eB] = Math.max(a, w);
                        edgeLookup.put(keyAW, eB);
                    } else {
                        edgeAlive[eB] = false;
                    }
                    adj[w].removeSwap(b);
                } else {
                    edgeA[eB] = Math.min(a, w);
                    edgeB[eB] = Math.max(a, w);
                    edgeLookup.put(keyAW, eB);
                    adj[a].add(w);
                    adj[w].replaceFirst(b, a);
                }
            }
            adj[b].clear();

            if (isolatedPairEdge) {
                parent[a] = a;
            } else if (degB > 0) {
                DisjointSets.union(parent, a, b);
            }

            // Re-insert surviving edges incident to a with updated AABBs.
            for (int i = 0; i < adj[a].size(); i++) {
                final int w = adj[a].get(i);
                final Integer eId = edgeLookup.get(edgeKey(a, w));
                if (eId != null && edgeAlive[eId]) {
                    edgeIndex.insert(eId, xs[a], ys[a], xs[w], ys[w]);
                }
            }

            // Update rings and vertexToRings inverted index.
            if (touchedCandidate != null) {
                for (int i = 0; i < touchedRingIds.size(); i++) {
                    final int ringIdx = touchedRingIds.get(i);
                    rings.set(ringIdx, touchedCandidate.get(i));
                    if (vertexToRings[a] == null) {
                        vertexToRings[a] = new IntList(2);
                    }
                    if (!vertexToRings[a].contains(ringIdx)) {
                        vertexToRings[a].add(ringIdx);
                    }
                }
                vertexToRings[b].clear();
            }

            // Update vertex spatial grid and emit new local candidate pairs.
            vertexGrid.remove(b);
            vertexGrid.moveIfNeeded(a, xs[a], ys[a]);
            vertexGrid.enqueueNeighbors(a, xs, ys, active, version, radiusSq, false, queue);

            // Wake rejected pairs watching any vertex in the local dirty neighborhood.
            for (int i = 0; i < wakeVertices.size(); i++) {
                rejected.wake(wakeVertices.get(i), xs, ys, active, version, radiusSq, queue);
            }
        }

        checkCancelled(cancelled);
        return compact(xs, ys, active, boundary, edgeA, edgeB, edgeRoles, edgeAlive, rings);
    }

    private static int countCommonNeighbors(
            final int a, final int b, final IntList[] adj, final Map<Long, Integer> edgeLookup) {
        final IntList small;
        final int other;
        if (adj[a].size() <= adj[b].size()) {
            small = adj[a];
            other = b;
        } else {
            small = adj[b];
            other = a;
        }
        int common = 0;
        for (int i = 0; i < small.size(); i++) {
            final int w = small.get(i);
            if (w != other && edgeLookup.containsKey(edgeKey(other, w))) {
                common++;
            }
        }
        return common;
    }

    /**
     * Rewrites {@code ring} replacing {@code b} with {@code a}, collapsing consecutive and
     * wrap-around duplicates, and verifying {@code size >= 3}, {@code distinct >= 3}, and at most
     * one occurrence of {@code a}.
     */
    private static int[] rewriteRing(
            final int[] ring, final int a, final int b, final int[] seenStamp, final int stamp) {
        final int[] replaced = new int[ring.length];
        int size = 0;
        for (final int vertex : ring) {
            final int mapped = vertex == b ? a : vertex;
            if (size > 0 && replaced[size - 1] == mapped) {
                continue;
            }
            replaced[size++] = mapped;
        }
        if (size > 1 && replaced[0] == replaced[size - 1]) {
            size--;
        }
        if (size < 3) {
            return null;
        }
        int distinct = 0;
        int occurrencesOfA = 0;
        for (int i = 0; i < size; i++) {
            final int v = replaced[i];
            if (v == a) {
                occurrencesOfA++;
                if (occurrencesOfA > 1) {
                    return null;
                }
            }
            if (seenStamp[v] != stamp) {
                seenStamp[v] = stamp;
                distinct++;
            }
        }
        if (distinct < 3) {
            return null;
        }
        return size == replaced.length ? replaced : Arrays.copyOf(replaced, size);
    }

    private static double computeEdgeCellSize(
            final double[] xs,
            final double[] ys,
            final int[] edgeA,
            final int[] edgeB,
            final boolean[] edgeAlive,
            final double radius) {
        int aliveCount = 0;
        for (final boolean alive : edgeAlive) {
            if (alive) {
                aliveCount++;
            }
        }
        if (aliveCount == 0) {
            return Math.max(radius, 1.0);
        }
        final double[] lengths = new double[aliveCount];
        int k = 0;
        for (int e = 0; e < edgeAlive.length; e++) {
            if (edgeAlive[e]) {
                lengths[k++] = Math.hypot(xs[edgeA[e]] - xs[edgeB[e]], ys[edgeA[e]] - ys[edgeB[e]]);
            }
        }
        Arrays.sort(lengths);
        final double median = lengths[aliveCount / 2];
        final double cellSize = Math.max(radius, median);
        return cellSize > 0.0 && Double.isFinite(cellSize) ? cellSize : Math.max(radius, 1.0);
    }

    private static long edgeKey(final int u, final int v) {
        final int low = Math.min(u, v);
        final int high = Math.max(u, v);
        return ((long) low << 32) | (high & 0xFFFF_FFFFL);
    }

    private static int nextStamp(final int[] stamps, final int current) {
        final int next = current + 1;
        if (next != 0) {
            return next;
        }
        Arrays.fill(stamps, 0);
        return 1;
    }

    private static void addUnique(final IntList list, final int value, final int[] stamps, final int stamp) {
        if (stamps[value] != stamp) {
            stamps[value] = stamp;
            list.add(value);
        }
    }

    private static void checkCancelled(final BooleanSupplier cancelled) {
        if (Thread.currentThread().isInterrupted() || (cancelled != null && cancelled.getAsBoolean())) {
            throw new CancellationException("site merging was cancelled");
        }
    }

    private static SiteGraph.Snapshot compact(
            final double[] xs,
            final double[] ys,
            final boolean[] active,
            final boolean[] boundary,
            final int[] edgeA,
            final int[] edgeB,
            final ConstraintRole[] edgeRoles,
            final boolean[] edgeAlive,
            final List<int[]> rings) {
        final int[] order = new int[xs.length];
        int orderSize = 0;
        for (int i = 0; i < xs.length; i++) {
            if (active[i] && boundary[i]) {
                order[orderSize++] = i;
            }
        }
        final int boundaryCount = orderSize;
        for (int i = 0; i < xs.length; i++) {
            if (active[i] && !boundary[i]) {
                order[orderSize++] = i;
            }
        }
        final int[] remap = new int[xs.length];
        Arrays.fill(remap, -1);
        final double[] outX = new double[orderSize];
        final double[] outY = new double[orderSize];
        for (int i = 0; i < orderSize; i++) {
            final int source = order[i];
            remap[source] = i;
            outX[i] = xs[source];
            outY[i] = ys[source];
        }
        int aliveEdges = 0;
        for (final boolean alive : edgeAlive) {
            if (alive) {
                aliveEdges++;
            }
        }
        final int[] outEdgeA = new int[aliveEdges];
        final int[] outEdgeB = new int[aliveEdges];
        final ConstraintRole[] outRoles = new ConstraintRole[aliveEdges];
        int kept = 0;
        for (int e = 0; e < edgeAlive.length; e++) {
            if (!edgeAlive[e]) {
                continue;
            }
            final int a = remap[edgeA[e]];
            final int b = remap[edgeB[e]];
            if (a < 0 || b < 0 || a == b) {
                continue;
            }
            outEdgeA[kept] = Math.min(a, b);
            outEdgeB[kept] = Math.max(a, b);
            outRoles[kept] = edgeRoles[e];
            kept++;
        }
        final List<int[]> outRings = new ArrayList<>(rings.size());
        for (final int[] ring : rings) {
            final int[] mapped = new int[ring.length];
            int mappedSize = 0;
            for (final int vertex : ring) {
                final int target = vertex < remap.length ? remap[vertex] : -1;
                if (target >= 0 && (mappedSize == 0 || mapped[mappedSize - 1] != target)) {
                    mapped[mappedSize++] = target;
                }
            }
            if (mappedSize > 1 && mapped[0] == mapped[mappedSize - 1]) {
                mappedSize--;
            }
            if (mappedSize >= 3) {
                outRings.add(mappedSize == mapped.length ? mapped : Arrays.copyOf(mapped, mappedSize));
            }
        }
        return new SiteGraph.Snapshot(
                        outX,
                        outY,
                        kept == aliveEdges ? outEdgeA : Arrays.copyOf(outEdgeA, kept),
                        kept == aliveEdges ? outEdgeB : Arrays.copyOf(outEdgeB, kept),
                        kept == aliveEdges ? outRoles : Arrays.copyOf(outRoles, kept),
                        boundaryCount)
                .withRings(outRings);
    }

    /** Deterministic priority-queue entry with cached squared distance and endpoint versions. */
    private record CandidatePair(int a, int b, double distSq, int versionA, int versionB)
            implements Comparable<CandidatePair> {

        @Override
        public int compareTo(final CandidatePair other) {
            int cmp = Double.compare(this.distSq, other.distSq);
            if (cmp != 0) {
                return cmp;
            }
            cmp = Integer.compare(this.a, other.a);
            if (cmp != 0) {
                return cmp;
            }
            return Integer.compare(this.b, other.b);
        }
    }

    /** Persistent uniform spatial grid for active sites (cell size = merge radius). */
    private static final class VertexSpatialGrid {
        private final double cellSize;
        private final long[] cellKeys;
        private final Map<Long, IntList> buckets;

        VertexSpatialGrid(final int siteCount, final double cellSize) {
            this.cellSize = cellSize;
            this.cellKeys = new long[siteCount];
            this.buckets = new HashMap<>(Math.max(16, siteCount));
        }

        void insert(final int site, final double x, final double y) {
            final long key = RegionArrays.cellKey((long) Math.floor(x / cellSize), (long) Math.floor(y / cellSize));
            cellKeys[site] = key;
            buckets.computeIfAbsent(key, ignored -> new IntList(4)).add(site);
        }

        void remove(final int site) {
            final long key = cellKeys[site];
            final IntList bucket = buckets.get(key);
            if (bucket != null) {
                bucket.removeSwap(site);
                if (bucket.size() == 0) {
                    buckets.remove(key);
                }
            }
        }

        void moveIfNeeded(final int site, final double x, final double y) {
            final long newKey = RegionArrays.cellKey((long) Math.floor(x / cellSize), (long) Math.floor(y / cellSize));
            if (newKey == cellKeys[site]) {
                return;
            }
            remove(site);
            cellKeys[site] = newKey;
            buckets.computeIfAbsent(newKey, ignored -> new IntList(4)).add(site);
        }

        void enqueueNeighbors(
                final int site,
                final double[] xs,
                final double[] ys,
                final boolean[] active,
                final int[] version,
                final double radiusSq,
                final boolean onlyHigherIndex,
                final PriorityQueue<CandidatePair> queue) {
            final double sx = xs[site];
            final double sy = ys[site];
            final long cellX = (long) Math.floor(sx / cellSize);
            final long cellY = (long) Math.floor(sy / cellSize);
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    final IntList bucket = buckets.get(RegionArrays.cellKey(cellX + dx, cellY + dy));
                    if (bucket == null) {
                        continue;
                    }
                    for (int i = 0; i < bucket.size(); i++) {
                        final int candidate = bucket.get(i);
                        if (candidate == site || !active[candidate]) {
                            continue;
                        }
                        if (onlyHigherIndex && candidate <= site) {
                            continue;
                        }
                        final double ddx = sx - xs[candidate];
                        final double ddy = sy - ys[candidate];
                        final double distSq = ddx * ddx + ddy * ddy;
                        if (distSq < radiusSq) {
                            final int low = Math.min(site, candidate);
                            final int high = Math.max(site, candidate);
                            queue.add(new CandidatePair(low, high, distSq, version[low], version[high]));
                        }
                    }
                }
            }
        }
    }

    /** Uniform AABB spatial index for alive edges with overflow list for long edges. */
    private static final class EdgeSpatialIndex {
        private final double cellSize;
        private final Map<Long, IntList> grid;
        private final IntList overflow;
        private final boolean[] inOverflow;
        private final long[] cx0;
        private final long[] cx1;
        private final long[] cy0;
        private final long[] cy1;
        private final int[] visitedStamp;
        private int stamp;

        EdgeSpatialIndex(final int edgeCount, final double cellSize) {
            this.cellSize = cellSize;
            this.grid = new HashMap<>(Math.max(16, edgeCount));
            this.overflow = new IntList(16);
            this.inOverflow = new boolean[edgeCount];
            this.cx0 = new long[edgeCount];
            this.cx1 = new long[edgeCount];
            this.cy0 = new long[edgeCount];
            this.cy1 = new long[edgeCount];
            this.visitedStamp = new int[edgeCount];
        }

        void insert(final int edge, final double ax, final double ay, final double bx, final double by) {
            final long x0 = (long) Math.floor(Math.min(ax, bx) / cellSize);
            final long x1 = (long) Math.floor(Math.max(ax, bx) / cellSize);
            final long y0 = (long) Math.floor(Math.min(ay, by) / cellSize);
            final long y1 = (long) Math.floor(Math.max(ay, by) / cellSize);
            final long spanX = x1 - x0 + 1;
            final long spanY = y1 - y0 + 1;
            if (spanX > MAX_EDGE_CELL_SPAN || spanY > MAX_EDGE_CELL_SPAN || spanX * spanY > MAX_CELLS_PER_EDGE) {
                inOverflow[edge] = true;
                overflow.add(edge);
                return;
            }
            inOverflow[edge] = false;
            cx0[edge] = x0;
            cx1[edge] = x1;
            cy0[edge] = y0;
            cy1[edge] = y1;
            for (long x = x0; x <= x1; x++) {
                for (long y = y0; y <= y1; y++) {
                    grid.computeIfAbsent(RegionArrays.cellKey(x, y), ignored -> new IntList(4))
                            .add(edge);
                }
            }
        }

        void remove(final int edge) {
            if (inOverflow[edge]) {
                overflow.removeSwap(edge);
                inOverflow[edge] = false;
                return;
            }
            for (long x = cx0[edge]; x <= cx1[edge]; x++) {
                for (long y = cy0[edge]; y <= cy1[edge]; y++) {
                    final long key = RegionArrays.cellKey(x, y);
                    final IntList bucket = grid.get(key);
                    if (bucket != null) {
                        bucket.removeSwap(edge);
                        if (bucket.size() == 0) {
                            grid.remove(key);
                        }
                    }
                }
            }
        }

        /**
         * Returns the index of an existing alive edge that properly crosses or collinearly overlaps
         * the candidate segment {@code (ax, ay)-(bx, by)}, or {@code -1} if none does.
         */
        int findBlocker(
                final double ax,
                final double ay,
                final double bx,
                final double by,
                final int a,
                final int b,
                final int w,
                final double[] xs,
                final double[] ys,
                final int[] edgeA,
                final int[] edgeB,
                final boolean[] edgeAlive) {
            stamp = nextStamp(visitedStamp, stamp);
            final double minX = Math.min(ax, bx);
            final double maxX = Math.max(ax, bx);
            final double minY = Math.min(ay, by);
            final double maxY = Math.max(ay, by);

            for (int i = 0; i < overflow.size(); i++) {
                final int e = overflow.get(i);
                if (!edgeAlive[e] || visitedStamp[e] == stamp) {
                    continue;
                }
                visitedStamp[e] = stamp;
                if (blocks(e, ax, ay, bx, by, minX, maxX, minY, maxY, a, b, w, xs, ys, edgeA, edgeB)) {
                    return e;
                }
            }

            final long x0 = (long) Math.floor(minX / cellSize);
            final long x1 = (long) Math.floor(maxX / cellSize);
            final long y0 = (long) Math.floor(minY / cellSize);
            final long y1 = (long) Math.floor(maxY / cellSize);
            final long spanX = x1 - x0 + 1;
            final long spanY = y1 - y0 + 1;
            if (spanX > 16 || spanY > 16 || spanX * spanY > MAX_QUERY_CELLS) {
                for (int e = 0; e < edgeAlive.length; e++) {
                    if (!edgeAlive[e] || visitedStamp[e] == stamp) {
                        continue;
                    }
                    visitedStamp[e] = stamp;
                    if (blocks(e, ax, ay, bx, by, minX, maxX, minY, maxY, a, b, w, xs, ys, edgeA, edgeB)) {
                        return e;
                    }
                }
                return -1;
            }

            for (long x = x0; x <= x1; x++) {
                for (long y = y0; y <= y1; y++) {
                    final IntList bucket = grid.get(RegionArrays.cellKey(x, y));
                    if (bucket == null) {
                        continue;
                    }
                    for (int i = 0; i < bucket.size(); i++) {
                        final int e = bucket.get(i);
                        if (!edgeAlive[e] || visitedStamp[e] == stamp) {
                            continue;
                        }
                        visitedStamp[e] = stamp;
                        if (blocks(e, ax, ay, bx, by, minX, maxX, minY, maxY, a, b, w, xs, ys, edgeA, edgeB)) {
                            return e;
                        }
                    }
                }
            }
            return -1;
        }

        private static boolean blocks(
                final int e,
                final double ax,
                final double ay,
                final double bx,
                final double by,
                final double minX,
                final double maxX,
                final double minY,
                final double maxY,
                final int a,
                final int b,
                final int w,
                final double[] xs,
                final double[] ys,
                final int[] edgeA,
                final int[] edgeB) {
            final int u = edgeA[e];
            final int v = edgeB[e];
            if (u == a || v == a || u == b || v == b || u == w || v == w) {
                return false;
            }
            final double cx = xs[u];
            final double cy = ys[u];
            final double dx = xs[v];
            final double dy = ys[v];
            if (maxX < Math.min(cx, dx)
                    || Math.max(cx, dx) < minX
                    || maxY < Math.min(cy, dy)
                    || Math.max(cy, dy) < minY) {
                return false;
            }
            return PixelGeometry.properCrossing(ax, ay, bx, by, cx, cy, dx, dy)
                    || PixelGeometry.collinearOverlap(ax, ay, bx, by, cx, cy, dx, dy);
        }
    }

    /** Event-driven watcher store that re-enqueues rejected pairs only when watched vertices change. */
    private static final class RejectedStore {
        private int[] pairA = new int[64];
        private int[] pairB = new int[64];
        private int[] pairVerA = new int[64];
        private int[] pairVerB = new int[64];
        private boolean[] pairActive = new boolean[64];
        private int count;
        private final IntList[] watchers;

        RejectedStore(final int siteCount) {
            this.watchers = new IntList[siteCount];
        }

        void register(
                final int a,
                final int b,
                final int verA,
                final int verB,
                final IntList[] adj,
                final int blockerU,
                final int blockerV) {
            if (count == pairA.length) {
                final int next = pairA.length * 2;
                pairA = Arrays.copyOf(pairA, next);
                pairB = Arrays.copyOf(pairB, next);
                pairVerA = Arrays.copyOf(pairVerA, next);
                pairVerB = Arrays.copyOf(pairVerB, next);
                pairActive = Arrays.copyOf(pairActive, next);
            }
            final int id = count++;
            pairA[id] = a;
            pairB[id] = b;
            pairVerA[id] = verA;
            pairVerB[id] = verB;
            pairActive[id] = true;

            watch(a, id);
            watch(b, id);
            for (int i = 0; i < adj[a].size(); i++) {
                watch(adj[a].get(i), id);
            }
            for (int i = 0; i < adj[b].size(); i++) {
                watch(adj[b].get(i), id);
            }
            if (blockerU >= 0) {
                watch(blockerU, id);
            }
            if (blockerV >= 0) {
                watch(blockerV, id);
            }
        }

        private void watch(final int vertex, final int id) {
            IntList list = watchers[vertex];
            if (list == null) {
                list = new IntList(4);
                watchers[vertex] = list;
            } else if (list.size() > 0 && list.get(list.size() - 1) == id) {
                return;
            }
            list.add(id);
        }

        void wake(
                final int vertex,
                final double[] xs,
                final double[] ys,
                final boolean[] active,
                final int[] version,
                final double radiusSq,
                final PriorityQueue<CandidatePair> queue) {
            final IntList list = watchers[vertex];
            if (list == null || list.size() == 0) {
                return;
            }
            for (int i = 0; i < list.size(); i++) {
                final int id = list.get(i);
                if (!pairActive[id]) {
                    continue;
                }
                pairActive[id] = false;
                final int a = pairA[id];
                final int b = pairB[id];
                if (!active[a] || !active[b] || version[a] != pairVerA[id] || version[b] != pairVerB[id]) {
                    continue;
                }
                final double dx = xs[a] - xs[b];
                final double dy = ys[a] - ys[b];
                final double distSq = dx * dx + dy * dy;
                if (distSq < radiusSq) {
                    queue.add(new CandidatePair(a, b, distSq, version[a], version[b]));
                }
            }
            list.clear();
        }
    }

    /** Lightweight primitive int list to avoid boxing overhead in spatial buckets and adjacency lists. */
    private static final class IntList {
        private int[] data;
        private int size;

        IntList(final int initialCapacity) {
            this.data = new int[initialCapacity];
        }

        int size() {
            return size;
        }

        int get(final int index) {
            return data[index];
        }

        void add(final int value) {
            if (size == data.length) {
                data = Arrays.copyOf(data, Math.max(4, data.length * 2));
            }
            data[size++] = value;
        }

        void clear() {
            size = 0;
        }

        boolean contains(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    return true;
                }
            }
            return false;
        }

        void removeSwap(final int value) {
            for (int i = 0; i < size; i++) {
                if (data[i] == value) {
                    data[i] = data[--size];
                    return;
                }
            }
        }

        void replaceFirst(final int oldValue, final int newValue) {
            for (int i = 0; i < size; i++) {
                if (data[i] == oldValue) {
                    data[i] = newValue;
                    return;
                }
            }
        }
    }
}
