package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

/**
 * Method-local native edge lookup. Only an extended shared admission may enter.
 * The admitted plan must prove the native callback/mutation closure separately;
 * list size and identity checks here are defensive checks, not a mutation lease.
 * No production plan currently admits this helper.
 */
public final class NativeMeshEdgeLookup {
    private static final String MESH = "com.live2d.graphics3d.editableMesh.GEditableMesh2";
    private static final String TABLE = "triangulation-optimization";
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    private static final ReflectCaches.PerClassCache<Access> ACCESS = ReflectCaches.perClass(type -> {
        try {
            ClassLoader loader = type.getClassLoader();
            HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            Class<?> list = binder.loadClass("arrayList"), edge = binder.loadClass("meshEdge");
            if (!MESH.equals(type.getName()) || list.getClassLoader() != loader || edge.getClassLoader() != loader)
                throw new IllegalArgumentException("native loader identity");
            HostHandles.HostField edges = binder.field(type, "editableMesh.edges"),
                    indices = binder.field(type, "editableMesh.cachedIndices");
            MethodType intGetter = MethodType.methodType(int.class, Object.class);
            MethodHandle first = binder.virtual(edge, "meshEdge.getIndex1", intGetter),
                    second = binder.virtual(edge, "meshEdge.getIndex2", intGetter);
            return new Access(list, edge, edges, indices, first, second);
        } catch (HostHandles.HostMemberRefused | RuntimeException failure) {
            throw new IllegalArgumentException("native access unavailable", failure);
        }
    });

    private NativeMeshEdgeLookup() {}

    private record Access(
            Class<?> list,
            Class<?> edge,
            HostHandles.HostField edges,
            HostHandles.HostField indices,
            MethodHandle first,
            MethodHandle second) {}

    private static final class Scope implements AutoCloseable {
        final Object mesh;
        final List<?> list;
        final Access access;
        final AutoCloseable definition;
        final Scope previous;
        final Thread thread = Thread.currentThread();
        NativeMeshEdgeTable table;
        int size;
        boolean closed;

        Scope(Object mesh, List<?> list, Access access, AutoCloseable definition, NativeMeshEdgeTable table) {
            this.mesh = mesh;
            this.list = list;
            this.access = access;
            this.definition = definition;
            this.table = table;
            previous = CURRENT.get();
            size = list.size();
        }

        boolean register(int slot) throws Throwable {
            Object edge = list.get(slot);
            return edge != null
                    && edge.getClass() == access.edge()
                    && table.putFirst(
                            (int) access.first().invokeExact(edge),
                            (int) access.second().invokeExact(edge),
                            slot);
        }

        void discard() {
            if (table != null) table.close();
            table = null;
        }

        @Override
        public void close() {
            if (closed) return;
            if (thread != Thread.currentThread() || CURRENT.get() != this)
                throw new IllegalStateException("native mesh scope close order/thread");
            closed = true;
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
            try {
                discard();
            } finally {
                LazyTriangulationEdgeBridge.leave(definition);
            }
        }
    }

    /**
     * Null preserves native suffix execution. Unavailable plans do not resolve native fields.
     *
     * @param mesh the mesh
     * @return the enter
     */
    public static AutoCloseable enter(Object mesh) {
        if (mesh == null || !MESH.equals(mesh.getClass().getName())) return null;
        AutoCloseable definition = LazyTriangulationEdgeBridge.enterMesh(mesh.getClass());
        if (definition == null) return null;
        return begin(mesh, definition);
    }

    // Package access is for admitted entry and owned differential controls only.
    // The supplied definition lease is consumed on success AND refusal.
    static AutoCloseable begin(Object mesh, AutoCloseable definition) {
        NativeMeshEdgeTable table = null;
        boolean transferred = false;
        try {
            if (definition == null || mesh == null) return null;
            Access access = ACCESS.get(mesh.getClass());
            Object cached = access.indices().get(mesh), raw = access.edges().get(mesh);
            if (!(cached instanceof int[] indices)
                    || indices.length == 0
                    || indices.length % 3 != 0
                    || raw == null
                    || raw.getClass() != access.list()
                    || !(raw instanceof List<?> list)) return null;
            // Equal endpoints take the native logger path, outside callback-free admission.
            for (int i = 0; i < indices.length; i += 3) {
                if (indices[i] == indices[i + 1] || indices[i + 1] == indices[i + 2] || indices[i + 2] == indices[i])
                    return null;
            }
            int size = list.size();
            if (size > NativeMeshEdgeTable.MAX_ENTRIES) return null;
            int limit = (int) Math.min(NativeMeshEdgeTable.MAX_ENTRIES, (long) size + indices.length);
            table = NativeMeshEdgeTable.reserve(limit, size);
            if (table == null) return null;
            Scope scope = new Scope(mesh, list, access, definition, table);
            for (int i = 0; i < size; i++) {
                if (!scope.register(i)) return null;
            }
            if (list.size() != size) return null;
            CURRENT.set(scope);
            transferred = true;
            return scope;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        } finally {
            if (!transferred) {
                try {
                    if (table != null) table.close();
                } finally {
                    LazyTriangulationEdgeBridge.leave(definition);
                }
            }
        }
    }

    /**
     * UNKNOWN requires the original invokespecial lookup; ABSENT converts to native null.
     *
     * @param mesh the mesh
     * @param first the first
     * @param second the second
     * @param filtered whether filtered is enabled
     * @return the find
     */
    public static int find(Object mesh, int first, int second, boolean filtered) {
        Scope scope = CURRENT.get();
        if (scope == null || scope.table == null || scope.mesh != mesh || filtered) return NativeMeshEdgeTable.UNKNOWN;
        try {
            if (scope.access.edges().get(mesh) != scope.list || scope.list.size() != scope.size) {
                scope.discard();
                return NativeMeshEdgeTable.UNKNOWN;
            }
            return scope.table.find(first, second);
        } catch (Throwable failure) {
            // @containment-exempt: discards scope before rethrowing fatal
            scope.discard();
            FatalErrors.rethrowIfFatal(failure);
            return NativeMeshEdgeTable.UNKNOWN;
        }
    }

    /**
     * Called only after the original successful append. Native typed promotion stays untouched.
     *
     * @param mesh the mesh
     */
    public static void appended(Object mesh) {
        Scope scope = CURRENT.get();
        if (scope == null || scope.table == null || scope.mesh != mesh) return;
        try {
            if (scope.access.edges().get(mesh) != scope.list
                    || scope.list.size() != scope.size + 1
                    || !scope.register(scope.size)) {
                scope.discard();
                return;
            }
            scope.size++;
        } catch (Throwable failure) {
            // @containment-exempt: discards scope before rethrowing fatal
            scope.discard();
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
