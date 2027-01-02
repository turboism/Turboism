package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.adapter.cubism.editor.bridge.NativeExtensionBridgeSelectors.ALIAS_UNDO_LISTENER_CLASS;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.PartId;
import java.lang.reflect.Array;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Verifies local Auto Facial Motion ONNX model files without network downloads or native ONNX
 * runtime initialization, executes headless facial deformer creation with per-part division
 * configuration and XY/4-corner facial motion generation inside native Editor Undo, and manages
 * event-driven 7-region XY motion strength slider sessions backed by native
 * {@code AutoFaceDeformerSliderUndo}.
 */
public final class NativeAutoFaceBridge {

    /** Internal adapter constant for data dir property. */
    public static final String DATA_DIR_PROPERTY = "turboism.cubism.dataDir";
    /** Internal adapter constant for xy model relative path. */
    public static final String XY_MODEL_RELATIVE_PATH = "data/AI/face_deformer_xy.onnx";
    /** Internal adapter constant for four corner model relative path. */
    public static final String FOUR_CORNER_MODEL_RELATIVE_PATH = "data/AI/face_deformer_4corner.onnx";

    private static final String DEFORMER_WRITE_LABEL = "Auto-create facial deformers";
    private static final String DEFORMER_OPERATION_ID = "cubism.model.auto-face.create-deformers";
    private static final String DEFORMER_ACTION_NAME = "Turboism: Auto-Create Facial Deformers";
    private static final String DEFORMER_REFUSAL_LABEL = "AutoFace.createDeformers";

    private static final String MOTION_WRITE_LABEL = "Auto-generate facial motion";
    private static final String MOTION_OPERATION_ID = "cubism.model.auto-face.generate-motion";
    private static final String MOTION_ACTION_NAME = "Turboism: Auto-Generate Facial Motion";
    private static final String MOTION_REFUSAL_LABEL = "AutoFace.generateMotion";

    private static final String SLIDER_READ_LABEL = "Read Auto Facial Motion sliders";
    private static final String SLIDER_WRITE_LABEL = "Adjust Auto Facial Motion sliders";
    private static final String SLIDER_OPERATION_ID = "cubism.model.auto-face.adjust-motion-sliders";
    private static final String SLIDER_ACTION_NAME = "Turboism: Adjust Auto Facial Motion Sliders";
    private static final String SLIDER_REFUSAL_LABEL = "AutoFace.adjustMotionSliders";

    private static final String ALIAS_MOTION_SLOT_CLASS = "cubism.editor-model.auto-face-motion-slot.class";

    private static final AutoFace.MotionSliderRange DEFAULT_SLIDER_RANGE = new AutoFace.MotionSliderRange(
            AutoFace.MotionSliderAdjustmentRequest.MIN_INTENSITY, AutoFace.MotionSliderAdjustmentRequest.MAX_INTENSITY);
    private static final int DEFAULT_INTENSITY = 10;
    private static final int DEFAULT_NOSE_Y_INTENSITY = 0;
    private static final float[] REQUIRED_MOTION_KEYS = {-30.0f, 0.0f, 30.0f};

    private static final Map<Object, MotionSliderSession> ACTIVE_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private NativeAutoFaceBridge() {}

    /**
     * Checks local ONNX model file presence on disk without initiating any network download or
     * initializing {@code ai.onnxruntime.OrtEnvironment}.
     *
     * @return model status result
     */
    public static AutoFaceModelStatus modelStatus() {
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

    /**
     * Invalidates any active motion slider session associated with {@code model}.
     *
     * @param model native model instance
     */
    public static void invalidateSession(final Object model) {
        if (model == null) {
            return;
        }
        final MotionSliderSession removed = ACTIVE_SESSIONS.remove(model);
        if (removed != null) {
            removed.invalidate();
        }
    }

    /** Invalidates and clears all active motion slider sessions (called on document/adapter close). */
    public static void clearSessions() {
        synchronized (ACTIVE_SESSIONS) {
            for (final MotionSliderSession session : ACTIVE_SESSIONS.values()) {
                if (session != null) {
                    session.invalidate();
                }
            }
            ACTIVE_SESSIONS.clear();
        }
    }

    /**
     * Generates facial deformers for the requested part assignments while preserving Cubism's
     * native per-part default conversion divisions and applying any custom {@code divisionOverrides}.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param request request
     */
    public static void generateDeformers(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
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
            final NativeExtensionBridgeSupport.ModelingContext context =
                    NativeExtensionBridgeSupport.resolveModelingContext(
                            resolver, "Editor modeling context for Auto Facial Motion is unavailable.");
            final Map<Object, Object> nativeParts = new LinkedHashMap<>();
            final Map<Object, Object> nativeDivisions = new LinkedHashMap<>();
            for (final Map.Entry<AutoFacePartSlot, PartId> entry :
                    request.partAssignments().entrySet()) {
                final AutoFacePartSlot slot = entry.getKey();
                final Object nativeSlot = NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.autoFaceDeformerSlotValueOf().invokeStatic(slot.name()));
                if (nativeSlot == null
                        || !NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.autoFaceDeformerSlotClass().isInstance(nativeSlot))) {
                    throw new IllegalStateException("Native AutoFace deformer slot is unavailable: " + slot);
                }
                final Object partSource = resolvePartSource(resolver, modelSource, entry.getValue());
                nativeParts.put(nativeSlot, partSource);

                final Object divisionsHolder = NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.autoFaceDeformerDivisionsCreate().construct(nativeSlot));
                if (divisionsHolder == null) {
                    throw new IllegalStateException(
                            "Native AutoFace deformer divisions object is unavailable: " + slot);
                }
                final AutoFaceDeformerRequest.Divisions override =
                        request.divisionOverrides().get(slot);
                if (override != null) {
                    applyDivisionOverride(resolver, divisionsHolder, override);
                }
                nativeDivisions.put(nativeSlot, divisionsHolder);
            }
            final Object creator = NativeExtensionBridgeSupport.withHandles(
                    resolver,
                    h -> h.autoFaceDeformerCreatorCreate()
                            .construct(
                                    context.completePack(), model, context.editMode(), nativeParts, nativeDivisions));
            final Set<Object> beforeDeformerGuids = collectDeformerGuids(resolver, model);
            final String subjectId = identity + ":auto-face:deformers";

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(DEFORMER_OPERATION_ID, DEFORMER_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(DEFORMER_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> authoringRuntime.admitSimpleUndo(
                                    edit,
                                    transactionLabel,
                                    modelSource,
                                    () -> NativeExtensionBridgeSupport.refreshModel(resolver, modelSource)))
                            .mutate(() -> {
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.autoFaceDeformerCreatorRun().invoke(creator));
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .verifyApplied(() -> verifyDeformersCreated(resolver, model, beforeDeformerGuids))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, DEFORMER_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    /**
     * Generates XY (and optional 4-corner) facial motion keyforms inside native Editor Undo and
     * binds an event-driven 7-region XY motion slider session for the active model.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param request request
     */
    public static void generateMotion(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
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
            final NativeExtensionBridgeSupport.ModelingContext context =
                    NativeExtensionBridgeSupport.resolveModelingContext(
                            resolver, "Editor modeling context for Auto Facial Motion is unavailable.");
            final Object xParam =
                    NativeExtensionBridgeSupport.resolveParameter(resolver, model, request.xParameterId());
            final Object yParam =
                    NativeExtensionBridgeSupport.resolveParameter(resolver, model, request.yParameterId());
            final Object xParamGuid = resolveParameterGuid(resolver, xParam, request.xParameterId());
            final Object yParamGuid = resolveParameterGuid(resolver, yParam, request.yParameterId());

            final Map<Object, Object> nativeDeformerGuids = new LinkedHashMap<>();
            final List<WarpDeformerTarget> assignedTargets = new ArrayList<>();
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
                final Object nativeSlot = resolveNativeMotionSlot(resolver, slot);
                final WarpDeformerTarget target = resolveWarpDeformerTarget(resolver, model, entry.getValue());
                nativeDeformerGuids.put(nativeSlot, target.guid());
                assignedTargets.add(target);
                assignedWarpSources.add(target.source());
                Array.set(slotArray, index++, nativeSlot);
            }

            final Object motionContext = NativeExtensionBridgeSupport.withHandles(
                    resolver,
                    h -> h.autoFaceMotionContextCreate().construct(model, nativeDeformerGuids, xParam, yParam));
            final Object generator = NativeExtensionBridgeSupport.withHandles(
                    resolver,
                    h -> h.autoFaceMotionGeneratorCreate()
                            .construct(
                                    model,
                                    context.editMode(),
                                    motionContext,
                                    Boolean.valueOf(request.generateFourCorners())));
            initializeGeneratorSlidersAndEvaluators(
                    resolver, generator, context.editMode(), motionContext, request.generateFourCorners());

            final MotionSliderSession newSession =
                    new MotionSliderSession(identity, generator, request.generateFourCorners());
            final String subjectId =
                    identity + ":auto-face:motion:" + request.xParameterId().value() + ":"
                            + request.yParameterId().value();

            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(MOTION_OPERATION_ID, MOTION_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(MOTION_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                prepareMotionKeyframes(
                                        resolver,
                                        modelSource,
                                        model,
                                        edit,
                                        transactionLabel,
                                        assignedTargets,
                                        request.xParameterId(),
                                        xParamGuid,
                                        request.yParameterId(),
                                        yParamGuid);
                                NativeExtensionBridgeSupport.withHandles(
                                        resolver,
                                        h -> h.autoFaceMotionGeneratorApply().invoke(generator, slotArray, edit));
                                retargetEarEvaluatorsToFace(resolver, generator);
                                registerSessionUndoInvalidation(resolver, edit, model, newSession);
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> verifyMotionGenerated(
                                    resolver, assignedWarpSources, request.xParameterId(), request.yParameterId()))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> {
                                activateSession(model, newSession);
                                authoringRuntime.notifyCommitted(subjectId, MOTION_ACTION_NAME);
                            })
                            .build());
            modelGuard.requireCurrent(identity, model);
            return null;
        });
    }

    /**
     * Reads the current 7-region XY motion strength slider snapshot and active session status for
     * the current model.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param identity identity
     * @param model model
     * @return current 7-region XY motion slider state
     */
    public static AutoFace.MotionSliderState motionSliders(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object model) {
        return EditorHostThread.dispatch(SLIDER_READ_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final MotionSliderSession session = activeSessionFor(identity, model);
            final AutoFace.MotionSliderState state =
                    session != null ? readLiveSliderState(resolver, session) : readStaticSliderState(resolver);
            modelGuard.requireCurrent(identity, model);
            return state;
        });
    }

    /**
     * Adjusts one or more of the 7 facial motion region XY strength sliders for the active
     * post-generation session inside native Editor Undo ({@code AutoFaceDeformerSliderUndo})
     * without re-running ONNX inference.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringRuntime authoring runtime
     * @param identity identity
     * @param modelSource model source
     * @param model model
     * @param request slider adjustment request
     * @return updated 7-region XY motion slider state
     */
    public static AutoFace.MotionSliderState adjustMotionSliders(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final PhysicsAuthoringRuntime authoringRuntime,
            final String identity,
            final Object modelSource,
            final Object model,
            final AutoFace.MotionSliderAdjustmentRequest request) {
        Objects.requireNonNull(request, "request");
        if (authoringRuntime == null) {
            throw new UnsupportedOperationException(
                    "Auto Facial Motion slider adjustment requires a verified authoring transaction runtime.");
        }
        return EditorHostThread.dispatch(SLIDER_WRITE_LABEL, () -> {
            modelGuard.requireCurrent(identity, model);
            final MotionSliderSession session = activeSessionFor(identity, model);
            if (session == null) {
                throw new IllegalStateException(
                        "No active Auto Facial Motion slider session for this model; run generateMotion first.");
            }
            final Map<?, ?> slidersMap = readGeneratorSlidersMap(resolver, session.generator());
            if (slidersMap == null || slidersMap.isEmpty()) {
                session.invalidate();
                ACTIVE_SESSIONS.remove(model, session);
                throw new IllegalStateException(
                        "Auto Facial Motion slider controls are unavailable; run generateMotion again.");
            }

            final List<PlannedSliderAdjustment> adjustments = new ArrayList<>();
            planAxisAdjustments(resolver, slidersMap, request.xIntensities(), true, adjustments);
            planAxisAdjustments(resolver, slidersMap, request.yIntensities(), false, adjustments);

            final String subjectId = identity + ":auto-face:motion-sliders";
            authoringRuntime
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(SLIDER_OPERATION_ID, SLIDER_ACTION_NAME)
                            .subject(subjectId)
                            .refusalLabel(SLIDER_REFUSAL_LABEL)
                            .admit((edit, transactionLabel) -> {
                                for (final PlannedSliderAdjustment adj : adjustments) {
                                    NativeExtensionBridgeSupport.withHandles(resolver, h -> {
                                        h.autoFaceMotionSliderSetUpdating().invoke(adj.sliderObj(), Boolean.TRUE);
                                        h.sliderSetValue().invoke(adj.sliderControl(), Integer.valueOf(adj.value()));
                                        h.autoFaceMotionSliderSetUpdating().invoke(adj.sliderObj(), Boolean.FALSE);
                                        final Object sliderUndo =
                                                h.autoFaceSliderUndoCreate().construct(adj.sliderObj());
                                        EditorAuthoringWrite.requireUndoAccepted(
                                                h.undoAdd().invoke(edit, sliderUndo, Boolean.TRUE), transactionLabel);
                                        h.autoFaceMotionGeneratorApply()
                                                .invoke(session.generator(), adj.affectedSlots(), edit);
                                        h.autoFaceMotionSliderCommitState().invoke(adj.sliderObj());
                                        return null;
                                    });
                                }
                                NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
                            })
                            .mutate(() -> {})
                            .verifyApplied(() -> verifySliderValues(resolver, adjustments))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoringRuntime.notifyCommitted(subjectId, SLIDER_ACTION_NAME))
                            .build());
            modelGuard.requireCurrent(identity, model);
            return readLiveSliderState(resolver, session);
        });
    }

    private static void applyDivisionOverride(
            final VerifiedMemberResolver resolver,
            final Object divisionsHolder,
            final AutoFaceDeformerRequest.Divisions override) {
        NativeExtensionBridgeSupport.withHandles(resolver, h -> {
            setSlidableInt(
                    h, h.autoFaceDeformerDivisionsBezierX().invoke(divisionsHolder), override.bezierX(), "bezierX");
            setSlidableInt(
                    h, h.autoFaceDeformerDivisionsBezierY().invoke(divisionsHolder), override.bezierY(), "bezierY");
            setSlidableInt(
                    h,
                    h.autoFaceDeformerDivisionsConversionX().invoke(divisionsHolder),
                    override.conversionX(),
                    "conversionX");
            setSlidableInt(
                    h,
                    h.autoFaceDeformerDivisionsConversionY().invoke(divisionsHolder),
                    override.conversionY(),
                    "conversionY");
            return null;
        });
    }

    private static void setSlidableInt(
            final GeneratedEditorBridgeExtensionsCallSites handles,
            final Object control,
            final int value,
            final String label) {
        if (control == null) {
            throw new IllegalStateException("Native AutoFace CSlidableInt control is unavailable: " + label);
        }
        handles.slidableIntSetValue().invoke(control, Integer.valueOf(value));
    }

    private static void initializeGeneratorSlidersAndEvaluators(
            final VerifiedMemberResolver resolver,
            final Object generator,
            final Object editMode,
            final Object motionContext,
            final boolean generateFourCorners) {
        NativeExtensionBridgeSupport.withHandles(resolver, h -> {
            Object rawSliders = h.autoFaceMotionGeneratorSlidersField().read(generator);
            if (!(rawSliders instanceof Map<?, ?> map) || map.isEmpty()) {
                final Object xMap = generateFourCorners
                        ? h.autoFaceMotionGeneratorXIntensitiesCorners().readStatic()
                        : h.autoFaceMotionGeneratorXIntensitiesXy().readStatic();
                final Object yMap = generateFourCorners
                        ? h.autoFaceMotionGeneratorYIntensitiesCorners().readStatic()
                        : h.autoFaceMotionGeneratorYIntensitiesXy().readStatic();
                final Object sliderFactory =
                        h.autoFaceMotionSliderFactoryInstance().readStatic();
                if (sliderFactory != null && xMap != null && yMap != null) {
                    rawSliders = h.autoFaceMotionSliderFactoryCreate()
                            .invoke(sliderFactory, generator, editMode, xMap, yMap);
                    if (rawSliders != null) {
                        h.autoFaceMotionGeneratorSlidersField().write(generator, rawSliders);
                    }
                }
            }
            final Object rawEvaluators =
                    h.autoFaceMotionGeneratorEvaluatorsField().read(generator);
            if (!(rawEvaluators instanceof List<?> list) || list.isEmpty()) {
                final Object evaluatorFactory =
                        h.autoFaceMotionEvaluatorFactoryInstance().readStatic();
                if (evaluatorFactory != null && rawSliders != null) {
                    final Object evaluators = h.autoFaceMotionEvaluatorFactoryCreate()
                            .invoke(evaluatorFactory, rawSliders, motionContext, Boolean.valueOf(generateFourCorners));
                    if (evaluators != null) {
                        h.autoFaceMotionGeneratorEvaluatorsField().write(generator, evaluators);
                    }
                }
            }
            return null;
        });
    }

    private static void registerSessionUndoInvalidation(
            final VerifiedMemberResolver resolver,
            final Object edit,
            final Object model,
            final MotionSliderSession session) {
        if (edit == null) {
            return;
        }
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            session.invalidate();
            ACTIVE_SESSIONS.remove(model, session);
            return null;
        });
        NativeExtensionBridgeSupport.withHandles(resolver, h -> {
            h.undoAddListener().invoke(edit, listener);
            return null;
        });
    }

    private static void activateSession(final Object model, final MotionSliderSession newSession) {
        final MotionSliderSession previous = ACTIVE_SESSIONS.put(model, newSession);
        if (previous != null && previous != newSession) {
            previous.invalidate();
        }
    }

    private static MotionSliderSession activeSessionFor(final String identity, final Object model) {
        final MotionSliderSession session = ACTIVE_SESSIONS.get(model);
        if (session == null) {
            return null;
        }
        if (session.isInvalidated() || !Objects.equals(identity, session.identity())) {
            ACTIVE_SESSIONS.remove(model, session);
            return null;
        }
        return session;
    }

    private static Map<?, ?> readGeneratorSlidersMap(final VerifiedMemberResolver resolver, final Object generator) {
        final Object raw = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionGeneratorSlidersField().read(generator));
        return raw instanceof Map<?, ?> map ? map : null;
    }

    private static AutoFace.MotionSliderState readLiveSliderState(
            final VerifiedMemberResolver resolver, final MotionSliderSession session) {
        final Map<?, ?> slidersMap = readGeneratorSlidersMap(resolver, session.generator());
        if (slidersMap == null || slidersMap.isEmpty()) {
            return readStaticSliderState(resolver);
        }
        final EnumMap<AutoFace.MotionRegion, Integer> xValues = new EnumMap<>(AutoFace.MotionRegion.class);
        final EnumMap<AutoFace.MotionRegion, Integer> yValues = new EnumMap<>(AutoFace.MotionRegion.class);
        int min = DEFAULT_SLIDER_RANGE.min();
        int max = DEFAULT_SLIDER_RANGE.max();
        boolean rangeCaptured = false;

        for (final AutoFace.MotionRegion region : AutoFace.MotionRegion.values()) {
            final Object nativeRegion = resolveNativeRegion(resolver, region);
            final Object pair = slidersMap.get(nativeRegion);
            if (pair == null) {
                xValues.put(region, DEFAULT_INTENSITY);
                yValues.put(region, defaultYIntensity(region));
                continue;
            }
            final Object xSliderObj = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderPairXSlider().invoke(pair));
            final Object ySliderObj = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderPairYSlider().invoke(pair));
            final Object xControl = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderControl().invoke(xSliderObj));
            final Object yControl = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderControl().invoke(ySliderObj));
            if (!rangeCaptured && xControl != null) {
                min = readInt(
                        NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.sliderGetMin().invoke(xControl)),
                        min);
                max = readInt(
                        NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.sliderGetMax().invoke(xControl)),
                        max);
                rangeCaptured = true;
            }
            xValues.put(
                    region,
                    xControl == null
                            ? DEFAULT_INTENSITY
                            : readInt(
                                    NativeExtensionBridgeSupport.withHandles(
                                            resolver, h -> h.sliderGetValue().invoke(xControl)),
                                    DEFAULT_INTENSITY));
            yValues.put(
                    region,
                    yControl == null
                            ? defaultYIntensity(region)
                            : readInt(
                                    NativeExtensionBridgeSupport.withHandles(
                                            resolver, h -> h.sliderGetValue().invoke(yControl)),
                                    defaultYIntensity(region)));
        }
        return new AutoFace.MotionSliderState(true, new AutoFace.MotionSliderRange(min, max), xValues, yValues);
    }

    private static AutoFace.MotionSliderState readStaticSliderState(final VerifiedMemberResolver resolver) {
        final Object rawX = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionGeneratorXIntensitiesXy().readStatic());
        final Object rawY = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionGeneratorYIntensitiesXy().readStatic());
        final Map<?, ?> xMap = rawX instanceof Map<?, ?> m ? m : Map.of();
        final Map<?, ?> yMap = rawY instanceof Map<?, ?> m ? m : Map.of();

        final EnumMap<AutoFace.MotionRegion, Integer> xValues = new EnumMap<>(AutoFace.MotionRegion.class);
        final EnumMap<AutoFace.MotionRegion, Integer> yValues = new EnumMap<>(AutoFace.MotionRegion.class);
        for (final AutoFace.MotionRegion region : AutoFace.MotionRegion.values()) {
            final Object nativeRegion = resolveNativeRegion(resolver, region);
            xValues.put(region, readInt(xMap.get(nativeRegion), DEFAULT_INTENSITY));
            yValues.put(region, readInt(yMap.get(nativeRegion), defaultYIntensity(region)));
        }
        return new AutoFace.MotionSliderState(false, DEFAULT_SLIDER_RANGE, xValues, yValues);
    }

    private static void planAxisAdjustments(
            final VerifiedMemberResolver resolver,
            final Map<?, ?> slidersMap,
            final Map<AutoFace.MotionRegion, Integer> requested,
            final boolean isX,
            final List<PlannedSliderAdjustment> out) {
        for (final Map.Entry<AutoFace.MotionRegion, Integer> entry : requested.entrySet()) {
            final AutoFace.MotionRegion region = entry.getKey();
            final int value = entry.getValue();
            final Object nativeRegion = resolveNativeRegion(resolver, region);
            final Object pair = slidersMap.get(nativeRegion);
            if (pair == null) {
                throw new IllegalStateException("Native AutoFace motion slider pair is unavailable for " + region);
            }
            final Object sliderObj = NativeExtensionBridgeSupport.withHandles(
                    resolver,
                    h -> isX
                            ? h.autoFaceMotionSliderPairXSlider().invoke(pair)
                            : h.autoFaceMotionSliderPairYSlider().invoke(pair));
            if (sliderObj == null) {
                throw new IllegalStateException("Native AutoFace motion slider is unavailable for " + region);
            }
            final Object sliderControl = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderControl().invoke(sliderObj));
            if (sliderControl == null) {
                throw new IllegalStateException("Native AutoFace CSlider control is unavailable for " + region);
            }
            final int min = readInt(
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.sliderGetMin().invoke(sliderControl)),
                    DEFAULT_SLIDER_RANGE.min());
            final int max = readInt(
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.sliderGetMax().invoke(sliderControl)),
                    DEFAULT_SLIDER_RANGE.max());
            if (value < min || value > max) {
                throw new IllegalArgumentException((isX ? "xIntensities." : "yIntensities.") + region.name()
                        + " must be between " + min + " and " + max + ", got " + value);
            }
            final Object affectedSlots = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.autoFaceMotionSliderAffectedSlots().invokeStatic(sliderObj, nativeRegion));
            if (affectedSlots == null) {
                throw new IllegalStateException("Native AutoFace affected motion slots unavailable for " + region);
            }
            out.add(new PlannedSliderAdjustment(sliderObj, sliderControl, affectedSlots, value));
        }
    }

    private static boolean verifySliderValues(
            final VerifiedMemberResolver resolver, final List<PlannedSliderAdjustment> adjustments) {
        for (final PlannedSliderAdjustment adj : adjustments) {
            final int actual = readInt(
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.sliderGetValue().invoke(adj.sliderControl())),
                    Integer.MIN_VALUE);
            if (actual != adj.value()) {
                return false;
            }
        }
        return true;
    }

    private static Object resolveNativeRegion(
            final VerifiedMemberResolver resolver, final AutoFace.MotionRegion region) {
        final Object nativeRegion = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionRegionValueOf().invokeStatic(region.name()));
        if (nativeRegion == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.autoFaceMotionRegionClass().isInstance(nativeRegion))) {
            throw new IllegalStateException("Native AutoFace motion region is unavailable: " + region);
        }
        return nativeRegion;
    }

    private static int defaultYIntensity(final AutoFace.MotionRegion region) {
        return region == AutoFace.MotionRegion.NOSE_MINUS || region == AutoFace.MotionRegion.NOSE_PLUS
                ? DEFAULT_NOSE_Y_INTENSITY
                : DEFAULT_INTENSITY;
    }

    private static int readInt(final Object raw, final int fallback) {
        return raw instanceof Number n ? n.intValue() : fallback;
    }

    private static Class<?> loadVerifiedClass(final VerifiedMemberResolver resolver, final String alias) {
        final String binaryName =
                resolver.verifiedSelector(alias).ownerInternalName().replace('/', '.');
        try {
            return HostClassCache.load(resolver.hostClassLoader(), binaryName, false);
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

    private static Object resolvePartSource(
            final VerifiedMemberResolver resolver, final Object modelSource, final PartId partId) {
        final Object rawParts = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelSourceParts().invoke(modelSource));
        if (!(rawParts instanceof List<?> parts)) {
            throw new IllegalStateException("Editor model part list is unavailable.");
        }
        for (final Object part : parts) {
            if (part == null
                    || !NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.partSourceClass().isInstance(part))) continue;
            final String id = NativeExtensionBridgeSupport.idValue(
                    resolver,
                    NativeExtensionBridgeSupport.withHandles(
                            resolver, h -> h.partSourceId().invoke(part)));
            if (partId.value().equals(id)) {
                return part;
            }
        }
        throw new NoSuchElementException("Part not found: " + partId.value());
    }

    private static Set<Object> collectDeformerGuids(final VerifiedMemberResolver resolver, final Object model) {
        final Object rawDeformers = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelAllDeformers().invoke(model));
        if (!(rawDeformers instanceof List<?> deformers)) {
            throw new IllegalStateException("Editor model deformer list is unavailable.");
        }
        final Set<Object> guids = new LinkedHashSet<>();
        for (final Object deformer : deformers) {
            if (deformer == null) continue;
            final Object source = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.deformerSource().invoke(deformer));
            if (source == null) continue;
            final Object guid = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.deformerSourceGuid().invoke(source));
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
            final Object grid = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterControllableKeyformGrid().invoke(warpSource));
            if (grid == null) {
                return false;
            }
            final Object rawBindings = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.keyformGridBindings().invoke(grid));
            if (!(rawBindings instanceof List<?> bindings) || bindings.isEmpty()) {
                return false;
            }
            boolean hasX = false;
            boolean hasY = false;
            for (final Object binding : bindings) {
                if (binding == null) continue;
                final String boundId = NativeExtensionBridgeSupport.idValue(
                        resolver,
                        NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.keyformBindingParameterId().invoke(binding)));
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

    private static void prepareMotionKeyframes(
            final VerifiedMemberResolver resolver,
            final Object modelSource,
            final Object model,
            final Object edit,
            final String transactionLabel,
            final List<WarpDeformerTarget> assignedTargets,
            final ParameterId xParameterId,
            final Object xParamGuid,
            final ParameterId yParameterId,
            final Object yParamGuid) {
        final Set<Object> seenSources = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<PlannedKeyframePrebind> plans = new ArrayList<>();
        for (final WarpDeformerTarget target : assignedTargets) {
            if (!seenSources.add(target.source())) {
                continue;
            }
            final Object grid = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.parameterControllableKeyformGrid().invoke(target.source()));
            if (grid == null) {
                throw new IllegalStateException("Editor deformer keyform grid is unavailable for: "
                        + target.deformerId().value());
            }
            final Object rawBindings = NativeExtensionBridgeSupport.withHandles(
                    resolver, h -> h.keyformGridBindings().invoke(grid));
            final List<?> bindings = rawBindings instanceof List<?> list ? list : List.of();
            Object xBinding = null;
            Object yBinding = null;
            for (final Object binding : bindings) {
                if (binding == null) {
                    continue;
                }
                final String boundId = NativeExtensionBridgeSupport.idValue(
                        resolver,
                        NativeExtensionBridgeSupport.withHandles(
                                resolver, h -> h.keyformBindingParameterId().invoke(binding)));
                final boolean matchesX = xParameterId.value().equals(boundId);
                final boolean matchesY = yParameterId.value().equals(boundId);
                if (!matchesX && !matchesY) {
                    throw new IllegalStateException("Warp deformer '"
                            + target.deformerId().value()
                            + "' is bound to parameter '"
                            + boundId
                            + "', which conflicts with Auto Facial Motion parameters ("
                            + xParameterId.value()
                            + ", "
                            + yParameterId.value()
                            + ").");
                }
                if (matchesX) {
                    xBinding = binding;
                }
                if (matchesY) {
                    yBinding = binding;
                }
            }
            final boolean xNeedsBind = xBinding == null || !hasRequiredMotionKeys(resolver, xBinding);
            final boolean yNeedsBind = yBinding == null || !hasRequiredMotionKeys(resolver, yBinding);
            if (xNeedsBind || yNeedsBind) {
                plans.add(new PlannedKeyframePrebind(
                        target, grid, xBinding != null, xNeedsBind, yBinding != null, yNeedsBind));
            }
        }
        if (plans.isEmpty()) {
            return;
        }
        final Object parameterSet = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.modelParameterSet().invoke(model));
        for (final PlannedKeyframePrebind plan : plans) {
            NativeExtensionBridgeSupport.withHandles(resolver, h -> {
                final Object handler = h.parameterControllableSourceHandler()
                        .invoke(plan.target().source());
                if (handler == null) {
                    throw new IllegalStateException("Editor deformer handler is unavailable for: "
                            + plan.target().deformerId().value());
                }
                final Object allEditUndo =
                        h.parameterControllableHandlerCreateUndoForAllEdit().invoke(handler, transactionLabel);
                EditorAuthoringWrite.requireUndoAccepted(
                        h.undoAdd().invoke(edit, allEditUndo, Boolean.TRUE), transactionLabel);
                if (plan.xNeedsBind()) {
                    if (plan.xAlreadyBound()) {
                        if (parameterSet == null) {
                            throw new IllegalStateException("Editor model parameter set is unavailable.");
                        }
                        h.keyformGridRemoveAllKey().invoke(plan.grid(), parameterSet, xParamGuid);
                    }
                    for (final float key : REQUIRED_MOTION_KEYS) {
                        h.keyformGridAddKey().invoke(plan.grid(), Float.valueOf(key), xParamGuid);
                    }
                }
                if (plan.yNeedsBind() && !xParameterId.equals(yParameterId)) {
                    if (plan.yAlreadyBound()) {
                        if (parameterSet == null) {
                            throw new IllegalStateException("Editor model parameter set is unavailable.");
                        }
                        h.keyformGridRemoveAllKey().invoke(plan.grid(), parameterSet, yParamGuid);
                    }
                    for (final float key : REQUIRED_MOTION_KEYS) {
                        h.keyformGridAddKey().invoke(plan.grid(), Float.valueOf(key), yParamGuid);
                    }
                }
                return null;
            });
        }
        NativeExtensionBridgeSupport.refreshModel(resolver, modelSource);
    }

    private static void retargetEarEvaluatorsToFace(final VerifiedMemberResolver resolver, final Object generator) {
        final Object rawEvaluators = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionGeneratorEvaluatorsField().read(generator));
        if (!(rawEvaluators instanceof List<?> evaluators) || evaluators.isEmpty()) {
            return;
        }
        final Object leftEarSlot = resolveNativeMotionSlot(resolver, AutoFacePartSlot.LEFT_EAR);
        final Object rightEarSlot = resolveNativeMotionSlot(resolver, AutoFacePartSlot.RIGHT_EAR);
        final Object faceSlot = resolveNativeMotionSlot(resolver, AutoFacePartSlot.FACE);
        NativeExtensionBridgeSupport.withHandles(resolver, h -> {
            for (final Object evaluator : evaluators) {
                if (evaluator == null) {
                    continue;
                }
                final Object targetSlot = h.autoFaceMotionEvaluatorTargetSlot().invoke(evaluator);
                if (Objects.equals(targetSlot, leftEarSlot) || Objects.equals(targetSlot, rightEarSlot)) {
                    h.autoFaceMotionEvaluatorRetargetSlot().invoke(evaluator, faceSlot);
                }
            }
            return null;
        });
    }

    private static Object resolveNativeMotionSlot(final VerifiedMemberResolver resolver, final AutoFacePartSlot slot) {
        final Object nativeSlot = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.autoFaceMotionSlotValueOf().invokeStatic(slot.name()));
        if (nativeSlot == null
                || !NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.autoFaceMotionSlotClass().isInstance(nativeSlot))) {
            throw new IllegalStateException("Native AutoFace motion slot is unavailable: " + slot);
        }
        return nativeSlot;
    }

    private static Object resolveParameterGuid(
            final VerifiedMemberResolver resolver, final Object parameter, final ParameterId parameterId) {
        final Object source = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.parameterSource().invoke(parameter));
        final Object guid = source == null
                ? null
                : NativeExtensionBridgeSupport.withHandles(
                        resolver, h -> h.parameterSourceGuid().invoke(source));
        if (guid == null) {
            throw new IllegalStateException("Editor parameter GUID is unavailable for: " + parameterId.value());
        }
        return guid;
    }

    private static boolean hasRequiredMotionKeys(final VerifiedMemberResolver resolver, final Object binding) {
        final Object rawKeys = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.keyformBindingKeys().invoke(binding));
        if (rawKeys instanceof List<?> list) {
            if (list.size() != REQUIRED_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_MOTION_KEYS.length; i++) {
                if (!(list.get(i) instanceof Number number) || number.floatValue() != REQUIRED_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof float[] floats) {
            if (floats.length != REQUIRED_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_MOTION_KEYS.length; i++) {
                if (floats[i] != REQUIRED_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof double[] doubles) {
            if (doubles.length != REQUIRED_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_MOTION_KEYS.length; i++) {
                if ((float) doubles[i] != REQUIRED_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        if (rawKeys instanceof Object[] objects) {
            if (objects.length != REQUIRED_MOTION_KEYS.length) {
                return false;
            }
            for (int i = 0; i < REQUIRED_MOTION_KEYS.length; i++) {
                if (!(objects[i] instanceof Number number) || number.floatValue() != REQUIRED_MOTION_KEYS[i]) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean hasNonEmptyKeys(final VerifiedMemberResolver resolver, final Object binding) {
        final Object rawKeys = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.keyformBindingKeys().invoke(binding));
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
        final NativeExtensionBridgeSupport.WarpDeformerMatch warp = NativeExtensionBridgeSupport.resolveWarpDeformer(
                resolver,
                model,
                deformerId,
                null,
                "Auto Facial Motion requires a warp deformer, but '"
                        + deformerId.value()
                        + "' is not a warp deformer.");
        final Object guid = NativeExtensionBridgeSupport.withHandles(
                resolver, h -> h.deformerSourceGuid().invoke(warp.source()));
        if (guid == null) {
            throw new IllegalStateException("Editor deformer GUID is unavailable for: " + deformerId.value());
        }
        return new WarpDeformerTarget(deformerId, warp.source(), guid);
    }

    private record WarpDeformerTarget(DeformerId deformerId, Object source, Object guid) {}

    private record PlannedKeyframePrebind(
            WarpDeformerTarget target,
            Object grid,
            boolean xAlreadyBound,
            boolean xNeedsBind,
            boolean yAlreadyBound,
            boolean yNeedsBind) {}

    private record PlannedSliderAdjustment(Object sliderObj, Object sliderControl, Object affectedSlots, int value) {}

    private static final class MotionSliderSession {
        private final String identity;
        private final Object generator;
        private final boolean generateFourCorners;
        private final AtomicBoolean invalidated = new AtomicBoolean();

        private MotionSliderSession(final String identity, final Object generator, final boolean generateFourCorners) {
            this.identity = identity;
            this.generator = generator;
            this.generateFourCorners = generateFourCorners;
        }

        private String identity() {
            return identity;
        }

        private Object generator() {
            return generator;
        }

        private boolean generateFourCorners() {
            return generateFourCorners;
        }

        private boolean isInvalidated() {
            return invalidated.get();
        }

        private void invalidate() {
            invalidated.set(true);
        }
    }
}
