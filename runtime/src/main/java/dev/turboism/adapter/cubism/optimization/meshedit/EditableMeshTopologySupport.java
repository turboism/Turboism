package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostClassCache;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.List;

/**
 * Package-private zero-allocation scratch buffers, triangle keys, and MethodHandle caches for
 * {@link EditableMeshTopologyOptimizer}.
 */
final class EditableMeshTopologySupport {

    private static final int PACK_SHIFT = 32;
    private static final int INITIAL_EDGE_BUF = 32;
    private static final int INITIAL_ADD_EDGE_SCOPE_CAP = 4;
    private static final String EDGE_TYPE_AUTO = "AUTO_TRIANGULATION";
    private static final String EDGE_TYPE_USER = "USER_TRIANGULATION";

    private EditableMeshTopologySupport() {}

    static final class CrossQueryScratch {

        int[] seenStamp = new int[INITIAL_EDGE_BUF];
        int[] candidates = new int[INITIAL_EDGE_BUF];
        int stamp = 1;
        int lastCount;

        void reset(final int nonAutoCount) {
            if (seenStamp.length < nonAutoCount) {
                seenStamp = new int[nonAutoCount];
            }
            stamp++;
            if (stamp == Integer.MAX_VALUE) {
                Arrays.fill(seenStamp, 0);
                stamp = 1;
            }
            lastCount = 0;
        }

        void addUnique(final int idx) {
            if (seenStamp[idx] == stamp) {
                return;
            }
            seenStamp[idx] = stamp;
            if (lastCount == candidates.length) {
                candidates = Arrays.copyOf(candidates, candidates.length << 1);
            }
            candidates[lastCount++] = idx;
        }
    }

    static final class AddEdgeScope {

        private Object[] meshes = new Object[INITIAL_ADD_EDGE_SCOPE_CAP];
        private int[] versionBumps = new int[INITIAL_ADD_EDGE_SCOPE_CAP];
        private int depth;

        void enter(final Object mesh) {
            if (depth == meshes.length) {
                final int nextCap = meshes.length << 1;
                meshes = Arrays.copyOf(meshes, nextCap);
                versionBumps = Arrays.copyOf(versionBumps, nextCap);
            }
            meshes[depth] = mesh;
            versionBumps[depth] = 0;
            depth++;
        }

        void exit(final Object mesh) {
            if (depth <= 0) {
                return;
            }
            if (meshes[depth - 1] == mesh) {
                depth--;
                meshes[depth] = null;
                versionBumps[depth] = 0;
                return;
            }
            for (int i = depth - 2; i >= 0; i--) {
                if (meshes[i] == mesh) {
                    final int moveCount = depth - 1 - i;
                    System.arraycopy(meshes, i + 1, meshes, i, moveCount);
                    System.arraycopy(versionBumps, i + 1, versionBumps, i, moveCount);
                    depth--;
                    meshes[depth] = null;
                    versionBumps[depth] = 0;
                    return;
                }
            }
        }

        boolean recordEdgeUpdatedIfActive(final Object mesh) {
            for (int i = depth - 1; i >= 0; i--) {
                if (meshes[i] == mesh) {
                    versionBumps[i]++;
                    return true;
                }
            }
            return false;
        }

        int allowedEdgeVersionDelta(final Object mesh) {
            for (int i = depth - 1; i >= 0; i--) {
                if (meshes[i] == mesh) {
                    return versionBumps[i];
                }
            }
            return 0;
        }
    }

    static final class CoordTriangleKey {

        private final long a;
        private final long b;
        private final long c;
        private final int hash;

        private CoordTriangleKey(final long a, final long b, final long c) {
            this.a = a;
            this.b = b;
            this.c = c;
            final long mixed = MeshArrayFingerprint.mix(a) ^ (MeshArrayFingerprint.mix(b) * 31L) ^ (c * 997L);
            this.hash = (int) (mixed ^ (mixed >>> PACK_SHIFT));
        }

        static CoordTriangleKey of(final long u, final long v, final long w) {
            long k0 = u;
            long k1 = v;
            long k2 = w;
            if (k0 > k1) {
                final long t = k0;
                k0 = k1;
                k1 = t;
            }
            if (k1 > k2) {
                final long t = k1;
                k1 = k2;
                k2 = t;
            }
            if (k0 > k1) {
                final long t = k0;
                k0 = k1;
                k1 = t;
            }
            return new CoordTriangleKey(k0, k1, k2);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof CoordTriangleKey other)) {
                return false;
            }
            return a == other.a && b == other.b && c == other.c;
        }
    }

    static final class MeshHandles {

        final MethodHandle getPoints;
        final MethodHandle getEdges;
        final MethodHandle edgeVersion;
        final MethodHandle posVersion;
        final MethodHandle removeEdge;

        private MeshHandles(
                final MethodHandle getPoints,
                final MethodHandle getEdges,
                final MethodHandle edgeVersion,
                final MethodHandle posVersion,
                final MethodHandle removeEdge) {
            this.getPoints = getPoints;
            this.getEdges = getEdges;
            this.edgeVersion = edgeVersion;
            this.posVersion = posVersion;
            this.removeEdge = removeEdge;
        }

        static MeshHandles resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> mEdgeClass =
                        HostClassCache.load(type.getClassLoader(), "com.live2d.graphics3d.editableMesh.MEdge", false);
                return new MeshHandles(
                        lookup.findVirtual(type, "getPoints", MethodType.methodType(List.class))
                                .asType(MethodType.methodType(List.class, Object.class)),
                        lookup.findVirtual(type, "getEdges", MethodType.methodType(List.class))
                                .asType(MethodType.methodType(List.class, Object.class)),
                        lookup.findVirtual(type, "get_edge_edit_version", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "get_postion_edit_version", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "removeEdge", MethodType.methodType(void.class, mEdgeClass))
                                .asType(MethodType.methodType(void.class, Object.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind mesh topology handles for " + type, failure);
            }
        }
    }

    static final class EdgeHandles {

        final MethodHandle index1;
        final MethodHandle index2;
        final MethodHandle type;
        final Object autoEnum;
        final Object userEnum;

        private EdgeHandles(
                final MethodHandle index1,
                final MethodHandle index2,
                final MethodHandle type,
                final Object autoEnum,
                final Object userEnum) {
            this.index1 = index1;
            this.index2 = index2;
            this.type = type;
            this.autoEnum = autoEnum;
            this.userEnum = userEnum;
        }

        // asSubclass(Enum.class) verifies MEdge$EdgeType before Enum.valueOf lookup.
        @SuppressWarnings({"unchecked", "rawtypes"})
        static EdgeHandles resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> edgeTypeClass = HostClassCache.load(
                        type.getClassLoader(), "com.live2d.graphics3d.editableMesh.MEdge$EdgeType", false);
                final Object autoVal = Enum.valueOf((Class<Enum>) edgeTypeClass.asSubclass(Enum.class), EDGE_TYPE_AUTO);
                final Object userVal = Enum.valueOf((Class<Enum>) edgeTypeClass.asSubclass(Enum.class), EDGE_TYPE_USER);
                return new EdgeHandles(
                        lookup.findVirtual(type, "getIndex1", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getIndex2", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getType", MethodType.methodType(edgeTypeClass))
                                .asType(MethodType.methodType(Object.class, Object.class)),
                        autoVal,
                        userVal);
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind edge handles for " + type, failure);
            }
        }
    }

    static final class PointHandles {

        final MethodHandle getX;
        final MethodHandle getY;
        final MethodHandle getIndex;
        final MethodHandle getUid;

        private PointHandles(
                final MethodHandle getX,
                final MethodHandle getY,
                final MethodHandle getIndex,
                final MethodHandle getUid) {
            this.getX = getX;
            this.getY = getY;
            this.getIndex = getIndex;
            this.getUid = getUid;
        }

        static PointHandles resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                return new PointHandles(
                        lookup.findVirtual(type, "getX", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)),
                        lookup.findVirtual(type, "getY", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)),
                        lookup.findVirtual(type, "getIndex", MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)),
                        lookup.findVirtual(type, "getPointUid", MethodType.methodType(long.class))
                                .asType(MethodType.methodType(long.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind point handles for " + type, failure);
            }
        }
    }

    static final class VectorHandles {

        final MethodHandle getX;
        final MethodHandle getY;

        private VectorHandles(final MethodHandle getX, final MethodHandle getY) {
            this.getX = getX;
            this.getY = getY;
        }

        static VectorHandles resolve(final Class<?> type) {
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                return new VectorHandles(
                        lookup.findVirtual(type, "getX", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)),
                        lookup.findVirtual(type, "getY", MethodType.methodType(float.class))
                                .asType(MethodType.methodType(float.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException("Failed to bind vector handles for " + type, failure);
            }
        }
    }

    static final class TriangleHandles {

        final boolean available;
        final MethodHandle triPointCtor;
        final MethodHandle triCtor;

        private TriangleHandles(final boolean available, final MethodHandle triPointCtor, final MethodHandle triCtor) {
            this.available = available;
            this.triPointCtor = triPointCtor;
            this.triCtor = triCtor;
        }

        static TriangleHandles resolve(final ClassLoader loader) {
            if (loader == null) {
                return new TriangleHandles(false, null, null);
            }
            try {
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> gVec2 = HostClassCache.load(loader, "com.live2d.graphics3d.type.GVector2", false);
                final Class<?> triPoint =
                        HostClassCache.load(loader, "com.live2d.graphics3d.editableMesh.triangulation.TriPoint", false);
                final Class<?> triClass = HostClassCache.load(loader, OptimizationMeshHostNames.TRI_CLASS, false);
                return new TriangleHandles(
                        true,
                        lookup.findConstructor(triPoint, MethodType.methodType(void.class, gVec2, int.class))
                                .asType(MethodType.methodType(Object.class, Object.class, int.class)),
                        lookup.findConstructor(
                                        triClass, MethodType.methodType(void.class, triPoint, triPoint, triPoint))
                                .asType(MethodType.methodType(Object.class, Object.class, Object.class, Object.class)));
            } catch (final ReflectiveOperationException | RuntimeException failure) {
                return new TriangleHandles(false, null, null);
            }
        }
    }
}
