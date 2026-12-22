package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class ConstrainedDelaunayTest {

    // Guard against O(n^2) regressions (>3 s) while tolerating parallel CI CPU contention.
    private static final double LARGE_ANNULUS_MEDIAN_BUDGET_MS = 600.0;

    @Test
    void triangulatesPointCloudIntoValidCcwTriangles() {
        final List<Point2> points = List.of(
                new Point2(0f, 0f), new Point2(10f, 0f), new Point2(10f, 10f), new Point2(0f, 10f), new Point2(5f, 5f));

        final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(points);

        assertEquals(points, result.points());
        assertEquals(12, result.triangleIndices().size());
        assertAllCcwAndInRange(result);
        assertEquals(100.0, totalArea(result), 1e-4);
    }

    @Test
    void enforcesNonDelaunayConstraintSegment() {
        final List<Point2> pts =
                List.of(new Point2(0f, 0f), new Point2(0.6f, 0.4f), new Point2(1f, 1f), new Point2(0.4f, 0.6f));

        final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(pts, List.of(new int[] {1, 3}));

        assertEquals(6, result.triangleIndices().size());
        assertTrue(hasEdge(result.triangleIndices(), 1, 3));
        assertAllCcwAndInRange(result);
    }

    @Test
    void splitsConstraintThroughIntermediateCollinearSite() {
        final List<Point2> pts = List.of(
                new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f), new Point2(0.5f, 0.5f));

        final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(pts, List.of(new int[] {0, 2}));

        assertTrue(hasEdge(result.triangleIndices(), 0, 4));
        assertTrue(hasEdge(result.triangleIndices(), 4, 2));
        assertAllCcwAndInRange(result);
    }

    @Test
    void classifiesOuterAndHoleDomainRingsAndAppliesFilter() {
        final List<Point2> pts = List.of(
                new Point2(0f, 0f),
                new Point2(1f, 0f),
                new Point2(1f, 1f),
                new Point2(0f, 1f),
                new Point2(0.3f, 0.3f),
                new Point2(0.7f, 0.3f),
                new Point2(0.7f, 0.7f),
                new Point2(0.3f, 0.7f));
        final List<int[]> edges = List.of(
                new int[] {0, 1},
                new int[] {1, 2},
                new int[] {2, 3},
                new int[] {3, 0},
                new int[] {4, 5},
                new int[] {5, 6},
                new int[] {6, 7},
                new int[] {7, 4});
        final List<int[]> rings = List.of(new int[] {0, 1, 2, 3}, new int[] {4, 5, 6, 7});

        final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(pts, edges, null, rings);

        assertFalse(result.triangleIndices().isEmpty());
        assertEquals(1.0 - 0.16, totalArea(result), 1e-4);
        for (final int[] edge : edges) {
            assertTrue(hasEdge(result.triangleIndices(), edge[0], edge[1]));
        }
        assertAllCcwAndInRange(result);

        final ConstrainedDelaunay.Result filtered =
                ConstrainedDelaunay.triangulate(pts, List.of(), (x, y) -> x < 0.5, List.of());
        assertFalse(filtered.triangleIndices().isEmpty());
        assertTrue(filtered.triangleIndices().size()
                < ConstrainedDelaunay.triangulate(pts).triangleIndices().size());
    }

    @Test
    void handlesGridRandomCloudCollinearAndDuplicateInputs() {
        final List<Point2> grid = new ArrayList<>();
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 6; x++) {
                grid.add(new Point2(x / 5f, y / 5f));
            }
        }
        final ConstrainedDelaunay.Result gridResult = ConstrainedDelaunay.triangulate(grid);
        assertEquals(50 * 3, gridResult.triangleIndices().size());
        assertAllCcwAndInRange(gridResult);

        final Random rng = new Random(12345L);
        final List<Point2> randomPts = new ArrayList<>(60);
        for (int i = 0; i < 60; i++) {
            randomPts.add(new Point2(rng.nextFloat(), rng.nextFloat()));
        }
        final ConstrainedDelaunay.Result cloudResult = ConstrainedDelaunay.triangulate(randomPts);
        assertFalse(cloudResult.triangleIndices().isEmpty());
        assertAllCcwAndInRange(cloudResult);

        final ConstrainedDelaunay.Result collinear =
                ConstrainedDelaunay.triangulate(List.of(new Point2(0f, 0f), new Point2(1f, 1f), new Point2(2f, 2f)));
        assertTrue(collinear.triangleIndices().isEmpty());

        final List<Point2> dupes = List.of(
                new Point2(0f, 0f),
                new Point2(0.5f, 0f),
                new Point2(1f, 0f),
                new Point2(0.5f, 0.5f),
                new Point2(0.5f, 0f));
        final ConstrainedDelaunay.Result dupeResult = ConstrainedDelaunay.triangulate(dupes);
        assertFalse(dupeResult.triangleIndices().isEmpty());
        assertAllCcwAndInRange(dupeResult);
    }

    @Test
    void dropsFloatRoundedCollinearInterpolationSlivers() {
        final List<List<Point2>> collinearSets = List.of(
                List.of(new Point2(183.33333f, 97f), new Point2(185.66667f, 104f), new Point2(188f, 111f)),
                List.of(new Point2(163.33333f, 392.66666f), new Point2(178f, 362f), new Point2(170.66667f, 377.33334f)),
                List.of(new Point2(197f, 166f), new Point2(196.2f, 159.6f), new Point2(194.6f, 146.8f)));
        for (final List<Point2> points : collinearSets) {
            final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(points);
            assertTrue(
                    result.triangleIndices().isEmpty(),
                    "float-rounded collinear interpolation points must not form a sliver triangle: " + points);
        }
    }

    @Test
    void unconstrainedCloudsMatchExactConvexHullCountAndArea() {
        for (int seed = 0; seed < 60; seed++) {
            final Random rng = new Random(seed);
            final int n = 6 + rng.nextInt(200);
            final List<Point2> pts = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                pts.add(new Point2(rng.nextFloat(), rng.nextFloat()));
            }
            assertFullConvexHullCoverage("random seed=" + seed + " n=" + n, pts);
        }

        // Near-collinear jittered line plus surrounding cloud.
        for (int seed = 0; seed < 20; seed++) {
            final Random rng = new Random(1000L + seed);
            final int lineCount = 5 + rng.nextInt(50);
            final List<Point2> pts = new ArrayList<>(lineCount + 20);
            for (int i = 0; i < lineCount; i++) {
                pts.add(new Point2(i / (float) lineCount, 0.5f + (rng.nextFloat() - 0.5f) * 1.0e-5f));
            }
            for (int i = 0; i < 20; i++) {
                pts.add(new Point2(rng.nextFloat(), rng.nextFloat()));
            }
            assertFullConvexHullCoverage("near-collinear seed=" + seed, pts);
        }
    }

    @Test
    void matchesNaiveClassificationForNestedAnnulusHoleAndIsland() {
        final List<Point2> pts = new ArrayList<>();
        final int[] outer = addSquareRing(pts, 0f, 0f, 10f, 10f);
        final int[] hole = addSquareRing(pts, 2f, 2f, 8f, 8f);
        final int[] island = addSquareRing(pts, 4f, 4f, 6f, 6f);
        // Interior sites in depth 0 (annulus), depth 1 (hole), depth 2 (island), and exterior
        pts.add(new Point2(1f, 5f));
        pts.add(new Point2(9f, 5f));
        pts.add(new Point2(5f, 1f));
        pts.add(new Point2(5f, 9f));
        pts.add(new Point2(3f, 5f));
        pts.add(new Point2(7f, 5f));
        pts.add(new Point2(5f, 5f));
        pts.add(new Point2(12f, 5f));

        final List<int[]> rings = List.of(outer, hole, island);
        final List<int[]> constraints = ringEdges(rings);

        assertMatchesNaiveClassification("nested annulus/hole/island", pts, constraints, rings);
    }

    @Test
    void matchesNaiveClassificationWithSubdividedRingEdges() {
        final List<Point2> pts = new ArrayList<>();
        final int[] outer = addSquareRing(pts, 0f, 0f, 10f, 10f);
        final int[] hole = addSquareRing(pts, 3f, 3f, 7f, 7f);
        // Collinear sites along outer and hole ring edges to trigger constraint chain subdivision
        pts.add(new Point2(2.5f, 0f));
        pts.add(new Point2(7.5f, 0f));
        pts.add(new Point2(10f, 5f));
        pts.add(new Point2(5f, 10f));
        pts.add(new Point2(0f, 4f));
        pts.add(new Point2(5f, 3f));
        pts.add(new Point2(7f, 5f));
        pts.add(new Point2(5f, 7f));
        pts.add(new Point2(3f, 5f));
        // Interior and exterior sites
        pts.add(new Point2(1.5f, 5f));
        pts.add(new Point2(8.5f, 5f));
        pts.add(new Point2(5f, 5f));
        pts.add(new Point2(12f, 5f));

        final List<int[]> rings = List.of(outer, hole);
        final List<int[]> constraints = ringEdges(rings);

        final ConstrainedDelaunay.Result result =
                assertMatchesNaiveClassification("subdivided ring edges", pts, constraints, rings);
        assertTrue(hasEdge(result.triangleIndices(), outer[0], 8));
        assertTrue(hasEdge(result.triangleIndices(), 8, 9));
        assertTrue(hasEdge(result.triangleIndices(), 9, outer[1]));
    }

    @Test
    void preservesThinBoundaryTrianglesWithinOnEpsOfRingEdge() {
        final List<Point2> pts = new ArrayList<>();
        final int[] outer = addSquareRing(pts, 0f, 0f, 1f, 1f);
        final int[] hole = addSquareRing(pts, 0.3f, 0.3f, 0.7f, 0.7f);
        // Thin exterior triangle on outer bottom edge: height 2.0e-6 > ON_EPS (survives sliver repair),
        // centroid distance 6.67e-7 < ON_EPS (kept by nearRing).
        final int thinOutside = pts.size();
        pts.add(new Point2(0.5f, -2.0e-6f));
        // Far exterior point in the same exterior component so the component representative is strictly outside.
        pts.add(new Point2(0.5f, -0.5f));
        // Thin triangle inside hole along bottom hole edge: height 2.0e-6, centroid distance 6.67e-7 < ON_EPS.
        final int thinInsideHole = pts.size();
        pts.add(new Point2(0.5f, 0.3f + 2.0e-6f));
        // Deep interior point inside hole so hole component representative is strictly inside hole.
        pts.add(new Point2(0.5f, 0.5f));

        final List<int[]> rings = List.of(outer, hole);
        final List<int[]> constraints = ringEdges(rings);

        final ConstrainedDelaunay.Result result =
                assertMatchesNaiveClassification("thin boundary triangles", pts, constraints, rings);
        assertTrue(
                hasTriangle(result.triangleIndices(), outer[0], thinOutside, outer[1]),
                "thin exterior triangle within ON_EPS of outer edge must be kept");
        assertTrue(
                hasTriangle(result.triangleIndices(), hole[0], hole[1], thinInsideHole),
                "thin hole-side triangle within ON_EPS of hole edge must be kept");
    }

    @Test
    void handlesDegenerateRingsDuplicateSitesAndUnconstrainedRingFallback() {
        // 1. Degenerate zero-area ring alongside valid outer ring
        final List<Point2> degenPts = new ArrayList<>();
        final int[] outer = addSquareRing(degenPts, 0f, 0f, 4f, 4f);
        final int d0 = degenPts.size();
        degenPts.add(new Point2(1f, 2f));
        final int d1 = degenPts.size();
        degenPts.add(new Point2(2f, 2f));
        final int d2 = degenPts.size();
        degenPts.add(new Point2(3f, 2f));
        final int[] zeroAreaRing = {d0, d1, d2};
        assertMatchesNaiveClassification(
                "degenerate zero-area ring", degenPts, ringEdges(List.of(outer)), List.of(outer, zeroAreaRing));

        // 2. Duplicate sites referenced by ring
        final List<Point2> dupPts = new ArrayList<>();
        final int[] dupOuter = addSquareRing(dupPts, 0f, 0f, 4f, 4f);
        final int dupCorner = dupPts.size();
        dupPts.add(new Point2(0f, 0f)); // duplicate of index 0
        dupPts.add(new Point2(2f, 2f));
        dupPts.add(new Point2(5f, 2f));
        final int[] ringWithDup = {dupCorner, dupOuter[1], dupOuter[2], dupOuter[3]};
        assertMatchesNaiveClassification(
                "duplicate site in ring", dupPts, ringEdges(List.of(ringWithDup)), List.of(ringWithDup));

        // 3. Unconstrained concave domain ring triggering fallback path (missing barrier edges in mesh)
        final List<Point2> concavePts = List.of(
                new Point2(0f, 0f),
                new Point2(10f, 0f),
                new Point2(10f, 10f),
                new Point2(5f, 1f),
                new Point2(0f, 10f),
                new Point2(5f, 9f));
        final int[] concaveRing = {0, 1, 2, 3, 4};
        assertMatchesNaiveClassification("unconstrained concave fallback", concavePts, List.of(), List.of(concaveRing));
    }

    @Test
    void returnsDeterministicTriangleOrderAcrossRepeatedRuns() {
        final List<Point2> pts = new ArrayList<>();
        final int[] outer = addSquareRing(pts, 0f, 0f, 10f, 10f);
        final int[] hole = addSquareRing(pts, 3f, 3f, 7f, 7f);
        pts.add(new Point2(5f, 0f));
        pts.add(new Point2(5f, 10f));
        pts.add(new Point2(1.5f, 5f));
        pts.add(new Point2(8.5f, 5f));
        pts.add(new Point2(5f, 5f));
        final List<int[]> rings = List.of(outer, hole);
        final List<int[]> constraints = ringEdges(rings);

        final ConstrainedDelaunay.Result baseline = ConstrainedDelaunay.triangulate(pts, constraints, null, rings);
        for (int run = 0; run < 5; run++) {
            final ConstrainedDelaunay.Result repeated = ConstrainedDelaunay.triangulate(pts, constraints, null, rings);
            assertEquals(baseline.triangleIndices(), repeated.triangleIndices(), "run " + run + " differed");
        }
    }

    @Test
    void scalesNearLinearlyOnLargeAnnulus() {
        final AnnulusDataset large = buildAnnulus(2048, 6184);
        // Warmup JIT
        ConstrainedDelaunay.triangulate(large.pts(), large.constraints(), null, large.rings());
        final double[] samplesMs = new double[3];
        ConstrainedDelaunay.Result last = null;
        for (int i = 0; i < samplesMs.length; i++) {
            final long start = System.nanoTime();
            last = ConstrainedDelaunay.triangulate(large.pts(), large.constraints(), null, large.rings());
            samplesMs[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(samplesMs);
        final double medianMs = samplesMs[samplesMs.length / 2];
        assertFalse(last.triangleIndices().isEmpty());
        assertAllCcwAndInRange(last);
        assertTrue(
                medianMs < LARGE_ANNULUS_MEDIAN_BUDGET_MS,
                "6,184-site annulus triangulation regressed toward quadratic baseline: median=" + medianMs + " ms");
    }

    private record AnnulusDataset(List<Point2> pts, List<int[]> constraints, List<int[]> rings) {}

    private static AnnulusDataset buildAnnulus(final int outerCount, final int targetTotalSites) {
        final int holeCount = outerCount / 2;
        final List<Point2> pts = new ArrayList<>(targetTotalSites);
        final List<int[]> constraints = new ArrayList<>(outerCount + holeCount);
        final int[] outerRing = new int[outerCount];
        for (int i = 0; i < outerCount; i++) {
            final double theta = 2.0 * Math.PI * i / outerCount;
            outerRing[i] = pts.size();
            pts.add(new Point2((float) (Math.cos(theta) * 100.0), (float) (Math.sin(theta) * 100.0)));
        }
        for (int i = 0; i < outerCount; i++) {
            constraints.add(new int[] {outerRing[i], outerRing[(i + 1) % outerCount]});
        }
        final int[] holeRing = new int[holeCount];
        for (int i = 0; i < holeCount; i++) {
            final double theta = 2.0 * Math.PI * i / holeCount;
            holeRing[i] = pts.size();
            pts.add(new Point2((float) (Math.cos(theta) * 40.0), (float) (Math.sin(theta) * 40.0)));
        }
        for (int i = 0; i < holeCount; i++) {
            constraints.add(new int[] {holeRing[i], holeRing[(i + 1) % holeCount]});
        }
        final int needed = Math.max(0, targetTotalSites - pts.size());
        final int layers = Math.max(1, (int) Math.sqrt(needed / 12.0));
        int added = 0;
        for (int layer = 0; layer < layers && added < needed; layer++) {
            final double radius = 45.0 + 50.0 * (layer + 0.5) / layers;
            final int remainingLayers = layers - layer;
            final int count = (needed - added + remainingLayers - 1) / remainingLayers;
            for (int i = 0; i < count && added < needed; i++) {
                final double theta = 2.0 * Math.PI * (i + 0.37 * layer) / count;
                pts.add(new Point2((float) (Math.cos(theta) * radius), (float) (Math.sin(theta) * radius)));
                added++;
            }
        }
        return new AnnulusDataset(pts, constraints, List.of(outerRing, holeRing));
    }

    private static int[] addSquareRing(
            final List<Point2> pts, final float minX, final float minY, final float maxX, final float maxY) {
        final int base = pts.size();
        pts.add(new Point2(minX, minY));
        pts.add(new Point2(maxX, minY));
        pts.add(new Point2(maxX, maxY));
        pts.add(new Point2(minX, maxY));
        return new int[] {base, base + 1, base + 2, base + 3};
    }

    private static List<int[]> ringEdges(final List<int[]> rings) {
        final List<int[]> edges = new ArrayList<>();
        for (final int[] ring : rings) {
            for (int i = 0; i < ring.length; i++) {
                edges.add(new int[] {ring[i], ring[(i + 1) % ring.length]});
            }
        }
        return edges;
    }

    private static ConstrainedDelaunay.Result assertMatchesNaiveClassification(
            final String label, final List<Point2> pts, final List<int[]> constraints, final List<int[]> rings) {
        final ConstrainedDelaunay.Result unfiltered = ConstrainedDelaunay.triangulate(pts, constraints);
        final ConstrainedDelaunay.Result actual = ConstrainedDelaunay.triangulate(pts, constraints, null, rings);
        assertAllCcwAndInRange(actual);
        final List<Integer> expected = naiveClassify(pts, unfiltered.triangleIndices(), constraints, rings);
        assertEquals(expected, actual.triangleIndices(), label + " must match naive ring classification exactly");
        return actual;
    }

    private static List<Integer> naiveClassify(
            final List<Point2> pts,
            final List<Integer> unfilteredIdx,
            final List<int[]> constraints,
            final List<int[]> rings) {
        final List<int[]> usable = new ArrayList<>();
        for (final int[] ring : rings) {
            if (ring != null && ring.length >= 3 && Math.abs(naiveRingArea(pts, ring)) > 1.0e-12) {
                usable.add(ring);
            }
        }
        final List<int[]> outer = new ArrayList<>();
        final List<int[]> holes = new ArrayList<>();
        for (int i = 0; i < usable.size(); i++) {
            int depth = 0;
            for (int j = 0; j < usable.size(); j++) {
                if (i != j && naiveRingContainsRing(pts, usable.get(j), usable.get(i))) {
                    depth++;
                }
            }
            (depth % 2 == 0 ? outer : holes).add(usable.get(i));
        }
        if (outer.isEmpty()) {
            return unfilteredIdx;
        }
        final int triCount = unfilteredIdx.size() / 3;
        final Set<Integer> drop = new HashSet<>();
        final Map<Long, List<Integer>> carriers = new HashMap<>();
        for (int t = 0; t < triCount; t++) {
            final int a = unfilteredIdx.get(t * 3);
            final int b = unfilteredIdx.get(t * 3 + 1);
            final int c = unfilteredIdx.get(t * 3 + 2);
            carriers.computeIfAbsent(DelaunayKernel.edgeKey(a, b), k -> new ArrayList<>())
                    .add(t);
            carriers.computeIfAbsent(DelaunayKernel.edgeKey(b, c), k -> new ArrayList<>())
                    .add(t);
            carriers.computeIfAbsent(DelaunayKernel.edgeKey(c, a), k -> new ArrayList<>())
                    .add(t);
            final double cx = (pts.get(a).x() + pts.get(b).x() + pts.get(c).x()) / 3.0;
            final double cy = (pts.get(a).y() + pts.get(b).y() + pts.get(c).y()) / 3.0;
            if (!naiveInsideAny(pts, outer, cx, cy) || naiveInsideAnyStrict(pts, holes, cx, cy)) {
                drop.add(t);
            }
        }
        // Rescue constrained edges (including subdivided chains) matching ConstrainedDelaunay.classifyDomain
        final Set<Long> constrainedKeys = naiveConstrainedEdgeKeys(pts, constraints);
        final Set<Integer> rescued = new HashSet<>();
        for (final long edge : constrainedKeys) {
            final List<Integer> owners = carriers.get(edge);
            if (owners == null) {
                continue;
            }
            boolean hasSurvivor = false;
            for (final int ti : owners) {
                if (!drop.contains(ti)) {
                    hasSurvivor = true;
                    break;
                }
            }
            if (!hasSurvivor) {
                rescued.add(owners.get(0));
            }
        }
        drop.removeAll(rescued);
        final List<Integer> kept = new ArrayList<>();
        for (int t = 0; t < triCount; t++) {
            if (!drop.contains(t)) {
                kept.add(unfilteredIdx.get(t * 3));
                kept.add(unfilteredIdx.get(t * 3 + 1));
                kept.add(unfilteredIdx.get(t * 3 + 2));
            }
        }
        return kept;
    }

    private static Set<Long> naiveConstrainedEdgeKeys(final List<Point2> pts, final List<int[]> constraints) {
        final Map<Point2, Integer> canonicalByPoint = new HashMap<>();
        final int[] canonical = new int[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            final int index = i;
            canonical[i] = canonicalByPoint.computeIfAbsent(pts.get(i), k -> index);
        }
        final Set<Long> keys = new HashSet<>();
        for (final int[] pair : constraints) {
            if (pair == null || pair.length < 2) {
                continue;
            }
            final int first = pair[0];
            final int second = pair[1];
            if (first == second || first < 0 || second < 0 || first >= pts.size() || second >= pts.size()) {
                continue;
            }
            final Point2 a = pts.get(first);
            final Point2 b = pts.get(second);
            final double dx = b.x() - a.x();
            final double dy = b.y() - a.y();
            final double length = Math.hypot(dx, dy);
            if (length <= 0.0) {
                continue;
            }
            final List<double[]> hits = new ArrayList<>();
            for (int i = 0; i < pts.size(); i++) {
                if (i == first || i == second) {
                    continue;
                }
                final Point2 p = pts.get(i);
                final double t = ((p.x() - a.x()) * dx + (p.y() - a.y()) * dy) / (length * length);
                if (t * length <= 1.0e-6 || (1.0 - t) * length <= 1.0e-6) {
                    continue;
                }
                final double offset = Math.abs((p.x() - a.x()) * dy - (p.y() - a.y()) * dx) / length;
                if (offset <= 1.0e-6) {
                    hits.add(new double[] {i, t});
                }
            }
            hits.sort((l, r) -> Double.compare(l[1], r[1]));
            int prev = canonical[first];
            for (final double[] hit : hits) {
                final int next = canonical[(int) hit[0]];
                if (prev != next) {
                    keys.add(DelaunayKernel.edgeKey(prev, next));
                }
                prev = next;
            }
            final int end = canonical[second];
            if (prev != end) {
                keys.add(DelaunayKernel.edgeKey(prev, end));
            }
        }
        return keys;
    }

    private static double naiveRingArea(final List<Point2> pts, final int[] ring) {
        double area = 0.0;
        for (int i = 0; i < ring.length; i++) {
            final Point2 p = pts.get(ring[i]);
            final Point2 q = pts.get(ring[(i + 1) % ring.length]);
            area += p.x() * q.y() - q.x() * p.y();
        }
        return area / 2.0;
    }

    private static boolean naiveRingContainsRing(final List<Point2> pts, final int[] ring, final int[] inner) {
        final Point2 a = pts.get(inner[0]);
        final Point2 b = pts.get(inner[1 % inner.length]);
        final double mx = (a.x() + b.x()) / 2.0;
        final double my = (a.y() + b.y()) / 2.0;
        return naivePointInRing(pts, ring, mx, my) || naiveNearRing(pts, ring, mx, my);
    }

    private static boolean naiveInsideAny(
            final List<Point2> pts, final List<int[]> rings, final double x, final double y) {
        for (final int[] ring : rings) {
            if (naivePointInRing(pts, ring, x, y) || naiveNearRing(pts, ring, x, y)) {
                return true;
            }
        }
        return false;
    }

    private static boolean naiveInsideAnyStrict(
            final List<Point2> pts, final List<int[]> rings, final double x, final double y) {
        for (final int[] ring : rings) {
            if (naivePointInRing(pts, ring, x, y) && !naiveNearRing(pts, ring, x, y)) {
                return true;
            }
        }
        return false;
    }

    private static boolean naivePointInRing(final List<Point2> pts, final int[] ring, final double x, final double y) {
        boolean inside = false;
        for (int i = 0, j = ring.length - 1; i < ring.length; j = i++) {
            final Point2 a = pts.get(ring[i]);
            final Point2 b = pts.get(ring[j]);
            if ((a.y() > y) != (b.y() > y) && x < (b.x() - a.x()) * (y - a.y()) / (b.y() - a.y()) + a.x()) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static boolean naiveNearRing(final List<Point2> pts, final int[] ring, final double x, final double y) {
        for (int i = 0; i < ring.length; i++) {
            final Point2 a = pts.get(ring[i]);
            final Point2 b = pts.get(ring[(i + 1) % ring.length]);
            final double ex = b.x() - a.x();
            final double ey = b.y() - a.y();
            final double lenSq = ex * ex + ey * ey;
            if (lenSq < 1.0e-24) {
                if (Math.hypot(x - a.x(), y - a.y()) < 1.0e-6) {
                    return true;
                }
                continue;
            }
            final double t = Math.max(0.0, Math.min(1.0, ((x - a.x()) * ex + (y - a.y()) * ey) / lenSq));
            final double dx = x - (a.x() + t * ex);
            final double dy = y - (a.y() + t * ey);
            if (dx * dx + dy * dy < 1.0e-12) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTriangle(final List<Integer> idx, final int u, final int v, final int w) {
        for (int i = 0; i + 2 < idx.size(); i += 3) {
            final int a = idx.get(i);
            final int b = idx.get(i + 1);
            final int c = idx.get(i + 2);
            if ((a == u || b == u || c == u) && (a == v || b == v || c == v) && (a == w || b == w || c == w)) {
                return true;
            }
        }
        return false;
    }

    private static void assertFullConvexHullCoverage(final String label, final List<Point2> pts) {
        final ConstrainedDelaunay.Result result = ConstrainedDelaunay.triangulate(pts);
        assertAllCcwAndInRange(result);
        final List<Point2> hull = convexHull(pts);
        final int expectedTriangles = 2 * pts.size() - 2 - hull.size();
        assertEquals(expectedTriangles, result.triangleIndices().size() / 3, label + " triangle count");
        assertEquals(polygonArea(hull), totalArea(result), 1.0e-5, label + " convex hull area");
    }

    private static List<Point2> convexHull(final List<Point2> input) {
        final List<Point2> sorted = new ArrayList<>(input);
        sorted.sort((a, b) -> {
            final int cmpX = Float.compare(a.x(), b.x());
            return cmpX != 0 ? cmpX : Float.compare(a.y(), b.y());
        });
        final List<Point2> lower = new ArrayList<>();
        for (final Point2 p : sorted) {
            while (lower.size() >= 2 && cross(lower.get(lower.size() - 2), lower.get(lower.size() - 1), p) <= 0.0) {
                lower.remove(lower.size() - 1);
            }
            lower.add(p);
        }
        final List<Point2> upper = new ArrayList<>();
        for (int i = sorted.size() - 1; i >= 0; i--) {
            final Point2 p = sorted.get(i);
            while (upper.size() >= 2 && cross(upper.get(upper.size() - 2), upper.get(upper.size() - 1), p) <= 0.0) {
                upper.remove(upper.size() - 1);
            }
            upper.add(p);
        }
        lower.remove(lower.size() - 1);
        upper.remove(upper.size() - 1);
        lower.addAll(upper);
        return lower;
    }

    private static double cross(final Point2 o, final Point2 a, final Point2 b) {
        return (double) (a.x() - o.x()) * (b.y() - o.y()) - (double) (a.y() - o.y()) * (b.x() - o.x());
    }

    private static double polygonArea(final List<Point2> hull) {
        double area = 0.0;
        for (int i = 0; i < hull.size(); i++) {
            final Point2 a = hull.get(i);
            final Point2 b = hull.get((i + 1) % hull.size());
            area += (double) a.x() * b.y() - (double) b.x() * a.y();
        }
        return Math.abs(area) * 0.5;
    }

    private static void assertAllCcwAndInRange(final ConstrainedDelaunay.Result result) {
        final List<Point2> pts = result.points();
        final List<Integer> idx = result.triangleIndices();
        assertEquals(0, idx.size() % 3);
        for (int i = 0; i < idx.size(); i += 3) {
            final int a = idx.get(i);
            final int b = idx.get(i + 1);
            final int c = idx.get(i + 2);
            assertTrue(a >= 0 && a < pts.size() && b >= 0 && b < pts.size() && c >= 0 && c < pts.size());
            final Point2 pa = pts.get(a);
            final Point2 pb = pts.get(b);
            final Point2 pc = pts.get(c);
            final double orient =
                    (double) (pb.x() - pa.x()) * (pc.y() - pa.y()) - (double) (pb.y() - pa.y()) * (pc.x() - pa.x());
            assertTrue(orient > 0.0, "Triangle must have positive CCW orientation");
        }
    }

    private static boolean hasEdge(final List<Integer> idx, final int u, final int v) {
        for (int i = 0; i + 2 < idx.size(); i += 3) {
            for (int e = 0; e < 3; e++) {
                final int a = idx.get(i + e);
                final int b = idx.get(i + (e + 1) % 3);
                if ((a == u && b == v) || (a == v && b == u)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double totalArea(final ConstrainedDelaunay.Result result) {
        final List<Point2> pts = result.points();
        final List<Integer> idx = result.triangleIndices();
        double area = 0.0;
        for (int i = 0; i + 2 < idx.size(); i += 3) {
            final Point2 a = pts.get(idx.get(i));
            final Point2 b = pts.get(idx.get(i + 1));
            final Point2 c = pts.get(idx.get(i + 2));
            area += 0.5 * ((b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x()));
        }
        return area;
    }
}
