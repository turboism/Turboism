package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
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
}
