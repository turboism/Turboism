package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.MeshEdgeKind;
import dev.turboism.sdk.cubism.mesh.MeshEdgeRef;
import dev.turboism.sdk.cubism.mesh.MeshPointRef;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class NativeMeshMirrorGeometryOpsTest {

    @Test
    void geometricLayoutPreservesExistingEdgesAndSkipsHostRejectedEdges() throws Exception {
        final Mesh mesh = new Mesh(false);
        final List<Edge> original = List.copyOf(mesh.edges);

        final List<Integer> added = addLayout(mesh);

        assertEquals(List.of(3, 4, 5), added);
        assertEquals(List.of(original.get(0), original.get(1), new Edge(4, 5, EdgeType.NORMAL)), mesh.edges);
    }

    @Test
    void geometricLayoutRetainsAcceptedEdgesWhenHostTriangulationExpands() throws Exception {
        final Mesh mesh = new Mesh(true);
        final List<Edge> original = List.copyOf(mesh.edges);

        assertEquals(List.of(3, 4, 5), addLayout(mesh));

        assertEquals(List.of(original.get(0), original.get(1), new Edge(4, 5, EdgeType.NORMAL)), mesh.edges);
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, Mesh.getGlIndices$default(mesh, null, false, 3, null));
    }

    @Test
    void addEdgeUsesSingleGetEdgesCallForLiveListAndFallsBackForCopy() throws Exception {
        final Mesh liveMesh = new Mesh(false);
        NativeMeshMirrorGeometryOps.addEdge(liveMesh, new MeshEdgeRef(0, 2, MeshEdgeKind.INNER));
        assertTrue(liveMesh.edges.contains(new Edge(0, 2, EdgeType.NORMAL)));
        assertEquals(1, liveMesh.getEdgesCalls, "live getEdges list should be queried only once per addEdge");

        final CopyEdgesMesh copyMesh = new CopyEdgesMesh();
        NativeMeshMirrorGeometryOps.addEdge(copyMesh, new MeshEdgeRef(0, 2, MeshEdgeKind.INNER));
        assertTrue(copyMesh.edges.contains(new Edge(0, 2, EdgeType.NORMAL)));
        assertEquals(2, copyMesh.getEdgesCalls, "copy getEdges list should fall back to second query");
    }

    @Test
    void countLiveEdgesAndRemoveEdgesIntoMatchUnorderedPairsLinearlyAndDedupe() throws Exception {
        final Mesh mesh = new Mesh(false);
        mesh.edges.clear();
        for (int i = 0; i < 500; i++) {
            mesh.edges.add(new Edge(i, i + 1, EdgeType.NORMAL));
        }
        final List<MeshEdgeRef> refs = List.of(
                new MeshEdgeRef(1, 0, MeshEdgeKind.INNER),
                new MeshEdgeRef(0, 1, MeshEdgeKind.INNER),
                new MeshEdgeRef(250, 249, MeshEdgeKind.INNER),
                new MeshEdgeRef(499, 500, MeshEdgeKind.INNER),
                new MeshEdgeRef(999, 1000, MeshEdgeKind.INNER));

        assertEquals(3, NativeMeshMirrorGeometryOps.countLiveEdges(mesh, refs));

        final UndoGroup undoGroup = new UndoGroup();
        final int count = NativeMeshMirrorGeometryOps.removeEdgesInto(mesh, refs, undoGroup);
        assertEquals(3, count);
        assertEquals(1, undoGroup.edits.size());
        assertEquals(497, mesh.edges.size());
    }

    @Test
    void hotPathPointMoveAndSnapshotExecuteViaPreBoundHandlesAndFailClosed() throws Exception {
        final Mesh mesh = new Mesh(false);
        final int idx = NativeMeshMirrorGeometryOps.addPoint(mesh, 4.5f, -2.25f);
        assertEquals(3, idx);

        final MovablePoint point = new MovablePoint(1.0f, 2.0f);
        NativeMeshMirrorGeometryOps.movePoint(point, 9.5f, -3.5f);
        assertEquals(9.5f, point.pos.x, 0.0001f);
        assertEquals(-3.5f, point.pos.y, 0.0001f);

        final List<MeshPointRef> points = new ArrayList<>();
        final List<MeshEdgeRef> edges = new ArrayList<>();
        NativeMeshMirrorGeometryOps.collectSnapshot(mesh, points, edges);
        assertEquals(6, points.size());
        assertEquals(2, edges.size());

        assertThrows(NoSuchMethodException.class, () -> NativeMeshMirrorGeometryOps.addPoint(new Object(), 0f, 0f));
        assertThrows(NoSuchMethodException.class, () -> NativeMeshMirrorGeometryOps.movePoint(new Object(), 0f, 0f));
    }

    @Test
    void bytecodeContainsNoImperativeHostHandleBinderOrMethodHandleCacheCalls() throws Exception {
        final String resource =
                "/" + NativeMeshMirrorGeometryOps.class.getName().replace('.', '/') + ".class";
        final AtomicBoolean sawForbidden = new AtomicBoolean(false);
        final Set<String> forbiddenOwners =
                Set.of("dev/turboism/core/reflect/HostHandleBinder", "dev/turboism/core/reflect/MethodHandleCache");
        try (InputStream in = NativeMeshMirrorGeometryOps.class.getResourceAsStream(resource)) {
            assertNotNull(in);
            new ClassReader(in)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            if (forbiddenOwners.contains(owner)) {
                                                sawForbidden.set(true);
                                            }
                                        }
                                    };
                                }
                            },
                            0);
        }
        assertTrue(
                !sawForbidden.get(), "NativeMeshMirrorGeometryOps must not call HostHandleBinder or MethodHandleCache");
    }

    private static List<Integer> addLayout(final Mesh mesh) throws ReflectiveOperationException {
        return NativeMeshMirrorGeometryOps.addGeometricPointsAndEdges(
                null, mesh, null, "Geometric Mesh Layout", new float[] {1, -1, 1, 1, 2, 1}, new int[] {0, 1, 1, 2});
    }

    enum PointType {
        NORMAL
    }

    enum EdgeType {
        NORMAL,
        AUTO_TRIANGULATION
    }

    record Edge(int index1, int index2, EdgeType type) {
        public int getIndex1() {
            return index1;
        }

        public int getIndex2() {
            return index2;
        }

        public EdgeType getType() {
            return type;
        }
    }

    static final class Mesh {
        private static final int FIRST_ADDED_POINT = 3;
        final List<Edge> edges =
                new ArrayList<>(List.of(new Edge(0, 1, EdgeType.NORMAL), new Edge(1, 2, EdgeType.AUTO_TRIANGULATION)));
        final boolean expandsCoverage;
        int pointCount = FIRST_ADDED_POINT;
        int getEdgesCalls;

        Mesh(final boolean expandsCoverage) {
            this.expandsCoverage = expandsCoverage;
        }

        public float[] getGlPositions() {
            return new float[] {0, 0, 3, 0, 3, 3, 1, -1, 1, 1, 2, 1};
        }

        public static int[] getGlIndices$default(
                final Mesh mesh, final Object progress, final boolean force, final int defaults, final Object unused) {
            return mesh.expandsCoverage && mesh.edges.size() > 2 ? new int[] {0, 1, 2, 3, 4, 5} : new int[] {0, 1, 2};
        }

        public List<Edge> getEdges() {
            getEdgesCalls++;
            return edges;
        }

        public List<MovablePoint> getAllPointRef() {
            final List<MovablePoint> pts = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                pts.add(new MovablePoint(i, i, i * 2.0f));
            }
            return pts;
        }

        public Handler getHandler() {
            return new Handler(edges);
        }

        public void removeEdge(final int first, final int second) {
            edges.removeIf(edge -> (edge.index1() == first && edge.index2() == second)
                    || (edge.index1() == second && edge.index2() == first));
        }

        public void clearAutoTriangulation() {
            edges.removeIf(edge -> edge.type() == EdgeType.AUTO_TRIANGULATION);
        }

        public int addPoint(final float x, final float y, final PointType type, final long uid) {
            return pointCount++;
        }

        public Integer addEdge(
                final int first,
                final int second,
                final EdgeType type,
                final boolean allowDuplicate,
                final boolean checkCross) {
            if (checkCross && first == FIRST_ADDED_POINT) return null;
            edges.add(new Edge(first, second, type));
            return edges.size() - 1;
        }
    }

    static final class CopyEdgesMesh {
        final List<Edge> edges = new ArrayList<>(List.of(new Edge(0, 1, EdgeType.NORMAL)));
        int getEdgesCalls;

        public List<Edge> getEdges() {
            getEdgesCalls++;
            return new ArrayList<>(edges);
        }

        public Integer addEdge(
                final int first,
                final int second,
                final EdgeType type,
                final boolean allowDuplicate,
                final boolean checkCross) {
            edges.add(new Edge(first, second, type));
            return edges.size() - 1;
        }
    }

    static final class Vec2 {
        final float x;
        final float y;

        public Vec2(final float x, final float y) {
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

    static final class MovablePoint {
        final int id;
        Vec2 pos;

        MovablePoint(final float x, final float y) {
            this(0, x, y);
        }

        MovablePoint(final int id, final float x, final float y) {
            this.id = id;
            this.pos = new Vec2(x, y);
        }

        public int b() {
            return id;
        }

        public Vec2 getPos() {
            return pos;
        }

        public void moveToOnLocal(final Vec2 target, final float weight) {
            this.pos = target;
        }
    }

    static final class Handler {
        final List<Edge> edges;

        Handler(final List<Edge> edges) {
            this.edges = edges;
        }

        public Object a(final List<?> toRemove) {
            edges.removeAll(toRemove);
            return "undo:" + toRemove.size();
        }
    }

    static final class UndoGroup {
        final List<Object> edits = new ArrayList<>();

        public void plusAssign(final Object edit) {
            edits.add(edit);
        }
    }
}
