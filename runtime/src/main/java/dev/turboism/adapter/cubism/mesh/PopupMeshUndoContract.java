package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Popup mesh undo selectors recovered from reviewed Cubism host artifacts. */
final class PopupMeshUndoContract {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_COPY_CONTEXT = hostSymbol("copyContext");

    private static final String HOST_ENTRIES_ACCESSOR_METHOD = hostSymbol("entriesAccessorMethod");
    private static final String HOST_ENTRY_MESH_ACCESSOR_METHOD = hostSymbol("entryMeshAccessorMethod");
    private static final String HOST_ENTRY_TYPE = hostSymbol("entryType");
    private static final String HOST_EVENT_TYPE_CLASS = hostSymbol("eventTypeClass");
    private static final String HOST_LISTENER_TYPE = hostSymbol("listenerType");
    private static final String HOST_MODE_ACCESSOR_METHOD = hostSymbol("modeAccessorMethod");
    private static final String PACK = hostSymbol("popupMeshUndoContract.pack");
    private static final String MODELING_PACK = hostSymbol("modelingPack");
    private static final String MODELING_MAIN_PACK = hostSymbol("modelingMainPack");

    private static final class Access {
        final Method viewContext;
        final Method event;
        final Method position;
        final Method mode;
        final Method entries;
        final Method entryMesh;

        Access(final Class<?> type) throws ReflectiveOperationException {
            Method vc = null;
            Method ev = null;
            Method pt = null;
            for (Method method : type.getMethods()) {
                if (method.getParameterCount() != 0) continue;
                final String ret = method.getReturnType().getName();
                if ("com.live2d.cubism.view.context.CEViewContext".equals(ret)) {
                    vc = method;
                } else if (HOST_EVENT_TYPE_CLASS.equals(ret)) {
                    ev = method;
                } else if ("com.live2d.type.CPoint".equals(ret)) {
                    pt = method;
                }
            }
            if (vc == null || ev == null || pt == null) {
                throw new NoSuchMethodException("action pack accessors");
            }
            this.viewContext = vc;
            this.event = ev;
            this.position = pt;
            this.mode = HostHandleBinder.publicMethod(type, HOST_MODE_ACCESSOR_METHOD);
            this.entries = HostHandleBinder.publicMethod(type, HOST_ENTRIES_ACCESSOR_METHOD);
            final Class<?> entryType = type.getClassLoader().loadClass(HOST_ENTRY_TYPE);
            this.entryMesh = HostHandleBinder.publicMethod(entryType, HOST_ENTRY_MESH_ACCESSOR_METHOD);
        }
    }

    private static final ReflectCaches.PerClassCache<Access> ACCESS = ReflectCaches.perClass(type -> {
        if (!PACK.equals(type.getName())
                && !MODELING_PACK.equals(type.getName())
                && !MODELING_MAIN_PACK.equals(type.getName())) return null;
        try {
            final var source = type.getProtectionDomain().getCodeSource();
            if (source == null) return null;
            final var digest =
                    HostArtifactDigestCache.cached(Path.of(source.getLocation().toURI()));
            if (ReviewedHostArtifacts.cubismVersionOf(digest).isEmpty()) return null;
            return new Access(type);
        } catch (Exception failure) {
            return null;
        }
    });

    private PopupMeshUndoContract() {}

    static boolean admitted(final Object pack) {
        return pack != null && PACK.equals(pack.getClass().getName()) && ACCESS.get(pack.getClass()) != null;
    }

    /** Rebuilds the envelope after a mode change without dispatching the cached input event. */
    static Object refresh(final Object viewContext, final Object cached) throws ReflectiveOperationException {
        if (cached == null) return null;
        final Access access = ACCESS.get(cached.getClass());
        if (access == null) return cached;
        if (HostHandleBinder.invokeMethod(access.viewContext, cached) != viewContext) return cached;
        final ClassLoader loader = cached.getClass().getClassLoader();
        final Object event = HostHandleBinder.invokeMethod(access.event, cached);
        final Object position = HostHandleBinder.invokeMethod(access.position, cached);
        if (event == null) return cached;
        return HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        viewContext.getClass(),
                        hostSymbol("viewContext.createActionPack"),
                        loader.loadClass(HOST_EVENT_TYPE_CLASS),
                        loader.loadClass("com.live2d.type.CPoint")),
                viewContext,
                event,
                position);
    }

    static boolean owns(final Object pack, final Object mode) throws ReflectiveOperationException {
        if (!admitted(pack)) return false;
        final Access access = ACCESS.get(pack.getClass());
        return access != null && HostHandleBinder.invokeMethod(access.mode, pack) == mode;
    }

    static void snapshot(final Object pack, final String label, final Object group)
            throws ReflectiveOperationException {
        if (!admitted(pack)) throw new IllegalStateException("popup mesh undo host is not admitted");
        final Access access = ACCESS.get(pack.getClass());
        if (access == null) throw new IllegalStateException("popup mesh undo access is unavailable");
        final ClassLoader loader = pack.getClass().getClassLoader();
        final Object entries = HostHandleBinder.invokeMethod(access.entries, pack);
        if (!(entries instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalStateException("popup mesh undo has no live meshes");
        }
        final List<Object> meshes = new ArrayList<>();
        for (Object entry : list) meshes.add(HostHandleBinder.invokeMethod(access.entryMesh, entry));
        snapshotMeshes(loader, label, group, meshes);
    }

    static void snapshotMeshes(
            final ClassLoader loader, final String label, final Object group, final List<Object> meshes)
            throws ReflectiveOperationException {
        if (meshes.isEmpty()) throw new IllegalStateException("popup mesh undo has no live meshes");
        final Class<?> copyable = loader.loadClass("com.live2d.core.ICopyable");
        final Class<?> copyContext = loader.loadClass(HOST_COPY_CONTEXT);
        final Class<?> marker = loader.loadClass("kotlin.jvm.internal.DefaultConstructorMarker");
        final Class<?> meshType = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
        final Class<?> function = loader.loadClass("kotlin.jvm.functions.Function1");
        final Class<?> undoType = loader.loadClass("com.live2d.undo.SimpleUndo");
        final Class<?> undoBase = loader.loadClass("com.live2d.undo.ACUndoable");
        final Class<?> listenerType = loader.loadClass(HOST_LISTENER_TYPE);
        final var constructor =
                HostHandleBinder.publicConstructor(undoType, String.class, copyable, copyContext, int.class, marker);
        final var listener = HostHandleBinder.declaredConstructorMember(listenerType, meshType);
        HostHandleBinder.open(listener);
        final var addListener = HostHandleBinder.publicMethod(undoType, "addUndoRedoListener", function);
        final var addEdit = HostHandleBinder.publicMethod(
                group.getClass(), hostSymbol("undoManager.addEdit"), undoBase, boolean.class);
        // Construct all snapshots before registering any edit or mutating geometry.
        final List<Object> snapshots = new ArrayList<>();
        for (Object mesh : meshes) {
            final Object undo = HostHandleBinder.newInstance(constructor, label, mesh, null, 4, null);
            HostHandleBinder.invokeMethod(addListener, undo, HostHandleBinder.newInstance(listener, mesh));
            snapshots.add(undo);
        }
        for (Object undo : snapshots) {
            if (!Boolean.TRUE.equals(HostHandleBinder.invokeMethod(addEdit, group, undo, false))) {
                throw new IllegalStateException("popup mesh undo snapshot was refused");
            }
        }
    }
}
