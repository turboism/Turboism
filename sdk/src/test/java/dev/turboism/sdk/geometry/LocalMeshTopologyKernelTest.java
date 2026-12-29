package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class LocalMeshTopologyKernelTest {

    // 2x2 grid: 9 vertices, 8 CCW triangles
    // 6---7---8  (y=2)
    // | / | / |
    // 3---4---5  (y=1)
    // | / | / |
    // 0---1---2  (y=0)
    private static List<Point2> gridPositions() {
        return List.of(
                new Point2(0f, 0f),
                new Point2(1f, 0f),
                new Point2(2f, 0f),
                new Point2(0f, 1f),
                new Point2(1f, 1f),
                new Point2(2f, 1f),
                new Point2(0f, 2f),
                new Point2(1f, 2f),
                new Point2(2f, 2f));
    }

    private static List<Point2> gridUvs() {
        return List.of(
                new Point2(0.0f, 0.0f),
                new Point2(0.5f, 0.0f),
                new Point2(1.0f, 0.0f),
                new Point2(0.0f, 0.5f),
                new Point2(0.5f, 0.5f),
                new Point2(1.0f, 0.5f),
                new Point2(0.0f, 1.0f),
                new Point2(0.5f, 1.0f),
                new Point2(1.0f, 1.0f));
    }

    private static List<Integer> gridIndices() {
        return List.of(
                // bottom-left cell (0,1,4,3)
                0,
                1,
                4,
                0,
                4,
                3,
                // bottom-right cell (1,2,5,4)
                1,
                2,
                5,
                1,
                5,
                4,
                // top-left cell (3,4,7,6)
                3,
                4,
                7,
                3,
                7,
                6,
                // top-right cell (4,5,8,7)
                4,
                5,
                8,
                4,
                8,
                7);
    }

    @Test
    void knifeSplitsIntersectedEdgesAndLeavesUnaffectedTrianglesUntouched() {
        // Horizontal cut through bottom row only (y = 0.5, x from -0.5 to 2.5)
        final LocalMeshTopologyKernel.Result result = LocalMeshTopologyKernel.knife(
                gridPositions(), gridUvs(), gridIndices(), List.of(new Point2(-0.5f, 0.5f), new Point2(2.5f, 0.5f)));

        assertTrue(result.positions().size() > 9, "knife should insert vertices on intersected edges");
        assertEquals(result.positions().size(), result.uvs().size());
        assertEquals(result.positions().size(), result.provenances().size());

        // Top row triangles (3,4,7), (3,7,6), (4,5,8), (4,8,7) must remain completely intact
        assertTrue(containsTriangle(result.triangleIndices(), 3, 4, 7));
        assertTrue(containsTriangle(result.triangleIndices(), 3, 7, 6));
        assertTrue(containsTriangle(result.triangleIndices(), 4, 5, 8));
        assertTrue(containsTriangle(result.triangleIndices(), 4, 8, 7));

        // Verify all new vertices have EdgeLerp provenance with accurate UV interpolation
        for (int i = 9; i < result.positions().size(); i++) {
            final VertexProvenance prov = result.provenances().get(i);
            assertInstanceOf(VertexProvenance.EdgeLerp.class, prov);
            assertEquals(0.5f, result.positions().get(i).y(), 1e-4f);
            assertEquals(0.25f, result.uvs().get(i).y(), 1e-4f);
        }
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void subdivideSplitsEdgeConformallyWithZeroTJunctionsAndPreservesUnaffectedRegion() {
        // Subdivide only edge (0, 1) on bottom-left triangle
        final LocalMeshTopologyKernel.Result result = LocalMeshTopologyKernel.subdivide(
                gridPositions(), gridUvs(), gridIndices(), List.of(new int[] {0, 1}), Set.of());

        assertEquals(10, result.positions().size());
        assertEquals(9, result.triangleIndices().size() / 3);
        assertEquals(new Point2(0.5f, 0.0f), result.positions().get(9));
        assertEquals(new Point2(0.25f, 0.0f), result.uvs().get(9));
        final VertexProvenance.EdgeLerp lerp = assertInstanceOf(
                VertexProvenance.EdgeLerp.class, result.provenances().get(9));
        assertEquals(0, lerp.startVertexIndex());
        assertEquals(1, lerp.endVertexIndex());
        assertEquals(0.5, lerp.t(), 1e-9);

        // Unaffected top-right triangle (4, 5, 8) is completely untouched
        assertTrue(containsTriangle(result.triangleIndices(), 4, 5, 8));
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void subdivideTriangleSplits1To4AndConformallySplitsNeighbors() {
        // Subdivide triangle 0: (0, 1, 4) -> 3 edges split -> tri 0 becomes 4, neighbors (0,4,3) & (1,5,4) each split
        // 1->2
        final LocalMeshTopologyKernel.Result result =
                LocalMeshTopologyKernel.subdivide(gridPositions(), gridUvs(), gridIndices(), List.of(), Set.of(0));

        assertEquals(12, result.positions().size());
        assertEquals(13, result.triangleIndices().size() / 3);
        assertTrue(containsTriangle(result.triangleIndices(), 4, 5, 8));
        assertTrue(containsTriangle(result.triangleIndices(), 4, 8, 7));
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void mergeCollapsesClusterWithMergedClusterProvenanceAndDropsDegenerateFaces() {
        // Merge vertices 1 and 4 to their midpoint (1.0, 0.5)
        final LocalMeshTopologyKernel.Result result =
                LocalMeshTopologyKernel.merge(gridPositions(), gridUvs(), gridIndices(), List.of(1, 4), null, null);

        assertEquals(8, result.positions().size());
        // Triangles (0,1,4) and (1,5,4) collapsed; 6 triangles remain
        assertEquals(6, result.triangleIndices().size() / 3);
        // Merged vertex sits at slot 1 (lowest index in cluster)
        assertEquals(new Point2(1.0f, 0.5f), result.positions().get(1));
        assertEquals(new Point2(0.5f, 0.25f), result.uvs().get(1));
        final VertexProvenance.MergedCluster cluster = assertInstanceOf(
                VertexProvenance.MergedCluster.class, result.provenances().get(1));
        assertEquals(List.of(1, 4), cluster.sourceVertexIndices());
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void connectInsertsConstrainedEdgeInsideCorridorLeavingExteriorUntouched() {
        // In bottom-left quad (0,1,4,3), diagonal is (0,4). Connect (1,3) flips only that quad!
        final LocalMeshTopologyKernel.Result result =
                LocalMeshTopologyKernel.connect(gridPositions(), gridUvs(), gridIndices(), 1, 3);

        assertEquals(9, result.positions().size());
        assertEquals(8, result.triangleIndices().size() / 3);
        assertTrue(containsEdge(result.triangleIndices(), 1, 3), "connected edge (1, 3) must exist");
        // Top-right cell triangles remain untouched
        assertTrue(containsTriangle(result.triangleIndices(), 4, 5, 8));
        assertTrue(containsTriangle(result.triangleIndices(), 4, 8, 7));
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void deleteWithFillRetriangulatesHoleAndSupportsVertexFanMode() {
        // Delete center vertex 4 with RETRIANGULATE_HOLE
        final LocalMeshTopologyKernel.Result holeResult = LocalMeshTopologyKernel.deleteWithFill(
                gridPositions(),
                gridUvs(),
                gridIndices(),
                Set.of(4),
                Set.of(),
                LocalMeshTopologyKernel.DeleteFillMode.RETRIANGULATE_HOLE);

        assertEquals(8, holeResult.positions().size());
        assertEquals(6, holeResult.triangleIndices().size() / 3);
        assertAllCcwAndPositiveArea(holeResult.positions(), holeResult.triangleIndices());

        // Delete center vertex 4 with VERTEX_FAN
        final LocalMeshTopologyKernel.Result fanResult = LocalMeshTopologyKernel.deleteWithFill(
                gridPositions(),
                gridUvs(),
                gridIndices(),
                Set.of(4),
                Set.of(),
                LocalMeshTopologyKernel.DeleteFillMode.VERTEX_FAN);

        assertEquals(9, fanResult.positions().size());
        assertEquals(8, fanResult.triangleIndices().size() / 3);
        // The synthesized fan center vertex has MergedCluster provenance of {4}
        assertInstanceOf(
                VertexProvenance.MergedCluster.class,
                fanResult.provenances().get(fanResult.positions().size() - 1));
        assertAllCcwAndPositiveArea(fanResult.positions(), fanResult.triangleIndices());
    }

    @Test
    void localRetriangulatePreservesSubregionBoundaryAndExternalTriangles() {
        // Select only bottom-left cell triangles 0 and 1, with constraint (1, 3)
        final LocalMeshTopologyKernel.Result result = LocalMeshTopologyKernel.localRetriangulate(
                gridPositions(), gridUvs(), gridIndices(), Set.of(0, 1), Set.of(), List.of(new int[] {1, 3}));

        assertEquals(9, result.positions().size());
        assertEquals(8, result.triangleIndices().size() / 3);
        assertTrue(containsEdge(result.triangleIndices(), 1, 3));
        // Subregion boundary edges (0,1), (1,4), (4,3), (3,0) must all be preserved
        assertTrue(containsEdge(result.triangleIndices(), 0, 1));
        assertTrue(containsEdge(result.triangleIndices(), 1, 4));
        assertTrue(containsEdge(result.triangleIndices(), 4, 3));
        assertTrue(containsEdge(result.triangleIndices(), 3, 0));
        // External triangles untouched
        assertTrue(containsTriangle(result.triangleIndices(), 1, 2, 5));
        assertTrue(containsTriangle(result.triangleIndices(), 4, 5, 8));
        assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());
    }

    @Test
    void extractOutlineEdgesReturnsExactPerimeter() {
        final List<int[]> outline = LocalMeshTopologyKernel.extractOutlineEdges(gridIndices());
        assertEquals(8, outline.size(), "2x2 grid has 8 boundary edges");
        final Set<Long> keys = new HashSet<>();
        for (final int[] edge : outline) {
            keys.add(LocalMeshTopologyKernel.edgeKey(edge[0], edge[1]));
        }
        assertTrue(keys.contains(LocalMeshTopologyKernel.edgeKey(0, 1)));
        assertTrue(keys.contains(LocalMeshTopologyKernel.edgeKey(1, 2)));
        assertTrue(keys.contains(LocalMeshTopologyKernel.edgeKey(2, 5)));
        assertTrue(keys.contains(LocalMeshTopologyKernel.edgeKey(5, 8)));
        assertFalse(keys.contains(LocalMeshTopologyKernel.edgeKey(1, 4)));
    }

    @Test
    void rejectsInvalidInputs() {
        assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.knife(
                        gridPositions(), gridUvs(), gridIndices(), List.of(new Point2(0, 0))));
        assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.merge(gridPositions(), gridUvs(), gridIndices(), List.of(0), null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.connect(gridPositions(), gridUvs(), gridIndices(), 0, 0));
    }

    @Test
    void knifeSpatialIndexMatchesBruteForceDeterministicallyOnDenseGrids() {
        for (final int gridSide : new int[] {20, 40, 60}) {
            final GridMesh mesh = buildGridMesh(gridSide);
            final float maxCoord = gridSide - 1;
            // Multi-segment polyline exercising exterior entry, interior anchors, diagonal cuts,
            // existing-vertex hits, and boundary landings
            final List<Point2> polyline = List.of(
                    new Point2(-0.5f, 0.35f),
                    new Point2(maxCoord * 0.25f + 0.13f, maxCoord * 0.35f + 0.27f),
                    new Point2(maxCoord * 0.5f, maxCoord * 0.5f),
                    new Point2(maxCoord * 0.75f + 0.21f, maxCoord * 0.2f + 0.41f),
                    new Point2(maxCoord, maxCoord * 0.6f),
                    new Point2(maxCoord + 0.5f, maxCoord * 0.85f + 0.15f));

            final LocalMeshTopologyKernel.Result indexed =
                    LocalMeshTopologyKernel.knife(mesh.positions, mesh.uvs, mesh.indices, polyline, true);
            final LocalMeshTopologyKernel.Result bruteForce =
                    LocalMeshTopologyKernel.knife(mesh.positions, mesh.uvs, mesh.indices, polyline, false);

            assertEquals(bruteForce.positions(), indexed.positions(), "positions mismatch for gridSide=" + gridSide);
            assertEquals(bruteForce.uvs(), indexed.uvs(), "uvs mismatch for gridSide=" + gridSide);
            assertEquals(
                    bruteForce.triangleIndices(),
                    indexed.triangleIndices(),
                    "triangleIndices mismatch for gridSide=" + gridSide);
            assertEquals(
                    bruteForce.provenances(), indexed.provenances(), "provenances mismatch for gridSide=" + gridSide);
            assertEquals(bruteForce.summary(), indexed.summary(), "summary mismatch for gridSide=" + gridSide);
            assertAllCcwPositive(indexed.positions(), indexed.triangleIndices());
        }
    }

    @Test
    void connectIncrementalIndexPreservesSemanticsOnDenseCollinearChains() {
        for (final int gridSide : new int[] {20, 40, 60}) {
            final GridMesh mesh = buildGridMesh(gridSide);
            final int startVertex = gridSide - 1; // bottom-right (gridSide-1, 0)
            final int endVertex = (gridSide - 1) * gridSide; // top-left (0, gridSide-1)
            final int expectedSteps = gridSide - 1;

            final LocalMeshTopologyKernel.Result result =
                    LocalMeshTopologyKernel.connect(mesh.positions, mesh.uvs, mesh.indices, startVertex, endVertex);

            assertEquals(mesh.positions.size(), result.positions().size());
            assertEquals(mesh.indices.size(), result.triangleIndices().size());
            assertEquals(2 * expectedSteps, result.summary().addedTriangles());
            assertEquals(2 * expectedSteps, result.summary().removedTriangles());
            for (int i = 0; i < result.provenances().size(); i++) {
                assertEquals(
                        new VertexProvenance.Original(i), result.provenances().get(i));
            }
            for (int step = 0; step < expectedSteps; step++) {
                final int u = step * gridSide + (gridSide - 1 - step);
                final int v = (step + 1) * gridSide + (gridSide - 2 - step);
                assertTrue(
                        containsEdge(result.triangleIndices(), u, v),
                        "Missing anti-diagonal edge (" + u + ", " + v + ") for gridSide=" + gridSide);
            }
            assertAllCcwAndPositiveArea(result.positions(), result.triangleIndices());

            // Re-connecting an already-connected chain must be a no-op
            final LocalMeshTopologyKernel.Result noop = LocalMeshTopologyKernel.connect(
                    result.positions(), result.uvs(), result.triangleIndices(), startVertex, endVertex);
            assertEquals(0, noop.summary().addedTriangles());
            assertEquals(0, noop.summary().removedTriangles());
            assertEquals(result.triangleIndices(), noop.triangleIndices());
        }
    }

    @Test
    void connectThrowsOnBoundaryCrossingAndExteriorChord() {
        // L-shaped mesh: 2x2 grid with top-right cell (4,5,8) and (4,8,7) removed -> notch at (1,2)-(1,1)-(2,1)
        final List<Integer> lIndices = List.of(0, 1, 4, 0, 4, 3, 1, 2, 5, 1, 5, 4, 3, 4, 7, 3, 7, 6);
        final List<Point2> lPositions = gridPositions().subList(0, 8);
        final List<Point2> lUvs = gridUvs().subList(0, 8);

        // Segment (5, 7) goes across the concave notch outside the mesh -> no interior triangles crossed
        final IllegalArgumentException outsideEx = assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.connect(lPositions, lUvs, lIndices, 5, 7));
        assertTrue(outsideEx.getMessage().contains("does not pass through mesh interior"));

        // Segment (5, 6) crosses triangle (3, 7, 6) and the notch boundary edge (4, 7) at (1, 1.5)
        final IllegalArgumentException boundaryEx = assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.connect(lPositions, lUvs, lIndices, 5, 6));
        assertTrue(boundaryEx.getMessage().contains("crosses mesh boundary"));
    }

    @Test
    void knifeHandlesDegenerateFlatAndTinyBoundingBoxMeshes() {
        // Tiny bounding box (1e-5 x 1e-5) with an extra degenerate triangle
        final List<Point2> tinyPos = List.of(
                new Point2(0.0f, 0.0f),
                new Point2(1.0e-5f, 0.0f),
                new Point2(1.0e-5f, 1.0e-5f),
                new Point2(0.0f, 1.0e-5f),
                new Point2(0.5e-5f, 0.0f));
        final List<Point2> tinyUvs = List.of(
                new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f), new Point2(0.5f, 0f));
        // Include collinear degenerate triangle (0, 4, 1)
        final List<Integer> tinyTris = List.of(0, 1, 2, 0, 2, 3, 0, 4, 1);
        final List<Point2> tinyCut = List.of(new Point2(-1.0e-5f, 0.5e-5f), new Point2(2.0e-5f, 0.5e-5f));

        final LocalMeshTopologyKernel.Result tinyIndexed =
                LocalMeshTopologyKernel.knife(tinyPos, tinyUvs, tinyTris, tinyCut, true);
        final LocalMeshTopologyKernel.Result tinyBrute =
                LocalMeshTopologyKernel.knife(tinyPos, tinyUvs, tinyTris, tinyCut, false);
        assertEquals(tinyBrute.positions(), tinyIndexed.positions());
        assertEquals(tinyBrute.triangleIndices(), tinyIndexed.triangleIndices());
        assertEquals(tinyBrute.provenances(), tinyIndexed.provenances());

        // Ultra-flat mesh (wide X, near-zero Y span)
        final List<Point2> flatPos =
                List.of(new Point2(0f, 0f), new Point2(10f, 0f), new Point2(10f, 1.0e-7f), new Point2(0f, 1.0e-7f));
        final List<Point2> flatUvs =
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f));
        final List<Integer> flatTris = List.of(0, 1, 2, 0, 2, 3);
        final List<Point2> flatCut = List.of(new Point2(5f, -1f), new Point2(5f, 1f));

        final LocalMeshTopologyKernel.Result flatIndexed =
                LocalMeshTopologyKernel.knife(flatPos, flatUvs, flatTris, flatCut, true);
        final LocalMeshTopologyKernel.Result flatBrute =
                LocalMeshTopologyKernel.knife(flatPos, flatUvs, flatTris, flatCut, false);
        assertEquals(flatBrute.positions(), flatIndexed.positions());
        assertEquals(flatBrute.triangleIndices(), flatIndexed.triangleIndices());
        assertEquals(flatBrute.provenances(), flatIndexed.provenances());
    }

    @Test
    void knifeHandlesEndpointsOnVerticesSplitVerticesAndBoundary() {
        final GridMesh mesh = buildGridMesh(10);
        // Segment 1: from boundary vertex (0, 0) to boundary edge midpoint (9, 4.5)
        // Segment 2: from boundary edge midpoint (9, 4.5) to interior point (4.3, 4.7)
        // Segment 3: from interior point (4.3, 4.7) to existing vertex (2, 7)
        final List<Point2> polyline =
                List.of(new Point2(0f, 0f), new Point2(9f, 4.5f), new Point2(4.3f, 4.7f), new Point2(2f, 7f));

        final LocalMeshTopologyKernel.Result indexed =
                LocalMeshTopologyKernel.knife(mesh.positions, mesh.uvs, mesh.indices, polyline, true);
        final LocalMeshTopologyKernel.Result brute =
                LocalMeshTopologyKernel.knife(mesh.positions, mesh.uvs, mesh.indices, polyline, false);

        assertEquals(brute.positions(), indexed.positions());
        assertEquals(brute.uvs(), indexed.uvs());
        assertEquals(brute.triangleIndices(), indexed.triangleIndices());
        assertEquals(brute.provenances(), indexed.provenances());
        assertEquals(brute.summary(), indexed.summary());
        assertTrue(
                indexed.provenances().stream().anyMatch(p -> p instanceof VertexProvenance.Barycentric),
                "Interior endpoint should produce Barycentric provenance");
        assertAllCcwAndPositiveArea(indexed.positions(), indexed.triangleIndices());
    }

    @Test
    void knifeEnforcesMaxVerticesBudgetWithSpatialIndex() {
        // 63x63 = 3969 vertices; cutting across 3 horizontal strips splits > 127 edges -> exceeds 4096
        final GridMesh mesh = buildGridMesh(63);
        final List<Point2> polyline = List.of(
                new Point2(-0.5f, 10.5f), new Point2(62.5f, 10.5f), new Point2(62.5f, 20.5f), new Point2(-0.5f, 20.5f));

        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> LocalMeshTopologyKernel.knife(mesh.positions, mesh.uvs, mesh.indices, polyline));
        assertTrue(ex.getMessage().contains("exceeds maximum " + LocalMeshTopologyKernel.MAX_VERTICES));
    }

    private record GridMesh(List<Point2> positions, List<Point2> uvs, List<Integer> indices) {}

    private static GridMesh buildGridMesh(final int side) {
        final List<Point2> positions = new ArrayList<>(side * side);
        final List<Point2> uvs = new ArrayList<>(side * side);
        final float denom = side - 1;
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                positions.add(new Point2(x, y));
                uvs.add(new Point2(x / denom, y / denom));
            }
        }
        final List<Integer> indices = new ArrayList<>((side - 1) * (side - 1) * 6);
        for (int y = 0; y < side - 1; y++) {
            for (int x = 0; x < side - 1; x++) {
                final int bl = y * side + x;
                final int br = bl + 1;
                final int tl = bl + side;
                final int tr = tl + 1;
                indices.add(bl);
                indices.add(br);
                indices.add(tr);
                indices.add(bl);
                indices.add(tr);
                indices.add(tl);
            }
        }
        return new GridMesh(positions, uvs, indices);
    }

    private static boolean containsTriangle(final List<Integer> indices, final int a, final int b, final int c) {
        final Set<Integer> target = Set.of(a, b, c);
        for (int i = 0; i + 3 <= indices.size(); i += 3) {
            if (Set.of(indices.get(i), indices.get(i + 1), indices.get(i + 2)).equals(target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsEdge(final List<Integer> indices, final int u, final int v) {
        final long key = LocalMeshTopologyKernel.edgeKey(u, v);
        for (int i = 0; i + 3 <= indices.size(); i += 3) {
            final int a = indices.get(i);
            final int b = indices.get(i + 1);
            final int c = indices.get(i + 2);
            if (LocalMeshTopologyKernel.edgeKey(a, b) == key
                    || LocalMeshTopologyKernel.edgeKey(b, c) == key
                    || LocalMeshTopologyKernel.edgeKey(c, a) == key) {
                return true;
            }
        }
        return false;
    }

    private static void assertAllCcwAndPositiveArea(final List<Point2> pos, final List<Integer> indices) {
        assertTrue(indices.size() >= 3 && indices.size() % 3 == 0);
        for (int i = 0; i + 3 <= indices.size(); i += 3) {
            final Point2 a = pos.get(indices.get(i));
            final Point2 b = pos.get(indices.get(i + 1));
            final Point2 c = pos.get(indices.get(i + 2));
            final double area = 0.5 * ((b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x()));
            assertTrue(area > 1e-6, "Triangle " + (i / 3) + " must have positive CCW area, got " + area);
        }
    }

    private static void assertAllCcwPositive(final List<Point2> pos, final List<Integer> indices) {
        assertTrue(indices.size() >= 3 && indices.size() % 3 == 0);
        for (int i = 0; i + 3 <= indices.size(); i += 3) {
            final Point2 a = pos.get(indices.get(i));
            final Point2 b = pos.get(indices.get(i + 1));
            final Point2 c = pos.get(indices.get(i + 2));
            final double area = 0.5 * ((b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x()));
            assertTrue(area > 1e-9, "Triangle " + (i / 3) + " must have positive CCW area, got " + area);
        }
    }
}
