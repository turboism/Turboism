package dev.turboism.plugin.turbomesh.domain.regions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Unit and regression tests for {@link SiteMerger}. */
class SiteMergerTest {

    @Test
    void planarGridPreservesTopologyGeometryAndRingAuditInvariants() {
        final SiteGraph.Snapshot input = buildPlanarGrid(12, 12, 10.0);
        final int facesBefore = input.boundedFaceCount();
        final double areaBefore = DomainRingAudit.enclosedArea(input, input.rings());

        final SiteGraph.Snapshot merged = SiteMerger.merge(input, 10.5);

        assertTrue(merged.siteCount() < input.siteCount(), "expected nearby sites to merge");
        assertEquals(facesBefore, merged.boundedFaceCount(), "bounded face count must be conserved");
        assertAllRingsValid(merged);
        assertEquals(
                DomainRingAudit.Verdict.PASSED,
                DomainRingAudit.check(merged, merged.rings(), areaBefore),
                "merged rings must pass DomainRingAudit");
        assertNoEdgeCrossingsOrOverlaps(merged);
    }

    @Test
    void parallelEdgeCollapsePreservesEarlierConstraintRole() {
        // Quad 0-1-2-3 with two adjacent vertices 0 and 1 closer than radius, sharing neighbor 2 via diagonal or
        // path 0-1-2-3-4 where 0 and 2 merge (Wait: quad 0-1-2-3 with extra vertex 4 on edge 1-2? Better:
        // Two paths from 0 and 1 to 2: build a 5-cycle 0-1-2-3-4 where 0 and 2 are close, sharing neighbor 1.
        // Edges: (0,1) OUTLINE (idx 0), (2,1) TEXTURE_LINE (idx 1), (2,3), (3,4), (4,0).
        // Merging 0 and 2 collapses (0,1) and (2,1) into (0,1) -> OUTLINE must win because idx 0 < idx 1.
        final SiteGraph g1 = new SiteGraph();
        final int v0 = g1.site(0.0, 0.0);
        final int v1 = g1.site(10.0, 0.0);
        final int v2 = g1.site(0.5, 0.5);
        final int v3 = g1.site(10.0, 10.0);
        final int v4 = g1.site(0.0, 10.0);
        g1.edge(v0, v1, ConstraintRole.OUTLINE);
        g1.edge(v2, v1, ConstraintRole.TEXTURE_LINE);
        g1.edge(v2, v3, ConstraintRole.TEXTURE_LINE);
        g1.edge(v3, v4, ConstraintRole.TEXTURE_LINE);
        g1.edge(v4, v0, ConstraintRole.TEXTURE_LINE);
        g1.sealBoundary();
        final SiteGraph.Snapshot merged1 = SiteMerger.merge(g1.snapshot(), 2.0);
        assertEquals(4, merged1.siteCount());
        assertEquals(1, merged1.boundedFaceCount());
        assertEquals(ConstraintRole.OUTLINE, findEdgeRole(merged1, 0, 1));

        // Reverse insertion order: (2,1) DIRECTION_LINE (idx 0) before (0,1) TEXTURE_LINE (idx 1).
        // When 2 merges into 0, eB (idx 0) < eA (idx 1), so DIRECTION_LINE must win!
        final SiteGraph g2 = new SiteGraph();
        final int u0 = g2.site(0.0, 0.0);
        final int u1 = g2.site(10.0, 0.0);
        final int u2 = g2.site(0.5, 0.5);
        final int u3 = g2.site(10.0, 10.0);
        final int u4 = g2.site(0.0, 10.0);
        g2.edge(u2, u1, ConstraintRole.DIRECTION_LINE);
        g2.edge(u0, u1, ConstraintRole.TEXTURE_LINE);
        g2.edge(u2, u3, ConstraintRole.TEXTURE_LINE);
        g2.edge(u3, u4, ConstraintRole.TEXTURE_LINE);
        g2.edge(u4, u0, ConstraintRole.TEXTURE_LINE);
        g2.sealBoundary();
        final SiteGraph.Snapshot merged2 = SiteMerger.merge(g2.snapshot(), 2.0);
        assertEquals(4, merged2.siteCount());
        assertEquals(1, merged2.boundedFaceCount());
        assertEquals(ConstraintRole.DIRECTION_LINE, findEdgeRole(merged2, 0, 1));
    }

    @Test
    void boundaryVertexAnchorsInteriorMergeAndAveragesWithBoundaryMerge() {
        final SiteGraph g = new SiteGraph();
        final int b0 = g.site(0.0, 0.0);
        final int b1 = g.site(20.0, 0.0);
        final int b2 = g.site(20.0, 20.0);
        final int b3 = g.site(0.0, 20.0);
        final int b4 = g.site(19.0, 0.0); // close to b1 (both boundary)
        g.edge(b0, b4, ConstraintRole.OUTLINE);
        g.edge(b4, b1, ConstraintRole.OUTLINE);
        g.edge(b1, b2, ConstraintRole.OUTLINE);
        g.edge(b2, b3, ConstraintRole.OUTLINE);
        g.edge(b3, b0, ConstraintRole.OUTLINE);
        g.sealBoundary();
        // Interior point close to boundary vertex b0
        g.site(0.5, 0.5);

        final SiteGraph.Snapshot snap = g.snapshot().withRings(List.of(new int[] {b0, b4, b1, b2, b3}));
        final SiteGraph.Snapshot merged = SiteMerger.merge(snap, 2.0);

        assertEquals(4, merged.siteCount());
        assertEquals(4, merged.boundaryCount(), "all surviving vertices should be boundary vertices");
        // b0 absorbed interior (0.5, 0.5) without moving from (0, 0)
        assertEquals(0.0, merged.x(0), 1.0e-9);
        assertEquals(0.0, merged.y(0), 1.0e-9);
        // b1 and b4 (both boundary) averaged to (19.5, 0.0)
        assertEquals(19.5, merged.x(1), 1.0e-9);
        assertEquals(0.0, merged.y(1), 1.0e-9);
    }

    @Test
    void isolatedInteriorVerticesMergeToMassWeightedMean() {
        final SiteGraph g = new SiteGraph();
        final int b0 = g.site(0.0, 0.0);
        final int b1 = g.site(100.0, 0.0);
        final int b2 = g.site(100.0, 100.0);
        final int b3 = g.site(0.0, 100.0);
        g.edge(b0, b1, ConstraintRole.OUTLINE);
        g.edge(b1, b2, ConstraintRole.OUTLINE);
        g.edge(b2, b3, ConstraintRole.OUTLINE);
        g.edge(b3, b0, ConstraintRole.OUTLINE);
        g.sealBoundary();
        // Three close isolated interior points
        g.site(50.0, 50.0);
        g.site(51.0, 50.0);
        g.site(50.5, 51.0);

        final SiteGraph.Snapshot snap = g.snapshot().withRings(List.of(new int[] {b0, b1, b2, b3}));
        final SiteGraph.Snapshot merged = SiteMerger.merge(snap, 3.0);

        assertEquals(5, merged.siteCount());
        assertEquals(4, merged.boundaryCount());
        assertEquals(1, merged.boundedFaceCount());
        assertEquals((50.0 + 51.0 + 50.5) / 3.0, merged.x(4), 1.0e-9);
        assertEquals((50.0 + 50.0 + 51.0) / 3.0, merged.y(4), 1.0e-9);
    }

    @Test
    void isolatedTwoVertexEdgeContractsCleanly() {
        final SiteGraph g = new SiteGraph();
        final int a = g.site(10.0, 10.0);
        final int b = g.site(11.0, 10.0);
        g.edge(a, b, ConstraintRole.DIRECTION_LINE);
        // Add a third nearby isolated site to verify DSU state remains valid after contraction
        g.site(10.5, 11.0);
        g.sealBoundary();

        final SiteGraph.Snapshot snap = g.snapshot();
        assertEquals(0, snap.boundedFaceCount());
        final SiteGraph.Snapshot merged = SiteMerger.merge(snap, 2.5);

        assertEquals(1, merged.siteCount());
        assertEquals(0, merged.edgeCount());
        assertEquals(0, merged.boundedFaceCount());
        assertEquals((10.0 + 11.0 + 10.5) / 3.0, merged.x(0), 1.0e-9);
        assertEquals((10.0 + 10.0 + 11.0) / 3.0, merged.y(0), 1.0e-9);
    }

    @Test
    void guardsNonPositiveAndNaNRadiusAndSmallSnapshots() {
        final SiteGraph.Snapshot grid = buildPlanarGrid(4, 4, 10.0);
        assertSame(grid, SiteMerger.merge(grid, 0.0));
        assertSame(grid, SiteMerger.merge(grid, -5.0));
        assertSame(grid, SiteMerger.merge(grid, Double.NaN));

        final SiteGraph single = new SiteGraph();
        single.site(5.0, 5.0);
        single.sealBoundary();
        final SiteGraph.Snapshot oneSite = single.snapshot();
        assertSame(oneSite, SiteMerger.merge(oneSite, 10.0));

        final SiteGraph empty = new SiteGraph();
        empty.sealBoundary();
        final SiteGraph.Snapshot zeroSites = empty.snapshot();
        assertSame(zeroSites, SiteMerger.merge(zeroSites, 10.0));
    }

    @Test
    void repeatedRunsAreBitForBitDeterministic() {
        final SiteGraph.Snapshot input = buildPlanarGrid(14, 14, 10.0);
        final SiteGraph.Snapshot first = SiteMerger.merge(input, 10.5);
        for (int run = 0; run < 5; run++) {
            final SiteGraph.Snapshot again = SiteMerger.merge(input, 10.5);
            assertArrayEquals(first.xs(), again.xs());
            assertArrayEquals(first.ys(), again.ys());
            assertArrayEquals(first.edgeA(), again.edgeA());
            assertArrayEquals(first.edgeB(), again.edgeB());
            assertArrayEquals(first.edgeRoles(), again.edgeRoles());
            assertEquals(first.boundaryCount(), again.boundaryCount());
            assertEquals(first.rings().size(), again.rings().size());
            for (int r = 0; r < first.rings().size(); r++) {
                assertArrayEquals(first.rings().get(r), again.rings().get(r));
            }
        }
    }

    @Test
    void cooperativeCancellationAbortsMerge() {
        final SiteGraph.Snapshot input = buildPlanarGrid(20, 20, 10.0);

        // Immediately cancelled
        assertThrows(CancellationException.class, () -> SiteMerger.merge(input, 10.5, () -> true));

        // Cancelled mid-merge after several checks
        final AtomicInteger checks = new AtomicInteger();
        assertThrows(
                CancellationException.class, () -> SiteMerger.merge(input, 10.5, () -> checks.incrementAndGet() >= 3));
        assertTrue(checks.get() >= 3);

        // Thread interruption
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> SiteMerger.merge(input, 10.5, () -> false));
        } finally {
            assertTrue(Thread.interrupted(), "interrupt status should still be set");
        }
    }

    @Test
    void longEdgeInOverflowStillPreventsCrossing() {
        // Long horizontal edge from (0, 10) to (500, 10) plus two nearby vertices on opposite sides
        // whose merge would pull an attached edge across the long edge.
        final SiteGraph g = new SiteGraph();
        final int left = g.site(0.0, 10.0);
        final int right = g.site(500.0, 10.0);
        final int above = g.site(250.0, 11.5);
        final int below = g.site(250.0, 9.5);
        final int anchorAbove = g.site(250.0, 30.0);
        final int anchorBelow = g.site(250.0, -10.0);
        g.edge(left, right, ConstraintRole.OUTLINE);
        g.edge(above, anchorAbove, ConstraintRole.DIRECTION_LINE);
        g.edge(below, anchorBelow, ConstraintRole.DIRECTION_LINE);
        g.sealBoundary();

        final SiteGraph.Snapshot merged = SiteMerger.merge(g.snapshot(), 3.0);
        assertNoEdgeCrossingsOrOverlaps(merged);
        // Merging above (250, 11) and below (250, 9) would cross (0, 10)-(500, 10)
        assertEquals(6, merged.siteCount(), "merge across long overflow edge must be rejected");
    }

    @Test
    void largePlanarGridAndSubdividedRegionsScaleNearLinearly() {
        final SiteGraph.Snapshot grid1024 = buildPlanarGrid(32, 32, 10.0);
        final long t0 = System.nanoTime();
        final SiteGraph.Snapshot mergedGrid = SiteMerger.merge(grid1024, 10.5);
        final double gridMs = (System.nanoTime() - t0) / 1_000_000.0;

        assertEquals(grid1024.boundedFaceCount(), mergedGrid.boundedFaceCount());
        assertAllRingsValid(mergedGrid);
        assertNoEdgeCrossingsOrOverlaps(mergedGrid);
        assertTrue(gridMs < 2000.0, "1024-site planar grid merge took too long: " + gridMs + " ms");

        final SiteGraph.Snapshot sub = buildSubdividedRegions(14, 3, 10.0);
        final long t1 = System.nanoTime();
        final SiteGraph.Snapshot mergedSub = SiteMerger.merge(sub, 4.2);
        final double subMs = (System.nanoTime() - t1) / 1_000_000.0;

        assertEquals(sub.boundedFaceCount(), mergedSub.boundedFaceCount());
        assertAllRingsValid(mergedSub);
        assertNoEdgeCrossingsOrOverlaps(mergedSub);
        assertTrue(subMs < 2000.0, sub.siteCount() + "-site subdivided regions merge took too long: " + subMs + " ms");
    }

    private static ConstraintRole findEdgeRole(final SiteGraph.Snapshot snap, final int u, final int v) {
        final int low = Math.min(u, v);
        final int high = Math.max(u, v);
        for (int e = 0; e < snap.edgeCount(); e++) {
            if (snap.edgeA()[e] == low && snap.edgeB()[e] == high) {
                return snap.edgeRoles()[e];
            }
        }
        throw new AssertionError("edge (" + low + ", " + high + ") not found");
    }

    private static void assertAllRingsValid(final SiteGraph.Snapshot snap) {
        for (final int[] ring : snap.rings()) {
            assertTrue(ring.length >= 3, "ring length must be >= 3");
            final Set<Integer> distinct = new HashSet<>();
            for (final int v : ring) {
                assertTrue(v >= 0 && v < snap.siteCount(), "ring vertex out of bounds: " + v);
                distinct.add(v);
            }
            assertTrue(distinct.size() >= 3, "ring must have >= 3 distinct vertices");
        }
    }

    private static void assertNoEdgeCrossingsOrOverlaps(final SiteGraph.Snapshot snap) {
        final int edges = snap.edgeCount();
        final double[] xs = snap.xs();
        final double[] ys = snap.ys();
        final int[] a = snap.edgeA();
        final int[] b = snap.edgeB();
        for (int i = 0; i < edges; i++) {
            for (int j = i + 1; j < edges; j++) {
                if (a[i] == a[j] || a[i] == b[j] || b[i] == a[j] || b[i] == b[j]) {
                    continue;
                }
                assertFalse(
                        PixelGeometry.properCrossing(
                                xs[a[i]], ys[a[i]], xs[b[i]], ys[b[i]], xs[a[j]], ys[a[j]], xs[b[j]], ys[b[j]]),
                        "edges " + i + " and " + j + " properly cross");
                assertFalse(
                        PixelGeometry.collinearOverlap(
                                xs[a[i]], ys[a[i]], xs[b[i]], ys[b[i]], xs[a[j]], ys[a[j]], xs[b[j]], ys[b[j]]),
                        "edges " + i + " and " + j + " collinearly overlap");
            }
        }
    }

    private static SiteGraph.Snapshot buildPlanarGrid(final int cols, final int rows, final double spacing) {
        final SiteGraph g = new SiteGraph();
        final List<Integer> ring = new ArrayList<>();
        for (int c = 0; c < cols; c++) {
            ring.add(g.site(c * spacing, 0.0));
        }
        for (int r = 1; r < rows; r++) {
            ring.add(g.site((cols - 1) * spacing, r * spacing));
        }
        for (int c = cols - 2; c >= 0; c--) {
            ring.add(g.site(c * spacing, (rows - 1) * spacing));
        }
        for (int r = rows - 2; r >= 1; r--) {
            ring.add(g.site(0.0, r * spacing));
        }
        for (int i = 0; i < ring.size(); i++) {
            g.edge(ring.get(i), ring.get((i + 1) % ring.size()), ConstraintRole.OUTLINE);
        }
        g.sealBoundary();
        final int[][] idx = new int[rows][cols];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final double jx =
                        (r > 0 && r < rows - 1 && c > 0 && c < cols - 1) ? (((r * 31 + c * 17) % 5) - 2) * 0.15 : 0.0;
                final double jy =
                        (r > 0 && r < rows - 1 && c > 0 && c < cols - 1) ? (((r * 13 + c * 29) % 5) - 2) * 0.15 : 0.0;
                idx[r][c] = g.site(c * spacing + jx, r * spacing + jy);
            }
        }
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (c + 1 < cols) {
                    g.edge(idx[r][c], idx[r][c + 1], ConstraintRole.TEXTURE_LINE);
                }
                if (r + 1 < rows) {
                    g.edge(idx[r][c], idx[r + 1][c], ConstraintRole.TEXTURE_LINE);
                }
            }
        }
        final int[] ringArr = ring.stream().mapToInt(Integer::intValue).toArray();
        return g.snapshot().withRings(List.of(ringArr));
    }

    private static SiteGraph.Snapshot buildSubdividedRegions(
            final int gridCells, final int subSteps, final double step) {
        final int cols = gridCells * subSteps + 1;
        final int rows = gridCells * subSteps + 1;
        final SiteGraph g = new SiteGraph();
        final List<Integer> ring = new ArrayList<>();
        for (int c = 0; c < cols; c++) {
            ring.add(g.site(c * step, 0.0));
        }
        for (int r = 1; r < rows; r++) {
            ring.add(g.site((cols - 1) * step, r * step));
        }
        for (int c = cols - 2; c >= 0; c--) {
            ring.add(g.site(c * step, (rows - 1) * step));
        }
        for (int r = rows - 2; r >= 1; r--) {
            ring.add(g.site(0.0, r * step));
        }
        for (int i = 0; i < ring.size(); i++) {
            g.edge(ring.get(i), ring.get((i + 1) % ring.size()), ConstraintRole.OUTLINE);
        }
        for (int gc = 1; gc < gridCells; gc++) {
            final int c = gc * subSteps;
            for (int r = 0; r + 1 < rows; r++) {
                g.edge(g.site(c * step, r * step), g.site(c * step, (r + 1) * step), ConstraintRole.TEXTURE_LINE);
            }
        }
        for (int gr = 1; gr < gridCells; gr++) {
            final int r = gr * subSteps;
            for (int c = 0; c + 1 < cols; c++) {
                g.edge(g.site(c * step, r * step), g.site((c + 1) * step, r * step), ConstraintRole.TEXTURE_LINE);
            }
        }
        g.sealBoundary();
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                final double cx = (c + 0.5) * step;
                final double cy = (r + 0.5) * step;
                g.site(cx, cy);
                if ((r + c) % 3 == 0) {
                    g.site(cx + step * 0.2, cy + step * 0.15);
                }
            }
        }
        final int[] ringArr = ring.stream().mapToInt(Integer::intValue).toArray();
        return g.snapshot().withRings(List.of(ringArr));
    }
}
