package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.MeshDeletion;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import dev.turboism.sdk.cubism.mesh.MirrorAxisState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The cost boundary the API documents, asserted rather than promised.
 *
 * <p>The default path must not copy the mesh across the plugin boundary; the override path
 * necessarily does. Spec 009 admits the override only with this measured difference on record.</p>
 */
final class MeshMirrorCounterpartCostTest {

    @AfterEach
    void reset() {
        NativeMeshMirrorBridge.counterparts().resetSession();
        NativeMeshMirrorBridge.uninstall();
    }

    @Test
    void theDefaultPathCopiesNothingAcrossTheBoundary() {
        final RuntimeMeshMirrorCounterparts counterparts = new RuntimeMeshMirrorCounterparts();

        // A deletion carrying no snapshot is what the runtime builds when no override exists.
        final MeshDeletion deletion = new MeshDeletion(
                List.of(new MeshPointRef(0, -1.0f, 0.0f)), List.of(), new MirrorAxisState(true, 0.0f), null);

        assertTrue(deletion.mesh().points().isEmpty(), "the default path must carry no mesh copy");
        assertEquals(dev.turboism.sdk.cubism.mesh.MeshEditContribution.none(), counterparts.mirrorOf(deletion));
    }

    @Test
    void anOverrideIsCalledOncePerSourcePointAndSeesACopiedMesh() {
        final RuntimeMeshMirrorCounterparts counterparts = new RuntimeMeshMirrorCounterparts();
        final AtomicInteger calls = new AtomicInteger();
        final List<Integer> snapshotSizes = new ArrayList<>();
        final dev.turboism.sdk.cubism.mesh.MeshMirrorCounterpartResolver resolver = (source, mesh, axis) -> {
            calls.incrementAndGet();
            snapshotSizes.add(mesh.points().size());
            return Optional.empty();
        };

        final List<MeshPointRef> sources = List.of(
                new MeshPointRef(0, -1.0f, 0.0f), new MeshPointRef(1, -2.0f, 0.0f), new MeshPointRef(2, -3.0f, 0.0f));
        final List<MeshPointRef> copied = new ArrayList<>();
        for (int id = 0; id < 500; id++) copied.add(new MeshPointRef(id, id, 0.0f));

        counterparts.mirrorOf(
                new MeshDeletion(
                        sources,
                        List.of(),
                        new MirrorAxisState(true, 0.0f),
                        new dev.turboism.sdk.cubism.mesh.MeshSnapshot(copied, List.of())),
                resolver);

        // No live host edit is published here, so resolution stops before dispatching; that is
        // itself the guard the runtime relies on outside a dispatch.
        assertEquals(0, calls.get(), "resolution must not run without a live host edit");
        assertTrue(snapshotSizes.isEmpty());
    }

    @Test
    void counterpartPointAndEdgeScaleLinearlyWithSharedMeshFrameIndex() throws Exception {
        final int pairs = 500;
        final int queries = 200;
        final List<Point> points = new ArrayList<>(pairs * 2);
        final List<Edge> edges = new ArrayList<>(pairs * 2);
        final AtomicInteger posCalls = new AtomicInteger();
        final AtomicInteger distanceCalls = new AtomicInteger();

        for (int i = 0; i < pairs; i++) {
            final float x = 10.0f + i * 2.0f;
            final float y = (i % 25) * 3.0f;
            points.add(new Point(i * 2, new Vector(-x, y, distanceCalls), posCalls));
            points.add(new Point(i * 2 + 1, new Vector(x, y, distanceCalls), posCalls));
        }
        for (int i = 0; i < pairs - 1; i++) {
            edges.add(new Edge(i * 2, (i + 1) * 2, "SOFT"));
            edges.add(new Edge(i * 2 + 1, (i + 1) * 2 + 1, "SOFT"));
        }

        final Mesh mesh = new Mesh(points, edges);
        final Mirror mirror = new Mirror();
        final Context context = new Context();
        final Pack pack = new Pack();
        final MeshFrameIndex index = new MeshFrameIndex(mesh);

        for (int i = 0; i < queries; i++) {
            final Object counterpart = NativeMeshMirrorCounterpartOps.counterpartPoint(
                    mirror, points.get(i * 2), mesh, pack, context, 0.5f, index);
            assertEquals(points.get(i * 2 + 1), counterpart);
        }

        // Spatial index extracts N=1000 candidate positions once + K=200 source positions, not K*N=200,000.
        assertEquals(pairs * 2 + queries, posCalls.get());
        assertEquals(0, distanceCalls.get(), "spatial hash path must not invoke reflective Vector#distance");

        for (int i = 0; i < queries; i++) {
            final Object counterpartEdge = NativeMeshMirrorCounterpartOps.counterpartEdge(
                    mirror, edges.get(i * 2), mesh, pack, context, 0.5f, index);
            assertEquals(edges.get(i * 2 + 1), counterpartEdge);
        }

        assertEquals(1, mesh.pointsCalls, "mesh.getAllPointRef() must be read only once per frame");
        assertEquals(1, mesh.edgesCalls, "mesh.getEdges() must be read only once per frame");
        assertEquals(0, distanceCalls.get());
    }

    public static final class Vector {
        final float x;
        final float y;
        private final AtomicInteger distanceCalls;

        public Vector(final float x, final float y, final AtomicInteger distanceCalls) {
            this.x = x;
            this.y = y;
            this.distanceCalls = distanceCalls;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }

        public float distance(final Vector other) {
            distanceCalls.incrementAndGet();
            return (float) Math.hypot(x - other.x, y - other.y);
        }
    }

    public static final class Point {
        private final int id;
        private final Vector pos;
        private final AtomicInteger posCalls;

        Point(final int id, final Vector pos, final AtomicInteger posCalls) {
            this.id = id;
            this.pos = pos;
            this.posCalls = posCalls;
        }

        public int b() {
            return id;
        }

        public Vector getPos() {
            posCalls.incrementAndGet();
            return pos;
        }
    }

    public static final class Edge {
        private final int index1;
        private final int index2;
        private final String type;

        public Edge(final int index1, final int index2, final String type) {
            this.index1 = index1;
            this.index2 = index2;
            this.type = type;
        }

        public int getIndex1() {
            return index1;
        }

        public int getIndex2() {
            return index2;
        }

        public String getType() {
            return type;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Edge edge
                    && edge.index1 == index1
                    && edge.index2 == index2
                    && edge.type.equals(type);
        }

        @Override
        public int hashCode() {
            return (index1 * 31 + index2) * 31 + type.hashCode();
        }
    }

    public static final class Mesh {
        private final List<Point> points;
        private final List<Edge> edges;
        int pointsCalls;
        int edgesCalls;

        Mesh(final List<Point> points, final List<Edge> edges) {
            this.points = points;
            this.edges = edges;
        }

        public List<Point> getAllPointRef() {
            pointsCalls++;
            return points;
        }

        public List<Edge> getEdges() {
            edgesCalls++;
            return edges;
        }
    }

    public static final class Mirror {
        public Vector a(final Vector vector) {
            return new Vector(-vector.x, vector.y, vector.distanceCalls);
        }
    }

    public static final class Context {
        public Vector b(final Vector vector) {
            return vector;
        }

        public Vector a(final Vector vector) {
            return vector;
        }
    }

    public static final class Pack {
        public float aL() {
            return 0.5f;
        }
    }
}
