package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.PartId;
import java.lang.reflect.Array;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Verifies local Auto Facial Motion ONNX model files without network downloads or native ONNX
 * runtime initialization, and executes headless facial deformer creation and XY/4-corner facial
 * motion generation inside native Editor Undo.
 */
final class NativeAutoFaceBridge {

    static final String DATA_DIR_PROPERTY = "turboism.cubism.dataDir";
    static final String XY_MODEL_RELATIVE_PATH = "data/AI/face_deformer_xy.onnx";
    static final String FOUR_CORNER_MODEL_RELATIVE_PATH = "data/AI/face_deformer_4corner.onnx";

    private static final String DEFORMER_WRITE_LABEL = "Auto-create facial deformers";
    private static final String DEFORMER_OPERATION_ID = "cubism.model.auto-face.create-deformers";
    private static final String DEFORMER_ACTION_NAME = "Turboism: Auto-Create Facial Deformers";
    private static final String DEFORMER_REFUSAL_LABEL = "AutoFace.createDeformers";

    private static final String MOTION_WRITE_LABEL = "Auto-generate facial motion";
    private static final String MOTION_OPERATION_ID = "cubism.model.auto-face.generate-motion";
    private static final String MOTION_ACTION_NAME = "Turboism: Auto-Generate Facial Motion";
    private static final String MOTION_REFUSAL_LABEL = "AutoFace.generateMotion";

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String ALIAS_MODELING_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    private static final String ALIAS_MODELING_LAST_ACTIVE_VIEW =
            "cubism.editor-model.modeling-document.last-active-view";
    private static final String ALIAS_VIEW_COMPLETE_PACK = "cubism.editor-model.view.complete-pack";

    private static final String ALIAS_MODEL_SOURCE_PARTS = "cubism.editor-model.model-source.parts";
    private static final String ALIAS_PART_SOURCE_CLASS = "cubism.editor-model.part-source.class";
    private static final String ALIAS_PART_SOURCE_ID = "cubism.editor-model.part-source.id";
    private static final String ALIAS_ALL_DEFORMERS = "cubism.editor-model.model.all-deformers";
    private static final String ALIAS_DEFORMER_SOURCE = "cubism.editor-model.deformer.source";
    private static final String ALIAS_WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    private static final String ALIAS_DEFORMER_SOURCE_GUID = "cubism.editor-model.deformer-source.guid";
    private static final String ALIAS_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAMETER_CLASS = "cubism.editor-model.parameter.class";
    private static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";

    private static final String ALIAS_DEFORMER_SLOT_CLASS = "cubism.editor-model.auto-face-deformer-slot.class";
    private static final String ALIAS_DEFORMER_SLOT_VALUE_OF = "cubism.editor-model.auto-face-deformer-slot.value-of";
    private static final String ALIAS_DEFORMER_CREATOR_CREATE = "cubism.editor-model.auto-face-deformer-creator.create";
    private static final String ALIAS_DEFORMER_CREATOR_RUN = "cubism.editor-model.auto-face-deformer-creator.run";

    private static final String ALIAS_MOTION_SLOT_CLASS = "cubism.editor-model.auto-face-motion-slot.class";
    private static final String ALIAS_MOTION_SLOT_VALUE_OF = "cubism.editor-model.auto-face-motion-slot.value-of";
    private static final String ALIAS_MOTION_CONTEXT_CREATE = "cubism.editor-model.auto-face-motion-context.create";
    private static final String ALIAS_MOTION_GENERATOR_CREATE = "cubism.editor-model.auto-face-motion-generator.create";
    private static final String ALIAS_MOTION_GENERATOR_APPLY = "cubism.editor-model.auto-face-motion-generator.apply";
    private static final String ALIAS_KEYFORM_GRID = "cubism.editor-model.parameter-controllable.keyform-grid";
    private static final String ALIAS_KEYFORM_GRID_BINDINGS = "cubism.editor-model.keyform-grid.bindings";
    private static final String ALIAS_KEYFORM_BINDING_PARAM_ID = "cubism.editor-model.keyform-binding.parameter-id";
    private static final String ALIAS_KEYFORM_BINDING_KEYS = "cubism.editor-model.keyform-binding.keys";

    private NativeAutoFaceBridge() {}

    /**
     * Checks local ONNX model file presence on disk without initiating any network download or
     * initializing {@code ai.onnxruntime.OrtEnvironment}.
     */
    static AutoFaceModelStatus modelStatus() {
        final Path baseDir = resolveBaseDir();
        final Path xyPath = baseDir.resolve(XY_MODEL_RELATIVE_PATH).normalize();
        final Path fourCornerPath =
                baseDir.resolve(FOUR_CORNER_MODEL_RELATIVE_PATH).normalize();
        final boolean xyPresent = Files.isRegularFile(xyPath) && Files.isReadable(xyPath);
        final boolean fourCornerPresent = Files.isRegularFile(fourCornerPath) && Files.isReadable(fourCornerPath);
        final List<String> missing = new ArrayList<>();
        if (!xyPresent) {
            missing.add(XY_MODEL_RELATIVE_PATH);
        }
        if (!fourCornerPresent) {
            missing.add(FOUR_CORNER_MODEL_RELATIVE_PATH);
        }
        final boolean ready = xyPresent && fourCornerPresent;
        final String message = ready
                ? "All local Auto Facial Motion ONNX models are present."
                : "Missing local Auto Facial Motion ONNX model file(s): " + String.join(", ", missing);
        return new AutoFaceModelStatus(ready, xyPresent, fourCornerPresent, missing, message);
    }

    static void generateDeformers(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final AutoFaceDeformerRequest request) {
        Objects.requireNonNull(request, "request");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Auto Facial Motion authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(DEFORMER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final ModelingContext context = resolveModelingContext(resolver);
            final Map<Object, Object> nativeParts = new LinkedHashMap<>();
            for (final Map.Entry<AutoFacePartSlot, PartId> entry :
                    request.partAssignments().entrySet()) {
                final Object nativeSlot = resolver.invokeStatic(
                        ALIAS_DEFORMER_SLOT_VALUE_OF, entry.getKey().name());
                if (nativeSlot == null || !resolver.isInstance(ALIAS_DEFORMER_SLOT_CLASS, nativeSlot)) {
                    throw new IllegalStateException("Native AutoFace deformer slot is unavailable: " + entry.getKey());
                }
                final Object partSource = resolvePartSource(resolver, modelSource, entry.getValue());
                nativeParts.put(nativeSlot, partSource);
            }
            final Object creator = resolver.construct(
                    ALIAS_DEFORMER_CREATOR_CREATE,
                    context.completePack(),
                    model,
                    context.editMode(),
                    nativeParts,
                    Map.of());
            final Set<Object> beforeDeformerGuids = collectDeformerGuids(resolver, model);
            final String subjectId = identity + ":auto-face:deformers";

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(DEFORMER_OPERATION_ID, DEFORMER_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(DEFORMER_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringRuntime.admitSimpleUndo(
                                    edit, transactionLabel, modelSource, () -> refreshModel(resolver, modelSource)))
                            .mutate(() -> {
                                resolver.invoke(ALIAS_DEFORMER_CREATOR_RUN, creator);
                                refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> verifyDeformersCreated(resolver, model, beforeDeformerGuids))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, DEFORMER_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    static void generateMotion(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final AutoFaceMotionRequest request) {
        Objects.requireNonNull(request, "request");
        final AutoFaceModelStatus status = modelStatus();
        if (!status.xyModelPresent()) {
            throw new IllegalStateException(
                    "Auto Facial Motion ONNX model is missing locally (no network download performed): "
                            + XY_MODEL_RELATIVE_PATH);
        }
        if (request.generateFourCorners() && !status.fourCornerModelPresent()) {
            throw new IllegalStateException(
                    "Auto Facial Motion 4-corner ONNX model is missing locally (no network download performed): "
                            + FOUR_CORNER_MODEL_RELATIVE_PATH);
        }
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Auto Facial Motion authoring requires a verified authoring transaction runtime.");
        }
        EditorHostThread.dispatch(MOTION_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final ModelingContext context = resolveModelingContext(resolver);
            final Object xParam = resolveParameter(resolver, model, request.xParameterId());
            final Object yParam = resolveParameter(resolver, model, request.yParameterId());

            final Map<Object, Object> nativeDeformerGuids = new LinkedHashMap<>();
            final List<Object> assignedWarpSources = new ArrayList<>();
            final Class<?> motionSlotClass = loadVerifiedClass(resolver, ALIAS_MOTION_SLOT_CLASS);
            final Object slotArray = Array.newInstance(
                    motionSlotClass, request.deformerAssignments().size());
            int index = 0;
            for (final Map.Entry<AutoFacePartSlot, DeformerId> entry :
                    request.deformerAssignments().entrySet()) {
                final AutoFacePartSlot slot = entry.getKey();
                if (slot == AutoFacePartSlot.LEFT_EYE_BALL || slot == AutoFacePartSlot.RIGHT_EYE_BALL) {
                    throw new IllegalArgumentException(
                            "Eyeball slots are supported for deformer creation only, not facial motion generation: "
                                    + slot);
                }
                final Object nativeSlot = resolver.invokeStatic(ALIAS_MOTION_SLOT_VALUE_OF, slot.name());
                if (nativeSlot == null || !resolver.isInstance(ALIAS_MOTION_SLOT_CLASS, nativeSlot)) {
                    throw new IllegalStateException("Native AutoFace motion slot is unavailable: " + slot);
                }
                final WarpDeformerTarget target = resolveWarpDeformerTarget(resolver, model, entry.getValue());
                nativeDeformerGuids.put(nativeSlot, target.guid());
                assignedWarpSources.add(target.source());
                Array.set(slotArray, index++, nativeSlot);
            }

            final Object motionContext =
                    resolver.construct(ALIAS_MOTION_CONTEXT_CREATE, model, nativeDeformerGuids, xParam, yParam);
            final Object generator = resolver.construct(
                    ALIAS_MOTION_GENERATOR_CREATE,
                    model,
                    context.editMode(),
                    motionContext,
                    Boolean.valueOf(request.generateFourCorners()));
            final String subjectId =
                    identity + ":auto-face:motion:" + request.xParameterId().value() + ":"
                            + request.yParameterId().value();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(MOTION_OPERATION_ID, MOTION_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(MOTION_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                resolver.invoke(ALIAS_MOTION_GENERATOR_APPLY, generator, slotArray, edit);
                                refreshModel(resolver, modelSource);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> verifyMotionGenerated(
                                    resolver, assignedWarpSources, request.xParameterId(), request.yParameterId()))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, MOTION_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    private static Class<?> loadVerifiedClass(final VerifiedMemberResolver resolver, final String alias) {
        final String binaryName =
                resolver.verifiedSelector(alias).ownerInternalName().replace('/', '.');
        try {
            return Class.forName(binaryName, false, resolver.hostClassLoader());
        } catch (final ClassNotFoundException e) {
            throw new IllegalStateException("Verified host class could not be loaded: " + binaryName, e);
        }
    }

    private static Path resolveBaseDir() {
        final String override = System.getProperty(DATA_DIR_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath();
        }
        return Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
    }

    private static ModelingContext resolveModelingContext(final VerifiedMemberResolver resolver) {
        final Object app = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object document = app == null ? null : resolver.invoke(ALIAS_CURRENT_DOCUMENT, app);
        if (document == null || !resolver.isInstance(ALIAS_MODELING_DOCUMENT_CLASS, document)) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        final Object editMode = resolver.invoke(ALIAS_MODELING_EDIT_MODE, document);
        final Object view = resolver.invoke(ALIAS_MODELING_LAST_ACTIVE_VIEW, document);
        final Object completePack = view == null ? null : resolver.invoke(ALIAS_VIEW_COMPLETE_PACK, view);
        if (editMode == null || completePack == null) {
            throw new IllegalStateException("Editor modeling context for Auto Facial Motion is unavailable.");
        }
        return new ModelingContext(completePack, editMode);
    }

    private static Object resolvePartSource(
            final VerifiedMemberResolver resolver, final Object modelSource, final PartId partId) {
        final Object rawParts = resolver.invoke(ALIAS_MODEL_SOURCE_PARTS, modelSource);
        if (!(rawParts instanceof List<?> parts)) {
            throw new IllegalStateException("Editor model part list is unavailable.");
        }
        for (final Object part : parts) {
            if (part == null || !resolver.isInstance(ALIAS_PART_SOURCE_CLASS, part)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PART_SOURCE_ID, part));
            if (partId.value().equals(id)) {
                return part;
            }
        }
        throw new NoSuchElementException("Part not found: " + partId.value());
    }

    private static Set<Object> collectDeformerGuids(final VerifiedMemberResolver resolver, final Object model) {
        final Object rawDeformers = resolver.invoke(ALIAS_ALL_DEFORMERS, model);
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        final Set<Object> guids = new LinkedHashSet<>();
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = resolver.invoke(ALIAS_DEFORMER_SOURCE, deformer);
            if (source == null) continue;
            final Object guid = resolver.invoke(ALIAS_DEFORMER_SOURCE_GUID, source);
            if (guid != null) {
                guids.add(guid);
            }
        }
        return guids;
    }

    private static boolean verifyDeformersCreated(
            final VerifiedMemberResolver resolver, final Object model, final Set<Object> beforeDeformerGuids) {
        final Set<Object> afterDeformerGuids = collectDeformerGuids(resolver, model);
        if (afterDeformerGuids.size() <= beforeDeformerGuids.size()) {
            return false;
        }
        for (final Object guid : afterDeformerGuids) {
            if (!beforeDeformerGuids.contains(guid)) {
                return true;
            }
        }
        return false;
    }

    private static boolean verifyMotionGenerated(
            final VerifiedMemberResolver resolver,
            final List<Object> assignedWarpSources,
            final ParameterId xParameterId,
            final ParameterId yParameterId) {
        if (assignedWarpSources.isEmpty()) {
            return false;
        }
        for (final Object warpSource : assignedWarpSources) {
            final Object grid = resolver.invoke(ALIAS_KEYFORM_GRID, warpSource);
            if (grid == null) {
                return false;
            }
            final Object rawBindings = resolver.invoke(ALIAS_KEYFORM_GRID_BINDINGS, grid);
            if (!(rawBindings instanceof List<?> bindings) || bindings.isEmpty()) {
                return false;
            }
            boolean hasX = false;
            boolean hasY = false;
            for (final Object binding : bindings) {
                if (binding == null) continue;
                final String boundId = idValue(resolver, resolver.invoke(ALIAS_KEYFORM_BINDING_PARAM_ID, binding));
                if (xParameterId.value().equals(boundId) && hasNonEmptyKeys(resolver, binding)) {
                    hasX = true;
                }
                if (yParameterId.value().equals(boundId) && hasNonEmptyKeys(resolver, binding)) {
                    hasY = true;
                }
            }
            if (!hasX || !hasY) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasNonEmptyKeys(final VerifiedMemberResolver resolver, final Object binding) {
        final Object rawKeys = resolver.invoke(ALIAS_KEYFORM_BINDING_KEYS, binding);
        if (rawKeys instanceof List<?> list) {
            return !list.isEmpty();
        }
        if (rawKeys instanceof float[] floats) {
            return floats.length > 0;
        }
        if (rawKeys instanceof double[] doubles) {
            return doubles.length > 0;
        }
        if (rawKeys instanceof Object[] objects) {
            return objects.length > 0;
        }
        return false;
    }

    private static WarpDeformerTarget resolveWarpDeformerTarget(
            final VerifiedMemberResolver resolver, final Object model, final DeformerId deformerId) {
        final Object rawDeformers = resolver.invoke(ALIAS_ALL_DEFORMERS, model);
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = resolver.invoke(ALIAS_DEFORMER_SOURCE, deformer);
            if (source == null) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_SOURCE_ID, source));
            if (!deformerId.value().equals(id)) continue;
            if (!resolver.isInstance(ALIAS_WARP_SOURCE_CLASS, source)) {
                throw new IllegalArgumentException("Auto Facial Motion requires a warp deformer, but '"
                        + deformerId.value() + "' is not a warp deformer.");
            }
            final Object guid = resolver.invoke(ALIAS_DEFORMER_SOURCE_GUID, source);
            if (guid == null) {
                throw new IllegalStateException("Editor deformer GUID is unavailable for: " + deformerId.value());
            }
            return new WarpDeformerTarget(source, guid);
        }
        throw new NoSuchElementException("Deformer not found: " + deformerId.value());
    }

    private static Object resolveParameter(
            final VerifiedMemberResolver resolver, final Object model, final ParameterId parameterId) {
        final Object parameterSet = resolver.invoke(ALIAS_PARAMETER_SET, model);
        final Object rawParameters = parameterSet == null ? null : resolver.invoke(ALIAS_PARAMETERS, parameterSet);
        if (!(rawParameters instanceof List<?> parameters)) {
            throw new IllegalStateException("Editor model parameter list is unavailable.");
        }
        for (final Object parameter : parameters) {
            if (parameter == null || !resolver.isInstance(ALIAS_PARAMETER_CLASS, parameter)) continue;
            final String id = idValue(resolver, resolver.invoke(ALIAS_PARAMETER_ID, parameter));
            if (parameterId.value().equals(id)) {
                return parameter;
            }
        }
        throw new NoSuchElementException("Parameter not found: " + parameterId.value());
    }

    private static void refreshModel(final VerifiedMemberResolver resolver, final Object modelSource) {
        resolver.invoke(ALIAS_UPDATE_INSTANCES, modelSource);
    }

    private static String idValue(final VerifiedMemberResolver resolver, final Object idObject) {
        if (idObject == null) return null;
        final Object raw = resolver.invoke(ALIAS_ID_VALUE, idObject);
        return raw instanceof String s && !s.isBlank() ? s : null;
    }

    private record ModelingContext(Object completePack, Object editMode) {}

    private record WarpDeformerTarget(Object source, Object guid) {}
}
