package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

final class ConstrainedDelaunayTest {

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
