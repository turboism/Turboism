package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import javax.swing.SwingUtilities;

/** Invokes the non-interactive Glue Skinning core with native Undo ownership. */
public final class NativeSkinningBridge {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String APP = "com.live2d.cubism.CEAppCtrl";

    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String MESH = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String ROTATION_SOURCE =
            "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource";
    private static final String CORE = hostSymbol("nativeSkinningBridge.core");
    private static final String OPTIONS = hostSymbol("nativeSkinningBridge.options");
    private static final String GROUP = "com.live2d.undo.GroupUndo";
    private static final String FUNCTION = "kotlin.jvm.functions.Function1";
    private static final String MAIN_MODE = "com.live2d.cubism.doc.modeling.CModelingEditMode_Main";
    private static final String COMPANION = "Companion";
    private static final String SINGLETON = hostSymbol("nativeSkinningBridge.singleton");
    private static final String INSTANCE = hostSymbol("nativeSkinningBridge.instance");
    private static final String CURRENT_VIEW = "getCurrentViewContext";
    private static final String CURRENT_MODE = "getCurrentEditMode";
    private static final String GET_MODEL = "getModel";
    private static final String GET_SOURCE = "getSource";
    private static final String ALL_MESHES = "getAllArtMeshes";
    private static final String ALL_DEFORMERS = "getAllDeformers";
    private static final String ALL_GLUES = "getAllGlues";
    private static final String GET_ID = "getId";
    private static final String ID_STRING = "getIdString";
    private static final String GET_GUID = "getGuid";
    private static final String GET_PARENT = "getTargetDeformerSource";
    private static final String GET_MESH = "getArtMesh";
    private static final String IS_EDITING = "isEditing";
    private static final String IS_LOCKED = "isLockedInHierarchy";
    private static final String POINTS = "getAllPointRefEx";
    private static final String BEGIN = "beginEdit";
    private static final String END = "endEdit";
    private static final String UNDO = "undo";
    private static final String REFRESH = "updateModelInstances";
    private static final String COMPLETE_PACK = "getCompletePack";
    private static final String PART_PALETTE = "updatePartPalette";
    private static final String DEFORMER_PALETTE = "updateDeformerPalette";
    private static final String REPAINT = "repaintCanvas";
    private static final String LABEL = "Turboism Skinning";
    private static final String UNAVAILABLE = "Native Skinning is unavailable";
    private static final String WRONG_THREAD = "Skinning requires the Editor UI thread";
    private static final String INVALID_CHAIN =
            "Use a unique parent-first connected rotation chain with at least two members";
    private static final String MISSING_TARGET = "The target identity is absent or ambiguous";
    private static final String INVALID_MESH = "Skinning requires an unlocked mesh with existing vertices";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String READBACK_FAILED = "Native Skinning did not create Glue objects";
    private static final String HOST_FAILURE = "Native Skinning invocation failed";
    private static final int MIN_CHAIN_SIZE = 2;
    private static volatile WeakReference<ClassLoader> hostLoader = new WeakReference<>(null);

    private NativeSkinningBridge() {}

    /** Uses the verified session loader because plugin loaders cannot resolve host classes. */
    public static void connect(final ClassLoader loader) {
        hostLoader = new WeakReference<>(Objects.requireNonNull(loader));
    }

    /** Reports connected chains and existing Glues without changing selection or geometry. */
    public static SkinningService.Inspection inspect() {
        requireUi();
        try {
            final Context context = context();
            final List<?> rotations = list(context.source(), ALL_DEFORMERS).stream()
                    .filter(context.rotationType()::isInstance)
                    .toList();
            final ArrayList<List<String>> chains = new ArrayList<>();
            for (Object rotation : rotations) {
                final ArrayList<String> chain = new ArrayList<>();
                final HashSet<Object> visited = new HashSet<>();
                Object cursor = rotation;
                while (cursor != null && context.rotationType().isInstance(cursor) && visited.add(cursor)) {
                    chain.add(0, id(cursor));
                    cursor = call(cursor, GET_PARENT);
                }
                if (chain.size() >= MIN_CHAIN_SIZE) chains.add(List.copyOf(chain));
            }
            return new SkinningService.Inspection(
                    true, ids(list(context.source(), ALL_MESHES)), chains, ids(list(context.source(), ALL_GLUES)));
        } catch (ReflectiveOperationException | LinkageError | UnsupportedOperationException failure) {
            return SkinningService.unavailable().inspect();
        }
    }

    /** Keeps one native group available for rollback until the core operation finishes. */
    public static List<String> apply(final String artMeshId, final List<String> rotationIds) {
        requireUi();
        if (artMeshId == null
                || artMeshId.isBlank()
                || rotationIds == null
                || rotationIds.size() < MIN_CHAIN_SIZE
                || rotationIds.stream().anyMatch(v -> v == null || v.isBlank())
                || new HashSet<>(rotationIds).size() != rotationIds.size()) {
            throw new IllegalArgumentException(INVALID_CHAIN);
        }
        try {
            final Context context = context();
            if (Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) throw new IllegalStateException(BUSY);
            final Object meshSource = find(list(context.source(), ALL_MESHES), artMeshId);
            final Object guid = call(meshSource, GET_GUID);
            final Object mesh =
                    invoke(context.model().getClass().getMethod(GET_MESH, guid.getClass()), context.model(), guid);
            if (Boolean.TRUE.equals(call(meshSource, IS_LOCKED))
                    || list(mesh, POINTS).isEmpty()) {
                throw new IllegalArgumentException(INVALID_MESH);
            }
            final List<?> deformers = list(context.source(), ALL_DEFORMERS);
            final ArrayList<Object> chain = new ArrayList<>();
            Object previous = null;
            for (String rotationId : rotationIds) {
                final Object rotation = find(deformers, rotationId);
                if (!context.rotationType().isInstance(rotation)
                        || Boolean.TRUE.equals(call(rotation, IS_LOCKED))
                        || (previous != null && call(rotation, GET_PARENT) != previous)) {
                    throw new IllegalArgumentException(INVALID_CHAIN);
                }
                chain.add(rotation);
                previous = rotation;
            }
            final Object options =
                    type(context.loader(), OPTIONS).getConstructor().newInstance();
            final Object core = type(context.loader(), CORE).getField(SINGLETON).get(null);
            final Method prepare = core.getClass().getMethod(SINGLETON, type(context.loader(), MODEL), List.class);
            final Object prepared = invoke(prepare, core, context.model(), chain);
            final Method apply = NonInteractiveSkinningCore.resolve(core.getClass());
            apply.setAccessible(true);
            final Method end =
                    context.mode().getClass().getMethod(END, boolean.class, type(context.loader(), FUNCTION));
            final List<String> before = ids(list(context.source(), ALL_GLUES));
            final Object undo = invoke(context.mode().getClass().getMethod(BEGIN, String.class), context.mode(), LABEL);
            boolean closed = false;
            try {
                invoke(apply, null, core, context.model(), mesh, prepared, options, undo);
                final List<String> created = ids(list(context.source(), ALL_GLUES)).stream()
                        .filter(value -> !before.contains(value))
                        .toList();
                if (created.isEmpty()) throw new IllegalStateException(READBACK_FAILED);
                invoke(end, context.mode(), false, null);
                closed = true;
                refresh(context);
                return created;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                if (!closed) {
                    try {
                        call(undo, UNDO);
                        invoke(end, context.mode(), true, null);
                        refresh(context);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError recovery) {
                        failure.addSuppressed(recovery);
                    }
                }
                throw new IllegalStateException(HOST_FAILURE, failure);
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    private static Context context() throws ReflectiveOperationException {
        final ClassLoader loader = hostLoader.get();
        if (loader == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Class<?> appType = type(loader, APP);
        final Object companion = appType.getField(COMPANION).get(null);
        final Object app = call(companion, INSTANCE);
        if (app == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object mode = call(app, CURRENT_MODE);
        if (!type(loader, MAIN_MODE).isInstance(mode)) throw new UnsupportedOperationException(UNAVAILABLE);
        final Object model = call(call(app, CURRENT_VIEW), GET_MODEL);
        final Class<?> core = type(loader, CORE);
        core.getMethod(
                SINGLETON,
                type(loader, MODEL),
                type(loader, MESH),
                List.class,
                type(loader, OPTIONS),
                type(loader, GROUP));
        NonInteractiveSkinningCore.resolve(core);
        return new Context(loader, app, mode, model, call(model, GET_SOURCE), type(loader, ROTATION_SOURCE));
    }

    private static void refresh(final Context context) throws ReflectiveOperationException {
        call(context.source(), REFRESH);
        final Object pack = call(context.app(), COMPLETE_PACK);
        invoke(pack.getClass().getMethod(PART_PALETTE, boolean.class), pack, false);
        invoke(pack.getClass().getMethod(DEFORMER_PALETTE, boolean.class), pack, false);
        invoke(pack.getClass().getMethod(REPAINT, boolean.class), pack, false);
    }

    private static Class<?> type(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    private static Object call(final Object receiver, final String name) throws ReflectiveOperationException {
        if (receiver == null) throw new UnsupportedOperationException(UNAVAILABLE);
        final Method method = ReflectAccess.findMethod(receiver.getClass(), name);
        if (method == null) throw new NoSuchMethodException(name);
        return invoke(method, receiver);
    }

    private static Object invoke(final Method method, final Object receiver, final Object... arguments)
            throws ReflectiveOperationException {
        try {
            return method.invoke(receiver, arguments);
        } catch (InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }

    private static List<?> list(final Object receiver, final String name) throws ReflectiveOperationException {
        return (List<?>) call(receiver, name);
    }

    private static String id(final Object value) throws ReflectiveOperationException {
        return (String) call(call(value, GET_ID), ID_STRING);
    }

    private static List<String> ids(final List<?> values) throws ReflectiveOperationException {
        final ArrayList<String> result = new ArrayList<>();
        for (Object value : values) result.add(id(value));
        return List.copyOf(result);
    }

    private static Object find(final List<?> values, final String identity) throws ReflectiveOperationException {
        Object found = null;
        for (Object value : values) {
            if (identity.equals(id(value))) {
                if (found != null) throw new IllegalArgumentException(MISSING_TARGET);
                found = value;
            }
        }
        if (found == null) throw new IllegalArgumentException(MISSING_TARGET);
        return found;
    }

    private static void requireUi() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException(WRONG_THREAD);
    }

    private record Context(
            ClassLoader loader, Object app, Object mode, Object model, Object source, Class<?> rotationType) {}
}
