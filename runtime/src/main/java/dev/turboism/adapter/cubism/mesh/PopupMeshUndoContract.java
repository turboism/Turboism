package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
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
            this.mode = ReflectAccess.publicMethod(type, HOST_MODE_ACCESSOR_METHOD);
            this.entries = ReflectAccess.publicMethod(type, HOST_ENTRIES_ACCESSOR_METHOD);
            final Class<?> entryType = type.getClassLoader().loadClass(HOST_ENTRY_TYPE);
            this.entryMesh = ReflectAccess.publicMethod(entryType, HOST_ENTRY_MESH_ACCESSOR_METHOD);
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
                    HostArtifactDigest.cached(Path.of(source.getLocation().toURI()));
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
        if (access.viewContext.invoke(cached) != viewContext) return cached;
        final ClassLoader loader = cached.getClass().getClassLoader();
        final Object event = access.event.invoke(cached);
        final Object position = access.position.invoke(cached);
        if (event == null) return cached;
        return ReflectAccess.publicMethod(
                        viewContext.getClass(),
                        "createActionPack",
                        loader.loadClass(HOST_EVENT_TYPE_CLASS),
                        loader.loadClass("com.live2d.type.CPoint"))
                .invoke(viewContext, event, position);
    }

    static boolean owns(final Object pack, final Object mode) throws ReflectiveOperationException {
        if (!admitted(pack)) return false;
        final Access access = ACCESS.get(pack.getClass());
        return access != null && access.mode.invoke(pack) == mode;
    }

    static void snapshot(final Object pack, final String label, final Object group)
            throws ReflectiveOperationException {
        if (!admitted(pack)) throw new IllegalStateException("popup mesh undo host is not admitted");
        final Access access = ACCESS.get(pack.getClass());
        if (access == null) throw new IllegalStateException("popup mesh undo access is unavailable");
        final ClassLoader loader = pack.getClass().getClassLoader();
        final Object entries = access.entries.invoke(pack);
        if (!(entries instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalStateException("popup mesh undo has no live meshes");
        }
        final List<Object> meshes = new ArrayList<>();
        for (Object entry : list) meshes.add(access.entryMesh.invoke(entry));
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
                ReflectAccess.publicConstructor(undoType, String.class, copyable, copyContext, int.class, marker);
        final var listener = ReflectAccess.declaredConstructor(listenerType, meshType);
        ReflectAccess.open(listener);
        final var addListener = ReflectAccess.publicMethod(undoType, "addUndoRedoListener", function);
        final var addEdit = ReflectAccess.publicMethod(group.getClass(), "addEdit", undoBase, boolean.class);
        // Construct all snapshots before registering any edit or mutating geometry.
        final List<Object> snapshots = new ArrayList<>();
        for (Object mesh : meshes) {
            final Object undo = constructor.newInstance(label, mesh, null, 4, null);
            addListener.invoke(undo, listener.newInstance(mesh));
            snapshots.add(undo);
        }
        for (Object undo : snapshots) {
            if (!Boolean.TRUE.equals(addEdit.invoke(group, undo, false))) {
                throw new IllegalStateException("popup mesh undo snapshot was refused");
            }
        }
    }
}
