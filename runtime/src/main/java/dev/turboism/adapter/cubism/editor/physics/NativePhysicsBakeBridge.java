package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Non-dialog programmatic physics-to-animation baking bridge over verified Cubism Editor members.
 *
 * <p>Reproduces Cubism Editor's native physics baker without opening modal Swing dialogs:
 * runs a two-loop settle simulation on an isolated {@code CModel} instance, excludes
 * {@code ParamBreath} when requested, optionally creates a {@code _COPY} scene backup, commits all
 * output parameter curves in a single native {@code ACEditMode} Undo step (with optional native
 * Bezier curve optimization), and always restores playhead positions and
 * {@link AnimationBakingBridge} session state in {@code finally}.</p>
 */
public final class NativePhysicsBakeBridge {

    private static final String PARAMETER_ATTRIBUTE_PREFIX = "live2dParam_";
    private static final String PARAM_BREATH_ID = "ParamBreath";
    static final String BAKE_LABEL = "Cubism physics bake";
    private static final String UNDO_LABEL = "Turboism: Bake Physics";
    private static final int NON_LOOP_SETTLE_TAIL_FRAMES = 100;
    private static final int MAX_TRACK_DEPTH = 64;
    private static final float STEP_EPSILON = 1e-6f;
    private static final int BAKE_WORKER_QUEUE_CAPACITY = 16;

    private static final String ALIAS_ATTR_REMOVE_VALUE_AUTO = "cubism.editor-model.attr.remove-value-auto";
    private static final String ALIAS_SEQ_SET_DOUBLE_AUTO =
            "cubism.editor-model.mutable-sequence.set-double-value-auto";
    private static final String ALIAS_SEQ_CURVE_TYPE = "cubism.editor-model.mutable-sequence.curve-type";
    private static final String ALIAS_SEQ_SET_CURVE_TYPE = "cubism.editor-model.mutable-sequence.set-curve-type";
    private static final String ALIAS_SEQ_POINT = "cubism.editor-model.mutable-sequence.point";
    private static final String ALIAS_BEZIER_PT_POS = "cubism.editor-model.bezier-point.pos";
    private static final String ALIAS_BEZIER_PT_VALUE = "cubism.editor-model.bezier-point.value";
    private static final String ALIAS_BEZIER_PT_PREV = "cubism.editor-model.bezier-point.prev";
    private static final String ALIAS_BEZIER_PT_NEXT = "cubism.editor-model.bezier-point.next";
    private static final String ALIAS_BEZIER_CTRL_POS = "cubism.editor-model.bezier-ctrl-point.pos";
    private static final String ALIAS_BEZIER_CTRL_VALUE = "cubism.editor-model.bezier-ctrl-point.value";
    private static final String ALIAS_BEZIER_CTRL_CORNER = "cubism.editor-model.bezier-ctrl-point.corner";
    private static final String ALIAS_BEZIER_CTRL_SET_POS = "cubism.editor-model.bezier-ctrl-point.set-pos";
    private static final String ALIAS_BEZIER_CTRL_SET_VALUE = "cubism.editor-model.bezier-ctrl-point.set-value";
    private static final String ALIAS_BEZIER_CTRL_SET_CORNER = "cubism.editor-model.bezier-ctrl-point.set-corner";
    private static final String ALIAS_LAMBDA_UNDO_CREATE = "cubism.editor-model.lambda-undo.create";
    private static final String ALIAS_UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";

    private static volatile Executor bakeWorkerExecutor;

    private NativePhysicsBakeBridge() {}

    private static Executor defaultBakeWorkerExecutor() {
        Executor executor = bakeWorkerExecutor;
        if (executor == null) {
            synchronized (NativePhysicsBakeBridge.class) {
                executor = bakeWorkerExecutor;
                if (executor == null) {
                    executor = RuntimeThreads.serialLane(
                            BAKE_WORKER_QUEUE_CAPACITY,
                            RuntimeThreads.daemonThreads(
                                    RuntimeThreads.THREAD_NAME_PREFIX + "-physics-bake",
                                    RuntimeThreads.contextClassLoader(NativePhysicsBakeBridge.class)));
                    bakeWorkerExecutor = executor;
                }
            }
        }
        return executor;
    }

    /**
     * Runs a synchronous two-pass physics bake from a background thread and commits keyframes on the EDT.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param authoringCoordinator authoring transaction coordinator
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param request physics bake request parameters
     * @return completed {@link PhysicsSettings.PhysicsBakeResult}
     */
    public static PhysicsSettings.PhysicsBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request) {
        return bake(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                defaultBakeWorkerExecutor(),
                new PhysicsBakeLifecycleEvents());
    }

    /**
     * Runs a synchronous two-pass physics bake from a background thread, commits keyframes on the
     * EDT, and publishes {@link PhysicsBakeLifecycleEvent} states.
     *
     * @param resolver verified host member resolver
     * @param modelGuard editor model guard
     * @param authoringCoordinator authoring transaction coordinator
     * @param identity active model identity
     * @param modelSource host model source object
     * @param model host model object
     * @param request physics bake request
     * @param lifecycleEvents lifecycle event publisher for this bake
     * @return physics bake result
     */
    public static PhysicsSettings.PhysicsBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final PhysicsBakeLifecycleEvents lifecycleEvents) {
        return bake(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                defaultBakeWorkerExecutor(),
                lifecycleEvents);
    }

    static PhysicsSettings.PhysicsBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor) {
        return bake(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                workerExecutor,
                new PhysicsBakeLifecycleEvents());
    }

    static PhysicsSettings.PhysicsBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor,
            final PhysicsBakeLifecycleEvents lifecycleEvents) {
        validateBakeArguments(resolver, modelGuard, identity, modelSource, model, request, workerExecutor);
        if (EditorHostThread.isCurrent()) {
            throw new IllegalStateException(
                    "Synchronous bakePhysics cannot be invoked on the Swing EDT; use bakePhysicsAsync instead.");
        }
        final PhysicsBakeLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsBakeLifecycleEvents();
        final Optional<String> targetScene = Optional.of(request.target().sceneGuid());
        final Optional<String> vetoReason = events.veto(PhysicsBakeLifecycleEvent.Mode.SYNC, identity, targetScene);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Physics bake was vetoed: " + vetoReason.orElseThrow());
        }
        return NativePhysicsBakeLifecycleCoordinator.runSync(
                resolver, modelGuard, authoringCoordinator, identity, modelSource, model, request, events, targetScene);
    }

    /**
     * Strictly event-driven asynchronous physics bake for EDT or background callers: Stage 1
     * snapshots on the EDT, Stage 2 executes the two-pass simulation on a daemon worker lane, and
     * Stage 3 commits to the timeline via callback dispatch to the Swing EDT.
     *
     * @param resolver verified member resolver for the active Cubism host
     * @param modelGuard guard verifying the target model is still active
     * @param authoringCoordinator authoring transaction coordinator
     * @param identity logical model identity string
     * @param modelSource native model source object
     * @param model native model object
     * @param request physics bake request parameters
     * @return future completing with the {@link PhysicsSettings.PhysicsBakeResult}
     */
    public static CompletableFuture<PhysicsSettings.PhysicsBakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request) {
        return bakeAsync(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                defaultBakeWorkerExecutor(),
                new PhysicsBakeLifecycleEvents());
    }

    /**
     * Strictly event-driven asynchronous physics bake that publishes
     * {@link PhysicsBakeLifecycleEvent} states.
     *
     * @param resolver verified host member resolver
     * @param modelGuard editor model guard
     * @param authoringCoordinator authoring transaction coordinator
     * @param identity active model identity
     * @param modelSource host model source object
     * @param model host model object
     * @param request physics bake request
     * @param lifecycleEvents lifecycle event publisher for this bake
     * @return future completing with the physics bake result
     */
    public static CompletableFuture<PhysicsSettings.PhysicsBakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final PhysicsBakeLifecycleEvents lifecycleEvents) {
        return bakeAsync(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                defaultBakeWorkerExecutor(),
                lifecycleEvents);
    }

    static CompletableFuture<PhysicsSettings.PhysicsBakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor) {
        return bakeAsync(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                workerExecutor,
                new PhysicsBakeLifecycleEvents());
    }

    static CompletableFuture<PhysicsSettings.PhysicsBakeResult> bakeAsync(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor,
            final PhysicsBakeLifecycleEvents lifecycleEvents) {
        validateBakeArguments(resolver, modelGuard, identity, modelSource, model, request, workerExecutor);
        final PhysicsBakeLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsBakeLifecycleEvents();
        final Optional<String> targetScene = Optional.of(request.target().sceneGuid());
        final Optional<String> vetoReason = events.veto(PhysicsBakeLifecycleEvent.Mode.ASYNC, identity, targetScene);
        if (vetoReason.isPresent()) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Physics bake was vetoed: " + vetoReason.orElseThrow()));
        }
        return NativePhysicsBakeLifecycleCoordinator.runAsync(
                resolver,
                modelGuard,
                authoringCoordinator,
                identity,
                modelSource,
                model,
                request,
                workerExecutor,
                events,
                targetScene);
    }

    private static void validateBakeArguments(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request,
            final Executor workerExecutor) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(modelGuard, "modelGuard");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(workerExecutor, "workerExecutor");

        if (!resolver.authorizesFeature(
                EditorPhysicsBakeSelectorContract.ADAPTER_SLICE_ID,
                EditorPhysicsBakeSelectorContract.CAPABILITY_ID,
                EditorPhysicsBakeSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Physics-to-animation baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }
    }

    static BakeSnapshot captureBakeSnapshotOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request) {
        EditorHostThread.requireHostThread(BAKE_LABEL);
        modelGuard.requireCurrent(identity, model);
        if (authoringCoordinator != null) {
            authoringCoordinator.requireNoAmbientTransaction("Physics bake");
        }

        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            final TargetContext target = resolveTarget(handles, request.target());
            final Object movieInfo = handles.sceneSourceMovieInfo().invoke(target.sceneSource);
            final int sceneStart = intValue(handles.movieInfoStartFrame().invoke(movieInfo), "scene start frame");
            final int sceneDuration = intValue(handles.movieInfoDuration().invoke(movieInfo), "scene duration");
            final double sceneFps =
                    positiveOrDefault(doubleValue(handles.movieInfoFps().invoke(movieInfo), "scene fps"), 30.0);
            final boolean loopMotion = flag(handles.movieInfoLoopMotion().invoke(movieInfo), "scene loop flag");

            final int sceneEnd = sceneStart + Math.max(0, sceneDuration - 1);
            final int fromFrame = request.fromFrame().orElse(sceneStart);
            final int toFrame = request.toFrame().orElse(sceneEnd);
            if (toFrame < fromFrame) {
                throw new IllegalArgumentException(
                        "endFrame (" + toFrame + ") must be >= startFrame (" + fromFrame + ").");
            }
            final boolean partialRange = fromFrame > sceneStart || toFrame < sceneEnd;

            final Map<ParameterId, FloatAttrBinding> trackAttrs =
                    collectTrackFloatAttributes(handles, target.trackSource);
            if (trackAttrs.isEmpty()) {
                throw new IllegalArgumentException("Target animation track has no float parameter attributes: "
                        + request.target().trackGuid());
            }

            final Object physicsSet =
                    handles.modelSourcePhysicsSettingsSourceSet().invoke(modelSource);
            if (physicsSet == null) {
                throw new IllegalStateException("Model has no physics settings configured.");
            }
            final double settingFps = positiveOrDefault(
                    doubleValue(handles.physicsSettingsSourceSetSettingFps().invoke(physicsSet), "physics setting fps"),
                    30.0);
            final double effectivePhysicsFps = request.framesPerSecond().orElse(settingFps);

            final List<PlayheadSnapshot> savedPlayheads = capturePlayheads(handles, target.sceneSource);
            final AnimationBakingBridge.SessionToken sessionToken = AnimationBakingBridge.enterBakeSession(
                    modelSource, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
            Object simModel = null;
            Object savedModelParams = null;
            try {
                final Object renderTypeNormal = handles.renderTypeNormal().readStatic();
                simModel = handles.modelSourceCreateModelInstance().invoke(modelSource, renderTypeNormal);
                if (simModel == null) {
                    throw new IllegalStateException(
                            "Cubism failed to create an isolated model instance for physics bake.");
                }
                savedModelParams = handles.modelSaveParameters().invoke(simModel, new HashMap<>());
                final Object paramSet = handles.modelParameterSet().invoke(simModel);
                final ParamIndex paramIndex = indexParameters(handles, paramSet);
                final List<ParameterId> outputParams =
                        resolveTargetOutputParameters(handles, physicsSet, paramIndex, trackAttrs, request);
                final Object gravity = handles.physicsSettingsSourceSetGravity().invoke(physicsSet);
                final Object wind = handles.physicsSettingsSourceSetWind().invoke(physicsSet);
                final Object physicsCompanion =
                        handles.physicsControllerCompanion().readStatic();
                final Object noopCallback = handles.physicsBakeNoopCallback().readStatic();
                final List<PreSampledInput> preSampledInputs = preSampleInputCurves(
                        handles, paramIndex, trackAttrs, outputParams, fromFrame, toFrame, !request.includeBreath());

                return new BakeSnapshot(
                        target,
                        trackAttrs,
                        physicsSet,
                        simModel,
                        savedModelParams,
                        paramSet,
                        paramIndex,
                        outputParams,
                        gravity,
                        wind,
                        physicsCompanion,
                        noopCallback,
                        preSampledInputs,
                        savedPlayheads,
                        sessionToken,
                        fromFrame,
                        toFrame,
                        partialRange,
                        sceneFps,
                        effectivePhysicsFps,
                        loopMotion,
                        new AtomicBoolean(false),
                        new AtomicBoolean(false),
                        new AtomicBoolean(false));
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                try {
                    if (simModel != null && savedModelParams != null) {
                        handles.modelLoadParameters().invoke(simModel, savedModelParams);
                    }
                } catch (final Throwable cleanupFailure) {
                    FatalErrors.rethrowIfFatal(cleanupFailure);
                    failure.addSuppressed(cleanupFailure);
                }
                try {
                    restorePlayheads(handles, savedPlayheads);
                } catch (final Throwable cleanupFailure) {
                    FatalErrors.rethrowIfFatal(cleanupFailure);
                    failure.addSuppressed(cleanupFailure);
                } finally {
                    AnimationBakingBridge.exitBakeSession(sessionToken);
                }
                throw failure;
            }
        }
    }

    private static List<PreSampledInput> preSampleInputCurves(
            final GeneratedEditorPhysicsCallSites handles,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final List<ParameterId> outputParams,
            final int fromFrame,
            final int toFrame,
            final boolean excludeBreathParameter) {
        final int frameCount = toFrame - fromFrame + 1;
        final Set<ParameterId> outputParamSet = new LinkedHashSet<>(outputParams);
        final List<PreSampledInput> inputs = new ArrayList<>();
        final VerifiedMethodCallSite seqDoubleValueSite = handles.mutableSequenceDoubleValue();
        {
            for (final Map.Entry<ParameterId, Object> entry : paramIndex.byId.entrySet()) {
                final ParameterId paramId = entry.getKey();
                if (outputParamSet.contains(paramId)) {
                    continue;
                }
                final Object nativeParam = entry.getValue();
                if (excludeBreathParameter && PARAM_BREATH_ID.equals(paramId.value())) {
                    final float defaultVal = paramIndex.defaultsById.getOrDefault(paramId, 0.0f);
                    inputs.add(new PreSampledInput(nativeParam, defaultVal, null));
                    continue;
                }
                final FloatAttrBinding binding =
                        AnimationBakingBridge.resolveParameterTrack(trackAttrs, paramId, () -> trackAttrs.get(paramId));
                if (binding != null) {
                    final Object sequence =
                            AnimationBakingBridge.resolveCurveBuilder(trackAttrs, binding.attr, () -> binding.sequence);
                    final float[] samples = new float[frameCount];
                    for (int i = 0; i < frameCount; i++) {
                        final double evaluated =
                                doubleValue(seqDoubleValueSite.invoke(sequence, fromFrame + i), "param value");
                        samples[i] = (float) evaluated;
                    }
                    inputs.add(new PreSampledInput(nativeParam, 0.0f, samples));
                }
            }
        }
        return List.copyOf(inputs);
    }

    static Map<ParameterId, BakedTrackSamples> simulateOffEdt(
            final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            return runTwoLoopSimulation(
                    handles,
                    snapshot,
                    handles.physicsControllerStep(),
                    handles.parameterSetValue(),
                    handles.parameterValue());
        } finally {
            restoreModelParamsOnce(resolver, snapshot);
        }
    }

    static PhysicsSettings.PhysicsBakeResult commitAndCleanupOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object model,
            final BakeSnapshot snapshot,
            final Map<ParameterId, BakedTrackSamples> simulated,
            final PhysicsSettings.PhysicsBakeRequest request) {
        try {
            EditorHostThread.requireHostThread(BAKE_LABEL);
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction("Physics bake");
            }
            return commitSingleUndo(
                    resolver,
                    snapshot.target(),
                    snapshot.trackAttrs(),
                    snapshot.outputParams(),
                    simulated,
                    snapshot.fromFrame(),
                    snapshot.toFrame(),
                    snapshot.partialRange(),
                    snapshot.effectivePhysicsFps(),
                    request);
        } finally {
            restorePlayheadsAndExitSession(resolver, snapshot);
        }
    }

    static void cleanupAfterFailure(final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        try {
            restoreModelParamsOnce(resolver, snapshot);
            EditorHostThread.dispatch(BAKE_LABEL, () -> {
                restorePlayheadsAndExitSession(resolver, snapshot);
                return null;
            });
        } finally {
            exitBakeSessionOnce(snapshot);
        }
    }

    static void restoreModelParamsOnce(final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        if (snapshot.savedModelParams() != null
                && snapshot.modelParamsRestored().compareAndSet(false, true)) {
            try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
                handles.modelLoadParameters().invoke(snapshot.simModel(), snapshot.savedModelParams());
            }
        }
    }

    static void restorePlayheadsAndExitSession(final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        try {
            if (snapshot.playheadsRestored().compareAndSet(false, true)) {
                try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
                    restorePlayheads(handles, snapshot.savedPlayheads());
                }
            }
        } finally {
            exitBakeSessionOnce(snapshot);
        }
    }

    static void exitBakeSessionOnce(final BakeSnapshot snapshot) {
        if (snapshot.sessionExited().compareAndSet(false, true)) {
            AnimationBakingBridge.exitBakeSession(snapshot.sessionToken());
        }
    }

    private static Map<ParameterId, BakedTrackSamples> runTwoLoopSimulation(
            final GeneratedEditorPhysicsCallSites handles,
            final BakeSnapshot snapshot,
            final VerifiedMethodCallSite stepSite,
            final VerifiedMethodCallSite paramSetValueSite,
            final VerifiedMethodCallSite paramValueSite) {
        final Object engine = handles.physicsEngineCreate().construct();
        final int fromFrame = snapshot.fromFrame();
        final int toFrame = snapshot.toFrame();
        final int frameCount = toFrame - fromFrame + 1;
        final List<ParameterId> outputParams = snapshot.outputParams();
        final int outputCount = outputParams.size();
        final Object[] outputNativeParams = new Object[outputCount];
        final Object[] outputNativeIds = new Object[outputCount];
        final double[] lastSettledValues = new double[outputCount];
        final double[][] outputBuffers = new double[outputCount][];
        for (int i = 0; i < outputCount; i++) {
            final ParameterId outputParam = outputParams.get(i);
            outputBuffers[i] = new double[frameCount];
            outputNativeParams[i] = snapshot.paramIndex().byId.get(outputParam);
            outputNativeIds[i] = snapshot.paramIndex().nativeIdById.get(outputParam);
            final float defaultVal = snapshot.paramIndex().defaultsById.getOrDefault(outputParam, 0.0f);
            lastSettledValues[i] = defaultVal;
            // Reset target output parameters to their default values before Pass 1
            // (matches Cubism Editor native physics baker CParameterSource.getDefaultValue() reset).
            if (outputNativeParams[i] != null) {
                paramSetValueSite.invoke(outputNativeParams[i], defaultVal);
            }
        }

        final float dtScene = (float) (1.0 / snapshot.sceneFps());
        final float dtPhysics = (float) (1.0 / snapshot.effectivePhysicsFps());
        final HashMap<Object, Float> outputMap = new HashMap<>();
        final Object physicsCompanion = snapshot.physicsCompanion();
        final Object[] stepArgs = new Object[] {
            engine,
            snapshot.physicsSet(),
            snapshot.paramSet(),
            snapshot.gravity(),
            snapshot.wind(),
            dtPhysics,
            snapshot.noopCallback(),
            Boolean.FALSE,
            outputMap,
            null
        };
        final List<PreSampledInput> inputs = snapshot.preSampledInputs();
        final float[] inputValues = new float[inputs.size()];

        // Pass 1: settle pass (matches Cubism Editor native physics baker).
        final int settleEnd = snapshot.loopMotion() ? toFrame : toFrame + NON_LOOP_SETTLE_TAIL_FRAMES;
        float tScene = 0.0f;
        float tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= settleEnd; frame++) {
            final int sampleOffset = (!snapshot.loopMotion() && frame > toFrame) ? 0 : frame - fromFrame;
            applyPreSampledInputs(paramSetValueSite, snapshot.simModel(), inputs, inputValues, sampleOffset);
            outputMap.clear();
            boolean didStep = false;
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                stepSite.invoke(physicsCompanion, stepArgs);
                didStep = true;
            }
            if (didStep) {
                for (int i = 0; i < outputCount; i++) {
                    lastSettledValues[i] = readPhysicsOutputValue(
                            outputMap, outputNativeIds[i], outputNativeParams[i], paramValueSite);
                }
            }
        }

        // Pass 2: record pass carrying over settled pendulum state from Pass 1,
        // recording only frames where physics actually stepped (matches native didStep gating).
        final int[] recordedFrames = new int[frameCount];
        int recordedCount = 0;
        tScene = 0.0f;
        tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= toFrame; frame++) {
            final int index = frame - fromFrame;
            applyPreSampledInputs(paramSetValueSite, snapshot.simModel(), inputs, inputValues, index);
            outputMap.clear();
            boolean didStep = false;
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                stepSite.invoke(physicsCompanion, stepArgs);
                didStep = true;
            }
            if (didStep) {
                recordedFrames[recordedCount] = frame;
                for (int i = 0; i < outputCount; i++) {
                    outputBuffers[i][recordedCount] = readPhysicsOutputValue(
                            outputMap, outputNativeIds[i], outputNativeParams[i], paramValueSite);
                }
                recordedCount++;
            }
        }

        // Fallback for ultra-short high-fps partial ranges where Pass 2 never triggered a physics step:
        // record a single stable value at fromFrame so Stage 3 never writes or verifies an empty sequence.
        final int[] finalFrames;
        final Map<ParameterId, BakedTrackSamples> recorded = new LinkedHashMap<>();
        if (recordedCount == 0) {
            finalFrames = new int[] {fromFrame};
            for (int i = 0; i < outputCount; i++) {
                recorded.put(
                        outputParams.get(i), new BakedTrackSamples(finalFrames, new double[] {lastSettledValues[i]}));
            }
        } else {
            finalFrames = recordedCount == frameCount ? recordedFrames : Arrays.copyOf(recordedFrames, recordedCount);
            for (int i = 0; i < outputCount; i++) {
                final double[] finalValues =
                        recordedCount == frameCount ? outputBuffers[i] : Arrays.copyOf(outputBuffers[i], recordedCount);
                recorded.put(outputParams.get(i), new BakedTrackSamples(finalFrames, finalValues));
            }
        }
        return recorded;
    }

    private static double readPhysicsOutputValue(
            final Map<Object, ?> outputMap,
            final Object nativeParamId,
            final Object nativeParam,
            final VerifiedMethodCallSite paramValueSite) {
        if (nativeParamId != null) {
            final Object mapped = outputMap.get(nativeParamId);
            if (mapped instanceof Number number) {
                return number.doubleValue();
            }
        }
        return nativeParam == null ? 0.0 : doubleValue(paramValueSite.invoke(nativeParam), "physics output value");
    }

    private static void applyPreSampledInputs(
            final VerifiedMethodCallSite paramSetValueSite,
            final Object modelKey,
            final List<PreSampledInput> inputs,
            final float[] inputValues,
            final int frameOffset) {
        final int count = inputs.size();
        if (count == 0) {
            return;
        }
        for (int i = 0; i < count; i++) {
            final PreSampledInput input = inputs.get(i);
            inputValues[i] = input.samples() == null ? input.constantValue() : input.samples()[frameOffset];
        }
        final int[] dirty = AnimationBakingBridge.computeDirtyFloatParameters(modelKey, inputValues, 0L, false);
        if (dirty == null) {
            for (int i = 0; i < count; i++) {
                paramSetValueSite.invoke(inputs.get(i).nativeParam(), inputValues[i]);
            }
            return;
        }
        for (final int idx : dirty) {
            paramSetValueSite.invoke(inputs.get(idx).nativeParam(), inputValues[idx]);
        }
    }

    private static PhysicsSettings.PhysicsBakeResult commitSingleUndo(
            final VerifiedMemberResolver resolver,
            final TargetContext target,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final List<ParameterId> outputParams,
            final Map<ParameterId, BakedTrackSamples> simulated,
            final int fromFrame,
            final int toFrame,
            final boolean partialRange,
            final double effectivePhysicsFps,
            final PhysicsSettings.PhysicsBakeRequest request) {
        try (GeneratedEditorPhysicsCallSites handles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
            final Object sceneDocument = sceneDocument(handles, target.fileContent, target.sceneSource);
            final Object editMode = handles.sceneDocumentCurrentEditMode().invoke(sceneDocument);
            if (editMode == null) {
                throw new IllegalStateException("Editor animation scene edit mode is unavailable.");
            }
            final Object completePack = handles.sceneDocumentCompletePack().invoke(sceneDocument);
            final Object edit = handles.editModeBaseBegin().invoke(editMode, UNDO_LABEL);
            boolean completed = false;
            Throwable primaryFailure = null;
            Optional<String> backupSceneGuid = Optional.empty();
            final Map<ParameterId, Integer> keyframesByParameter = new LinkedHashMap<>();
            int totalKeyframesWritten = 0;

            try {
                if (request.duplicateSceneBackup()) {
                    final String sourceName =
                            text(handles.sceneSourceSceneName().invoke(target.sceneSource), "animation scene name");
                    final String copyName = sourceName + "_COPY";
                    final Object copy = handles.sceneSourceDeepCopy().invoke(target.sceneSource, new Object[] {null});
                    final Object freshGuid = handles.sceneGuidCreate().construct();
                    handles.sceneSourceSetGuid().invoke(copy, freshGuid);
                    handles.sceneSourceSetSceneName().invoke(copy, copyName);

                    final Object undoFn =
                            resolver.createFunctionalConstructorArgumentProxy(ALIAS_LAMBDA_UNDO_CREATE, 2, ignored -> {
                                try (GeneratedEditorPhysicsCallSites undoHandles =
                                        GeneratedEditorPhysicsCallSites.bind(resolver)) {
                                    final Object createdDoc = sceneDocument(undoHandles, target.fileContent, copy);
                                    undoHandles
                                            .animationFileContentDeleteScene()
                                            .invoke(target.fileContent, createdDoc);
                                }
                                return null;
                            });
                    final Object redoFn =
                            resolver.createFunctionalConstructorArgumentProxy(ALIAS_LAMBDA_UNDO_CREATE, 3, ignored -> {
                                try (GeneratedEditorPhysicsCallSites redoHandles =
                                        GeneratedEditorPhysicsCallSites.bind(resolver)) {
                                    redoHandles
                                            .animationFileContentAddScene()
                                            .invoke(target.fileContent, copy, Boolean.FALSE);
                                }
                                return null;
                            });
                    final Object backupUndo =
                            handles.lambdaUndoCreate().construct(UNDO_LABEL, target.fileContent, undoFn, redoFn, null);
                    addUndoEntry(resolver, handles, edit, backupUndo, completePack);
                    handles.animationFileContentAddScene().invoke(target.fileContent, copy, Boolean.FALSE);

                    final String expectedBackupGuid = guidValue(handles, freshGuid, "backup scene guid");
                    verifyBackupScenePersisted(handles, target.fileContent, copy, expectedBackupGuid, copyName);
                    backupSceneGuid = Optional.of(expectedBackupGuid);
                }

                // Snapshot every mutated output attribute into the same GroupUndo before mutating.
                for (final ParameterId paramId : outputParams) {
                    final FloatAttrBinding binding = AnimationBakingBridge.resolveParameterTrack(
                            trackAttrs, paramId, () -> trackAttrs.get(paramId));
                    final Object attrUndo = handles.simpleUndoCreate().construct(UNDO_LABEL, binding.attr, null);
                    addUndoEntry(resolver, handles, edit, attrUndo, completePack);
                }

                final Object seqCompanion = request.curveMode() == PhysicsSettings.CurveMode.OPTIMAL_CURVE
                        ? handles.mutableSequenceCompanion().readStatic()
                        : null;

                try (CommitCallSites callSites = new CommitCallSites(handles, partialRange, request.curveMode())) {
                    for (final ParameterId paramId : outputParams) {
                        final FloatAttrBinding binding = AnimationBakingBridge.resolveParameterTrack(
                                trackAttrs, paramId, () -> trackAttrs.get(paramId));
                        AnimationBakingBridge.resolveCurveBuilder(trackAttrs, binding.attr, () -> binding.sequence);
                        final BakedTrackSamples samples = simulated.get(paramId);
                        final int pointCount = writeParameterRange(
                                handles,
                                callSites,
                                binding,
                                samples,
                                fromFrame,
                                toFrame,
                                partialRange,
                                request.curveMode(),
                                seqCompanion);
                        keyframesByParameter.put(paramId, pointCount);
                        totalKeyframesWritten += pointCount;
                    }
                }

                handles.completePackUpdateProject().invoke(completePack);
                handles.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
                handles.sceneDocumentUpdateModified().invoke(sceneDocument);
                completed = true;
            } catch (final Throwable failure) {
                // @containment-exempt: primary failure recorded for cleanup suppression before rethrow
                primaryFailure = failure;
                throw failure;
            } finally {
                try {
                    handles.editModeBaseEnd().invoke(editMode, Boolean.valueOf(!completed), null);
                } catch (final Throwable endFailure) {
                    // @containment-exempt: cleanup failure merged with fatal error prioritized before rethrow
                    if (primaryFailure != null) {
                        final Throwable merged = FatalErrors.mergeForCleanup(primaryFailure, endFailure);
                        if (merged != primaryFailure) {
                            throw FatalErrors.propagate(merged);
                        }
                    } else {
                        throw FatalErrors.propagate(endFailure);
                    }
                }
            }

            return new PhysicsSettings.PhysicsBakeResult(
                    target.animationName,
                    request.target().sceneGuid(),
                    request.target().trackGuid(),
                    fromFrame,
                    toFrame,
                    effectivePhysicsFps,
                    request.curveMode(),
                    backupSceneGuid,
                    totalKeyframesWritten,
                    keyframesByParameter);
        }
    }

    private static void verifyBackupScenePersisted(
            final GeneratedEditorPhysicsCallSites handles,
            final Object fileContent,
            final Object copy,
            final String expectedGuid,
            final String expectedName) {
        final Object createdDoc = sceneDocument(handles, fileContent, copy);
        final Object persistedScene = handles.sceneDocumentSceneSource().invoke(createdDoc);
        if (persistedScene == null) {
            throw new IllegalStateException("Physics bake backup scene document has no scene source.");
        }
        final String actualGuid =
                guidValue(handles, handles.sceneSourceGuid().invoke(persistedScene), "backup scene guid");
        if (!expectedGuid.equals(actualGuid)) {
            throw new IllegalStateException(
                    "Physics bake backup scene guid mismatch: expected " + expectedGuid + ", actual " + actualGuid);
        }
        final String actualName = text(handles.sceneSourceSceneName().invoke(persistedScene), "backup scene name");
        if (!expectedName.equals(actualName)) {
            throw new IllegalStateException(
                    "Physics bake backup scene name mismatch: expected " + expectedName + ", actual " + actualName);
        }
    }

    /** Preserves keyframes outside partial bake bounds to avoid erasing user-authored curves. */
    private static int writeParameterRange(
            final GeneratedEditorPhysicsCallSites handles,
            final CommitCallSites callSites,
            final FloatAttrBinding binding,
            final BakedTrackSamples samples,
            final int fromFrame,
            final int toFrame,
            final boolean partialRange,
            final PhysicsSettings.CurveMode curveMode,
            final Object seqCompanion) {
        final int[] frames = samples.frames();
        final double[] values = samples.values();
        if (partialRange) {
            final int[] existingFrames = existingKeyframeFrames(handles, binding.attr);
            boolean hasOutOfRangeBefore = false;
            boolean hasOutOfRangeAfter = false;
            final Set<Integer> preservedOutOfRangeFrames = new LinkedHashSet<>();
            for (final int frame : existingFrames) {
                if (frame < fromFrame) {
                    hasOutOfRangeBefore = true;
                    preservedOutOfRangeFrames.add(frame);
                } else if (frame > toFrame) {
                    hasOutOfRangeAfter = true;
                    preservedOutOfRangeFrames.add(frame);
                }
            }
            if (hasOutOfRangeBefore || hasOutOfRangeAfter) {
                for (final int frame : existingFrames) {
                    if (frame >= fromFrame && frame <= toFrame) {
                        callSites.attrRemoveValueAuto.invoke(binding.attr, frame);
                    }
                }
                if (curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
                    return optimizeAndSplicePartialRange(
                            handles,
                            callSites,
                            binding,
                            samples,
                            fromFrame,
                            toFrame,
                            seqCompanion,
                            hasOutOfRangeBefore,
                            hasOutOfRangeAfter,
                            preservedOutOfRangeFrames);
                }
                for (int i = 0; i < frames.length; i++) {
                    callSites.seqSetDoubleAuto.invoke(binding.sequence, frames[i], values[i]);
                }
                handles.mutableSequenceForceUpdate().invoke(binding.sequence);
                return verifyBakedParameterRange(
                        handles, binding, samples, fromFrame, toFrame, curveMode, preservedOutOfRangeFrames);
            }
        }
        handles.mutableSequenceClear().invoke(binding.sequence);
        for (int i = 0; i < frames.length; i++) {
            callSites.seqSetDoubleAuto.invoke(binding.sequence, frames[i], values[i]);
        }
        if (curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
            handles.mutableSequenceOptimizeCurve().invoke(seqCompanion, binding.sequence, null);
        }
        handles.mutableSequenceForceUpdate().invoke(binding.sequence);
        return verifyBakedParameterRange(handles, binding, samples, fromFrame, toFrame, curveMode, Set.of());
    }

    private static int optimizeAndSplicePartialRange(
            final GeneratedEditorPhysicsCallSites handles,
            final CommitCallSites callSites,
            final FloatAttrBinding binding,
            final BakedTrackSamples samples,
            final int fromFrame,
            final int toFrame,
            final Object seqCompanion,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter,
            final Set<Integer> preservedOutOfRangeFrames) {
        final int[] frames = samples.frames();
        final double[] values = samples.values();
        final double baseValue = values.length > 0 ? values[0] : 0.0;
        final Object tempSequence = handles.mutableSequenceCreate().construct(binding.attr, baseValue);
        for (int i = 0; i < frames.length; i++) {
            callSites.seqSetDoubleAuto.invoke(tempSequence, frames[i], values[i]);
        }
        handles.mutableSequenceOptimizeCurve().invoke(seqCompanion, tempSequence, null);
        final Object rawPoints = handles.mutableSequencePoints().invoke(tempSequence);
        if (rawPoints instanceof Object[] optimizedPoints && optimizedPoints.length > 0) {
            final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
            int firstSplicedFrame = Integer.MAX_VALUE;
            int lastSplicedFrame = Integer.MIN_VALUE;
            for (final Object point : optimizedPoints) {
                if (point == null) {
                    continue;
                }
                final int frame = intValue(callSites.bezierPtPos.invoke(point), "optimized keyframe frame");
                if (frame < fromFrame || frame > toFrame) {
                    continue;
                }
                final double value = doubleValue(callSites.bezierPtValue.invoke(point), "optimized keyframe value");
                callSites.seqSetDoubleAuto.invoke(binding.sequence, frame, value);
                if (frame < toFrame) {
                    final Object curveType = callSites.seqCurveType.invoke(tempSequence, frame);
                    if (curveType != null) {
                        callSites.seqSetCurveType.invoke(binding.sequence, frame, curveType);
                    }
                }
                firstSplicedFrame = Math.min(firstSplicedFrame, frame);
                lastSplicedFrame = Math.max(lastSplicedFrame, frame);
                splicedPoints.add(new SplicedBezierPoint(frame, point));
            }
            // Restore fitted Bezier handles in a second pass after all keys and curve types are inserted,
            // so auto-tangent recalculation does not clobber adjacent handles. At range boundaries with
            // out-of-range neighbors, copy only the inward-facing handle to preserve neighbor geometry.
            for (final SplicedBezierPoint spliced : splicedPoints) {
                final Object targetPoint = callSites.seqPoint.invoke(binding.sequence, spliced.frame());
                if (targetPoint == null) {
                    continue;
                }
                final boolean copyPrev = !(spliced.frame() == firstSplicedFrame && hasOutOfRangeBefore);
                final boolean copyNext = !(spliced.frame() == lastSplicedFrame && hasOutOfRangeAfter);
                if (copyPrev) {
                    copyBezierHandle(
                            callSites,
                            callSites.bezierPtPrev.invoke(spliced.sourcePoint()),
                            callSites.bezierPtPrev.invoke(targetPoint));
                }
                if (copyNext) {
                    copyBezierHandle(
                            callSites,
                            callSites.bezierPtNext.invoke(spliced.sourcePoint()),
                            callSites.bezierPtNext.invoke(targetPoint));
                }
            }
        } else {
            for (int i = 0; i < frames.length; i++) {
                callSites.seqSetDoubleAuto.invoke(binding.sequence, frames[i], values[i]);
            }
        }
        handles.mutableSequenceForceUpdate().invoke(binding.sequence);
        return verifyBakedParameterRange(
                handles,
                binding,
                samples,
                fromFrame,
                toFrame,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                preservedOutOfRangeFrames);
    }

    private static int verifyBakedParameterRange(
            final GeneratedEditorPhysicsCallSites handles,
            final FloatAttrBinding binding,
            final BakedTrackSamples samples,
            final int fromFrame,
            final int toFrame,
            final PhysicsSettings.CurveMode curveMode,
            final Set<Integer> preservedOutOfRangeFrames) {
        final Object rawPoints = handles.mutableSequencePoints().invoke(binding.sequence);
        if (!(rawPoints instanceof Object[] points) || points.length == 0) {
            throw new IllegalStateException(
                    "Physics bake readback failed: sequence points are unavailable or empty for range ["
                            + fromFrame
                            + ", "
                            + toFrame
                            + "].");
        }
        final int[] persistedFrameArray = existingKeyframeFrames(handles, binding.attr);
        final Set<Integer> persistedFrames = new LinkedHashSet<>(persistedFrameArray.length);
        for (final int frame : persistedFrameArray) {
            persistedFrames.add(frame);
        }
        for (final int preservedFrame : preservedOutOfRangeFrames) {
            if (!persistedFrames.contains(preservedFrame)) {
                throw new IllegalStateException(
                        "Physics bake partial-range readback failed: out-of-range keyframe at frame "
                                + preservedFrame
                                + " was not preserved.");
            }
        }
        if (curveMode == PhysicsSettings.CurveMode.EVERY_FRAME) {
            final int[] frames = samples.frames();
            final double[] values = samples.values();
            for (int i = 0; i < frames.length; i++) {
                final int frame = frames[i];
                if (!persistedFrames.contains(frame)) {
                    throw new IllegalStateException(
                            "Physics bake readback failed: missing persisted keyframe at frame " + frame + ".");
                }
                final double actual = doubleValue(
                        handles.mutableSequenceDoubleValue().invoke(binding.sequence, frame), "baked keyframe value");
                if (!Double.isFinite(actual) || Math.abs(actual - values[i]) > STEP_EPSILON) {
                    throw new IllegalStateException("Physics bake readback value mismatch at frame "
                            + frame
                            + ": expected "
                            + values[i]
                            + ", actual "
                            + actual);
                }
            }
            if (preservedOutOfRangeFrames.isEmpty() && persistedFrames.size() != frames.length) {
                throw new IllegalStateException("Physics bake readback frame count mismatch: expected "
                        + frames.length
                        + ", actual "
                        + persistedFrames.size());
            }
            if (!preservedOutOfRangeFrames.isEmpty()) {
                int inRangePersistedCount = 0;
                for (final int persistedFrame : persistedFrames) {
                    if (persistedFrame >= fromFrame && persistedFrame <= toFrame) {
                        inRangePersistedCount++;
                    }
                }
                if (inRangePersistedCount != frames.length) {
                    throw new IllegalStateException("Physics bake readback in-range frame count mismatch: expected "
                            + frames.length
                            + ", actual "
                            + inRangePersistedCount);
                }
            }
            return frames.length;
        }

        int inRangePointCount = 0;
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            final int frame = intValue(handles.bezierPointPos().invoke(point), "baked keyframe frame");
            final double value = doubleValue(handles.bezierPointValue().invoke(point), "baked keyframe value");
            if (!Double.isFinite(value)) {
                throw new IllegalStateException(
                        "Physics bake readback failed: non-finite keyframe value at frame " + frame + ".");
            }
            if (frame >= fromFrame && frame <= toFrame && persistedFrames.contains(frame)) {
                inRangePointCount++;
            }
        }
        if (inRangePointCount == 0) {
            throw new IllegalStateException("Physics bake readback failed: no persisted keyframes found in range ["
                    + fromFrame
                    + ", "
                    + toFrame
                    + "].");
        }
        return inRangePointCount;
    }

    private static void copyBezierHandle(
            final CommitCallSites callSites, final Object sourceCtrlPoint, final Object targetCtrlPoint) {
        if (sourceCtrlPoint == null || targetCtrlPoint == null) {
            return;
        }
        final float pos = floatValue(callSites.bezierCtrlPos.invoke(sourceCtrlPoint), "bezier handle pos");
        final double value = doubleValue(callSites.bezierCtrlValue.invoke(sourceCtrlPoint), "bezier handle value");
        final boolean corner = flag(callSites.bezierCtrlCorner.invoke(sourceCtrlPoint), "bezier handle corner");
        callSites.bezierCtrlSetPos.invoke(targetCtrlPoint, pos);
        callSites.bezierCtrlSetValue.invoke(targetCtrlPoint, value);
        callSites.bezierCtrlSetCorner.invoke(targetCtrlPoint, corner);
    }

    private static int[] existingKeyframeFrames(final GeneratedEditorPhysicsCallSites handles, final Object attr) {
        final Object rawFrames = handles.attrKeyFrames().invoke(attr);
        return rawFrames instanceof int[] frames ? frames : new int[0];
    }

    private static void addUndoEntry(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorPhysicsCallSites handles,
            final Object edit,
            final Object undo,
            final Object completePack) {
        final Object accepted = handles.undoAdd().invoke(edit, undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
            throw new IllegalStateException("Cubism rejected the physics bake Undo entry.");
        }
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            try (GeneratedEditorPhysicsCallSites listenerHandles = GeneratedEditorPhysicsCallSites.bind(resolver)) {
                listenerHandles.completePackUpdateProject().invoke(completePack);
                listenerHandles.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
            }
            return null;
        });
        handles.undoAddListener().invoke(undo, listener);
    }

    private static List<ParameterId> resolveTargetOutputParameters(
            final GeneratedEditorPhysicsCallSites handles,
            final Object physicsSet,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final PhysicsSettings.PhysicsBakeRequest request) {
        final Object rawGroups = handles.physicsSettingsSourceSetSources().invoke(physicsSet);
        if (!(rawGroups instanceof List<?> groups) || groups.isEmpty()) {
            throw new IllegalArgumentException("Model has no physics groups to bake.");
        }

        final Set<String> requestedGroups = new LinkedHashSet<>(request.physicsGroupIds());
        final Set<String> matchedGroups = new LinkedHashSet<>();
        final Set<ParameterId> requestedOutputs = new LinkedHashSet<>(request.outputParameterIds());
        final Set<ParameterId> result = new LinkedHashSet<>();

        for (final Object group : groups) {
            if (group == null) {
                continue;
            }
            final Object rawGroupId = handles.physicsSettingsSourceId().invoke(group);
            final String groupId =
                    rawGroupId == null ? "" : text(handles.idValue().invoke(rawGroupId), "group id");
            final String groupName = text(handles.physicsSettingsSourceName().invoke(group), "group name");
            if (!requestedGroups.isEmpty()) {
                final boolean matchedById = requestedGroups.contains(groupId);
                final boolean matchedByName = requestedGroups.contains(groupName);
                if (!matchedById && !matchedByName) {
                    continue;
                }
                if (matchedById) {
                    matchedGroups.add(groupId);
                }
                if (matchedByName) {
                    matchedGroups.add(groupName);
                }
            }
            final boolean enabled = flag(handles.physicsSettingsSourceEnable().invoke(group), "physics group enable");
            if (!enabled) {
                continue;
            }
            final Object rawOutputs = handles.physicsSettingsSourceOutputs().invoke(group);
            if (!(rawOutputs instanceof List<?> outputs)) {
                continue;
            }
            for (final Object output : outputs) {
                if (output == null) {
                    continue;
                }
                final Object destGuidObj = handles.physicsOutputDestination().invoke(output);
                if (destGuidObj == null) {
                    continue;
                }
                final String destGuid = guidValue(handles, destGuidObj, "physics output destination guid");
                final ParameterId paramId = paramIndex.byGuid.get(destGuid);
                if (paramId == null) {
                    continue;
                }
                if (!request.includeBreath() && PARAM_BREATH_ID.equals(paramId.value())) {
                    continue;
                }
                if (!requestedOutputs.isEmpty() && !requestedOutputs.contains(paramId)) {
                    continue;
                }
                if (trackAttrs.containsKey(paramId)) {
                    result.add(paramId);
                }
            }
        }

        if (!requestedGroups.isEmpty()) {
            for (final String wanted : requestedGroups) {
                if (!matchedGroups.contains(wanted)) {
                    throw new IllegalArgumentException("Unknown physics group id: " + wanted);
                }
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException(
                    "No eligible physics output parameters matched the target track and filters.");
        }
        return List.copyOf(result);
    }

    private static ParamIndex indexParameters(final GeneratedEditorPhysicsCallSites handles, final Object paramSet) {
        final Map<ParameterId, Object> byId = new LinkedHashMap<>();
        final Map<ParameterId, Object> nativeIdById = new LinkedHashMap<>();
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Map<ParameterId, Float> defaultsById = new LinkedHashMap<>();
        final Object rawParams = handles.parameterSetParameters().invoke(paramSet);
        if (rawParams instanceof List<?> params) {
            for (final Object param : params) {
                if (param == null) {
                    continue;
                }
                final Object idObj = handles.parameterId().invoke(param);
                final ParameterId paramId =
                        new ParameterId(text(handles.idValue().invoke(idObj), "parameter id"));
                byId.put(paramId, param);
                nativeIdById.put(paramId, idObj);
                final Object paramSource = handles.parameterSource().invoke(param);
                if (paramSource != null) {
                    final Object guidObj = handles.parameterSourceGuid().invoke(paramSource);
                    if (guidObj != null) {
                        byGuid.put(guidValue(handles, guidObj, "parameter guid"), paramId);
                    }
                    final Object defaultVal = handles.parameterSourceDefault().invoke(paramSource);
                    if (defaultVal instanceof Number number) {
                        defaultsById.put(paramId, number.floatValue());
                    }
                }
            }
        }
        return new ParamIndex(byId, nativeIdById, byGuid, defaultsById);
    }

    private static TargetContext resolveTarget(
            final GeneratedEditorPhysicsCallSites handles, final PhysicsSettings.PhysicsBakeTarget target) {
        final Object appCtrl = handles.appControllerInstance().invokeStatic();
        final Object project = handles.appControllerCurrentProject().invoke(appCtrl);
        final Object rawChildren = handles.projectChildren().invoke(project);
        if (!(rawChildren instanceof List<?> children)) {
            throw new IllegalStateException("Editor project has no open documents.");
        }
        for (final Object content : children) {
            if (content == null || !handles.animationFileContentClass().isInstance(content)) {
                continue;
            }
            final Object animation = handles.animationFileContentAnimation().invoke(content);
            if (animation == null || !handles.animationClass().isInstance(animation)) {
                continue;
            }
            final String animName = text(handles.animationName().invoke(animation), "animation name");
            if (!target.animationName().equals(animName)) {
                continue;
            }
            final Object rawScenes = handles.animationScenes().invoke(animation);
            if (!(rawScenes instanceof List<?> scenes)) {
                throw new IllegalArgumentException("Unknown animation scene guid: " + target.sceneGuid());
            }
            for (final Object sceneSource : scenes) {
                if (sceneSource == null || !handles.sceneSourceClass().isInstance(sceneSource)) {
                    continue;
                }
                final String guid =
                        guidValue(handles, handles.sceneSourceGuid().invoke(sceneSource), "animation scene guid");
                if (!target.sceneGuid().equals(guid)) {
                    continue;
                }
                final Object rootTrack = handles.sceneSourceRootTrack().invoke(sceneSource);
                final Object trackSource = findTrackByGuid(handles, rootTrack, target.trackGuid(), 0);
                if (trackSource == null) {
                    throw new IllegalArgumentException("Unknown animation track guid: " + target.trackGuid());
                }
                return new TargetContext(animName, content, sceneSource, trackSource);
            }
            throw new IllegalArgumentException("Unknown animation scene guid: " + target.sceneGuid());
        }
        throw new IllegalArgumentException("Unknown animation document: " + target.animationName());
    }

    private static Object findTrackByGuid(
            final GeneratedEditorPhysicsCallSites handles,
            final Object trackNode,
            final String targetGuid,
            final int depth) {
        if (trackNode == null || depth > MAX_TRACK_DEPTH) {
            return null;
        }
        if (handles.trackGroupClass().isInstance(trackNode)) {
            final Object rawChildren = handles.trackGroupChildren().invoke(trackNode);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    if (child == null) {
                        continue;
                    }
                    final String guid =
                            guidValue(handles, handles.trackSourceGuid().invoke(child), "track guid");
                    if (targetGuid.equals(guid)) {
                        return child;
                    }
                    final Object nested = findTrackByGuid(handles, child, targetGuid, depth + 1);
                    if (nested != null) {
                        return nested;
                    }
                }
            }
        }
        return null;
    }

    private static Map<ParameterId, FloatAttrBinding> collectTrackFloatAttributes(
            final GeneratedEditorPhysicsCallSites handles, final Object trackSource) {
        final Map<ParameterId, FloatAttrBinding> attrs = new LinkedHashMap<>();
        final Object effectManager = handles.trackSourceEffectManager().invoke(trackSource);
        if (effectManager == null) {
            return attrs;
        }
        final Object rawEffects = handles.effectManagerEffects().invoke(effectManager);
        if (!(rawEffects instanceof Object[] effects)) {
            return attrs;
        }
        for (final Object effect : effects) {
            if (effect == null || !handles.effectParameterClass().isInstance(effect)) {
                continue;
            }
            final Object rawAttrs = handles.effectAttrs().invoke(effect);
            if (!(rawAttrs instanceof Object[] effectAttrs)) {
                continue;
            }
            for (final Object attr : effectAttrs) {
                if (attr == null || !handles.attrFClass().isInstance(attr)) {
                    continue;
                }
                final Object idObj = handles.attrId().invoke(attr);
                final String attrId = text(handles.idValue().invoke(idObj), "attribute id");
                if (!attrId.startsWith(PARAMETER_ATTRIBUTE_PREFIX)
                        || attrId.length() <= PARAMETER_ATTRIBUTE_PREFIX.length()) {
                    continue;
                }
                final Object sequence = handles.attrFValueData().invoke(attr);
                if (sequence == null || !handles.mutableSequenceClass().isInstance(sequence)) {
                    continue;
                }
                final ParameterId paramId = new ParameterId(attrId.substring(PARAMETER_ATTRIBUTE_PREFIX.length()));
                attrs.putIfAbsent(paramId, new FloatAttrBinding(attr, sequence));
            }
        }
        return attrs;
    }

    private static Object sceneDocument(
            final GeneratedEditorPhysicsCallSites handles, final Object fileContent, final Object sceneSource) {
        final Object rawDocs = handles.animationFileContentSceneDocs().invoke(fileContent);
        if (rawDocs instanceof List<?> docs) {
            for (final Object doc : docs) {
                if (doc != null
                        && handles.sceneDocumentClass().isInstance(doc)
                        && handles.sceneDocumentSceneSource().invoke(doc) == sceneSource) {
                    return doc;
                }
            }
        }
        throw new IllegalStateException("Editor animation scene document is unavailable.");
    }

    private static List<PlayheadSnapshot> capturePlayheads(
            final GeneratedEditorPhysicsCallSites handles, final Object sceneSource) {
        final List<PlayheadSnapshot> snapshots = new ArrayList<>();
        final Object rawInstances = handles.sceneSourceSceneInstances().invoke(sceneSource);
        if (rawInstances instanceof List<?> instances) {
            for (final Object instance : instances) {
                if (instance == null || !handles.sceneInstanceClass().isInstance(instance)) {
                    continue;
                }
                final Object time = handles.sceneInstanceCurrentTime().invoke(instance);
                if (time != null) {
                    final int frame = intValue(handles.sceneTimeFrame().invoke(time), "scene time frame");
                    snapshots.add(new PlayheadSnapshot(time, frame));
                }
            }
        }
        return snapshots;
    }

    private static void restorePlayheads(
            final GeneratedEditorPhysicsCallSites handles, final List<PlayheadSnapshot> snapshots) {
        for (final PlayheadSnapshot snapshot : snapshots) {
            handles.sceneTimeSetFrame().invoke(snapshot.sceneTime, snapshot.frame);
        }
    }

    private static String guidValue(
            final GeneratedEditorPhysicsCallSites handles, final Object guidObj, final String label) {
        if (guidObj == null) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return text(handles.guidValue().invoke(guidObj), label);
    }

    private static String text(final Object raw, final String label) {
        if (!(raw instanceof String value)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return value;
    }

    private static int intValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.intValue();
    }

    private static float floatValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.floatValue();
    }

    private static double doubleValue(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return number.doubleValue();
    }

    private static boolean flag(final Object raw, final String label) {
        if (!(raw instanceof Boolean value)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return value;
    }

    private static double positiveOrDefault(final double value, final double fallback) {
        return Double.isFinite(value) && value > 0.0 ? value : fallback;
    }

    /** Pre-bound Stage 3 call sites and reusable argument buffers scoped to one Undo commit. */
    static final class CommitCallSites implements AutoCloseable {
        final VerifiedMethodCallSite seqSetDoubleAuto;
        final VerifiedMethodCallSite attrRemoveValueAuto;
        final VerifiedMethodCallSite bezierPtPos;
        final VerifiedMethodCallSite bezierPtValue;
        final VerifiedMethodCallSite seqCurveType;
        final VerifiedMethodCallSite seqSetCurveType;
        final VerifiedMethodCallSite seqPoint;
        final VerifiedMethodCallSite bezierPtPrev;
        final VerifiedMethodCallSite bezierPtNext;
        final VerifiedMethodCallSite bezierCtrlPos;
        final VerifiedMethodCallSite bezierCtrlValue;
        final VerifiedMethodCallSite bezierCtrlCorner;
        final VerifiedMethodCallSite bezierCtrlSetPos;
        final VerifiedMethodCallSite bezierCtrlSetValue;
        final VerifiedMethodCallSite bezierCtrlSetCorner;

        private final List<VerifiedMethodCallSite> boundSites;

        CommitCallSites(
                final GeneratedEditorPhysicsCallSites handles,
                final boolean partialRange,
                final PhysicsSettings.CurveMode curveMode) {
            this.seqSetDoubleAuto = handles.mutableSequenceSetDoubleValueAuto();
            if (partialRange) {
                this.attrRemoveValueAuto = handles.attrRemoveValueAuto();
            } else {
                this.attrRemoveValueAuto = null;
            }
            if (partialRange && curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
                this.bezierPtPos = handles.bezierPointPos();
                this.bezierPtValue = handles.bezierPointValue();
                this.seqCurveType = handles.mutableSequenceCurveType();
                this.seqSetCurveType = handles.mutableSequenceSetCurveType();
                this.seqPoint = handles.mutableSequencePoint();
                this.bezierPtPrev = handles.bezierPointPrev();
                this.bezierPtNext = handles.bezierPointNext();
                this.bezierCtrlPos = handles.bezierCtrlPointPos();
                this.bezierCtrlValue = handles.bezierCtrlPointValue();
                this.bezierCtrlCorner = handles.bezierCtrlPointCorner();
                this.bezierCtrlSetPos = handles.bezierCtrlPointSetPos();
                this.bezierCtrlSetValue = handles.bezierCtrlPointSetValue();
                this.bezierCtrlSetCorner = handles.bezierCtrlPointSetCorner();
            } else {
                this.bezierPtPos = null;
                this.bezierPtValue = null;
                this.seqCurveType = null;
                this.seqSetCurveType = null;
                this.seqPoint = null;
                this.bezierPtPrev = null;
                this.bezierPtNext = null;
                this.bezierCtrlPos = null;
                this.bezierCtrlValue = null;
                this.bezierCtrlCorner = null;
                this.bezierCtrlSetPos = null;
                this.bezierCtrlSetValue = null;
                this.bezierCtrlSetCorner = null;
            }
            this.boundSites = List.of();
        }

        CommitCallSites(
                final Function<String, VerifiedMethodCallSite> binder,
                final boolean partialRange,
                final PhysicsSettings.CurveMode curveMode) {
            final List<VerifiedMethodCallSite> opened = new ArrayList<>(15);
            try {
                this.seqSetDoubleAuto = bindAndTrack(binder, ALIAS_SEQ_SET_DOUBLE_AUTO, opened);
                if (partialRange) {
                    this.attrRemoveValueAuto = bindAndTrack(binder, ALIAS_ATTR_REMOVE_VALUE_AUTO, opened);
                } else {
                    this.attrRemoveValueAuto = null;
                }
                if (partialRange && curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
                    this.bezierPtPos = bindAndTrack(binder, ALIAS_BEZIER_PT_POS, opened);
                    this.bezierPtValue = bindAndTrack(binder, ALIAS_BEZIER_PT_VALUE, opened);
                    this.seqCurveType = bindAndTrack(binder, ALIAS_SEQ_CURVE_TYPE, opened);
                    this.seqSetCurveType = bindAndTrack(binder, ALIAS_SEQ_SET_CURVE_TYPE, opened);
                    this.seqPoint = bindAndTrack(binder, ALIAS_SEQ_POINT, opened);
                    this.bezierPtPrev = bindAndTrack(binder, ALIAS_BEZIER_PT_PREV, opened);
                    this.bezierPtNext = bindAndTrack(binder, ALIAS_BEZIER_PT_NEXT, opened);
                    this.bezierCtrlPos = bindAndTrack(binder, ALIAS_BEZIER_CTRL_POS, opened);
                    this.bezierCtrlValue = bindAndTrack(binder, ALIAS_BEZIER_CTRL_VALUE, opened);
                    this.bezierCtrlCorner = bindAndTrack(binder, ALIAS_BEZIER_CTRL_CORNER, opened);
                    this.bezierCtrlSetPos = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_POS, opened);
                    this.bezierCtrlSetValue = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_VALUE, opened);
                    this.bezierCtrlSetCorner = bindAndTrack(binder, ALIAS_BEZIER_CTRL_SET_CORNER, opened);
                } else {
                    this.bezierPtPos = null;
                    this.bezierPtValue = null;
                    this.seqCurveType = null;
                    this.seqSetCurveType = null;
                    this.seqPoint = null;
                    this.bezierPtPrev = null;
                    this.bezierPtNext = null;
                    this.bezierCtrlPos = null;
                    this.bezierCtrlValue = null;
                    this.bezierCtrlCorner = null;
                    this.bezierCtrlSetPos = null;
                    this.bezierCtrlSetValue = null;
                    this.bezierCtrlSetCorner = null;
                }
                this.boundSites = opened;
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                closeAll(opened, failure);
                throw failure;
            }
        }

        private static VerifiedMethodCallSite bindAndTrack(
                final Function<String, VerifiedMethodCallSite> binder,
                final String alias,
                final List<VerifiedMethodCallSite> opened) {
            final VerifiedMethodCallSite site = binder.apply(alias);
            opened.add(site);
            return site;
        }

        private static void closeAll(final List<VerifiedMethodCallSite> sites, final Throwable primaryFailure) {
            Throwable failure = primaryFailure;
            for (int i = sites.size() - 1; i >= 0; i--) {
                final VerifiedMethodCallSite site = sites.get(i);
                if (site == null) {
                    continue;
                }
                try {
                    site.close();
                } catch (final Throwable closeFailure) {
                    FatalErrors.rethrowIfFatal(closeFailure);
                    if (failure == null) {
                        failure = closeFailure;
                    } else {
                        failure.addSuppressed(closeFailure);
                    }
                }
            }
            if (primaryFailure == null && failure != null) {
                if (failure instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IllegalStateException("Failed to close pre-bound physics bake call sites.", failure);
            }
        }

        @Override
        public void close() {
            closeAll(boundSites, null);
        }
    }

    private record TargetContext(String animationName, Object fileContent, Object sceneSource, Object trackSource) {}

    private record FloatAttrBinding(Object attr, Object sequence) {}

    private record ParamIndex(
            Map<ParameterId, Object> byId,
            Map<ParameterId, Object> nativeIdById,
            Map<String, ParameterId> byGuid,
            Map<ParameterId, Float> defaultsById) {}

    record BakedTrackSamples(int[] frames, double[] values) {
        BakedTrackSamples {
            Objects.requireNonNull(frames, "frames");
            Objects.requireNonNull(values, "values");
            if (frames.length != values.length) {
                throw new IllegalArgumentException(
                        "BakedTrackSamples frame/value length mismatch: " + frames.length + " vs " + values.length);
            }
        }
    }

    private record PlayheadSnapshot(Object sceneTime, int frame) {}

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}

    private record PreSampledInput(Object nativeParam, float constantValue, float[] samples) {}

    record BakeSnapshot(
            TargetContext target,
            Map<ParameterId, FloatAttrBinding> trackAttrs,
            Object physicsSet,
            Object simModel,
            Object savedModelParams,
            Object paramSet,
            ParamIndex paramIndex,
            List<ParameterId> outputParams,
            Object gravity,
            Object wind,
            Object physicsCompanion,
            Object noopCallback,
            List<PreSampledInput> preSampledInputs,
            List<PlayheadSnapshot> savedPlayheads,
            AnimationBakingBridge.SessionToken sessionToken,
            int fromFrame,
            int toFrame,
            boolean partialRange,
            double sceneFps,
            double effectivePhysicsFps,
            boolean loopMotion,
            AtomicBoolean modelParamsRestored,
            AtomicBoolean playheadsRestored,
            AtomicBoolean sessionExited) {}
}
