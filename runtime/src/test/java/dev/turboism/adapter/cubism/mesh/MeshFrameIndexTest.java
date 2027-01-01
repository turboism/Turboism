package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

final class MeshFrameIndexTest {

    @Test
    void pointIndexKeepsTheFirstMatchPerIdLikeTheLinearScan() throws Exception {
        final Mesh mesh = new Mesh();
        mesh.points.add(new PointRef(7));
        mesh.points.add(new PointRef(7));
        mesh.points.add(new PointRef(3));

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        assertSame(mesh.points.get(0), index.pointsById().get(7));
        assertSame(mesh.points.get(2), index.pointsById().get(3));
        assertNull(index.pointsById().get(9));
    }

    @Test
    void edgeIndexNormalizesEndpointOrderAndKeepsFirstMatch() throws Exception {
        final Mesh mesh = new Mesh();
        final Edge first = new Edge(4, 2);
        final Edge reversed = new Edge(1, 5);
        mesh.edges.add(first);
        mesh.edges.add(reversed);

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        assertSame(first, index.edgesByKey().get(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(2, 4, null))));
        assertSame(reversed, index.edgesByKey().get(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(1, 5, null))));
        assertNull(index.edgesByKey().get(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(2, 5, null))));
    }

    @Test
    void edgeIndexReportsDuplicateKeysForAmbiguityChecks() throws Exception {
        final Mesh mesh = new Mesh();
        mesh.edges.add(new Edge(1, 2));
        mesh.edges.add(new Edge(2, 1));
        mesh.edges.add(new Edge(3, 4));

        final MeshFrameIndex index = new MeshFrameIndex(mesh);
        final long duplicate = MeshFrameIndex.refEdgeKey(new MeshEdgeRef(1, 2, null));

        assertTrue(index.duplicatedEdgeKeys().contains(duplicate));
        assertFalse(index.duplicatedEdgeKeys().contains(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(3, 4, null))));
        assertSame(mesh.edges.get(0), index.edgesByKey().get(duplicate));
    }

    @Test
    void excludedEdgeIsAbsentFromEdgeIndexButNotIdentity() throws Exception {
        final Mesh mesh = new Mesh();
        final Edge source = new Edge(1, 2);
        final Edge other = new Edge(3, 4);
        mesh.edges.add(source);
        mesh.edges.add(other);

        final MeshFrameIndex index = new MeshFrameIndex(mesh).excludingEdge(source);

        assertNull(index.edgesByKey().get(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(1, 2, null))));
        assertSame(other, index.edgesByKey().get(MeshFrameIndex.refEdgeKey(new MeshEdgeRef(3, 4, null))));
        assertTrue(index.edgeIdentity().contains(source));
    }

    @Test
    void identityViewsMatchByReferenceNotEquality() throws Exception {
        final Mesh mesh = new Mesh();
        final PointRef point = new PointRef(1);
        mesh.points.add(point);
        final Edge edge = new Edge(1, 2);
        mesh.edges.add(edge);

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        assertTrue(index.pointIdentity().contains(point));
        assertFalse(index.pointIdentity().contains(new PointRef(1)));
        assertTrue(index.edgeIdentity().contains(edge));
        assertFalse(index.edgeIdentity().contains(new Edge(1, 2)));
    }

    @Test
    void viewsAreLazySoUnusedViewsNeverTouchTheMesh() throws Exception {
        final Mesh mesh = new Mesh();
        mesh.failOnEdges = true;
        mesh.points.add(new PointRef(0));

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        assertSame(mesh.points.get(0), index.pointsById().get(0));
        assertEquals(1, index.points().size());
    }

    @Test
    void spatialIndexPreservesFirstTieStrictToleranceAndExtractsPositionsOnce() throws Exception {
        final Mesh mesh = new Mesh();
        final PointRef firstTie = new PointRef(1, new Vec(1.0f, 0.0f));
        final PointRef secondTie = new PointRef(2, new Vec(3.0f, 0.0f));
        final PointRef boundary = new PointRef(3, new Vec(10.0f, 0.0f));
        mesh.points.add(firstTie);
        mesh.points.add(secondTie);
        mesh.points.add(boundary);

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        // Equidistant (distance 1.0) to firstTie and secondTie: first in enumeration order wins.
        assertSame(firstTie, index.nearestPoint(2.0f, 0.0f, 1.5f));
        // Strict < tolerance: distance == 1.0 with tolerance 1.0 must return null.
        assertNull(index.nearestPoint(2.0f, 0.0f, 1.0f));
        assertNull(index.nearestPoint(11.0f, 0.0f, 1.0f));
        assertSame(boundary, index.nearestPoint(10.5f, 0.0f, 1.0f));

        // Coordinates are extracted once per frame despite multiple queries and tolerance changes.
        assertEquals(1, firstTie.posCalls);
        assertEquals(1, secondTie.posCalls);
        assertEquals(1, boundary.posCalls);
    }

    @Test
    void spatialIndexHandlesZeroToleranceNonFiniteAndExtremeCoordinatesWithoutThrowing() throws Exception {
        final Mesh mesh = new Mesh();
        final PointRef nullPos = new PointRef(0, null);
        final PointRef nanPos = new PointRef(1, new Vec(Float.NaN, 0.0f));
        final PointRef valid = new PointRef(2, new Vec(5.0f, -2.0f));
        final PointRef extreme = new PointRef(3, new Vec(1e30f, 0.0f));
        mesh.points.add(nullPos);
        mesh.points.add(nanPos);
        mesh.points.add(valid);
        mesh.points.add(extreme);

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        // Non-positive or NaN tolerance returns null without throwing.
        assertNull(index.nearestPoint(5.0f, -2.0f, 0.0f));
        assertNull(index.nearestPoint(5.0f, -2.0f, -1.0f));
        assertNull(index.nearestPoint(5.0f, -2.0f, Float.NaN));
        // Non-finite targets return null without throwing.
        assertNull(index.nearestPoint(Float.NaN, 0.0f, 1.0f));
        assertNull(index.nearestPoint(Float.POSITIVE_INFINITY, 0.0f, 1.0f));
        // Extreme coordinate exceeding MAX_CELL_INDEX falls back cleanly to exact linear scan.
        assertSame(valid, index.nearestPoint(5.0f, -2.0f, 0.5f));
        assertSame(extreme, index.nearestPoint(1e30f, 0.0f, 1.0f));
        // Infinite tolerance falls back cleanly to linear scan.
        assertSame(valid, index.nearestPoint(5.0f, -2.0f, Float.POSITIVE_INFINITY));
    }

    @Test
    void findMatchingEdgeDisambiguatesMultipleEdgeTypesOnSameEndpoints() throws Exception {
        final Mesh mesh = new Mesh();
        final Edge soft = new Edge(2, 3, "SOFT");
        final Edge hard = new Edge(2, 3, "HARD");
        mesh.edges.add(soft);
        mesh.edges.add(hard);

        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        assertSame(soft, index.findMatchingEdge(2, 3, new Edge(2, 3, "SOFT")));
        assertSame(hard, index.findMatchingEdge(2, 3, new Edge(2, 3, "HARD")));
        assertNull(index.findMatchingEdge(2, 3, new Edge(2, 3, "OTHER")));
    }

    public static final class Mesh {
        final List<PointRef> points = new ArrayList<>();
        final List<Edge> edges = new ArrayList<>();
        boolean failOnEdges;

        public List<PointRef> getAllPointRef() {
            return points;
        }

        public List<Edge> getEdges() {
            if (failOnEdges) throw new IllegalStateException("edges must not be read");
            return edges;
        }
    }

    public static final class Vec {
        private final float x;
        private final float y;

        Vec(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class PointRef {
        private final int id;
        private final Vec pos;
        int posCalls;

        PointRef(final int id) {
            this(id, new Vec(0.0f, 0.0f));
        }

        PointRef(final int id, final Vec pos) {
            this.id = id;
            this.pos = pos;
        }

        public int b() {
            return id;
        }

        public Vec getPos() {
            posCalls++;
            return pos;
        }
    }

    public static final class Edge {
        private final int first;
        private final int second;
        private final String type;

        Edge(final int first, final int second) {
            this(first, second, "SOFT");
        }

        Edge(final int first, final int second, final String type) {
            this.first = first;
            this.second = second;
            this.type = type;
        }

        public int getIndex1() {
            return first;
        }

        public int getIndex2() {
            return second;
        }

        public String getType() {
            return type;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Edge edge && edge.first == first && edge.second == second && edge.type.equals(type);
        }

        @Override
        public int hashCode() {
            return (first * 31 + second) * 31 + type.hashCode();
        }
    }
}
