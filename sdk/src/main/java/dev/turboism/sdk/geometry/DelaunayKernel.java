package dev.turboism.sdk.geometry;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java incremental constrained Delaunay triangulation kernel.
 *
 * <p>Builds an unconstrained Delaunay triangulation via incremental insertion and Lawson edge
 * flips, then enforces constraint segments via Sloan edge-flip recovery. Operates in normalized
 * coordinates for scale-invariant geometric predicates while preserving caller site indices.
 */
final class DelaunayKernel {

    private static final int TRIANGLE_VERTEX_COUNT = 3;
    private static final int SUPER_VERTEX_COUNT = 3;
    private static final int NO_NEIGHBOR = -1;
    private static final double SUPER_EXTENT = 20.0;
    private static final double SUPER_CENTER = 0.5;
    private static final double COINCIDENT_EPS = 1.0e-9;
    private static final double LOCATE_EPS = 1.0e-12;
    private static final double ON_EDGE_EPS = 1.0e-10;
    private static final double ORIENT_EPS = 1.0e-12;
    private static final double IN_CIRCLE_EPS = 1.0e-11;
    private static final int WALK_SLACK = 16;
    private static final int FLIP_BUDGET_MULTIPLIER = 32;
    private static final int FLIP_BUDGET_FLOOR = 64;
    private static final int SLOAN_STALL_MULTIPLIER = 8;
    private static final int SLOAN_STALL_FLOOR = 16;
    private static final int RESTORE_PASS_LIMIT = 16;
    private static final int INITIAL_CAPACITY_MULTIPLIER = 2;
    private static final int INITIAL_CAPACITY_SLACK = 16;
    private static final int GROWTH_FACTOR = 2;
    private static final long EDGE_KEY_MASK = 0xFFFF_FFFFL;
    private static final int EDGE_KEY_SHIFT = 32;

    private final int inputCount;
    private final double[] nx;
    private final double[] ny;
    private final int[] canonical;
    private final int[] vertexTri;

    private int[] v0;
    private int[] v1;
    private int[] v2;
    private int[] n0;
    private int[] n1;
    private int[] n2;
    private int triCount;
    private int lastLocated;

    private final Set<Long> constrainedEdges = new LinkedHashSet<>();

    /** Raw triangulation output before sliver repair and domain filtering. */
    record Output(List<int[]> triangles, Set<Long> constrainedEdges) {}

    private DelaunayKernel(final int inputCount, final double[] nx, final double[] ny, final int[] canonical) {
        this.inputCount = inputCount;
        this.nx = nx;
        this.ny = ny;
        this.canonical = canonical;
        this.vertexTri = new int[inputCount + SUPER_VERTEX_COUNT];
        Arrays.fill(this.vertexTri, NO_NEIGHBOR);

        final int capacity = Math.max(INITIAL_CAPACITY_SLACK, inputCount * INITIAL_CAPACITY_MULTIPLIER + INITIAL_CAPACITY_SLACK);
        this.v0 = new int[capacity];
        this.v1 = new int[capacity];
        this.v2 = new int[capacity];
        this.n0 = new int[capacity];
        this.n1 = new int[capacity];
        this.n2 = new int[capacity];
    }

    /**
     * Triangulates {@code points} and enforces every valid segment in {@code constraintChains}.
     *
     * @param points input 2D sites
     * @param constraintChains ordered chains of site indices representing constraint segments
     * @return counter-clockwise triangles and the set of undirected constrained edge keys
     */
    static Output triangulate(final List<Point2> points, final List<int[]> constraintChains) {
        final int n = points.size();
        if (n < TRIANGLE_VERTEX_COUNT) {
            return new Output(List.of(), Set.of());
        }
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            final Point2 p = points.get(i);
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minY = Math.min(minY, p.y());
            maxY = Math.max(maxY, p.y());
        }
        final double span = Math.max(maxX - minX, maxY - minY);
        if (!(span > 0.0) || !Double.isFinite(span)) {
            return new Output(List.of(), Set.of());
        }

        final double[] nx = new double[n + SUPER_VERTEX_COUNT];
        final double[] ny = new double[n + SUPER_VERTEX_COUNT];
        final int[] canonical = new int[n];
        final Map<Point2, Integer> exactSeen = new HashMap<>(n);
        final List<Integer> uniqueSites = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            final Point2 p = points.get(i);
            nx[i] = (p.x() - minX) / span;
            ny[i] = (p.y() - minY) / span;
            final Integer first = exactSeen.putIfAbsent(p, i);
            if (first == null) {
                canonical[i] = i;
                uniqueSites.add(i);
            } else {
                canonical[i] = first;
            }
        }
        if (uniqueSites.size() < TRIANGLE_VERTEX_COUNT) {
            return new Output(List.of(), Set.of());
        }

        nx[n] = -SUPER_EXTENT;
        ny[n] = -SUPER_EXTENT;
        nx[n + 1] = SUPER_EXTENT + 1.0;
        ny[n + 1] = -SUPER_EXTENT;
        nx[n + 2] = SUPER_CENTER;
        ny[n + 2] = SUPER_EXTENT + 1.0;

        final DelaunayKernel kernel = new DelaunayKernel(n, nx, ny, canonical);
        kernel.initSuperTriangle();
        kernel.insertAll(uniqueSites);
        kernel.enforceChains(constraintChains);
        return kernel.extractOutput();
    }

    private void initSuperTriangle() {
        final int t = allocTri(inputCount, inputCount + 1, inputCount + 2, NO_NEIGHBOR, NO_NEIGHBOR, NO_NEIGHBOR);
        lastLocated = t;
    }

    /** Inserts all unique sites in spatially coherent snake order for fast point location. */
    private void insertAll(final List<Integer> uniqueSites) {
        final int bucketCount = Math.max(1, (int) Math.sqrt(uniqueSites.size()));
        final List<Integer> ordered = new ArrayList<>(uniqueSites);
        ordered.sort((left, right) -> {
            final int bxL = (int) (nx[left] * bucketCount);
            final int bxR = (int) (nx[right] * bucketCount);
            if (bxL != bxR) {
                return Integer.compare(bxL, bxR);
            }
            final int yCmp = Double.compare(ny[left], ny[right]);
            if (yCmp != 0) {
                return (bxL & 1) == 0 ? yCmp : -yCmp;
            }
            return Integer.compare(left, right);
        });

        final Deque<Integer> flipStack = new ArrayDeque<>();
        for (final int site : ordered) {
            insertSite(site, flipStack);
        }
    }

    private void insertSite(final int site, final Deque<Integer> flipStack) {
        final int t = locate(nx[site], ny[site]);
        if (t == NO_NEIGHBOR) {
            return;
        }
        final int a = v0[t];
        final int b = v1[t];
        final int c = v2[t];
        if (coincident(site, a)) {
            canonical[site] = a;
            return;
        }
        if (coincident(site, b)) {
            canonical[site] = b;
            return;
        }
        if (coincident(site, c)) {
            canonical[site] = c;
            return;
        }

        final int onEdge = findContainingEdge(t, site);
        flipStack.clear();
        if (onEdge >= 0) {
            splitEdge(t, onEdge, site, flipStack);
        } else {
            splitTriangle(t, site, flipStack);
        }
        legalizeFlips(flipStack);
    }

    private boolean coincident(final int a, final int b) {
        if (b >= inputCount) {
            return false;
        }
        final double dx = nx[a] - nx[b];
        final double dy = ny[a] - ny[b];
        return dx * dx + dy * dy <= COINCIDENT_EPS * COINCIDENT_EPS;
    }

    /** Locates a triangle containing {@code (px, py)} via visibility walk with linear fallback. */
    private int locate(final double px, final double py) {
        int current = lastLocated;
        final int limit = triCount + WALK_SLACK;
        for (int step = 0; step < limit; step++) {
            final int next = stepToward(current, px, py);
            if (next == current) {
                lastLocated = current;
                return current;
            }
            if (next == NO_NEIGHBOR) {
                break;
            }
            current = next;
        }
        for (int t = triCount - 1; t >= 0; t--) {
            if (containsPoint(t, px, py)) {
                lastLocated = t;
                return t;
            }
        }
        return NO_NEIGHBOR;
    }

    private int stepToward(final int t, final double px, final double py) {
        final int a = v0[t];
        final int b = v1[t];
        final int c = v2[t];
        if (orient(nx[a], ny[a], nx[b], ny[b], px, py) < -LOCATE_EPS && n0[t] != NO_NEIGHBOR) {
            return n0[t];
        }
        if (orient(nx[b], ny[b], nx[c], ny[c], px, py) < -LOCATE_EPS && n1[t] != NO_NEIGHBOR) {
            return n1[t];
        }
        if (orient(nx[c], ny[c], nx[a], ny[a], px, py) < -LOCATE_EPS && n2[t] != NO_NEIGHBOR) {
            return n2[t];
        }
        return t;
    }

    private boolean containsPoint(final int t, final double px, final double py) {
        final int a = v0[t];
        final int b = v1[t];
        final int c = v2[t];
        return orient(nx[a], ny[a], nx[b], ny[b], px, py) >= -LOCATE_EPS
                && orient(nx[b], ny[b], nx[c], ny[c], px, py) >= -LOCATE_EPS
                && orient(nx[c], ny[c], nx[a], ny[a], px, py) >= -LOCATE_EPS;
    }

    private int findContainingEdge(final int t, final int site) {
        final double px = nx[site];
        final double py = ny[site];
        for (int e = 0; e < TRIANGLE_VERTEX_COUNT; e++) {
            final int u = vertex(t, e);
            final int v = vertex(t, (e + 1) % TRIANGLE_VERTEX_COUNT);
            final double len = Math.hypot(nx[v] - nx[u], ny[v] - ny[u]);
            if (len > 0.0 && Math.abs(orient(nx[u], ny[u], nx[v], ny[v], px, py)) / len <= ON_EDGE_EPS) {
                return e;
            }
        }
        return NO_NEIGHBOR;
    }

    /** Splits triangle {@code t} into three triangles around interior site {@code p}. */
    private void splitTriangle(final int t, final int p, final Deque<Integer> flipStack) {
        final int a = v0[t];
        final int b = v1[t];
        final int c = v2[t];
        final int nab = n0[t];
        final int nbc = n1[t];
        final int nca = n2[t];

        final int t1 = allocTri(b, c, p, nbc, NO_NEIGHBOR, t);
        final int t2 = allocTri(c, a, p, nca, t, t1);
        setTri(t, a, b, p, nab, t1, t2);
        n1[t1] = t2;

        replaceNeighbor(nbc, t, t1);
        replaceNeighbor(nca, t, t2);

        flipStack.push(t);
        flipStack.push(t1);
        flipStack.push(t2);
        lastLocated = t;
    }

    /** Splits edge {@code e} of triangle {@code t} (and its neighbor if present) at {@code p}. */
    private void splitEdge(final int t, final int e, final int p, final Deque<Integer> flipStack) {
        final int a = vertex(t, e);
        final int b = vertex(t, (e + 1) % TRIANGLE_VERTEX_COUNT);
        final int c = vertex(t, (e + 2) % TRIANGLE_VERTEX_COUNT);
        final int nb = neighbor(t, e);
        final int nbc = neighbor(t, (e + 1) % TRIANGLE_VERTEX_COUNT);
        final int nca = neighbor(t, (e + 2) % TRIANGLE_VERTEX_COUNT);

        if (nb == NO_NEIGHBOR) {
            final int t1 = allocTri(b, c, p, nbc, t, NO_NEIGHBOR);
            setTri(t, c, a, p, nca, NO_NEIGHBOR, t1);
            replaceNeighbor(nbc, t, t1);
            flipStack.push(t);
            flipStack.push(t1);
            lastLocated = t;
            return;
        }

        final int nbEdge = findSharedEdge(nb, b, a);
        final int d = vertex(nb, (nbEdge + 2) % TRIANGLE_VERTEX_COUNT);
        final int nad = neighbor(nb, (nbEdge + 1) % TRIANGLE_VERTEX_COUNT);
        final int ndb = neighbor(nb, (nbEdge + 2) % TRIANGLE_VERTEX_COUNT);

        final int t1 = allocTri(b, c, p, nbc, t, NO_NEIGHBOR);
        final int t2 = allocTri(a, d, p, nad, NO_NEIGHBOR, t);
        setTri(t, c, a, p, nca, t2, t1);
        setTri(nb, d, b, p, ndb, t1, t2);
        n2[t1] = nb;
        n1[t2] = nb;

        replaceNeighbor(nbc, t, t1);
        replaceNeighbor(nad, nb, t2);

        flipStack.push(t);
        flipStack.push(t1);
        flipStack.push(nb);
        flipStack.push(t2);
        lastLocated = t;
    }

    /** Performs Lawson edge flips from {@code flipStack} until local Delaunay holds. */
    private void legalizeFlips(final Deque<Integer> flipStack) {
        final int budget = Math.max(FLIP_BUDGET_FLOOR, triCount * FLIP_BUDGET_MULTIPLIER);
        int flips = 0;
        while (!flipStack.isEmpty() && flips < budget) {
            final int t = flipStack.pop();
            final int nb = n0[t];
            if (nb == NO_NEIGHBOR) {
                continue;
            }
            final int a = v0[t];
            final int b = v1[t];
            final int p = v2[t];
            final int nbEdge = findSharedEdge(nb, b, a);
            if (nbEdge == NO_NEIGHBOR) {
                continue;
            }
            final int d = vertex(nb, (nbEdge + 2) % TRIANGLE_VERTEX_COUNT);
            if (!isStrictlyConvex(a, d, b, p) || !shouldFlipDelaunay(a, b, p, d)) {
                continue;
            }
            flipOppositeToSlotZero(t, nb, nbEdge);
            flips++;
            flipStack.push(t);
            flipStack.push(nb);
        }
    }

    /**
     * Flips edge 0 of {@code t = (a, b, p)} against {@code nb = (b, a, d)} so both resulting
     * triangles keep {@code p} at slot 2 and their new outer edges at slot 0.
     */
    private void flipOppositeToSlotZero(final int t, final int nb, final int nbEdge) {
        final int a = v0[t];
        final int b = v1[t];
        final int p = v2[t];
        final int nbp = n1[t];
        final int npa = n2[t];

        final int d = vertex(nb, (nbEdge + 2) % TRIANGLE_VERTEX_COUNT);
        final int nad = neighbor(nb, (nbEdge + 1) % TRIANGLE_VERTEX_COUNT);
        final int ndb = neighbor(nb, (nbEdge + 2) % TRIANGLE_VERTEX_COUNT);

        setTri(t, a, d, p, nad, nb, npa);
        setTri(nb, d, b, p, ndb, nbp, t);

        replaceNeighbor(nad, nb, t);
        replaceNeighbor(nbp, t, nb);
    }

    /** Flips shared edge {@code e1} of {@code t1} against {@code e2} of {@code t2}. */
    private void flipGeneral(final int t1, final int e1, final int t2, final int e2) {
        final int a = vertex(t1, e1);
        final int b = vertex(t1, (e1 + 1) % TRIANGLE_VERTEX_COUNT);
        final int c = vertex(t1, (e1 + 2) % TRIANGLE_VERTEX_COUNT);
        final int nbc = neighbor(t1, (e1 + 1) % TRIANGLE_VERTEX_COUNT);
        final int nca = neighbor(t1, (e1 + 2) % TRIANGLE_VERTEX_COUNT);

        final int d = vertex(t2, (e2 + 2) % TRIANGLE_VERTEX_COUNT);
        final int nad = neighbor(t2, (e2 + 1) % TRIANGLE_VERTEX_COUNT);
        final int ndb = neighbor(t2, (e2 + 2) % TRIANGLE_VERTEX_COUNT);

        setTri(t1, c, d, b, t2, ndb, nbc);
        setTri(t2, d, c, a, t1, nca, nad);

        replaceNeighbor(ndb, t2, t1);
        replaceNeighbor(nca, t1, t2);
    }

    /** Enforces all requested constraint chains via Sloan edge-flip recovery. */
    private void enforceChains(final List<int[]> constraintChains) {
        if (constraintChains.isEmpty()) {
            return;
        }
        final Deque<int[]> pending = new ArrayDeque<>();
        for (final int[] chain : constraintChains) {
            if (chain == null || chain.length < 2) {
                continue;
            }
            for (int i = 0; i + 1 < chain.length; i++) {
                final int a = canonical[chain[i]];
                final int b = canonical[chain[i + 1]];
                if (a != b) {
                    pending.addLast(new int[] {a, b});
                }
            }
        }
        while (!pending.isEmpty()) {
            final int[] seg = pending.removeFirst();
            enforceSegment(seg[0], seg[1], pending);
        }
    }

    private void enforceSegment(final int a, final int b, final Deque<int[]> pending) {
        if (a == b || a < 0 || b < 0 || a >= inputCount || b >= inputCount) {
            return;
        }
        final long targetKey = edgeKey(a, b);
        if (constrainedEdges.contains(targetKey)) {
            return;
        }
        if (findEdgeTriangle(a, b) != NO_NEIGHBOR) {
            constrainedEdges.add(targetKey);
            return;
        }

        final Deque<long[]> crossing = new ArrayDeque<>();
        final int splitSite = collectCrossingEdges(a, b, crossing);
        if (splitSite >= 0) {
            pending.addFirst(new int[] {splitSite, b});
            pending.addFirst(new int[] {a, splitSite});
            return;
        }

        final List<long[]> created = new ArrayList<>();
        int stall = 0;
        final int stallLimit = Math.max(SLOAN_STALL_FLOOR, crossing.size() * SLOAN_STALL_MULTIPLIER);
        while (!crossing.isEmpty() && stall < stallLimit) {
            final long[] edge = crossing.removeFirst();
            final int p = (int) edge[0];
            final int q = (int) edge[1];
            if (constrainedEdges.contains(edgeKey(p, q))) {
                stall++;
                continue;
            }
            final int t1 = findEdgeTriangle(p, q);
            if (t1 == NO_NEIGHBOR) {
                continue;
            }
            final int e1 = findSharedEdge(t1, p, q);
            final int t2 = neighbor(t1, e1);
            if (t2 == NO_NEIGHBOR) {
                stall++;
                continue;
            }
            final int e2 = findSharedEdge(t2, q, p);
            if (e2 == NO_NEIGHBOR) {
                stall++;
                continue;
            }
            final int r = vertex(t1, (e1 + 2) % TRIANGLE_VERTEX_COUNT);
            final int s = vertex(t2, (e2 + 2) % TRIANGLE_VERTEX_COUNT);
            if (!isStrictlyConvex(p, s, q, r)) {
                crossing.addLast(edge);
                stall++;
                continue;
            }
            flipGeneral(t1, e1, t2, e2);
            stall = 0;
            if (r != a && r != b && s != a && s != b && segmentsProperlyIntersect(a, b, r, s)) {
                crossing.addLast(new long[] {r, s});
            } else {
                created.add(new long[] {r, s});
            }
        }

        if (findEdgeTriangle(a, b) != NO_NEIGHBOR) {
            constrainedEdges.add(targetKey);
        }
        restoreDelaunay(created, targetKey);
    }

    /**
     * Walks from {@code a} toward {@code b} collecting every mesh edge that properly crosses
     * {@code (a, b)}. Returns an intermediate site index if the segment hits a vertex, or
     * {@link #NO_NEIGHBOR} when the walk reaches {@code b}.
     */
    private int collectCrossingEdges(final int a, final int b, final Deque<long[]> crossing) {
        final int start = findStartTriangle(a, b);
        if (start == NO_NEIGHBOR) {
            return NO_NEIGHBOR;
        }
        final int slotA = vertexSlot(start, a);
        int right = vertex(start, (slotA + 1) % TRIANGLE_VERTEX_COUNT);
        int left = vertex(start, (slotA + 2) % TRIANGLE_VERTEX_COUNT);
        if (right == b || left == b) {
            return NO_NEIGHBOR;
        }
        if (right < inputCount && onOpenSegment(a, b, right)) {
            return right;
        }
        if (left < inputCount && onOpenSegment(a, b, left)) {
            return left;
        }
        crossing.addLast(new long[] {right, left});
        int current = neighbor(start, (slotA + 1) % TRIANGLE_VERTEX_COUNT);
        final int limit = triCount + WALK_SLACK;
        for (int step = 0; step < limit && current != NO_NEIGHBOR; step++) {
            final int shared = findSharedEdge(current, left, right);
            if (shared == NO_NEIGHBOR) {
                break;
            }
            final int opposite = vertex(current, (shared + 2) % TRIANGLE_VERTEX_COUNT);
            if (opposite == b) {
                return NO_NEIGHBOR;
            }
            final double side = orient(nx[a], ny[a], nx[b], ny[b], nx[opposite], ny[opposite]);
            if (Math.abs(side) <= ORIENT_EPS && opposite < inputCount && onOpenSegment(a, b, opposite)) {
                return opposite;
            }
            if (side > 0.0) {
                // Opposite sits on the left side (with left); segment exits through (right, opposite).
                crossing.addLast(new long[] {right, opposite});
                left = opposite;
                current = neighbor(current, (shared + 1) % TRIANGLE_VERTEX_COUNT);
            } else {
                // Opposite sits on the right side (with right); segment exits through (opposite, left).
                crossing.addLast(new long[] {opposite, left});
                right = opposite;
                current = neighbor(current, (shared + 2) % TRIANGLE_VERTEX_COUNT);
            }
        }
        return NO_NEIGHBOR;
    }

    /** Restores the constrained Delaunay criterion across edges created during constraint carving. */
    private void restoreDelaunay(final List<long[]> edges, final long constraintKey) {
        for (int pass = 0; pass < RESTORE_PASS_LIMIT; pass++) {
            boolean swapped = false;
            for (int i = 0; i < edges.size(); i++) {
                final long[] edge = edges.get(i);
                final int p = (int) edge[0];
                final int q = (int) edge[1];
                final long key = edgeKey(p, q);
                if (key == constraintKey || constrainedEdges.contains(key)) {
                    continue;
                }
                final int t1 = findEdgeTriangle(p, q);
                if (t1 == NO_NEIGHBOR) {
                    continue;
                }
                final int e1 = findSharedEdge(t1, p, q);
                final int t2 = neighbor(t1, e1);
                if (t2 == NO_NEIGHBOR) {
                    continue;
                }
                final int e2 = findSharedEdge(t2, q, p);
                if (e2 == NO_NEIGHBOR) {
                    continue;
                }
                final int r = vertex(t1, (e1 + 2) % TRIANGLE_VERTEX_COUNT);
                final int s = vertex(t2, (e2 + 2) % TRIANGLE_VERTEX_COUNT);
                if (!isStrictlyConvex(p, s, q, r) || !shouldFlipDelaunay(p, q, r, s)) {
                    continue;
                }
                flipGeneral(t1, e1, t2, e2);
                edges.set(i, new long[] {r, s});
                swapped = true;
            }
            if (!swapped) {
                break;
            }
        }
    }

    /** Finds an incident triangle at {@code a} whose opposite edge is crossed by ray {@code a -> b}. */
    private int findStartTriangle(final int a, final int b) {
        final int seed = incidentTriangle(a);
        if (seed == NO_NEIGHBOR) {
            return NO_NEIGHBOR;
        }
        final List<Integer> fan = collectFan(a, seed);
        for (final int t : fan) {
            final int slot = vertexSlot(t, a);
            final int right = vertex(t, (slot + 1) % TRIANGLE_VERTEX_COUNT);
            final int left = vertex(t, (slot + 2) % TRIANGLE_VERTEX_COUNT);
            if (right == b || left == b) {
                return t;
            }
            final double oRight = orient(nx[a], ny[a], nx[b], ny[b], nx[right], ny[right]);
            final double oLeft = orient(nx[a], ny[a], nx[b], ny[b], nx[left], ny[left]);
            if (oRight <= ORIENT_EPS && oLeft >= -ORIENT_EPS && (oRight < -ORIENT_EPS || oLeft > ORIENT_EPS)) {
                return t;
            }
        }
        return NO_NEIGHBOR;
    }

    /** Finds a triangle whose directed edge is {@code (u, v)}, or {@link #NO_NEIGHBOR}. */
    private int findEdgeTriangle(final int u, final int v) {
        final int seed = incidentTriangle(u);
        if (seed != NO_NEIGHBOR) {
            for (final int t : collectFan(u, seed)) {
                if (findSharedEdge(t, u, v) != NO_NEIGHBOR) {
                    return t;
                }
            }
        }
        for (int t = 0; t < triCount; t++) {
            if (findSharedEdge(t, u, v) != NO_NEIGHBOR) {
                return t;
            }
        }
        return NO_NEIGHBOR;
    }

    private int incidentTriangle(final int site) {
        final int hint = vertexTri[site];
        if (hint != NO_NEIGHBOR && vertexSlot(hint, site) != NO_NEIGHBOR) {
            return hint;
        }
        for (int t = 0; t < triCount; t++) {
            if (vertexSlot(t, site) != NO_NEIGHBOR) {
                vertexTri[site] = t;
                return t;
            }
        }
        return NO_NEIGHBOR;
    }

    /** Walks all triangles sharing {@code site} in both fan directions from {@code seed}. */
    private List<Integer> collectFan(final int site, final int seed) {
        final List<Integer> fan = new ArrayList<>();
        fan.add(seed);
        int current = seed;
        final int limit = triCount + 1;
        for (int step = 0; step < limit; step++) {
            final int slot = vertexSlot(current, site);
            final int next = neighbor(current, (slot + 2) % TRIANGLE_VERTEX_COUNT);
            if (next == NO_NEIGHBOR || next == seed) {
                if (next == seed) {
                    return fan;
                }
                break;
            }
            fan.add(next);
            current = next;
        }
        current = seed;
        for (int step = 0; step < limit; step++) {
            final int slot = vertexSlot(current, site);
            final int next = neighbor(current, slot);
            if (next == NO_NEIGHBOR || next == seed) {
                break;
            }
            fan.add(next);
            current = next;
        }
        return fan;
    }

    private Output extractOutput() {
        final List<int[]> out = new ArrayList<>(triCount);
        for (int t = 0; t < triCount; t++) {
            final int a = v0[t];
            final int b = v1[t];
            final int c = v2[t];
            if (a >= inputCount || b >= inputCount || c >= inputCount) {
                continue;
            }
            out.add(new int[] {a, b, c});
        }
        return new Output(out, constrainedEdges);
    }

    private int allocTri(
            final int a, final int b, final int c, final int ab, final int bc, final int ca) {
        if (triCount == v0.length) {
            grow();
        }
        final int id = triCount++;
        setTri(id, a, b, c, ab, bc, ca);
        return id;
    }

    private void setTri(
            final int id, final int a, final int b, final int c, final int ab, final int bc, final int ca) {
        v0[id] = a;
        v1[id] = b;
        v2[id] = c;
        n0[id] = ab;
        n1[id] = bc;
        n2[id] = ca;
        vertexTri[a] = id;
        vertexTri[b] = id;
        vertexTri[c] = id;
    }

    private void grow() {
        final int next = v0.length * GROWTH_FACTOR;
        v0 = Arrays.copyOf(v0, next);
        v1 = Arrays.copyOf(v1, next);
        v2 = Arrays.copyOf(v2, next);
        n0 = Arrays.copyOf(n0, next);
        n1 = Arrays.copyOf(n1, next);
        n2 = Arrays.copyOf(n2, next);
    }

    private int vertex(final int t, final int slot) {
        return switch (slot) {
            case 0 -> v0[t];
            case 1 -> v1[t];
            default -> v2[t];
        };
    }

    private int neighbor(final int t, final int slot) {
        return switch (slot) {
            case 0 -> n0[t];
            case 1 -> n1[t];
            default -> n2[t];
        };
    }

    private int vertexSlot(final int t, final int site) {
        if (v0[t] == site) {
            return 0;
        }
        if (v1[t] == site) {
            return 1;
        }
        if (v2[t] == site) {
            return 2;
        }
        return NO_NEIGHBOR;
    }

    private int findSharedEdge(final int t, final int u, final int v) {
        if (v0[t] == u && v1[t] == v) {
            return 0;
        }
        if (v1[t] == u && v2[t] == v) {
            return 1;
        }
        if (v2[t] == u && v0[t] == v) {
            return 2;
        }
        return NO_NEIGHBOR;
    }

    private void replaceNeighbor(final int target, final int oldNeighbor, final int newNeighbor) {
        if (target == NO_NEIGHBOR) {
            return;
        }
        if (n0[target] == oldNeighbor) {
            n0[target] = newNeighbor;
        } else if (n1[target] == oldNeighbor) {
            n1[target] = newNeighbor;
        } else if (n2[target] == oldNeighbor) {
            n2[target] = newNeighbor;
        }
    }

    private boolean isStrictlyConvex(final int a, final int b, final int c, final int d) {
        return orient(nx[a], ny[a], nx[b], ny[b], nx[c], ny[c]) > ORIENT_EPS
                && orient(nx[b], ny[b], nx[c], ny[c], nx[d], ny[d]) > ORIENT_EPS
                && orient(nx[c], ny[c], nx[d], ny[d], nx[a], ny[a]) > ORIENT_EPS
                && orient(nx[d], ny[d], nx[a], ny[a], nx[b], ny[b]) > ORIENT_EPS;
    }

    /**
     * Evaluates the Delaunay flip predicate for shared edge {@code (a, b)} against {@code (c, d)}.
     * Treats super-triangle vertices as symbolic points at infinity: finite hull triangles are
     * never flipped to a super-vertex, real chords always replace super-edges, and quads with two
     * super-vertices assign the super-edge to whichever real vertex lies closer to it.
     */
    private boolean shouldFlipDelaunay(final int a, final int b, final int c, final int d) {
        final boolean superA = a >= inputCount;
        final boolean superB = b >= inputCount;
        final boolean superC = c >= inputCount;
        final boolean superD = d >= inputCount;
        final boolean superAB = superA || superB;
        final boolean superCD = superC || superD;
        if (!superAB && !superCD) {
            return inCircumcircle(a, b, c, d);
        }
        if (superAB && !superCD) {
            return true;
        }
        if (!superAB) {
            return false;
        }
        // Exactly one vertex in {a, b} and one in {c, d} is a super-vertex.
        if ((superA && superB) || (superC && superD)) {
            return false;
        }
        final int sAB = superA ? a : b;
        final int rAB = superA ? b : a;
        final int sCD = superC ? c : d;
        final int rCD = superC ? d : c;
        // Orient (u, v) along the CCW super-triangle perimeter so smaller orient() means closer to it.
        final int u;
        final int v;
        if ((sAB - inputCount + 1) % SUPER_VERTEX_COUNT == sCD - inputCount) {
            u = sAB;
            v = sCD;
        } else {
            u = sCD;
            v = sAB;
        }
        return orient(nx[u], ny[u], nx[v], ny[v], nx[rCD], ny[rCD])
                < orient(nx[u], ny[u], nx[v], ny[v], nx[rAB], ny[rAB]) - ORIENT_EPS;
    }

    private boolean inCircumcircle(final int a, final int b, final int c, final int d) {
        final double adx = nx[a] - nx[d];
        final double ady = ny[a] - ny[d];
        final double bdx = nx[b] - nx[d];
        final double bdy = ny[b] - ny[d];
        final double cdx = nx[c] - nx[d];
        final double cdy = ny[c] - ny[d];
        final double det = (adx * adx + ady * ady) * (bdx * cdy - bdy * cdx)
                - (bdx * bdx + bdy * bdy) * (adx * cdy - ady * cdx)
                + (cdx * cdx + cdy * cdy) * (adx * bdy - ady * bdx);
        return det > IN_CIRCLE_EPS;
    }

    private boolean segmentsProperlyIntersect(final int a, final int b, final int c, final int d) {
        final double o1 = orient(nx[a], ny[a], nx[b], ny[b], nx[c], ny[c]);
        final double o2 = orient(nx[a], ny[a], nx[b], ny[b], nx[d], ny[d]);
        if ((o1 >= -ORIENT_EPS && o2 >= -ORIENT_EPS) || (o1 <= ORIENT_EPS && o2 <= ORIENT_EPS)) {
            return false;
        }
        final double o3 = orient(nx[c], ny[c], nx[d], ny[d], nx[a], ny[a]);
        final double o4 = orient(nx[c], ny[c], nx[d], ny[d], nx[b], ny[b]);
        return (o3 < -ORIENT_EPS && o4 > ORIENT_EPS) || (o3 > ORIENT_EPS && o4 < -ORIENT_EPS);
    }

    private boolean onOpenSegment(final int a, final int b, final int p) {
        final double dx = nx[b] - nx[a];
        final double dy = ny[b] - ny[a];
        final double lenSq = dx * dx + dy * dy;
        if (lenSq <= 0.0) {
            return false;
        }
        final double t = ((nx[p] - nx[a]) * dx + (ny[p] - ny[a]) * dy) / lenSq;
        if (t <= COINCIDENT_EPS || t >= 1.0 - COINCIDENT_EPS) {
            return false;
        }
        final double dist = Math.abs((nx[p] - nx[a]) * dy - (ny[p] - ny[a]) * dx) / Math.sqrt(lenSq);
        return dist <= ON_EDGE_EPS;
    }

    private static double orient(
            final double ax, final double ay, final double bx, final double by, final double cx, final double cy) {
        return (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
    }

    static long edgeKey(final int a, final int b) {
        return ((long) Math.min(a, b) << EDGE_KEY_SHIFT) | (Math.max(a, b) & EDGE_KEY_MASK);
    }
}
