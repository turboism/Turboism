package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Session-bound bridge invoking the non-interactive Glue Skinning core through {@link EditorAuthoringWriter}. */
public final class NativeSkinningBridge implements SkinningService {

    private static final String APP = "com.live2d.cubism.CEAppCtrl";
    private static final String MODEL = "com.live2d.cubism.doc.model.CModel";
    private static final String MESH = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String ROTATION_SOURCE =
            "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformerSource";
    private static final String CORE = hostSymbol("nativeSkinningBridge.core");
    private static final String OPTIONS = hostSymbol("nativeSkinningBridge.options");
    private static final String OPTIONS_ALGORITHM_ENUM = hostSymbol("nativeSkinningBridge.optionsAlgorithmEnum");
    private static final String OPTIONS_ALGORITHM_FIELD = hostSymbol("nativeSkinningBridge.optionsAlgorithmField");
    private static final String OPTIONS_POWER_FIELD = hostSymbol("nativeSkinningBridge.optionsPowerField");
    private static final String GROUP = "com.live2d.undo.GroupUndo";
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
    private static final String OPERATION_ID = "cubism.skinning.apply";
    private static final String REFUSAL_LABEL = "Skinning.apply";
    private static final String LABEL = "Turboism Skinning";
    private static final String UNAVAILABLE = "Native Skinning is unavailable";
    private static final String WRONG_THREAD = "Skinning requires the Editor UI thread";
    private static final String INVALID_CHAIN =
            "Use a unique parent-first connected rotation chain with at least two members";
    private static final String MISSING_TARGET = "The target identity is absent or ambiguous";
    private static final String INVALID_MESH = "Skinning requires an unlocked mesh with existing vertices";
    private static final String BUSY = "An Editor edit already owns the Undo group";
    private static final String HOST_FAILURE = "Native Skinning invocation failed";
    private static final int MIN_CHAIN_SIZE = 2;

    private static final Set<EditorRefreshRequirement> SKINNING_REFRESH = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.PART_PALETTE,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    private final ClassLoader hostLoader;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;

    /**
     * Creates a session-bound Glue Skinning bridge backed by the verified host classloader and
     * the session's authoring writer and transaction coordinator.
     *
     * @param hostLoader verified host classloader
     * @param authoringWriter session authoring writer
     * @param authoringCoordinator session authoring transaction coordinator
     */
    public NativeSkinningBridge(
            final ClassLoader hostLoader,
            final EditorAuthoringWriter authoringWriter,
            final EditorAuthoringTransactionCoordinator authoringCoordinator) {
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.authoringCoordinator = Objects.requireNonNull(authoringCoordinator, "authoringCoordinator");
    }

    /** Reports connected chains and existing Glues without changing selection or geometry. */
    @Override
    public SkinningService.Inspection inspect() {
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

    /** Applies Glue Skinning with host default options through the session authoring writer. */
    @Override
    public List<String> apply(final String artMeshId, final List<String> rotationIds) {
        requireUi();
        validateChainInputs(artMeshId, rotationIds);
        return applyValidated(artMeshId, rotationIds, SkinningService.SkinningOptions.defaults());
    }

    /** Applies Glue Skinning with verified native options through the session authoring writer. */
    @Override
    public List<String> apply(final SkinningService.ApplyRequest request) {
        requireUi();
        Objects.requireNonNull(request, "request");
        validateChainInputs(request.artMeshId(), request.rotationDeformerIds());
        return applyValidated(request.artMeshId(), request.rotationDeformerIds(), request.options());
    }

    private List<String> applyValidated(
            final String artMeshId,
            final List<String> rotationIds,
            final SkinningService.SkinningOptions skinningOptions) {
        try {
            final Context context = context();
            if (!authoringCoordinator.ambientScopeActive() && Boolean.TRUE.equals(call(context.mode(), IS_EDITING))) {
                throw new IllegalStateException(BUSY);
            }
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
            final Object options = buildNativeOptions(context.loader(), skinningOptions);
            final Object core = type(context.loader(), CORE).getField(SINGLETON).get(null);
            final Method prepare = core.getClass().getMethod(SINGLETON, type(context.loader(), MODEL), List.class);
            final Object prepared = invoke(prepare, core, context.model(), chain);
            final Method applyMethod = NonInteractiveSkinningCore.resolve(core.getClass());
            applyMethod.setAccessible(true);
            final Set<String> before = new HashSet<>(ids(list(context.source(), ALL_GLUES)));
            final AtomicReference<Object> editRef = new AtomicReference<>();
            final AtomicReference<List<String>> createdRef = new AtomicReference<>(List.of());

            authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, LABEL)
                    .subject("art-mesh:" + artMeshId)
                    .refusalLabel(REFUSAL_LABEL)
                    .admit((edit, transactionLabel) -> {
                        if (edit == null) {
                            throw new IllegalStateException("Editor authoring edit group is unavailable.");
                        }
                        editRef.set(edit);
                    })
                    .mutate(() -> {
                        try {
                            invoke(applyMethod, null, core, context.model(), mesh, prepared, options, editRef.get());
                            final List<String> created = ids(list(context.source(), ALL_GLUES)).stream()
                                    .filter(value -> !before.contains(value))
                                    .toList();
                            createdRef.set(created);
                        } catch (ReflectiveOperationException | LinkageError failure) {
                            throw new IllegalStateException(HOST_FAILURE, failure);
                        }
                    })
                    .verifyApplied(() -> !createdRef.get().isEmpty())
                    .restored(() -> gluesRestored(context.source(), createdRef.get())
                            && authoringCoordinator.ambientGroupUndoApplied())
                    .refresh(SKINNING_REFRESH)
                    .build());

            return createdRef.get();
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
    }

    /**
     * Instantiates and populates Cubism's native {@code GlueSkinningSetting} using verified
     * {@code host-symbols.json} field and enum mappings. Fails closed with
     * {@link UnsupportedOperationException} if any native signature or enum constant changes.
     */
    static Object buildNativeOptions(final ClassLoader loader, final SkinningService.SkinningOptions skinningOptions) {
        final SkinningService.SkinningOptions checked =
                skinningOptions == null ? SkinningService.SkinningOptions.defaults() : skinningOptions;
        try {
            final Class<?> optionsType = type(loader, OPTIONS);
            final Class<?> algorithmEnumType = type(loader, OPTIONS_ALGORITHM_ENUM);
            if (!algorithmEnumType.isEnum()) {
                throw new UnsupportedOperationException(
                        "Native Skinning algorithm type is not an enum: " + algorithmEnumType.getName());
            }
            final Object nativeOptions = optionsType.getConstructor().newInstance();
            final Field algorithmField = optionsType.getDeclaredField(OPTIONS_ALGORITHM_FIELD);
            if (algorithmField.getType() != algorithmEnumType) {
                throw new UnsupportedOperationException("Native Skinning algorithm field type mismatch: "
                        + algorithmField.getType().getName());
            }
            final Field powerField = optionsType.getDeclaredField(OPTIONS_POWER_FIELD);
            if (powerField.getType() != float.class) {
                throw new UnsupportedOperationException("Native Skinning power field type mismatch: "
                        + powerField.getType().getName());
            }
            final String algorithmName = checked.weightAlgorithm().name();
            Object algorithmConstant = null;
            final Object[] enumConstants = algorithmEnumType.getEnumConstants();
            if (enumConstants != null) {
                for (final Object candidate : enumConstants) {
                    if (candidate instanceof Enum<?> enumValue && algorithmName.equals(enumValue.name())) {
                        algorithmConstant = candidate;
                        break;
                    }
                }
            }
            if (algorithmConstant == null) {
                throw new UnsupportedOperationException(
                        "Native Skinning algorithm enum missing constant " + algorithmName);
            }
            algorithmField.setAccessible(true);
            algorithmField.set(nativeOptions, algorithmConstant);
            powerField.setAccessible(true);
            powerField.setFloat(nativeOptions, checked.power());
            return nativeOptions;
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException("Native Skinning options signature mismatch", failure);
        }
    }

    private static boolean gluesRestored(final Object source, final List<String> createdGlues) {
        if (createdGlues == null || createdGlues.isEmpty()) {
            return true;
        }
        try {
            final Set<String> current = new HashSet<>(ids(list(source, ALL_GLUES)));
            for (String glueId : createdGlues) {
                if (current.contains(glueId)) {
                    return false;
                }
            }
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }

    private static void validateChainInputs(final String artMeshId, final List<String> rotationIds) {
        if (artMeshId == null
                || artMeshId.isBlank()
                || rotationIds == null
                || rotationIds.size() < MIN_CHAIN_SIZE
                || rotationIds.stream().anyMatch(v -> v == null || v.isBlank())
                || new HashSet<>(rotationIds).size() != rotationIds.size()) {
            throw new IllegalArgumentException(INVALID_CHAIN);
        }
    }

    private Context context() throws ReflectiveOperationException {
        final ClassLoader loader = this.hostLoader;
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
