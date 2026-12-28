package dev.turboism.plugin.turbomesh.domain.regions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit, equivalence, cancellation, and scaling tests for {@link PolylineNoder} and {@link PixelGeometry}. */
class PolylineNoderTest {

    private static final double COORD_TOL = PixelGeometry.ON_SEGMENT_EPS;

    @Test
    void pixelGeometryOnSegmentMatchesExactDistanceWithoutHypot() {
        // Horizontal segment (0, 0) -> (10, 0)
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 5.0, 0.0));
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 0.0, 0.0));
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 10.0, 0.0));
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 5.0, 0.5 * PixelGeometry.ON_SEGMENT_EPS));
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, -0.5 * PixelGeometry.ON_SEGMENT_EPS, 0.0));
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 10.0 + 0.5 * PixelGeometry.ON_SEGMENT_EPS, 0.0));

        assertFalse(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 5.0, 1.5 * PixelGeometry.ON_SEGMENT_EPS));
        assertFalse(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, -1.5 * PixelGeometry.ON_SEGMENT_EPS, 0.0));
        assertFalse(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 10.0 + 1.5 * PixelGeometry.ON_SEGMENT_EPS, 0.0));
        assertFalse(PixelGeometry.onSegment(0.0, 0.0, 10.0, 0.0, 50.0, 0.0));

        // Diagonal segment (0, 0) -> (10, 10)
        final double invSqrt2 = 1.0 / Math.sqrt(2.0);
        final double halfEps = 0.5 * PixelGeometry.ON_SEGMENT_EPS;
        final double overEps = 1.5 * PixelGeometry.ON_SEGMENT_EPS;
        assertTrue(PixelGeometry.onSegment(0.0, 0.0, 10.0, 10.0, 5.0 - halfEps * invSqrt2, 5.0 + halfEps * invSqrt2));
        assertFalse(PixelGeometry.onSegment(0.0, 0.0, 10.0, 10.0, 5.0 - overEps * invSqrt2, 5.0 + overEps * invSqrt2));

        // Degenerate zero-length segment
        assertTrue(PixelGeometry.onSegment(3.0, 4.0, 3.0, 4.0, 3.0 + halfEps, 4.0));
        assertFalse(PixelGeometry.onSegment(3.0, 4.0, 3.0, 4.0, 3.0 + overEps, 4.0));
    }

    @Test
    void tJunctionsCrossingsCollinearOverlapsAndNearToleranceMatchReference() {
        final double halfEps = 0.5 * PixelGeometry.ON_SEGMENT_EPS;
        final double overEps = 2.0 * PixelGeometry.ON_SEGMENT_EPS;

        final List<BoundaryPath> paths = List.of(
                // Horizontal base edge
                openPath(1, 0, new double[] {0.0, 100.0}, new double[] {0.0, 0.0}),
                // Exact T-junction ending on interior of base edge
                openPath(1, 2, new double[] {25.0, 25.0}, new double[] {30.0, 0.0}),
                // Near-tolerance T-junction (within 0.5 * ON_SEGMENT_EPS)
                openPath(1, 3, new double[] {50.0, 50.0}, new double[] {30.0, halfEps}),
                // Outside-tolerance endpoint (2.0 * ON_SEGMENT_EPS away, must NOT split)
                openPath(1, 4, new double[] {75.0, 75.0}, new double[] {30.0, overEps}),
                // Proper X-crossing across a diagonal
                openPath(2, 3, new double[] {10.0, 40.0}, new double[] {40.0, 70.0}),
                openPath(2, 4, new double[] {10.0, 40.0}, new double[] {70.0, 40.0}),
                // Collinear overlapping segments
                openPath(3, 4, new double[] {0.0, 60.0}, new double[] {90.0, 90.0}),
                openPath(3, 5, new double[] {20.0, 80.0}, new double[] {90.0, 90.0}),
                // Diagonal near-tolerance T-junction
                openPath(4, 5, new double[] {100.0, 120.0}, new double[] {100.0, 120.0}),
                openPath(4, 6, new double[] {100.0, 110.0 - halfEps / Math.sqrt(2.0)}, new double[] {
                    120.0, 110.0 + halfEps / Math.sqrt(2.0)
                }));

        assertEquivalentToReference(paths);

        final List<BoundaryPath> noded = PolylineNoder.node(paths);
        // Base edge (0,0)-(100,0) should be split at x=25 and x=50, NOT at x=75.
        final Polyline base = noded.get(0).line();
        assertEquals(4, base.size(), "base edge should have endpoints + 2 interior T-junction splits");
        assertEquals(0.0, base.x(0), COORD_TOL);
        assertEquals(25.0, base.x(1), COORD_TOL);
        assertEquals(50.0, base.x(2), COORD_TOL);
        assertEquals(100.0, base.x(3), COORD_TOL);
    }

    @Test
    void longOverflowSegmentsInBothIndexOrdersMatchReference() {
        final List<BoundaryPath> paths = new ArrayList<>();
        // Long segment placed FIRST (overflow index < regular indices)
        paths.add(openPath(1, 0, new double[] {0.0, 1000.0}, new double[] {50.0, 50.0}));
        // Many short segments (1 px each) so median cell size is ~1 px, forcing long segments into overflow
        for (int i = 0; i < 120; i++) {
            final double x = 10.0 + i * 5.0;
            paths.add(openPath(1, 2, new double[] {x, x}, new double[] {49.5, 50.5}));
            paths.add(openPath(2, 3, new double[] {x, x + 1.0}, new double[] {10.0, 10.0}));
        }
        // Second long segment placed LAST (overflow index > regular indices) crossing first long segment too
        paths.add(openPath(3, 0, new double[] {0.0, 1000.0}, new double[] {49.8, 50.2}));
        // Vertical long segment crossing both long horizontal segments
        paths.add(openPath(4, 0, new double[] {500.0, 500.0}, new double[] {-200.0, 300.0}));

        assertEquivalentToReference(paths);
    }

    @Test
    void multiRegionNestedBoundariesAndDegenerateInputsMatchReference() {
        // Empty input
        assertTrue(PolylineNoder.node(List.of()).isEmpty());

        // Zero-length segments mixed with normal segments
        final List<BoundaryPath> degenerate = List.of(
                openPath(1, 0, new double[] {5.0, 5.0}, new double[] {5.0, 5.0}),
                openPath(1, 2, new double[] {5.0, 5.0}, new double[] {5.0, 5.0}),
                openPath(2, 0, new double[] {0.0, 10.0}, new double[] {5.0, 5.0}));
        assertEquivalentToReference(degenerate);

        // Multi-region tiled grid with nested rings and diagonal guides
        final List<BoundaryPath> multiRegion = buildSyntheticMultiRegionPaths(8, 8, 20.0, 42L);
        assertEquivalentToReference(multiRegion);
    }

    @Test
    void cooperativeCancellationAbortsNoding() {
        final List<BoundaryPath> paths = buildSyntheticMultiRegionPaths(14, 14, 10.0, 7L);

        // Immediately cancelled
        assertThrows(CancellationException.class, () -> PolylineNoder.node(paths, () -> true));

        // Cancelled mid-noding after a few stride checks
        final AtomicInteger checks = new AtomicInteger();
        assertThrows(CancellationException.class, () -> PolylineNoder.node(paths, () -> checks.incrementAndGet() >= 4));
        assertTrue(checks.get() >= 4, "expected cooperative cancellation checks during noding");

        // Thread interruption
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> PolylineNoder.node(paths, () -> false));
        } finally {
            assertTrue(Thread.interrupted(), "interrupt status must remain set after CancellationException");
        }
    }

    @Test
    void scalesNearLinearlyAcrossSegmentCounts() {
        final int[] sizes = {500, 1000, 2000, 4000, 8000};
        final double[] mediansMs = new double[sizes.length];

        // Warmup JIT
        final List<BoundaryPath> warmup = buildPlanarBoundarySegments(1000);
        for (int i = 0; i < 5; i++) {
            PolylineNoder.node(warmup);
        }

        for (int idx = 0; idx < sizes.length; idx++) {
            final List<BoundaryPath> input = buildPlanarBoundarySegments(sizes[idx]);
            final double[] samples = new double[7];
            for (int r = 0; r < samples.length; r++) {
                final long start = System.nanoTime();
                final List<BoundaryPath> noded = PolylineNoder.node(input);
                samples[r] = (System.nanoTime() - start) / 1_000_000.0;
                assertEquals(input.size(), noded.size());
            }
            Arrays.sort(samples);
            mediansMs[idx] = samples[samples.length / 2];
        }

        // S = 8000 must be dramatically below the 1878.29 ms quadratic baseline.
        assertTrue(
                mediansMs[sizes.length - 1] < 250.0,
                "expected S=8000 median time < 250 ms, got " + mediansMs[sizes.length - 1] + " ms");
        // Scaling from S=2000 to S=8000 (4x segments) must be far below quadratic (16x).
        final double ratio4x = mediansMs[4] / Math.max(0.05, mediansMs[2]);
        assertTrue(
                ratio4x < 8.5,
                "expected 4x segment scaling ratio < 8.5 (near-linear vs 16x quadratic), got " + ratio4x);
    }

    private static void assertEquivalentToReference(final List<BoundaryPath> paths) {
        final List<BoundaryPath> expected = referenceNode(paths);
        final List<BoundaryPath> actual = PolylineNoder.node(paths);

        assertEquals(expected.size(), actual.size(), "noded path count must match reference");
        for (int p = 0; p < expected.size(); p++) {
            final BoundaryPath expPath = expected.get(p);
            final BoundaryPath actPath = actual.get(p);
            assertEquals(expPath.labelA(), actPath.labelA());
            assertEquals(expPath.labelB(), actPath.labelB());
            final Polyline expLine = expPath.line();
            final Polyline actLine = actPath.line();
            assertEquals(expLine.closed(), actLine.closed(), "closed flag mismatch at path " + p);
            assertEquals(expLine.size(), actLine.size(), "vertex count mismatch at path " + p);
            for (int i = 0; i < expLine.size(); i++) {
                assertEquals(expLine.x(i), actLine.x(i), COORD_TOL, "x mismatch at path " + p + " vertex " + i);
                assertEquals(expLine.y(i), actLine.y(i), COORD_TOL, "y mismatch at path " + p + " vertex " + i);
            }
        }
    }

    /** Original O(S^2) all-pairs noder retained as a test oracle for functional equivalence. */
    private static List<BoundaryPath> referenceNode(final List<BoundaryPath> paths) {
        final List<double[]> segments = new ArrayList<>();
        for (final BoundaryPath path : paths) {
            final Polyline line = path.line();
            for (int i = 0; i < line.segmentCount(); i++) {
                final int next = line.nextIndex(i);
                segments.add(new double[] {line.x(i), line.y(i), line.x(next), line.y(next)});
            }
        }
        final List<List<double[]>> splits = new ArrayList<>(segments.size());
        for (int i = 0; i < segments.size(); i++) {
            splits.add(new ArrayList<>(2));
        }
        for (int i = 0; i < segments.size(); i++) {
            for (int j = i + 1; j < segments.size(); j++) {
                referenceSplitAtSharedPoints(segments.get(i), segments.get(j), splits.get(i), splits.get(j));
            }
        }
        final List<BoundaryPath> out = new ArrayList<>(paths.size());
        int segmentIndex = 0;
        for (final BoundaryPath source : paths) {
            final Polyline line = source.line();
            final List<double[]> chain = new ArrayList<>();
            for (int i = 0; i < line.segmentCount(); i++) {
                final double[] segment = segments.get(segmentIndex);
                final List<double[]> points = splits.get(segmentIndex);
                segmentIndex++;
                if (chain.isEmpty()) {
                    chain.add(new double[] {line.x(i), line.y(i)});
                }
                points.sort((first, second) -> Double.compare(
                        PixelGeometry.projection(segment[0], segment[1], segment[2], segment[3], first[0], first[1]),
                        PixelGeometry.projection(
                                segment[0], segment[1], segment[2], segment[3], second[0], second[1])));
                for (final double[] point : points) {
                    referenceAppend(chain, point);
                }
                final int next = line.nextIndex(i);
                referenceAppend(chain, new double[] {line.x(next), line.y(next)});
            }
            final Polyline noded = referenceToPolyline(chain, line.closed());
            if (noded != null) {
                out.add(source.withLine(noded));
            }
        }
        return out;
    }

    private static void referenceSplitAtSharedPoints(
            final double[] first,
            final double[] second,
            final List<double[]> firstSplits,
            final List<double[]> secondSplits) {
        final double ax = first[0];
        final double ay = first[1];
        final double bx = first[2];
        final double by = first[3];
        final double cx = second[0];
        final double cy = second[1];
        final double dx = second[2];
        final double dy = second[3];
        final boolean cOnFirst = referenceIsInterior(ax, ay, bx, by, cx, cy);
        final boolean dOnFirst = referenceIsInterior(ax, ay, bx, by, dx, dy);
        final boolean aOnSecond = referenceIsInterior(cx, cy, dx, dy, ax, ay);
        final boolean bOnSecond = referenceIsInterior(cx, cy, dx, dy, bx, by);
        if (cOnFirst) {
            firstSplits.add(new double[] {cx, cy});
        }
        if (dOnFirst) {
            firstSplits.add(new double[] {dx, dy});
        }
        if (aOnSecond) {
            secondSplits.add(new double[] {ax, ay});
        }
        if (bOnSecond) {
            secondSplits.add(new double[] {bx, by});
        }
        if (cOnFirst || dOnFirst || aOnSecond || bOnSecond) {
            return;
        }
        if (!PixelGeometry.properCrossing(ax, ay, bx, by, cx, cy, dx, dy)) {
            return;
        }
        final double[] hit = PixelGeometry.intersectionPoint(ax, ay, bx, by, cx, cy, dx, dy);
        if (hit != null) {
            firstSplits.add(hit);
            secondSplits.add(hit);
        }
    }

    private static boolean referenceIsInterior(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        if (PixelGeometry.lineDistance(ax, ay, bx, by, px, py) > PixelGeometry.ON_SEGMENT_EPS) {
            return false;
        }
        final double length = Math.hypot(bx - ax, by - ay);
        if (length <= 0.0) {
            return false;
        }
        final double t = PixelGeometry.projection(ax, ay, bx, by, px, py);
        final double slack = PixelGeometry.ON_SEGMENT_EPS / length;
        return t > slack && t < 1.0 - slack;
    }

    private static void referenceAppend(final List<double[]> chain, final double[] point) {
        if (!chain.isEmpty()) {
            final double[] last = chain.get(chain.size() - 1);
            if (Math.abs(last[0] - point[0]) <= PixelGeometry.ON_SEGMENT_EPS
                    && Math.abs(last[1] - point[1]) <= PixelGeometry.ON_SEGMENT_EPS) {
                return;
            }
        }
        chain.add(point);
    }

    private static Polyline referenceToPolyline(final List<double[]> chain, final boolean closed) {
        if (chain.isEmpty()) {
            return null;
        }
        final double[] xs = new double[chain.size()];
        final double[] ys = new double[chain.size()];
        for (int i = 0; i < chain.size(); i++) {
            xs[i] = chain.get(i)[0];
            ys[i] = chain.get(i)[1];
        }
        if (closed && xs.length > 2) {
            return Polyline.closedFromRepeated(xs, ys);
        }
        return new Polyline(xs, ys, false);
    }

    private static BoundaryPath openPath(final int labelA, final int labelB, final double[] xs, final double[] ys) {
        return new BoundaryPath(labelA, labelB, new Polyline(xs, ys, false));
    }

    private static List<BoundaryPath> buildSyntheticMultiRegionPaths(
            final int cols, final int rows, final double cell, final long seed) {
        final Random rng = new Random(seed);
        final List<BoundaryPath> paths = new ArrayList<>();
        // Outer closed boundary ring
        final double w = cols * cell;
        final double h = rows * cell;
        paths.add(new BoundaryPath(
                1, 0, new Polyline(new double[] {0.0, w, w, 0.0}, new double[] {0.0, 0.0, h, h}, true)));
        // Internal grid lines creating T-junctions on the outer ring and crossings at interior vertices
        for (int c = 1; c < cols; c++) {
            final double x = c * cell;
            paths.add(openPath(c, c + 1, new double[] {x, x}, new double[] {0.0, h}));
        }
        for (int r = 1; r < rows; r++) {
            final double y = r * cell;
            paths.add(openPath(r, r + 1, new double[] {0.0, w}, new double[] {y, y}));
        }
        // Nested islands and jittered diagonal guides
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final double x0 = c * cell + cell * 0.25;
                final double y0 = r * cell + cell * 0.25;
                final double x1 = x0 + cell * 0.5;
                final double y1 = y0 + cell * 0.5;
                paths.add(new BoundaryPath(
                        10 + r * cols + c,
                        1,
                        new Polyline(new double[] {x0, x1, x1, x0}, new double[] {y0, y0, y1, y1}, true)));
                if (rng.nextBoolean()) {
                    paths.add(openPath(
                            1, 2, new double[] {c * cell + cell * 0.1, (c + 1) * cell - cell * 0.1}, new double[] {
                                r * cell + cell * 0.5, r * cell + cell * 0.5
                            }));
                }
            }
        }
        return paths;
    }

    private static List<BoundaryPath> buildPlanarBoundarySegments(final int targetSegments) {
        final List<BoundaryPath> paths = new ArrayList<>();
        final int rings = Math.max(1, targetSegments / 40);
        final int perRing = Math.max(4, targetSegments / rings);
        final int gridCols = (int) Math.ceil(Math.sqrt(rings));
        final double spacing = 100.0;
        final double radius = 35.0;
        int produced = 0;
        for (int r = 0; r < rings && produced < targetSegments; r++) {
            final int count = Math.min(perRing, targetSegments - produced);
            if (count < 3) {
                break;
            }
            final double cx = (r % gridCols) * spacing + spacing;
            final double cy = (r / gridCols) * spacing + spacing;
            final double[] xs = new double[count];
            final double[] ys = new double[count];
            for (int i = 0; i < count; i++) {
                final double angle = (2.0 * Math.PI * i) / count;
                xs[i] = cx + radius * Math.cos(angle);
                ys[i] = cy + radius * Math.sin(angle);
            }
            paths.add(new BoundaryPath(r + 1, 0, new Polyline(xs, ys, true)));
            produced += count;
        }
        return paths;
    }
}
